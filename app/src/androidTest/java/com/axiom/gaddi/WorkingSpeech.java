package com.axiom.gaddi;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.RemoteException;
import android.speech.RecognitionService;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import java.util.ArrayList;
import java.util.Arrays;

/** Returns a fixed sentence word by word, in the script a real service uses for that language. It hears nothing. */
public class WorkingSpeech extends RecognitionService {
    private final Handler h = new Handler(Looper.getMainLooper());
    private interface Send { void go() throws RemoteException; }
    private void at(long ms, Send s) { h.postDelayed(new Runnable() { @Override public void run() { try { s.go(); } catch (Exception ignored) { } } }, ms); }
    private static Bundle words(String[] w, int n) {
        StringBuilder t = new StringBuilder(); for (int i = 0; i < n; i++) t.append(i == 0 ? "" : " ").append(w[i]);
        Bundle b = new Bundle(); b.putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, new ArrayList<>(Arrays.asList(t.toString()))); return b;
    }
    @Override protected void onStartListening(Intent i, Callback cb) {
        String lang = i.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE);
        String[] w = ("gu-IN".equals(lang) ? "શાહ કિરાણાને ત્રણ બોરી મગ મોગર બાણું રૂપિયા કિલો" : "en-IN".equals(lang) ? "Shah Kirana three bags moong mogar 92 rupees per kilo" : "शाह किराना को तीन बोरी मूंग मोगर बानवे रुपये किलो").split(" ");
        at(0, () -> { cb.readyForSpeech(new Bundle()); cb.beginningOfSpeech(); });
        for (int k = 1; k <= 30; k++) { float v = k * 7 % 11; at(110L * k, () -> cb.rmsChanged(v)); }
        for (int n = 1; n <= w.length; n++) { int m = n; at(350L * n, () -> cb.partialResults(words(w, m))); }
        at(350L * (w.length + 2), () -> { cb.endOfSpeech(); cb.results(words(w, w.length)); });
    }
    @Override protected void onCancel(Callback cb) { h.removeCallbacksAndMessages(null); }
    @Override protected void onStopListening(Callback cb) { }
}
