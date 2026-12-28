package com.axiom.gaddi;

import android.content.Intent;
import android.os.RemoteException;
import android.speech.RecognitionService;

/** Behaves like a phone without the language pack, which is where 0.2.0 stopped. Java, because this runs without the app's Kotlin library. */
public class RefusingSpeech extends RecognitionService {
    @Override protected void onStartListening(Intent i, Callback cb) { try { cb.error(13); } catch (RemoteException ignored) { } }
    @Override protected void onCancel(Callback cb) { }
    @Override protected void onStopListening(Callback cb) { }
}
