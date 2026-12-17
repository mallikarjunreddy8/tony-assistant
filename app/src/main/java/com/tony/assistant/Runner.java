package com.tony.assistant;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import java.util.List;
import java.util.concurrent.ExecutorService;

/**
 * Runs every step of a sentence in order ("turn on the flashlight and call Amma and set a timer"),
 * and handles conversations: when Tony asks a question ("What should I write?"), the next thing
 * the user says is sent to {@link #answer}.
 */
final class Runner {
    private Runner() {}

    interface Ui {
        /** A step finished; show its reply. */
        void step(String reply);
        /** An online answer is being fetched. */
        void thinking();
        /**
         * All steps done. all = every reply joined (for speaking); launched = some step opened another app;
         * expectsAnswer = Tony asked a question, so listen again after speaking.
         */
        void finished(String all, boolean launched, boolean expectsAnswer);
        /** Replaces the last progress line (AI agent steps). */
        default void progress(String text) { step(text); }
    }

    /** Agent callbacks shown through the normal screen callbacks. */
    private static Agent.Ui agentUi(Ui ui) {
        return new Agent.Ui() {
            @Override public void progress(String text) { ui.progress(text); }
            @Override public void done(String say, boolean expectsAnswer) {
                ui.step(say);
                ui.finished(say, true, expectsAnswer);
            }
        };
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** Pause after a step that opens a screen, so the next step doesn't cancel it. */
    private static final long AFTER_LAUNCH_MS = 1500;

    /** Handles what the user said: an answer to Tony's question, or new instructions. */
    static void handle(Context ctx, Actions actions, Brain brain, ExecutorService worker, String said, Ui realUi) {
        actions.expireOldQuestion();
        // Remember every exchange (commands too), so "call him back" or "and tomorrow?" make sense later.
        Ui ui = new Ui() {
            @Override public void step(String reply) { realUi.step(reply); }
            @Override public void thinking() { realUi.thinking(); }
            @Override public void progress(String text) { realUi.progress(text); }
            @Override public void finished(String all, boolean launched, boolean expectsAnswer) {
                if (expectsAnswer) actions.askedAt = System.currentTimeMillis();
                if (!actions.privateReply) brain.note(said, all); // message texts never go to the AI memory
                realUi.finished(all, launched, expectsAnswer);
            }
        };
        android.util.Log.i("Tony", "heard: \"" + said + "\"" + (actions.waitingForAnswer() ? " (answer)" : " -> " + Parser.parseAll(said)));
        // "open ..." always starts something new, even if Tony was waiting for an answer.
        if (actions.waitingForAnswer() && Parser.clean(said).matches("^(?:open|launch|go to|start|close) .*")) { actions.pending = null; actions.agent = null; }
        if (actions.waitingForAnswer() && !actions.freeText && actions.agent == null) {
            // Tony asked for a name or yes/no, but the user gave a new command ("audio call Chintu"): do that instead.
            Parser.Command first = Parser.parse(said);
            if (first.type != Parser.Type.ASK && first.type != Parser.Type.HELLO && first.type != Parser.Type.THANKS
                    && first.type != Parser.Type.TAP && first.type != Parser.Type.CALC && first.type != Parser.Type.MY_NAME) {
                actions.pending = null;
            }
        }
        if (actions.waitingForAnswer() && actions.agent != null) {
            // The AI agent asked something ("Should I tap Send?"): give it the answer.
            Agent ag = actions.agent;
            actions.agent = null;
            actions.pending = null;
            ag.answer(said, agentUi(ui));
            return;
        }
        if (actions.waitingForAnswer()) {
            String reply = actions.answer(said);
            if (reply == null && actions.job != null) { // the answer needs AI writing: do it in the background
                runJob(actions, worker, ui);
                return;
            }
            if (reply == null) { // the answer unlocked a command that needs the internet (e.g. weather for that city)
                Parser.Command next = actions.resume;
                actions.resume = null;
                if (next != null) { next(ctx, actions, brain, worker, java.util.Collections.singletonList(next), 0, new StringBuilder(), false, ui); return; }
                reply = "Okay.";
            }
            ui.step(reply);
            ui.finished(reply, actions.launched, actions.waitingForAnswer());
            return;
        }
        next(ctx, actions, brain, worker, Parser.parseAll(said), 0, new StringBuilder(), false, ui);
    }

    private static void runJob(Actions actions, ExecutorService worker, Ui ui) {
        java.util.concurrent.Callable<String> job = actions.job;
        actions.job = null;
        ui.thinking();
        worker.execute(() -> {
            String out;
            try { out = job.call(); }
            catch (Exception e) {
                out = String.valueOf(e.getMessage()).contains("API key") ? "The Gemini key doesn't work. Please check it in Tony settings."
                        : String.valueOf(e.getMessage()).startsWith("BUSY") ? "The AI is busy right now. Please try again in a minute."
                        : "Sorry, the AI didn't answer. Are you online?";
            }
            final String r = out == null ? "Okay." : out;
            MAIN.post(() -> { ui.step(r); ui.finished(r, actions.launched, actions.waitingForAnswer()); });
        });
    }

    private static void next(Context ctx, Actions actions, Brain brain, ExecutorService worker,
                             List<Parser.Command> steps, int i, StringBuilder said, boolean launched, Ui ui) {
        if (i >= steps.size()) { ui.finished(said.toString().trim(), launched, false); return; }
        Parser.Command c = steps.get(i);
        String reply;
        try { reply = actions.run(c); } catch (Exception e) { reply = "Sorry, that didn't work."; }

        if (reply == null && c.type == Parser.Type.ASK && c.text != null && c.text.startsWith("inapp:") && Agent.ready(ctx)) {
            // "open <app> and <task>": the screen agent does the task inside that app (questions too: the answer is on its screen).
            Agent.start(ctx, actions, worker, "In the " + c.text.substring(6) + " app, which is open on the screen now: " + c.target, agentUi(ui));
            return;
        }
        if (reply == null && c.type == Parser.Type.ASK && !"understood".equals(c.text) && !Parser.isQuestion(c.target)
                && new Prefs(ctx).hasAi()) {
            // Tony's rules didn't get it: one AI call turns it into Tony commands, a screen task, or a chat reply.
            ui.thinking();
            worker.execute(() -> {
                String[] u;
                try { u = brain.understand(c.target, new Prefs(ctx)); }
                catch (Exception e) { u = new String[]{"reply", String.valueOf(e.getMessage()).startsWith("BUSY")
                        ? "The AI is busy right now. Please try again in a minute." : "Sorry, I couldn't reach the AI."}; }
                final String[] r = u;
                MAIN.post(() -> {
                    if (r[0].equals("command") && !r[1].isEmpty()) {
                        java.util.List<Parser.Command> rest = new java.util.ArrayList<>();
                        for (Parser.Command k : Parser.parseAll(r[1])) // mark, so it is never translated twice
                            rest.add(k.type == Parser.Type.ASK ? new Parser.Command(Parser.Type.ASK, k.target, "understood", -1, -1) : k);
                        rest.addAll(steps.subList(i + 1, steps.size()));
                        next(ctx, actions, brain, worker, rest, 0, said, launched, ui);
                    } else if (r[0].equals("agent") && Agent.ready(ctx)) {
                        Agent.start(ctx, actions, worker, r[1].isEmpty() ? c.target : r[1], agentUi(ui));
                    } else {
                        String out = r[0].equals("agent")
                                ? "To do that I need screen control. Turn it on in Tony's setup checklist." : r[1];
                        ui.step(out);
                        said.append(out).append(' ');
                        next(ctx, actions, brain, worker, steps, i + 1, said, launched, ui);
                    }
                });
            });
            return;
        }
        if (reply == null && c.type == Parser.Type.ASK && !Parser.isQuestion(c.target) && Parser.isAction(c.target) && Agent.ready(ctx)) {
            // No rule for this: let the AI agent do it on screen, step by step.
            Agent.start(ctx, actions, worker, c.target, agentUi(ui));
            return;
        }
        if (reply == null) { // a question: answer online (free)
            ui.thinking();
            worker.execute(() -> {
                java.util.concurrent.Callable<String> job = actions.job;
                actions.job = null;
                String result;
                try {
                    result = job != null ? job.call()
                            : c.type == Parser.Type.ASK ? brain.answer(c.target, new Prefs(ctx)) : actions.slow(c);
                } catch (Exception e) {
                    result = String.valueOf(e.getMessage()).contains("API key") ? "The Gemini key doesn't work. Please check it in Tony settings."
                            : String.valueOf(e.getMessage()).startsWith("BUSY") ? "The AI is busy right now. Please try again in a minute."
                            : "Sorry, the AI didn't answer. Are you online?";
                }
                final String answer = result;
                MAIN.post(() -> {
                    String out = answer;
                    boolean opened = launched;
                    if (out == null && c.type == Parser.Type.ASK) {
                        out = actions.web("https://www.google.com/search?q=" + Uri.encode(c.target), "Let me search Google for that.");
                        opened = true;
                    }
                    if (out == null) out = "Sorry, I couldn't do that.";
                    ui.step(out);
                    said.append(out).append(' ');
                    if (actions.waitingForAnswer()) { ui.finished(said.toString().trim(), opened || actions.launched, true); return; }
                    next(ctx, actions, brain, worker, steps, i + 1, said, opened || actions.launched, ui);
                });
            });
            return;
        }
        boolean thisLaunched = actions.launched;
        ui.step(reply);
        said.append(reply).append(' ');
        boolean opened = launched || thisLaunched;
        if (actions.waitingForAnswer()) {
            // Tony asked something ("What should I write?"): stop here and listen for the answer.
            ui.finished(said.toString().trim(), opened, true);
            return;
        }
        MAIN.postDelayed(() -> next(ctx, actions, brain, worker, steps, i + 1, said, opened, ui),
                thisLaunched && i + 1 < steps.size() ? AFTER_LAUNCH_MS : 0);
    }
}
