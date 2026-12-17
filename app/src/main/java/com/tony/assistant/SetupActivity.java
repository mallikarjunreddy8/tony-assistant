package com.tony.assistant;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Setup checklist: shows ✓ / ✗ for everything Tony needs, with one button to fix each item.
 * Opens by itself while something important is missing.
 */
public class SetupActivity extends Activity {
    private LinearLayout list;
    private Prefs prefs;

    /** True when the most important items are missing (then MainActivity opens this screen). */
    static boolean needed(Context c) {
        Prefs p = new Prefs(c);
        return c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
                || !TonyInteractionService.isDefault(c) || !ScreenService.isOn(c) || !p.hasAi();
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = new Prefs(this);
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setBackgroundColor(0xFF0A0F1C);
        sv.setFitsSystemWindows(true);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(20), dp(20), dp(20), dp(32));
        sv.addView(list);
        setContentView(sv);
    }

    @Override protected void onResume() {
        super.onResume();
        build(); // statuses change after the user comes back from Settings
    }

    private void build() {
        list.removeAllViews();
        title("Set up Tony");
        text("Turn on each item once. Green items are done.", 14, 0xFF8091AD);

        boolean perms = granted(Manifest.permission.RECORD_AUDIO) && granted(Manifest.permission.READ_CONTACTS)
                && granted(Manifest.permission.CALL_PHONE) && granted(Manifest.permission.SEND_SMS)
                && granted(Manifest.permission.READ_PHONE_STATE) && granted(Manifest.permission.ANSWER_PHONE_CALLS) && (Build.VERSION.SDK_INT < 33 || granted(Manifest.permission.POST_NOTIFICATIONS));
        item(perms, "Permissions", "Microphone, contacts, phone (which SIM, answer and end calls), SMS, notifications.", "Allow", v -> askPermissions());

        item(TonyInteractionService.isDefault(this), "Default assistant",
                "Tony pops up over any app like Gemini, and on the lock screen.", "Choose Tony", v -> {
                    if (!start(new Intent(Settings.ACTION_VOICE_INPUT_SETTINGS))) start(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
                });

        item(ScreenService.isOn(this), "Screen control",
                "Lets Tony tap, scroll, type and press Send. If Android says \"restricted\": tap App info, then ⋮ → Allow restricted settings.",
                "Turn on", v -> start(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        if (!ScreenService.isOn(this))
            button("App info (Allow restricted settings)", v ->
                    start(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))));

        item(prefs.wakeWord() && WakeService.running != null, "Hands-free \"Tony\"", "Say Tony any time. Works offline.",
                "Turn on", v -> {
                    prefs.setWakeWord(true);
                    if (granted(Manifest.permission.RECORD_AUDIO)) WakeService.start(this);
                    list.postDelayed(this::build, 1500);
                });

        item(prefs.ownerVoice() != null && prefs.ownerOnly(), "Only my voice (optional)",
                "Teach Tony your voice: then only you can open it by saying Tony.", prefs.ownerVoice() == null ? "Teach" : "Turn on", v -> {
                    if (prefs.ownerVoice() == null) startActivity(new Intent(this, VoiceEnrollActivity.class));
                    else { prefs.setOwnerOnly(true); build(); }
                });

        PowerManager pm = getSystemService(PowerManager.class);
        item(pm.isIgnoringBatteryOptimizations(getPackageName()), "Battery: no restrictions",
                "Keeps Tony listening in the background.", "Allow", v -> {
                    Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName()));
                    if (!start(i)) start(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                });

        if (Build.MANUFACTURER.equalsIgnoreCase("xiaomi") || Build.MANUFACTURER.equalsIgnoreCase("redmi") || Build.MANUFACTURER.equalsIgnoreCase("poco")) {
            item(null, "Xiaomi Autostart", "Lets Tony start again after HyperOS closes it. Turn on Tony in the list.",
                    "Open", v -> {
                        Intent i = new Intent().setComponent(new ComponentName("com.miui.securitycenter",
                                "com.miui.permcenter.autostart.AutoStartManagementActivity"));
                        if (!start(i)) start(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
                    });
        }

        item(NotifService.isOn(this), "Read messages & announce calls",
                "Tony reads new messages aloud, replies for you, and says who is calling. Messages stay on the phone.",
                "Turn on", v -> start(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")));

        item(Settings.canDrawOverlays(this), "Display over other apps", "Backup way to pop up when Tony is not the default assistant.",
                "Allow", v -> start(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))));

        item(Settings.System.canWrite(this), "Change brightness (optional)", "For \"brightness 50 percent\".",
                "Allow", v -> start(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + getPackageName()))));

        NotificationManager nm = getSystemService(NotificationManager.class);
        item(nm.isNotificationPolicyAccessGranted(), "Do Not Disturb (optional)", "For \"silent mode\" and \"do not disturb\".",
                "Allow", v -> start(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)));

        // ---- AI keys ----
        item(prefs.hasAi(), "AI (free keys)", "Needed for writing letters, chat, and doing any task in any app. Add at least one; both is best for 24/7.", null, null);
        EditText gemini = keyField("Gemini API key", prefs.geminiKey());
        button("Get a free Gemini key", v -> start(new Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey"))));
        EditText groq = keyField("Groq API key (backup)", prefs.backupKey());
        button("Get a free Groq key", v -> start(new Intent(Intent.ACTION_VIEW, Uri.parse("https://console.groq.com/keys"))));
        button("Save keys", v -> {
            prefs.setGemini(gemini.getText().toString(), prefs.geminiModel());
            prefs.setBackupKey(groq.getText().toString());
            build();
        });

        View gap = new View(this);
        list.addView(gap, new LinearLayout.LayoutParams(1, dp(16)));
        Button done = button(needed(this) ? "Skip for now" : "All set – start using Tony", v -> finish());
        done.setTextColor(0xFF35D0FF);
    }

    // ---------------- small UI helpers ----------------

    private void item(Boolean ok, String name, String help, String action, View.OnClickListener fix) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(14), 0, dp(4));
        TextView mark = new TextView(this);
        mark.setText(ok == null ? "•" : ok ? "✓" : "✗");
        mark.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        mark.setTextColor(ok == null ? 0xFF8091AD : ok ? 0xFF3DDC84 : 0xFFFF6B6B);
        mark.setMinWidth(dp(32));
        row.addView(mark);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView n = new TextView(this);
        n.setText(name);
        n.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        n.setTextColor(0xFFE8F1FF);
        texts.addView(n);
        TextView h = new TextView(this);
        h.setText(help);
        h.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        h.setTextColor(0xFF8091AD);
        texts.addView(h);
        row.addView(texts, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        if (action != null && (ok == null || !ok)) {
            Button b = new Button(this);
            b.setText(action);
            b.setAllCaps(false);
            b.setOnClickListener(fix);
            row.addView(b);
        }
        list.addView(row);
    }

    private void title(String s) { text(s, 26, 0xFFE8F1FF); }

    private void text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setPadding(0, dp(4), 0, dp(4));
        list.addView(t);
    }

    private Button button(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        list.addView(b);
        return b;
    }

    private EditText keyField(String hint, String value) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        e.setText(value);
        e.setTextColor(0xFFE8F1FF);
        e.setHintTextColor(0xFF8091AD);
        list.addView(e);
        return e;
    }

    private boolean granted(String p) { return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED; }

    private void askPermissions() {
        List<String> need = new ArrayList<>();
        String[] all = {Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE,
                Manifest.permission.SEND_SMS, Manifest.permission.READ_PHONE_STATE, Manifest.permission.ANSWER_PHONE_CALLS};
        for (String p : all) if (!granted(p)) need.add(p);
        if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) need.add(Manifest.permission.POST_NOTIFICATIONS);
        if (need.isEmpty()) return;
        requestPermissions(need.toArray(new String[0]), 7);
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        build();
        // Some permissions were refused twice: Android only lets the user allow them in App info.
        for (int r : results) if (r != PackageManager.PERMISSION_GRANTED) {
            start(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
            break;
        }
    }

    private boolean start(Intent i) {
        try { startActivity(i); return true; } catch (Exception e) { return false; }
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
