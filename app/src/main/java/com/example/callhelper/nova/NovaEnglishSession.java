package com.example.callhelper.nova;

import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.Log;
import java.util.ArrayList;
import java.util.Locale;

/**
 * جلسة محادثة إنجليزية صوتية: ريدمي تتكلم بالإنجليزي (TTS en-US)، ثم تسمعك (SpeechRecognizer en-US)، وتردّ.
 * التعرف على الإنجليزي يستخدم محرك جوجل (يفضّل المحلي إن توفرت الحزمة، وإلا يحتاج إنترنت).
 * يجب إنشاؤها واستدعاء دوالها على الخيط الرئيسي.
 */
public final class NovaEnglishSession implements RecognitionListener {
    public interface Callback {
        /** الجلسة انتهت؛ reasonAr رسالة عربية تُنطق (قد تكون فارغة). */
        void onEnded(String reasonAr);
        /** نص قصير للإشعار. */
        void onNotify(String text);
    }

    private static final String TAG = "NovaEnglish";
    private static final int MAX_SILENCE = 3;

    private final Context ctx;
    private final Callback cb;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final NovaEnglishChat chat = new NovaEnglishChat();
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private SpeechRecognizer recognizer;
    private boolean active = false;
    private boolean ending = false;
    private boolean listening = false;
    private int silenceCount = 0;
    private int busyRetries = 0;
    private float rate = 0.9f;
    private String pendingFirst;
    private boolean beepMuted = false;
    private boolean sysWasMuted = false;
    private boolean notifWasMuted = false;

    public NovaEnglishSession(Context context, Callback callback) {
        this.ctx = context.getApplicationContext();
        this.cb = callback;
    }

    public boolean isActive() { return active; }

    public static boolean canRecognize(Context c) {
        return SpeechRecognizer.isRecognitionAvailable(c);
    }

