package com.tony.assistant;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.regex.Pattern;

/**
 * AI agent mode: does any task on the phone. Each step it reads the screen (screen control),
 * asks Google Gemini (free key) for ONE next action, does it, and repeats until done.
 * Anything that sends, pays, buys, deletes or posts is always confirmed with the user first.
 */
final class Agent {
    interface Ui {
        /** Short progress line ("Tapping Search"). */
        void progress(String text);
        /** Finished, or waiting for the user's answer (expectsAnswer). */
        void done(String say, boolean expectsAnswer);
    }

    private static final String TAG = "TonyAgent";
    private static final int MAX_STEPS = 15;
    private static final Pattern RISKY = Pattern.compile(
            "\\b(?:send|pay|payment|buy|order|place order|checkout|purchase|delete|remove|post|share|publish|transfer|"
                    + "book|confirm|subscribe|call|video call|upload|submit|sign out|log ?out|uninstall|accept|reply|tweet)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private final Context ctx;
    private final Actions actions;
    private final ExecutorService worker;
    private final String goal;
    private final List<String> history = new ArrayList<>();
    private Ui ui;
    private int steps;
    /** Set when the user must say yes before this tap happens. */
    private int confirmId = -1;
    private volatile boolean stopped;
    private String lastScreen, lastAction;
    private int sameCount;
    private final java.util.Set<String> openedAlready = new java.util.HashSet<>();

    private Agent(Context ctx, Actions actions, ExecutorService worker, String goal) {
        this.ctx = ctx.getApplicationContext();
        this.actions = actions;
        this.worker = worker;
        this.goal = goal;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^In the (.+?) app").matcher(goal);
        if (m.find()) openedAlready.add(m.group(1).toLowerCase(Locale.ROOT)); // that app is already open
    }

    /** Ready when there is a free Gemini key and screen control is on. */
    static boolean ready(Context c) {
        return new Prefs(c).hasAi() && ScreenService.get() != null;
    }

    static void start(Context ctx, Actions actions, ExecutorService worker, String goal, Ui ui) {
        Agent a = new Agent(ctx, actions, worker, goal);
        a.ui = ui;
        ui.progress("Working on it...");
        worker.execute(a::loop);
    }

    /** The user answered Tony's question or confirmation. */
    void answer(String said, Ui newUi) {
        ui = newUi;
        String s = said.toLowerCase(Locale.ROOT).trim();
        if (Parser.isGoodbye(said) || s.matches("^(?:stop|cancel|no stop|leave it)\\b.*")) {
            finish("Okay, I stopped.", false);
            return;
        }
        if (confirmId >= 0) {
            int id = confirmId;
            confirmId = -1;
            if (s.matches("^(?:yes|yeah|yep|yup|sure|ok|okay|do it|go ahead|send|send it|haan|ha|confirm)\\b.*")) {
                history.add("User said YES, so I tapped [" + id + "].");
                worker.execute(() -> {
                    ScreenService sc = ScreenService.get();
                    if (sc != null) sc.tapId(id);
                    sleep(1500);
                    loop();
                });
            } else {
                history.add("User said NO to that tap. Do not tap it.");
                worker.execute(this::loop);
            }
            return;
        }
        history.add("User answered: " + said);
        worker.execute(this::loop);
    }

    // ---------------- the loop (background thread) ----------------

    private void loop() {
        Prefs prefs = new Prefs(ctx);
        while (!stopped && steps < MAX_STEPS) {
            ScreenService sc = ScreenService.get();
            if (sc == null) { finish("Screen control is off. Please turn it on in Tony settings.", false); return; }
            steps++;
            String screen = sc.snapshot();
            if (screen.equals(lastScreen) && lastAction != null) {
                sameCount++;
                history.add("The last action (" + lastAction + ") did NOT change the screen. Do something different.");
                if (sameCount >= 3) { finish("I couldn't do that on this screen. Please tell me another way.", false); return; }
            } else sameCount = 0;
            lastScreen = screen;
            JSONObject act;
            try {
                act = decide(prefs, screen);
            } catch (Exception e) {
                Log.w(TAG, "AI failed", e);
                String m = String.valueOf(e.getMessage());
                finish(m.contains("API key") || m.startsWith("400") || m.startsWith("403")
                        ? "The Gemini key doesn't work. Please check it in Tony settings."
                        : m.startsWith("BUSY") ? "The AI is busy right now. Please try again in a minute." : "I couldn't reach the AI. Are you online?", false);
                return;
            }
            String type = act.optString("action", "done");
            lastAction = act.toString();
            if (type.equals("open_app") && openedAlready.contains(act.optString("name").toLowerCase(Locale.ROOT))) {
                history.add("The app " + act.optString("name") + " is ALREADY open on the screen. Use the elements of the current screen instead of opening it again.");
                continue;
            }
            if (type.equals("open_app")) openedAlready.add(act.optString("name").toLowerCase(Locale.ROOT));
            Log.i(TAG, "step " + steps + ": " + act);
            switch (type) {
                case "open_app": {
                    String name = act.optString("name");
                    progress("Opening " + name);
                    MAIN.post(() -> actions.run(Parser.Command.of(Parser.Type.OPEN_APP, name)));
                    history.add("Opened app " + name + ".");
                    sleep(2500);
                    break;
                }
                case "tap": {
                    int id = act.optInt("id", -1);
                    String label = sc.labelOf(id);
                    if (RISKY.matcher(label).find() || RISKY.matcher(act.optString("why")).find()) {
                        confirmId = id;
                        ask("Should I tap \"" + label + "\"?");
                        return;
                    }
                    progress("Tapping " + (label.isEmpty() ? "item " + id : label));
                    boolean ok = sc.tapId(id);
                    history.add((ok ? "Tapped" : "Could not tap") + " [" + id + "] \"" + label + "\".");
                    sleep(1500);
                    break;
                }
                case "type": {
                    int id = act.optInt("id", -1);
                    String text = act.optString("text");
                    progress("Typing " + text);
                    boolean ok = sc.typeId(id, text);
                    history.add((ok ? "Typed" : "Could not type") + " \"" + text + "\" into [" + id + "].");
                    sleep(800);
                    break;
                }
                case "enter":
                    progress("Pressing enter");
                    history.add(sc.submit() ? "Pressed enter." : "Enter key not available; tap the search or send button instead.");
                    sleep(1500);
                    break;
                case "scroll": {
                    String dir = act.optString("dir", "down");
                    progress("Scrolling " + dir);
                    sc.scroll(dir);
                    history.add("Scrolled " + dir + ".");
                    sleep(1200);
                    break;
                }
                case "back":
                    progress("Going back");
                    sc.global(AccessibilityService.GLOBAL_ACTION_BACK);
                    history.add("Pressed back.");
                    sleep(1200);
                    break;
                case "home":
                    sc.global(AccessibilityService.GLOBAL_ACTION_HOME);
                    history.add("Went to the home screen.");
                    sleep(1200);
                    break;
                case "wait":
                    history.add("Waited for the screen to load.");
                    sleep(2000);
                    break;
                case "ask":
                    ask(act.optString("say", "What should I do next?"));
                    return;
                default: // done
                    finish(act.optString("say", "Done."), false);
                    return;
            }
        }
        if (!stopped) finish("I stopped after " + MAX_STEPS + " steps. Tell me what to do next.", false);
    }

    private JSONObject decide(Prefs prefs, String screen) throws Exception {
        StringBuilder p = new StringBuilder();
        p.append("You are ").append(new Prefs(ctx).assistantName()).append(", an assistant that operates the user's Android phone (Xiaomi, HyperOS) by choosing ONE action at a time.\n")
         .append("Task from the user: ").append(goal).append("\n\n");
        String recent = Brain.get(ctx).recent();
        if (!recent.isEmpty()) p.append("Recent conversation (for names like him/her or \"the same\"):\n").append(recent).append('\n');
        if (!history.isEmpty()) {
            p.append("Steps done so far:\n");
            for (int i = 0; i < history.size(); i++) p.append(i + 1).append(". ").append(history.get(i)).append('\n');
            p.append('\n');
        }
        p.append("Apps installed on this phone (for open_app): ").append(Apps.names(ctx)).append("\n\n");
        p.append("Current screen (only these ids exist):\n").append(screen).append('\n')
         .append("Reply with ONE JSON object and nothing else. Possible actions:\n")
         .append("{\"action\":\"open_app\",\"name\":\"Instagram\"}  - open an installed app\n")
         .append("{\"action\":\"tap\",\"id\":3,\"why\":\"open the chat\"}\n")
         .append("{\"action\":\"type\",\"id\":5,\"text\":\"hello\"}  - put text in an input box\n")
         .append("{\"action\":\"enter\"}  - press the keyboard search/enter key\n")
         .append("{\"action\":\"scroll\",\"dir\":\"down\"}  - up, down, left or right\n")
         .append("{\"action\":\"back\"}  {\"action\":\"home\"}  {\"action\":\"wait\"}\n")
         .append("{\"action\":\"ask\",\"say\":\"Which date?\"}  - ask the user for missing information\n")
         .append("{\"action\":\"done\",\"say\":\"Your message is sent.\"}  - task finished or impossible\n")
         .append("If the user asked a question about what is on the screen, read the screen elements and answer with done (put the answer in say).\n")
         .append("Rules: take the shortest path; use only ids from the current screen; if the task is already done, reply done; ")
         .append("do not repeat an action that did not change the screen; keep \"say\" short, friendly and spoken.\n");
        JSONObject body = new JSONObject()
                .put("contents", new JSONArray().put(new JSONObject().put("role", "user")
                        .put("parts", new JSONArray().put(new JSONObject().put("text", p.toString())))))
                .put("generationConfig", new JSONObject().put("temperature", 0.1).put("responseMimeType", "application/json"));
        String text = Brain.generate(prefs.geminiKey(), prefs.geminiModel(), body).trim();
        if (text.startsWith("[")) return new JSONArray(text).getJSONObject(0);
        int a = text.indexOf('{'), b = text.lastIndexOf('}');
        return new JSONObject(a >= 0 && b > a ? text.substring(a, b + 1) : text);
    }

    // ---------------- talking to the UI ----------------

    private void progress(String t) { MAIN.post(() -> ui.progress(t)); }

    private void ask(String question) {
        MAIN.post(() -> {
            actions.waitForAgent(this);
            ui.done(question, true);
        });
    }

    private void finish(String say, boolean expectsAnswer) {
        stopped = !expectsAnswer;
        MAIN.post(() -> ui.done(say, expectsAnswer));
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }
}
