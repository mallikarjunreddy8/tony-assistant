package com.tony.assistant;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Test channel for a USB-connected computer: runs a sentence as if the user said it.
 *   adb shell am broadcast -a com.tony.assistant.SAY -n com.tony.assistant/.TestReceiver --es text "take a photo"
 * Protected by the DUMP permission, which normal apps cannot get (only adb / the system).
 */
public class TestReceiver extends BroadcastReceiver {
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();

    @Override public void onReceive(Context c, Intent i) {
        String text = i.getStringExtra("text");
        if (text == null || text.isEmpty()) return;
        Context app = c.getApplicationContext();
        Log.i("Tony", "test command: " + text);
        Runner.handle(app, Actions.shared(app), Brain.get(app), WORKER, text, new Runner.Ui() {
            @Override public void step(String reply) { Log.i("Tony", "test reply: " + reply); }
            @Override public void thinking() {}
            @Override public void finished(String all, boolean launched, boolean expectsAnswer) {
                Log.i("Tony", "test finished (launched=" + launched + ", question=" + expectsAnswer + ")");
                Voice.say(app, all, null);
            }
        });
    }
}