    public void start() {
        if (active) return;
        if (!canRecognize(ctx)) {
            cb.onEnded("ما في محرك تعرف على الكلام على الجهاز، فما بقدر أسمع الإنجليزي.");
            return;
        }
        active = true;
        pendingFirst = chat.opening();
        cb.onNotify("محادثة إنجليزي • قول stop للإنهاء");
        tts = new TextToSpeech(ctx, status -> {
            if (!active) return;
            if (status != TextToSpeech.SUCCESS || tts == null) {
                finish("ما اشتغل صوت النطق الإنجليزي.");
                return;
            }
            try {
                int r = tts.setLanguage(Locale.US);
                if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                    finish("صوت الإنجليزي مش مثبت على الجهاز. نزّل بيانات الإنجليزي لمحرك النطق من إعدادات الهاتف.");
                    return;
                }
                tts.setSpeechRate(rate);
                tts.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) { }
                    @Override public void onDone(String id) { main.post(() -> afterSpeech(id)); }
                    @Override public void onError(String id) { main.post(() -> afterSpeech(id)); }
                });
                ttsReady = true;
                muteBeep();
                speak(pendingFirst, "q");
            } catch (Exception e) {
                Log.e(TAG, "tts setup", e);
                finish("صار خطأ بتجهيز الصوت الإنجليزي.");
            }
        });
    }

    public void stop() {
        if (!active) return;
        active = false;
        ending = true;
        main.removeCallbacksAndMessages(null);
        if (recognizer != null) {
            try { recognizer.cancel(); } catch (Exception ignored) { }
            try { recognizer.destroy(); } catch (Exception ignored) { }
            recognizer = null;
        }
        if (tts != null) {
            try { tts.stop(); tts.shutdown(); } catch (Exception ignored) { }
            tts = null;
        }
        unmuteBeep();
    }

    private void finish(String reasonAr) {
        if (!active && ending) return;
        stop();
        cb.onEnded(reasonAr == null ? "" : reasonAr);
    }

    // ---------------- نطق ثم استماع ----------------

    private void speak(String text, String kind) {
        if (!active || tts == null || !ttsReady) return;
        cb.onNotify("ريدمي: " + text);
        try {
            int r = tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, kind);
            if (r != TextToSpeech.SUCCESS) afterSpeech(kind);
        } catch (Exception e) { afterSpeech(kind); }
    }

    private void afterSpeech(String kind) {
        if (!active) return;
        if ("bye".equals(kind)) { finish("انتهت محادثة الإنجليزي."); return; }
        main.postDelayed(this::listen, 350L);
    }

    private void listen() {
        if (!active || listening) return;
        try {
            if (recognizer == null) {
                recognizer = SpeechRecognizer.createSpeechRecognizer(ctx);
                recognizer.setRecognitionListener(this);
            }
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US");
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "en-US");
            i.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
            i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
            i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.getPackageName());
            listening = true;
            recognizer.startListening(i);
        } catch (Exception e) {
            listening = false;
            Log.e(TAG, "listen", e);
            finish("تعذر تشغيل التعرف على الإنجليزي.");
        }
    }

    // ---------------- RecognitionListener ----------------

    @Override public void onResults(Bundle results) {
        listening = false;
        if (!active) return;
        ArrayList<String> list = results == null ? null : results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        String heard = (list == null || list.isEmpty()) ? "" : list.get(0);
        if (heard == null || heard.trim().isEmpty()) { onSilence(); return; }
        silenceCount = 0;
        busyRetries = 0;
        cb.onNotify("سمعت: " + heard);
        String reply = chat.react(heard);
        if (chat.consumeSlowRequest()) {
            rate = 0.7f;
            if (tts != null) tts.setSpeechRate(rate);
        }
        String tip = chat.consumeTipAr();
        if (!tip.isEmpty()) cb.onNotify("سمعت: " + heard + " • " + tip);
        speak(reply, chat.isFinished() ? "bye" : "q");
    }

    @Override public void onError(int error) {
        listening = false;
        if (!active) return;
        Log.w(TAG, "recognizer error " + error);
        switch (error) {
            case SpeechRecognizer.ERROR_NO_MATCH:
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                onSilence();
                break;
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:
            case SpeechRecognizer.ERROR_CLIENT:
                if (++busyRetries <= 3) {
                    try { if (recognizer != null) recognizer.cancel(); } catch (Exception ignored) { }
                    main.postDelayed(this::listen, 700L);
                } else finish("محرك التعرف مشغول. جرّب مرة ثانية بعد شوي.");
                break;
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                finish("لازم إذن الميكروفون.");
                break;
            case SpeechRecognizer.ERROR_NETWORK:
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
            case SpeechRecognizer.ERROR_SERVER:
                finish("ما في إنترنت، والتعرف على الإنجليزي يحتاج إنترنت أو حزمة إنجليزي دون اتصال من إعدادات جوجل.");
                break;
            case 12: // ERROR_LANGUAGE_NOT_SUPPORTED
            case 13: // ERROR_LANGUAGE_UNAVAILABLE
                finish("الإنجليزي غير متاح للتعرف على جهازك. نزّل حزمة الإنجليزي دون اتصال من إعدادات جوجل للصوت.");
                break;
            default:
                if (++busyRetries <= 2) main.postDelayed(this::listen, 800L);
                else finish("صار خطأ بالتعرف على الإنجليزي.");
        }
    }

    private void onSilence() {
        silenceCount++;
        if (silenceCount >= MAX_SILENCE) {
            speak("Okay, let's talk later. Goodbye!", "bye");
        } else if (silenceCount == 1) {
            main.postDelayed(this::listen, 300L); // أول مرة نعيد الاستماع بصمت
        } else {
            speak(chat.silenceNudge(), "q");
        }
    }

    @Override public void onReadyForSpeech(Bundle params) { }
    @Override public void onBeginningOfSpeech() { }
    @Override public void onRmsChanged(float rmsdB) { }
    @Override public void onBufferReceived(byte[] buffer) { }
    @Override public void onEndOfSpeech() { }
    @Override public void onPartialResults(Bundle partialResults) { }
    @Override public void onEvent(int eventType, Bundle params) { }

    // ---------------- كتم صوت "بيب" الاستماع ----------------

    private void muteBeep() {
        if (beepMuted) return;
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            sysWasMuted = am.isStreamMute(AudioManager.STREAM_SYSTEM);
            notifWasMuted = am.isStreamMute(AudioManager.STREAM_NOTIFICATION);
            if (!sysWasMuted) am.adjustStreamVolume(AudioManager.STREAM_SYSTEM, AudioManager.ADJUST_MUTE, 0);
            if (!notifWasMuted) am.adjustStreamVolume(AudioManager.STREAM_NOTIFICATION, AudioManager.ADJUST_MUTE, 0);
            beepMuted = true;
        } catch (Exception e) { Log.w(TAG, "muteBeep", e); }
    }

    private void unmuteBeep() {
        if (!beepMuted) return;
        beepMuted = false;
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            if (!sysWasMuted) am.adjustStreamVolume(AudioManager.STREAM_SYSTEM, AudioManager.ADJUST_UNMUTE, 0);
            if (!notifWasMuted) am.adjustStreamVolume(AudioManager.STREAM_NOTIFICATION, AudioManager.ADJUST_UNMUTE, 0);
        } catch (Exception e) { Log.w(TAG, "unmuteBeep", e); }
    }
}
