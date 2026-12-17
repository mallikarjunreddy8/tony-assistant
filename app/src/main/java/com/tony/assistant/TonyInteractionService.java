package com.tony.assistant;

import android.content.ComponentName;
import android.content.Context;
import android.os.Bundle;
import android.service.voice.VoiceInteractionService;

/**
 * Lets Tony be the phone's "Default digital assistant" (like Gemini). Android keeps this service
 * running while Tony holds that role, and it can open Tony's pop-up panel over any app.
 */
public class TonyInteractionService extends VoiceInteractionService {
    private static volatile TonyInteractionService ready;

    @Override public void onReady() {
        super.onReady();
        ready = this;
        // Android connects to the assistant after a reboot or an update: start the "Tony" listener again.
        if (new Prefs(this).wakeWord() && WakeService.running == null) {
            try {
                WakeService.start(this);
            } catch (Exception e) {
                WakeService.askToStart(this); // Android refused: show a "tap to start" notification
            }
        }
    }

    @Override public void onShutdown() {
        ready = null;
        super.onShutdown();
    }

    /** Power-button hold on the lock screen. */
    @Override public void onLaunchVoiceAssistFromKeyguard() {
        LockActivity.open(this);
    }

    static boolean isDefault(Context c) {
        return isActiveService(c, new ComponentName(c, TonyInteractionService.class));
    }

    /** Opens the pop-up panel. Returns false when Tony is not the default assistant. */
    static boolean showPanel() { return showPanel(false); }

    /** keepGoing = come back into the same live conversation (after an app opened or a tap). */
    static boolean showPanel(boolean keepGoing) {
        TonyInteractionService s = ready;
        if (s == null) return false;
        Bundle b = new Bundle();
        b.putBoolean("continue", keepGoing);
        s.showSession(b, 0);
        return true;
    }
}
