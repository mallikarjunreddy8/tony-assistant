package com.tony.assistant;

import android.content.Intent;
import android.os.Bundle;
import android.os.RemoteException;
import android.speech.RecognitionListener;
import android.speech.RecognitionService;
import android.speech.SpeechRecognizer;

/**
 * Android requires a default assistant to also provide a speech recognition service, and makes it
 * the phone's default. This one simply forwards to Google's recognizer, so voice typing and other
 * apps keep working exactly as before.
 */
public class TonyRecognitionService extends RecognitionService {
    private SpeechRecognizer inner;

    @Override protected void onStartListening(Intent intent, Callback cb) {
        if (inner != null) inner.destroy();
        inner = Speech.create(this);
        if (inner == null) { safe(() -> cb.error(SpeechRecognizer.ERROR_CLIENT)); return; }
        inner.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle p) { safe(() -> cb.readyForSpeech(p)); }
            @Override public void onBeginningOfSpeech() { safe(cb::beginningOfSpeech); }
            @Override public void onRmsChanged(float rms) { safe(() -> cb.rmsChanged(rms)); }
            @Override public void onBufferReceived(byte[] b) { safe(() -> cb.bufferReceived(b)); }
            @Override public void onEndOfSpeech() { safe(cb::endOfSpeech); }
            @Override public void onError(int e) { safe(() -> cb.error(e)); }
            @Override public void onResults(Bundle r) { safe(() -> cb.results(r)); }
            @Override public void onPartialResults(Bundle r) { safe(() -> cb.partialResults(r)); }
            @Override public void onEvent(int type, Bundle p) {}
        });
        inner.startListening(intent);
    }

    @Override protected void onCancel(Callback cb) { if (inner != null) inner.cancel(); }

    @Override protected void onStopListening(Callback cb) { if (inner != null) inner.stopListening(); }

    @Override public void onDestroy() {
        if (inner != null) inner.destroy();
        super.onDestroy();
    }

    private interface Call { void run() throws RemoteException; }

    private static void safe(Call c) { try { c.run(); } catch (RemoteException ignored) {} }
}
