package com.tony.assistant;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;

import android.content.Context;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.ArrayList;
import java.util.List;

/**
 * Tony's "screen control" (Android Accessibility service). Lets Tony press buttons, scroll, type
 * and use Back/Home in other apps. It only looks at the screen when the user gives a command.
 * The user turns it on in Settings > Accessibility > Tony screen control.
 */
public class ScreenService extends AccessibilityService {
    private static volatile ScreenService instance;

    @Override protected void onServiceConnected() { instance = this; }

    @Override public boolean onUnbind(android.content.Intent intent) { instance = null; return super.onUnbind(intent); }

    @Override public void onDestroy() { instance = null; super.onDestroy(); }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {}

    @Override public void onInterrupt() {}

    static ScreenService get() { return instance; }

    static boolean isOn(Context c) {
        if (instance != null) return true;
        String enabled = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return enabled != null && enabled.contains(c.getPackageName() + "/") && enabled.contains("ScreenService");
    }

    // ---------------- system buttons ----------------

    boolean global(int action) { return performGlobalAction(action); }

    // ---------------- finding things on screen ----------------

    /** Roots of the app windows on screen (not Tony's own panel or the keyboard). */
    private List<AccessibilityNodeInfo> roots() {
        List<AccessibilityNodeInfo> out = new ArrayList<>();
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) continue;
                AccessibilityNodeInfo r = w.getRoot();
                if (r == null || getPackageName().equals(String.valueOf(r.getPackageName()))) continue;
                out.add(r);
            }
        } catch (Exception ignored) {}
        if (out.isEmpty()) {
            AccessibilityNodeInfo r = getRootInActiveWindow();
            if (r != null && !getPackageName().equals(String.valueOf(r.getPackageName()))) out.add(r);
        }
        return out;
    }

    private static String label(AccessibilityNodeInfo n) {
        CharSequence t = n.getText(), d = n.getContentDescription();
        String s = t != null && t.length() > 0 ? t.toString() : d != null ? d.toString() : "";
        if (s.isEmpty() && Build.VERSION.SDK_INT >= 26 && n.getHintText() != null) s = n.getHintText().toString();
        return s.trim();
    }

    private static void walk(AccessibilityNodeInfo n, List<AccessibilityNodeInfo> all, int depth) {
        if (n == null || depth > 60 || all.size() > 1500) return;
        all.add(n);
        for (int i = 0; i < n.getChildCount(); i++) walk(n.getChild(i), all, depth + 1);
    }

    private List<AccessibilityNodeInfo> allNodes() {
        List<AccessibilityNodeInfo> all = new ArrayList<>();
        for (AccessibilityNodeInfo r : roots()) walk(r, all, 0);
        return all;
    }

    // ---------------- actions ----------------

    /** Taps the button / item whose text or description best matches. Returns what was tapped, or null. */
    String tap(String what) {
        if (what.equals("close")) {
            // "wrong mark", "cross", "X": try the usual names of close buttons.
            for (String c : new String[]{"close", "dismiss", "cancel", "not now", "no thanks", "skip", "x", "\u2715", "\u00d7"}) {
                String hit = tapOne(c);
                if (hit != null) return hit;
            }
            return null;
        }
        if (what.equals("stop navigation")) {
            for (String c : new String[]{"close navigation", "exit navigation", "end navigation", "exit", "close"}) {
                String hit = tapOne(c);
                if (hit != null) return hit;
            }
            return null;
        }
        if (what.equals("shutter")) return shutter();
        return tapOne(what);
    }

    /** The camera's shutter, in any camera app: by name, by its internal id, or the big round button at the bottom center. */
    private String shutter() {
        List<AccessibilityNodeInfo> all = allNodes();
        StringBuilder pk = new StringBuilder();
        for (AccessibilityNodeInfo r : roots()) pk.append(r.getPackageName()).append(' ');
        android.util.Log.i("Tony", "shutter: " + all.size() + " items on screen, windows: " + pk);
        for (AccessibilityNodeInfo n : all) { // by name: tap its position like a finger
            String lb = label(n);
            if (!n.isVisibleToUser() || !lb.matches("(?i)shutter|shutter button|take photo|take picture|capture|take a photo|photo shutter")) continue;
            Rect r = new Rect(); n.getBoundsInScreen(r);
            if (tapAt(r.centerX(), r.centerY())) return lb;
        }
        for (AccessibilityNodeInfo n : all) {
            String id = n.getViewIdResourceName();
            if (id == null || !n.isVisibleToUser()) continue;
            String l = id.toLowerCase(java.util.Locale.ROOT);
            if ((l.contains("shutter") || l.contains("capture") || l.contains("take_picture") || l.contains("shoot")) && !l.contains("video")) {
                // Camera apps react to a real touch, not to an accessibility click (Xiaomi ignores the click).
                Rect r = new Rect(); n.getBoundsInScreen(r);
                android.util.Log.i("Tony", "shutter by id " + id + " at " + r.centerX() + "," + r.centerY());
                if (tapAt(r.centerX(), r.centerY())) return "shutter";
                AccessibilityNodeInfo c = clickable(n);
                if (c != null && c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return "shutter";
            }
        }
        // Last resort: the biggest round-ish clickable button in the bottom part, near the middle.
        int w = getResources().getDisplayMetrics().widthPixels, h = getResources().getDisplayMetrics().heightPixels;
        AccessibilityNodeInfo best = null; int bestArea = 0;
        for (AccessibilityNodeInfo n : all) {
            if (!n.isClickable() || !n.isVisibleToUser()) continue;
            Rect r = new Rect(); n.getBoundsInScreen(r);
            if (r.centerY() < h * 0.7 || Math.abs(r.centerX() - w / 2) > w * 0.12) continue;
            float ratio = r.width() / (float) Math.max(1, r.height());
            if (ratio < 0.7f || ratio > 1.4f || r.width() > w * 0.45) continue;
            int area = r.width() * r.height();
            if (area > bestArea) { bestArea = area; best = n; }
        }
        if (best != null) {
            Rect r = new Rect(); best.getBoundsInScreen(r);
            android.util.Log.i("Tony", "shutter by position " + r.centerX() + "," + r.centerY());
            if (tapAt(r.centerX(), r.centerY())) return "shutter";
        }
        // Camera previews often hide their buttons from accessibility: tap where the shutter always is.
        return tapAt(w / 2, (int) (h * 0.87)) ? "shutter (position)" : null;
    }

    private String tapOne(String what) {
        AccessibilityNodeInfo best = null;
        int bestScore = 0;
        String bestLabel = null;
        for (AccessibilityNodeInfo n : allNodes()) {
            if (!n.isVisibleToUser()) continue;
            String l = label(n);
            if (l.isEmpty() || l.length() > 80) continue;
            int sc = Match.score(what, l);
            if (sc == 0) continue;
            AccessibilityNodeInfo c = clickable(n);
            if (c != null) sc += 5; // prefer real buttons
            if (n.getText() != null && n.getText().length() > 0) sc += 3; // visible text beats a picture's label
            boolean better = sc > bestScore;
            if (!better && sc == bestScore && best != null) {
                // Tie: prefer the bigger tappable area (a whole chat row rather than its profile photo).
                better = area(c) > area(clickable(best));
            }
            if (better) { best = n; bestScore = sc; bestLabel = l; }
        }
        if (best == null || bestScore < 63) return null;
        AccessibilityNodeInfo target = clickable(best);
        if (target != null && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return bestLabel;
        Rect r = new Rect();
        best.getBoundsInScreen(r);
        return tapAt(r.centerX(), r.centerY()) ? bestLabel : null;
    }

    /**
     * Taps the first clickable item whose text or description is EXACTLY one of the labels (ignoring case).
     * Only in the given app (null = any). Safe for calls: "Call" never matches "End call".
     */
    String tapExact(String pkg, String... labels) {
        for (String want : labels) {
            for (AccessibilityNodeInfo n : allNodes()) {
                if (!n.isVisibleToUser()) continue;
                if (pkg != null && !pkg.equals(String.valueOf(n.getPackageName()))) continue;
                String l = label(n);
                if (!l.equalsIgnoreCase(want)) continue;
                AccessibilityNodeInfo c = clickable(n);
                if (c != null && c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return l;
            }
        }
        return null;
    }

    private static int area(AccessibilityNodeInfo n) {
        if (n == null) return 0;
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        return r.width() * r.height();
    }

    /** True when something clickable on screen clearly has this name ("Chintu" in the chat list). */
    boolean sees(String what) {
        for (AccessibilityNodeInfo n : allNodes()) {
            if (!n.isVisibleToUser()) continue;
            String l = label(n);
            if (l.isEmpty() || l.length() > 80) continue;
            if (Match.score(what, l) >= 85 && clickable(n) != null) return true;
        }
        return false;
    }

    private static AccessibilityNodeInfo clickable(AccessibilityNodeInfo n) {
        for (int i = 0; n != null && i < 6; i++, n = n.getParent()) if (n.isClickable() && n.isEnabled()) return n;
        return null;
    }

    boolean tapAt(int x, int y) {
        Path p = new Path();
        p.moveTo(x, y);
        return dispatchGesture(new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, 0, 60)).build(), null, null);
    }

    /** dir: "up", "down", "left", "right". Scrolls the main list, or swipes. */
    boolean scroll(String dir) {
        boolean forward = dir.equals("down") || dir.equals("right");
        AccessibilityNodeInfo big = null;
        int area = 0;
        for (AccessibilityNodeInfo n : allNodes()) {
            if (!n.isScrollable() || !n.isVisibleToUser()) continue;
            Rect r = new Rect();
            n.getBoundsInScreen(r);
            int a = r.width() * r.height();
            if (a > area) { area = a; big = n; }
        }
        if (big != null && big.performAction(forward ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) return true;
        // Fallback: swipe in the middle of the screen.
        int w = getResources().getDisplayMetrics().widthPixels, h = getResources().getDisplayMetrics().heightPixels;
        Path p = new Path();
        switch (dir) {
            case "up": p.moveTo(w / 2f, h * 0.3f); p.lineTo(w / 2f, h * 0.75f); break;
            case "left": p.moveTo(w * 0.2f, h / 2f); p.lineTo(w * 0.8f, h / 2f); break;
            case "right": p.moveTo(w * 0.8f, h / 2f); p.lineTo(w * 0.2f, h / 2f); break;
            default: p.moveTo(w / 2f, h * 0.75f); p.lineTo(w / 2f, h * 0.3f); break;
        }
        return dispatchGesture(new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, 0, 300)).build(), null, null);
    }

    /** Types text into the focused box (or the first text box on screen). */
    boolean type(String text) {
        AccessibilityNodeInfo field = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (field == null || !field.isEditable() || getPackageName().equals(String.valueOf(field.getPackageName()))) {
            field = null;
            for (AccessibilityNodeInfo n : allNodes()) if (n.isEditable() && n.isVisibleToUser()) { field = n; break; }
        }
        if (field == null) return false;
        field.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
        CharSequence old = field.getText();
        String now = text;
        if (old != null && old.length() > 0 && !old.toString().equals(label(field)) && field.getHintText() == null) now = old + " " + text;
        Bundle b = new Bundle();
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, now);
        return field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
    }

    // ---------------- for the AI agent ----------------

    /** Elements of the last snapshot, by id. */
    private final List<AccessibilityNodeInfo> snap = new ArrayList<>();

    /**
     * Describes the screen for the AI: one line per useful element, e.g.
     * [3] button "Search"   [7] input "Message" (empty)   [9] text "Chintu: see you"
     */
    String snapshot() {
        snap.clear();
        StringBuilder sb = new StringBuilder();
        String app = "";
        List<AccessibilityNodeInfo> r = roots();
        if (!r.isEmpty() && r.get(0).getPackageName() != null) app = r.get(0).getPackageName().toString();
        sb.append("App on screen: ").append(app).append('\n');
        for (AccessibilityNodeInfo n : allNodes()) {
            if (!n.isVisibleToUser()) continue;
            String l = label(n);
            boolean click = n.isClickable() || n.isLongClickable(), edit = n.isEditable(), scroll = n.isScrollable();
            if (l.isEmpty() && !edit && !scroll) continue;
            if (!click && !edit && !scroll && l.length() < 2) continue;
            String kind = edit ? "input" : scroll ? "list" : click ? "button" : "text";
            if (snap.size() >= 120) break;
            if (l.length() > 70) l = l.substring(0, 70) + "...";
            sb.append('[').append(snap.size()).append("] ").append(kind).append(" \"").append(l.replace('"', '\'')).append('"');
            if (edit && (n.getText() == null || n.getText().length() == 0)) sb.append(" (empty)");
            if (n.isChecked()) sb.append(" (checked)");
            sb.append('\n');
            snap.add(n);
        }
        return sb.toString();
    }

    String labelOf(int id) { return id >= 0 && id < snap.size() ? label(snap.get(id)) : ""; }

    boolean tapId(int id) {
        if (id < 0 || id >= snap.size()) return false;
        AccessibilityNodeInfo n = snap.get(id), c = clickable(n);
        if (c != null && c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        return tapAt(r.centerX(), r.centerY());
    }

    boolean typeId(int id, String text) {
        if (id < 0 || id >= snap.size()) return type(text);
        AccessibilityNodeInfo n = snap.get(id);
        n.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
        n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        Bundle b = new Bundle();
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        return n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
    }

    /** Presses the keyboard's search / go / enter on the focused box. */
    boolean submit() {
        AccessibilityNodeInfo f = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (f == null || Build.VERSION.SDK_INT < 30) return false;
        return f.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.getId());
    }

    /** The visible text on screen, shortened for speaking. */
    String read() {
        StringBuilder sb = new StringBuilder();
        for (AccessibilityNodeInfo n : allNodes()) {
            if (!n.isVisibleToUser() || n.getText() == null) continue;
            String t = n.getText().toString().trim();
            if (t.isEmpty() || sb.indexOf(t) >= 0) continue;
            sb.append(t).append(". ");
            if (sb.length() > 600) break;
        }
        return sb.toString().trim();
    }
}
