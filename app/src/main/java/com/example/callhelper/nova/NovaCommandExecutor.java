package com.example.callhelper.nova;

import android.provider.AlarmClock;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.accessibilityservice.AccessibilityService;
import com.example.callhelper.InCallAccessibilityService;
import com.example.callhelper.CallNotificationListener;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.os.BatteryManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.os.Handler;
import android.os.Looper;
import android.content.IntentFilter;
import android.util.Log;
import android.app.NotificationManager;
import android.app.SearchManager;
import android.media.AudioAttributes;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.view.KeyEvent;
import android.provider.CallLog;
import android.telephony.SmsManager;
import com.example.callhelper.CallController;
import com.example.callhelper.VoiceCommandService;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Executes the safe, built-in NOVA phone commands for Stage 2. */
public final class NovaCommandExecutor {
    private final Context context;

    public NovaCommandExecutor(Context context) {
        this.context = context.getApplicationContext();
    }

    public interface SequenceCallback { void onComplete(String response); }

    /** تنفيذ الخطوات بالتتابع مع مهلة انتقال بعد فتح التطبيقات أو تغيير الشاشة. */
    public void executeSequenceAsync(NovaCommand command, SequenceCallback callback) {
        String encoded = command == null ? "" : command.argument;
        String[] steps = encoded.split(";;");
        if (steps.length == 0 || steps.length > 4) {
            callback.onComplete("لم أتمكن من قراءة خطوات المهمة.");
            return;
        }
        Handler handler = new Handler(Looper.getMainLooper());
        runSequenceStep(steps, 0, new StringBuilder(), handler, callback);
    }

    private void runSequenceStep(String[] steps, int index, StringBuilder output,
                                 Handler handler, SequenceCallback callback) {
        if (index >= steps.length) {
            callback.onComplete(output.toString());
            return;
        }
        String step = steps[index];
        int split = step.indexOf('|');
        if (split <= 0) {
            callback.onComplete("توقفت المهمة لأن إحدى الخطوات غير واضحة.");
            return;
        }
        NovaCommand.Type type;
        try { type = NovaCommand.Type.valueOf(step.substring(0, split)); }
        catch (Exception e) { callback.onComplete("توقفت المهمة عند خطوة غير معروفة."); return; }
        if (type == NovaCommand.Type.MULTI_STEP || type == NovaCommand.Type.UNKNOWN
                || type == NovaCommand.Type.STOP_LISTENING || type == NovaCommand.Type.RESUME_LISTENING
                || type == NovaCommand.Type.CONFIRM_SEND) {
            callback.onComplete("تحتوي المهمة على خطوة لا يمكن تنفيذها ضمن سلسلة آمنة.");
            return;
        }
        String response = execute(new NovaCommand(type, "", step.substring(split + 1)));
        if (output.length() > 0) output.append(" ثم ");
        output.append(response);
        if (isExecutionFailure(response)) {
            callback.onComplete(output.toString());
            return;
        }
        long delay = (type == NovaCommand.Type.OPEN_APP || type == NovaCommand.Type.HOME
                || type == NovaCommand.Type.BACK || type == NovaCommand.Type.RECENTS
                || type == NovaCommand.Type.OPEN_NOTIFICATIONS || type == NovaCommand.Type.QUICK_SETTINGS) ? 1000L : 250L;
        handler.postDelayed(() -> runSequenceStep(steps, index + 1, output, handler, callback), delay);
    }

    private boolean isExecutionFailure(String response) {
        return response.startsWith("لم أجد") || response.startsWith("تعذر")
                || response.startsWith("لم أتمكن") || response.startsWith("فعّل")
                || response.startsWith("لم أستطع") || response.startsWith("وجدت")
                || response.startsWith("لا أستطيع");
    }

    private static volatile String lastResponse = "";

    /** ينفّذ الأمر ويسجّله في سجل الأوامر. */
    public String execute(NovaCommand command) {
        String response = run(command);
        if (command != null && command.type != NovaCommand.Type.REPEAT_LAST
                && command.type != NovaCommand.Type.WAKE_ONLY && response != null) {
            lastResponse = response;
        }
        if (command != null && command.type != NovaCommand.Type.WAKE_ONLY) {
            NovaCommandLog.add(context, command.originalText, command.type.name(), response);
        }
        return response;
    }

    private String run(NovaCommand command) {
        if (command == null) return "لم أفهم الأمر.";
        try {
            switch (command.type) {
                case FLASHLIGHT_ON: return setFlashlight(true);
                case FLASHLIGHT_OFF: return setFlashlight(false);
                case TIME:
                    return "الساعة الآن " + new SimpleDateFormat("h:mm a", new Locale("ar")).format(new Date());
                case BATTERY: return batteryStatus();
                case VOLUME_UP: return adjustVolume(true);
                case VOLUME_DOWN: return adjustVolume(false);
                case SET_ALARM: return setAlarm(command.argument);
                case OPEN_APP: return openApp(command.argument);
                case BACK: return performNavigation(AccessibilityService.GLOBAL_ACTION_BACK, "رجعت للخلف.");
                case HOME: return performNavigation(AccessibilityService.GLOBAL_ACTION_HOME, "رجعت للشاشة الرئيسية.");
                case READ_NOTIFICATIONS: return CallNotificationListener.readLatestNotification();
                case CLICK_TEXT:
                    if (isSendLabel(command.argument)) {
                        return InCallAccessibilityService.prepareSendConfirmation();
                    }
                    return InCallAccessibilityService.clickVisibleText(command.argument);
                case CONFIRM_SEND:
                    if (pendingReply != null && System.currentTimeMillis() < pendingReplyUntil) return confirmReply();
                    return InCallAccessibilityService.confirmSendMessage();
                case TYPE_TEXT: return InCallAccessibilityService.typeIntoFocusedField(command.argument);
                case SCROLL_DOWN: return InCallAccessibilityService.scrollScreen(true);
                case SCROLL_UP: return InCallAccessibilityService.scrollScreen(false);
                case RECENTS: return performNavigation(AccessibilityService.GLOBAL_ACTION_RECENTS, "فتحت التطبيقات الأخيرة.");
                case OPEN_NOTIFICATIONS: return performNavigation(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS, "فتحت لوحة الإشعارات.");
                case QUICK_SETTINGS: return performNavigation(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS, "فتحت الإعدادات السريعة.");
                case CALL_CONTACT: return callContact(command.argument);
                case SCREENSHOT:
                    if (Build.VERSION.SDK_INT < 28) return "لقطة الشاشة بالصوت تحتاج أندرويد 9 أو أحدث.";
                    return performNavigation(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT, "أخذت لقطة للشاشة.");
                case LOCK_SCREEN:
                    if (Build.VERSION.SDK_INT < 28) return "قفل الشاشة بالصوت يحتاج أندرويد 9 أو أحدث.";
                    return performNavigation(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN, "قفلت الشاشة.");
                case OPEN_WIFI: return openSettings(Build.VERSION.SDK_INT >= 29
                        ? Settings.Panel.ACTION_INTERNET_CONNECTIVITY : Settings.ACTION_WIFI_SETTINGS, "فتحت إعدادات الشبكة.");
                case OPEN_BLUETOOTH: return openSettings(Settings.ACTION_BLUETOOTH_SETTINGS, "فتحت إعدادات البلوتوث.");
                case CAMERA_SHUTTER: return cameraShutter();
                case CAMERA_SELFIE: return cameraSelfie();
                case CAMERA_TIMER: return cameraTimer(parseLong(command.argument));
                case VIDEO_START: return videoStart();
                case VIDEO_STOP: return videoStop();
                case SHOW_GALLERY: return showGallery();
                case ENGLISH_PRACTICE: return "";
                case MUSIC_PLAY: return mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY, "شغّلت الموسيقى.");
                case MUSIC_PAUSE: return mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE, "أوقفت الموسيقى.");
                case MUSIC_NEXT: return mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT, "الأغنية التالية.");
                case MUSIC_PREV: return mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS, "الأغنية السابقة.");
                case TIMER: return setTimer(parseLong(command.argument));
                case REMINDER: return setReminder(command.argument);
                case FIND_PHONE: return findPhone(true);
                case STOP_FIND: return findPhone(false);
                case RINGER_MODE: return setRinger(command.argument);
                case BRIGHTNESS: return adjustBrightness(command.argument);
                case NAVIGATE: return navigateTo(command.argument);
                case WEB_SEARCH: return webSearch(command.argument);
                case YOUTUBE: return youtubeSearch(command.argument);
                case CALCULATE: return calculate(command.argument);
                case MISSED_CALLS: return missedCalls();
                case REPLY_MESSAGE: return prepareReply(command.argument);
                case CANCEL_PENDING: return cancelPending();
                case REJECT_WITH_MESSAGE: return rejectWithMessage(command.argument);
                case END_CALL: return endCallCommand();
                case ANSWER_CALL: return answerCallCommand();
                case HELP: return "أقدر أتصل بجهة اتصال، أشغّل الكشاف، أضبط المنبه والمؤقت والتذكير، أفتح التطبيقات، "
                        + "أصوّر بالكاميرا، أتحكم بالموسيقى، أرد على الرسائل، أحسب، وأوجّهك بالخرائط. "
                        + "جرّب: ريدمي صوري بعد خمس ثواني.";
                case REPEAT_LAST: return lastResponse.isEmpty() ? "لا يوجد شيء لأكرره." : lastResponse;
                case STOP_LISTENING: return "أوقفت تنفيذ الأوامر. للاستئناف قل: ريدمي استأنفي الاستماع.";
                case RESUME_LISTENING: return "عاد الاستماع للأوامر.";
                case MULTI_STEP: return "هذه المهمة تحتاج إلى تنفيذ متتابع عبر الخدمة الصوتية.";
                case WAKE_ONLY: return "نعم، أنا معك. تفضل.";
                default: return "لم أفهم الأمر. جرّب قول: شغّلي الكشاف، كم الساعة، أو اضبطي المنبه الساعة خمسة واثنتي عشرة.";
            }
        } catch (SecurityException e) {
            return "أحتاج إذنًا من إعدادات الهاتف لتنفيذ هذا الأمر.";
        } catch (Exception e) {
            return "تعذر تنفيذ الأمر. " + (e.getMessage() == null ? "" : e.getMessage());
        }
    }



    // ======================= أوامر موسّعة =======================
    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static volatile String pendingReply = null;
    private static volatile long pendingReplyUntil = 0;
    private static Ringtone sFindRingtone;
    private static int sSavedAlarmVolume = -1;

    private static long parseLong(String s) {
        try { return Long.parseLong(s == null ? "" : s.trim()); } catch (Exception e) { return 0; }
    }

    private boolean startSafely(Intent i) {
        try { context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return true; }
        catch (Exception e) { Log.w("NovaExec", "startActivity failed: " + e); return false; }
    }

    // ---------- الكاميرا (عبر خدمة إمكانية الوصول) ----------
    private static final String[] SHUTTER_LABELS = {"shutter", "take photo", "take picture", "التقاط", "زر الغالق", "زر التصوير"};
    private static final String[] SHUTTER_IDS = {"shutter"};
    private static final String[] CAM_EXCLUDE = {"mode", "switch", "thumb", "timer", "ratio", "gallery", "review",
            "setting", "flash", "filter", "effect", "hdr", "menu", "zoom", "picker"};
    private static final String[] SELFIE_LABELS = {"switch camera", "flip camera", "camera flip", "front camera",
            "تبديل الكاميرا", "قلب الكاميرا", "الكاميرا الامامية", "كاميرا امامية", "كاميرا السيلفي"};
    private static final String[] SELFIE_IDS = {"camera_picker", "switch_camera", "camera_switch", "flip", "front_back", "camera_changer"};
    private static final String[] SELFIE_EXCLUDE = {"flash", "mode", "thumb", "timer", "setting", "hdr", "filter"};
    private static final String[] VIDEO_TAB_LABELS = {"video", "فيديو", "تسجيل فيديو"};
    private static final String[] VIDEO_TAB_IDS = {"video_tab", "mode_video", "tab_video"};
    private static final String[] STOP_LABELS = {"stop recording", "stop", "ايقاف التسجيل", "إيقاف التسجيل", "ايقاف", "إيقاف"};
    private static final String[] STOP_IDS = {"stop_video", "video_stop"};
    private static final String[] NO_EXCLUDE = {};

    private String needA11y() {
        return "فعّل خدمة إمكانية الوصول الخاصة بـ ريدمي من إعدادات الهاتف لأتحكم بالكاميرا.";
    }

    /** يفتح الكاميرا إذا لم تكن ظاهرة، ويرجع مهلة الانتظار (مللي) حتى تجهز. */
    private long ensureCameraOpen() {
        if (InCallAccessibilityService.hasWindowPackage("camera")) return 0L;
        if (!startSafely(new Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))) openApp("الكاميرا");
        return 1800L;
    }

    private void clickWithRetry(final String[] labels, final String[] ids, final String[] exclude,
                                final int attempt, final String failMsg, final Runnable onSuccess) {
        if (InCallAccessibilityService.clickByHints(labels, ids, exclude, "camera")) {
            if (onSuccess != null) onSuccess.run();
            return;
        }
        if (attempt >= 5) {
            if (failMsg != null) {
                VoiceCommandService.requestSpeak(failMsg);
                // للتشخيص: نسجل أسماء الأزرار الظاهرة في الكاميرا ليظهر لماذا لم يُوجد الزر
                NovaCommandLog.add(context, "تشخيص الكاميرا", "CAMERA_DEBUG",
                        InCallAccessibilityService.dumpLabels("camera"));
            }
            return;
        }
        UI.postDelayed(() -> clickWithRetry(labels, ids, exclude, attempt + 1, failMsg, onSuccess), 900);
    }

    private String cameraShutter() {
        if (!InCallAccessibilityService.isConnected()) return needA11y();
        long wait = ensureCameraOpen();
        UI.postDelayed(() -> clickWithRetry(SHUTTER_LABELS, SHUTTER_IDS, CAM_EXCLUDE, 0,
                "لم أجد زر الالتقاط. افتحي الكاميرا أولاً.", null), wait);
        return "حاضر، أصوّر.";
    }

    private String cameraTimer(long seconds) {
        if (seconds <= 0) return "بعد كم ثانية؟";
        if (!InCallAccessibilityService.isConnected()) return needA11y();
        final long secs = Math.min(seconds, 120);
        long wait = ensureCameraOpen();
        long total = Math.max(secs * 1000L, wait + 500L);
        if (secs > 3) UI.postDelayed(() -> VoiceCommandService.requestSpeak("ثلاثة، اثنين، واحد"), total - 3000L);
        UI.postDelayed(() -> clickWithRetry(SHUTTER_LABELS, SHUTTER_IDS, CAM_EXCLUDE, 0,
                "لم أجد زر الالتقاط. افتحي الكاميرا أولاً.", null), total);
        return "سأصوّر بعد " + ArabicNumbers.formatDuration(secs) + ".";
    }

    private String cameraSelfie() {
        if (!InCallAccessibilityService.isConnected()) return needA11y();
        long wait = ensureCameraOpen();
        UI.postDelayed(() -> clickWithRetry(SELFIE_LABELS, SELFIE_IDS, SELFIE_EXCLUDE, 0,
                "لم أجد زر تبديل الكاميرا.", () -> {
                    UI.postDelayed(() -> VoiceCommandService.requestSpeak("ثلاثة، اثنين، واحد"), 800L);
                    UI.postDelayed(() -> clickWithRetry(SHUTTER_LABELS, SHUTTER_IDS, CAM_EXCLUDE, 0,
                            "لم أجد زر الالتقاط.", null), 3800L);
                }), wait);
        return "حاضر، سيلفي. جهّز نفسك.";
    }

    private String videoStart() {
        if (!InCallAccessibilityService.isConnected()) return needA11y();
        long wait = ensureCameraOpen();
        UI.postDelayed(() -> {
            InCallAccessibilityService.clickByHints(VIDEO_TAB_LABELS, VIDEO_TAB_IDS, CAM_EXCLUDE, "camera");
            UI.postDelayed(() -> clickWithRetry(SHUTTER_LABELS, SHUTTER_IDS, CAM_EXCLUDE, 0,
                    "لم أجد زر التسجيل.", null), 900L);
        }, wait);
        return "أبدأ تسجيل الفيديو.";
    }

    private String videoStop() {
        if (!InCallAccessibilityService.isConnected()) return needA11y();
        boolean ok = InCallAccessibilityService.clickByHints(STOP_LABELS, STOP_IDS, NO_EXCLUDE, "camera")
                || InCallAccessibilityService.clickByHints(SHUTTER_LABELS, SHUTTER_IDS, CAM_EXCLUDE, "camera");
        return ok ? "أوقفت التسجيل." : "لم أجد زر التسجيل. افتحي الكاميرا أولاً.";
    }

    private String showGallery() {
        Intent i = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY);
        return startSafely(i) ? "فتحت المعرض، وآخر صورة تظهر أولاً." : "لم أجد تطبيق معرض الصور.";
    }

    // ---------- الموسيقى ----------
    private String mediaKey(int keyCode, String ok) {
        AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return "التحكم بالصوت غير متاح.";
        long now = android.os.SystemClock.uptimeMillis();
        am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0));
        am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0));
        return ok;
    }

    // ---------- المؤقت والتذكير ----------
    private String setTimer(long secs) {
        if (secs <= 0) return "كم المدة؟ مثل: مؤقت خمس دقائق.";
        final String human = ArabicNumbers.formatDuration(secs);
        boolean system = startSafely(new Intent(AlarmClock.ACTION_SET_TIMER)
                .putExtra(AlarmClock.EXTRA_LENGTH, (int) Math.min(secs, 86400L))
                .putExtra(AlarmClock.EXTRA_MESSAGE, "مؤقت ريدمي")
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true));
        UI.postDelayed(() -> VoiceCommandService.requestSpeak("انتهى المؤقت. مرّ " + human + "."), secs * 1000L);
        return "ضبطت مؤقتًا لمدة " + human + "." + (system ? "" : " (داخل التطبيق فقط لأني لم أجد تطبيق ساعة).");
    }

    private String setReminder(String arg) {
        String[] p = (arg == null ? "" : arg).split("\\|", 4);
        String msg;
        long delayMs;
        int hour, minute;
        String when;
        Calendar cal = Calendar.getInstance();
        if (p.length >= 3 && p[0].equals("D")) {
            long secs = parseLong(p[1]);
            if (secs <= 0) return "متى أذكّرك؟";
            msg = p[2];
            delayMs = secs * 1000L;
            cal.setTimeInMillis(System.currentTimeMillis() + delayMs + 59000L);
            hour = cal.get(Calendar.HOUR_OF_DAY);
            minute = cal.get(Calendar.MINUTE);
            when = "بعد " + ArabicNumbers.formatDuration(secs);
        } else if (p.length >= 4 && p[0].equals("C")) {
            hour = (int) parseLong(p[1]);
            minute = (int) parseLong(p[2]);
            msg = p[3];
            cal.set(Calendar.HOUR_OF_DAY, hour);
            cal.set(Calendar.MINUTE, minute);
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
            if (cal.getTimeInMillis() <= System.currentTimeMillis()) cal.add(Calendar.DAY_OF_YEAR, 1);
            delayMs = cal.getTimeInMillis() - System.currentTimeMillis();
            when = String.format(Locale.US, "الساعة %d:%02d", hour, minute);
        } else {
            return "لم أفهم موعد التذكير.";
        }
        if (msg == null || msg.trim().isEmpty()) msg = "التذكير";
        final String label = "تذكير: " + msg;
        // منبه النظام كنسخة احتياطية ترنّ حتى لو أُغلق التطبيق
        if (delayMs >= 90000L) {
            startSafely(new Intent(AlarmClock.ACTION_SET_ALARM)
                    .putExtra(AlarmClock.EXTRA_HOUR, hour)
                    .putExtra(AlarmClock.EXTRA_MINUTES, minute)
                    .putExtra(AlarmClock.EXTRA_MESSAGE, label)
                    .putExtra(AlarmClock.EXTRA_SKIP_UI, true));
        }
        UI.postDelayed(() -> VoiceCommandService.requestSpeak(label), delayMs);
        return "حاضر، سأذكّرك " + when + ": " + msg + ".";
    }

    // ---------- وين جوالي؟ ----------
    private String findPhone(boolean start) {
        AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        if (!start) {
            boolean was = sFindRingtone != null;
            stopFind(am);
            return was ? "حسنًا، أوقفت الرنين." : "لا يوجد رنين شغّال.";
        }
        try {
            stopFind(am);
            if (am != null) {
                sSavedAlarmVolume = am.getStreamVolume(AudioManager.STREAM_ALARM);
                am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0);
            }
            Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
            if (uri == null) uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
            Ringtone r = RingtoneManager.getRingtone(context, uri);
            if (r == null) return "تعذر تشغيل صوت البحث.";
            r.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            if (Build.VERSION.SDK_INT >= 28) r.setLooping(true);
            r.play();
            sFindRingtone = r;
            final AudioManager amFinal = am;
            UI.postDelayed(() -> stopFind(amFinal), 30000L);
            return "أنا هنا! أرنّ بأعلى صوت. قل: لقيته، لأوقفه.";
        } catch (Exception e) {
            return "تعذر تشغيل صوت البحث.";
        }
    }

    private void stopFind(AudioManager am) {
        if (sFindRingtone != null) {
            try { sFindRingtone.stop(); } catch (Exception ignored) {}
            sFindRingtone = null;
        }
        if (sSavedAlarmVolume >= 0 && am != null) {
            try { am.setStreamVolume(AudioManager.STREAM_ALARM, sSavedAlarmVolume, 0); } catch (Exception ignored) {}
            sSavedAlarmVolume = -1;
        }
    }

    // ---------- وضع الصوت والسطوع ----------
    private String setRinger(String mode) {
        AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return "التحكم بالصوت غير متاح.";
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        try {
            if ("vibrate".equals(mode)) {
                am.setRingerMode(AudioManager.RINGER_MODE_VIBRATE);
                return "تم، الهاتف على الاهتزاز.";
            }
            if ("silent".equals(mode)) {
                if (nm != null && !nm.isNotificationPolicyAccessGranted()) {
                    am.setRingerMode(AudioManager.RINGER_MODE_VIBRATE);
                    return "ما عندي إذن «عدم الإزعاج» للصامت الكامل، فجعلته على الاهتزاز. فعّل الإذن من الإعدادات إن أردت الصامت.";
                }
                am.setRingerMode(AudioManager.RINGER_MODE_SILENT);
                return "تم، الهاتف صامت.";
            }
            am.setRingerMode(AudioManager.RINGER_MODE_NORMAL);
            return "رجّعت الصوت والرنين.";
        } catch (SecurityException e) {
            return "أحتاج إذن «عدم الإزعاج» لتغيير وضع الصوت.";
        }
    }

    private String adjustBrightness(String mode) {
        if (!Settings.System.canWrite(context)) {
            startSafely(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + context.getPackageName())));
            return "فعّل إذن «تعديل إعدادات النظام» لـ ريدمي، وفتحت لك الشاشة.";
        }
        android.content.ContentResolver cr = context.getContentResolver();
        int cur = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, 128);
        int next;
        if ("max".equals(mode)) next = 255;
        else if ("min".equals(mode)) next = 10;
        else if ("up".equals(mode)) next = Math.min(255, cur + 50);
        else next = Math.max(10, cur - 50);
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, next);
        return "السطوع الآن " + Math.round(next * 100f / 255f) + " بالمئة.";
    }

    // ---------- الخرائط والبحث ويوتيوب ----------
    private String navigateTo(String place) {
        String p = place == null ? "" : place.trim();
        if (p.isEmpty()) return "إلى أين تريد الذهاب؟";
        boolean nearest = p.startsWith("اقرب");
        if (!nearest) {
            Intent nav = new Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(p)))
                    .setPackage("com.google.android.apps.maps");
            if (startSafely(nav)) return "أبدأ الملاحة إلى " + p + ".";
        }
        if (startSafely(new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(p)))))
            return "فتحت الخريطة للبحث عن " + p + ".";
        return "لم أجد تطبيق خرائط.";
    }

    private String webSearch(String query) {
        String q = query == null ? "" : query.trim();
        if (q.isEmpty()) return "عن ماذا أبحث؟";
        if (startSafely(new Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, q))) return "أبحث عن " + q + ".";
        if (startSafely(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(q)))))
            return "أبحث عن " + q + ".";
        return "لم أجد متصفحًا للبحث.";
    }

    private String youtubeSearch(String query) {
        String q = query == null ? "" : query.trim();
        if (q.isEmpty()) return "ماذا أشغّل على يوتيوب؟";
        if (startSafely(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(q)))))
            return "أبحث عن " + q + " على يوتيوب.";
        return "لم أجد يوتيوب أو متصفحًا.";
    }

    private String calculate(String expr) {
        Double r = SpokenMath.evaluate(expr);
        if (r == null) return "لم أفهم العملية الحسابية.";
        if (r.isNaN()) return "لا يمكن القسمة على صفر.";
        return "الناتج " + SpokenMath.format(r) + ".";
    }

    // ---------- المكالمات ----------
    private String missedCalls() {
        if (context.checkSelfPermission(android.Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED)
            return "اسمح لريدمي بقراءة سجل المكالمات أولاً.";
        Cursor c = null;
        try {
            c = context.getContentResolver().query(CallLog.Calls.CONTENT_URI,
                    new String[]{CallLog.Calls.CACHED_NAME, CallLog.Calls.NUMBER, CallLog.Calls.DATE},
                    CallLog.Calls.TYPE + "=" + CallLog.Calls.MISSED_TYPE, null, CallLog.Calls.DATE + " DESC");
            if (c == null) return "تعذر قراءة سجل المكالمات.";
            long now = System.currentTimeMillis();
            int total = 0;
            StringBuilder list = new StringBuilder();
            while (c.moveToNext()) {
                long date = c.getLong(2);
                if (now - date > 24L * 3600L * 1000L) break;
                if (total < 3) {
                    String name = c.getString(0);
                    String number = c.getString(1);
                    String who = name != null && !name.isEmpty() ? name
                            : (number != null && !number.isEmpty() ? "رقم غير محفوظ" : "رقم مخفي");
                    long mins = Math.max(1, (now - date) / 60000L);
                    String ago = mins < 60 ? "قبل " + ArabicNumbers.formatDuration(mins * 60L)
                            : "قبل " + ArabicNumbers.formatDuration((mins / 60L) * 3600L);
                    if (list.length() > 0) list.append("، و");
                    list.append(who).append(" ").append(ago);
                }
                total++;
            }
            if (total == 0) return "ما فاتتك أي مكالمة خلال آخر 24 ساعة.";
            return (total == 1 ? "فاتتك مكالمة واحدة" : "فاتتك " + total + " مكالمات") + ": من " + list + ".";
        } catch (Exception e) {
            return "تعذر قراءة سجل المكالمات.";
        } finally {
            if (c != null) c.close();
        }
    }

    private String endCallCommand() {
        if (!CallController.ringing(context) && !CallController.inCall(context)) return "لا توجد مكالمة الآن.";
        boolean ringing = CallController.ringing(context);
        CallController.endCall(context);
        return ringing ? "رفضت المكالمة." : "أنهيت المكالمة.";
    }

    private String answerCallCommand() {
        if (!CallController.ringing(context)) return "لا توجد مكالمة واردة الآن.";
        CallController.answerCall(context);
        return "أرد على المكالمة.";
    }

    @SuppressWarnings("deprecation")
    private String rejectWithMessage(String text) {
        if (!CallController.ringing(context)) return "لا توجد مكالمة واردة الآن.";
        String number = CallController.lastIncomingNumber();
        CallController.endCall(context);
        if (text == null || text.trim().isEmpty()) return "رفضت المكالمة.";
        if (number == null || number.isEmpty()) return "رفضت المكالمة، لكن لم أعرف رقم المتصل لأرسل الرسالة.";
        if (context.checkSelfPermission(android.Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED)
            return "رفضت المكالمة، لكن أحتاج إذن الرسائل النصية. اضغط زر الأذونات في التطبيق.";
        try {
            SmsManager sms = Build.VERSION.SDK_INT >= 31 ? context.getSystemService(SmsManager.class) : SmsManager.getDefault();
            ArrayList<String> parts = sms.divideMessage(text);
            sms.sendMultipartTextMessage(number, null, parts, null, null);
            return "رفضت المكالمة وأرسلت رسالة: " + text;
        } catch (Exception e) {
            return "رفضت المكالمة، لكن تعذر إرسال الرسالة.";
        }
    }

    // ---------- الرد على آخر رسالة (مع تأكيد) ----------
    private String prepareReply(String text) {
        String who = CallNotificationListener.replyTargetName();
        if (who == null) return "لا توجد رسالة حديثة للرد عليها.";
        if (text == null || text.trim().isEmpty()) return "ماذا تريد أن أرد؟";
        pendingReply = text.trim();
        pendingReplyUntil = System.currentTimeMillis() + 45000L;
        return "سأرد على " + who + " بـ: " + pendingReply + ". قل: أكد الإرسال، أو: لا ترسلي.";
    }

    private String confirmReply() {
        String t = pendingReply;
        pendingReply = null;
        return CallNotificationListener.sendReply(context, t == null ? "" : t);
    }

    private String cancelPending() {
        boolean had = pendingReply != null;
        pendingReply = null;
        return had ? "ألغيت الرد." : "لا يوجد شيء لألغيه.";
    }

    private String openSettings(String action, String success) {
        Intent i = new Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(i);
        return success;
    }

    /** البحث عن جهة اتصال بالاسم ثم الاتصال (مباشرة إن مُنح إذن الاتصال، وإلا فتح الطالب). */
    private String callContact(String spokenName) {
        if (spokenName == null || spokenName.trim().isEmpty()) return "بمن تريد الاتصال؟";
        if (context.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED)
            return "اسمح لريدمي بالوصول إلى جهات الاتصال أولاً.";
        String name = spokenName.trim();
        java.util.LinkedHashMap<String, String> found = findContacts(name);
        // إذا كان حرف الباء من اسم الشخص (مثل بسام) وقد حُذف كحرف جر.
        if (found.isEmpty()) found = findContacts("ب" + name);
        if (found.isEmpty()) return "لم أجد جهة اتصال باسم " + name + ".";
        if (found.size() > 1) {
            StringBuilder b = new StringBuilder("وجدت أكثر من جهة: ");
            int n = 0;
            for (String contact : found.keySet()) { if (n++ > 0) b.append("، "); b.append(contact); if (n == 3) break; }
            return b.append(". قل الاسم كاملاً.").toString();
        }
        java.util.Map.Entry<String, String> one = found.entrySet().iterator().next();
        boolean canCall = context.checkSelfPermission(android.Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED;
        Intent i = new Intent(canCall ? Intent.ACTION_CALL : Intent.ACTION_DIAL, Uri.fromParts("tel", one.getValue(), null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(i);
        return canCall ? "أتصل بـ " + one.getKey() + "." : "فتحت الاتصال بـ " + one.getKey() + ". اضغط زر الاتصال.";
    }

    private java.util.LinkedHashMap<String, String> findContacts(String name) {
        java.util.LinkedHashMap<String, String> result = new java.util.LinkedHashMap<>();
        String needle = NovaCommandParser.normalize(name);
        if (needle.isEmpty()) return result;
        Cursor c = null;
        try {
            c = context.getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER},
                    null, null, null);
            if (c == null) return result;
            java.util.LinkedHashMap<String, String> exact = new java.util.LinkedHashMap<>();
            while (c.moveToNext()) {
                String display = c.getString(0);
                String number = c.getString(1);
                if (display == null || number == null) continue;
                String norm = NovaCommandParser.normalize(display);
                if (norm.equals(needle)) exact.put(display, number);
                else if (norm.contains(needle)) result.put(display, number);
            }
            if (!exact.isEmpty()) return exact; // تطابق تام يغلب التطابق الجزئي
        } finally {
            if (c != null) c.close();
        }
        return result;
    }

    private String performNavigation(int action, String success) {
        if (!InCallAccessibilityService.isConnected())
            return "لتنفيذ هذا الأمر، فعّل خدمة إمكانية الوصول الخاصة بـ ريدمي من إعدادات الهاتف.";
        return InCallAccessibilityService.performNovaGlobalAction(action) ? success : "لم أتمكن من تنفيذ التنقل الآن.";
    }

    private boolean isSendLabel(String label) {
        String n=NovaCommandParser.normalize(label);
        return n.contains("ارسال") || n.contains("send");
    }

    private String openApp(String spokenName) {
        String wanted = NovaCommandParser.normalize(spokenName);
        if (wanted.isEmpty()) return "ما اسم التطبيق الذي تريد فتحه؟";
        Intent launcher = new Intent(Intent.ACTION_MAIN, null);
        launcher.addCategory(Intent.CATEGORY_LAUNCHER);
        java.util.List<ResolveInfo> apps = context.getPackageManager().queryIntentActivities(launcher, 0);
        String aliasPackage = appAliasPackage(wanted);
        ResolveInfo best = null;
        int bestScore = 0;
        for (ResolveInfo info : apps) {
            if (info.activityInfo == null) continue;
            CharSequence labelCs = info.loadLabel(context.getPackageManager());
            String label = NovaCommandParser.normalize(labelCs == null ? "" : labelCs.toString());
            String pkg = info.activityInfo.packageName.toLowerCase(Locale.ROOT);
            int score = aliasPackage != null && aliasPackage.equals(pkg) ? 120 : 0;
            if (label.equals(wanted)) score = Math.max(score, 100);
            else if ((label.contains(wanted) || wanted.contains(label)) && score < 70) score = 70;
            else if ((pkg.endsWith("." + wanted.replace(' ', '_')) || pkg.contains(wanted.replace(" ", ""))) && score < 45) score = 45;
            if (score > bestScore) { best = info; bestScore = score; }
        }
        if (best == null || bestScore < 45) return "لم أجد تطبيقًا باسم " + spokenName + ". جرّب الاسم الظاهر على الشاشة.";
        Intent launch = new Intent(Intent.ACTION_MAIN);
        launch.addCategory(Intent.CATEGORY_LAUNCHER);
        launch.setClassName(best.activityInfo.packageName, best.activityInfo.name);
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(launch);
        return "حاضر، أفتح " + best.loadLabel(context.getPackageManager()) + ".";
    }

    private String appAliasPackage(String name) {
        if (name.contains("واتساب") || name.contains("whatsapp")) return "com.whatsapp";
        if (name.contains("يوتيوب") || name.contains("youtube")) return "com.google.android.youtube";
        if (name.contains("تيليجرام") || name.contains("تلجرام") || name.contains("telegram")) return "org.telegram.messenger";
        if (name.contains("انستغرام") || name.contains("انستجرام") || name.contains("instagram")) return "com.instagram.android";
        if (name.contains("كروم") || name.contains("chrome")) return "com.android.chrome";
        if (name.contains("الكاميرا") || name.equals("كاميرا")) return "com.android.camera";
        if (name.contains("الاعدادات") || name.equals("اعدادات") || name.contains("settings")) return "com.android.settings";
        return null;
    }

    private String setFlashlight(boolean enabled) throws CameraAccessException {
        if (context.checkSelfPermission(android.Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
            return "اسمح لريدمي باستخدام الكاميرا لتشغيل الكشاف.";
        CameraManager manager = (CameraManager) context.getSystemService(Context.CAMERA_SERVICE);
        if (manager == null) return "خدمة الكاميرا غير متاحة.";
        for (String id : manager.getCameraIdList()) {
            CameraCharacteristics c = manager.getCameraCharacteristics(id);
            Boolean flash = c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
            Integer facing = c.get(CameraCharacteristics.LENS_FACING);
            if (Boolean.TRUE.equals(flash) && (facing == null || facing == CameraCharacteristics.LENS_FACING_BACK)) {
                manager.setTorchMode(id, enabled);
                return enabled ? "تم تشغيل الكشاف." : "تم إطفاء الكشاف.";
            }
        }
        return "هذا الهاتف لا يوفر كشافًا متاحًا.";
    }

    private String batteryStatus() {
        Intent battery = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (battery == null) return "لم أتمكن من قراءة البطارية.";
        int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        int percent = scale > 0 ? Math.round(level * 100f / scale) : level;
        int status = battery.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL;
        return "نسبة البطارية " + percent + " بالمئة" + (charging ? "، والهاتف قيد الشحن." : ".");
    }

    private String adjustVolume(boolean up) {
        AudioManager audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        if (audio == null) return "التحكم بالصوت غير متاح.";
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                up ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
        return up ? "تم رفع الصوت." : "تم خفض الصوت.";
    }

    private String setAlarm(String text) {
        String src = text == null ? "" : text.trim();
        String[] tokens = src.isEmpty() ? new String[0] : src.split("\\s+");
        int hour = -1, minute = 0;
        // «بعد ساعة / بعد عشر دقائق»
        for (int i = 0; i < tokens.length && hour < 0; i++) {
            if (tokens[i].equals("بعد")) {
                ArabicNumbers.Dur d = ArabicNumbers.readDuration(tokens, i + 1);
                if (d != null && d.seconds > 0) {
                    Calendar cal = Calendar.getInstance();
                    cal.setTimeInMillis(System.currentTimeMillis() + d.seconds * 1000L + 59000L);
                    hour = cal.get(Calendar.HOUR_OF_DAY);
                    minute = cal.get(Calendar.MINUTE);
                }
            }
        }
        // الوقت بالكلمات: «الساعة خمسة واثنتي عشرة»، «سبعة ونص صباحا»
        if (hour < 0) {
            ArabicNumbers.Clock k = ArabicNumbers.findClock(tokens);
            if (k != null) { hour = k.hour; minute = k.minute; }
        }
        // الوقت بالأرقام: 5:12
        if (hour < 0) {
            String digits = toWesternDigits(src);
            Matcher matcher = Pattern.compile("(?<!\\d)([01]?\\d|2[0-3])\\s*[:٫.\\s]\\s*([0-5]\\d)(?!\\d)").matcher(digits);
            if (matcher.find()) {
                hour = Integer.parseInt(matcher.group(1));
                minute = Integer.parseInt(matcher.group(2));
            }
        }
        if (hour < 0) return "اذكر الوقت، مثل: اضبطي المنبه الساعة خمسة وربع، أو بعد ساعة.";
        Intent intent = new Intent(AlarmClock.ACTION_SET_ALARM)
                .putExtra(AlarmClock.EXTRA_HOUR, hour)
                .putExtra(AlarmClock.EXTRA_MINUTES, minute)
                .putExtra(AlarmClock.EXTRA_MESSAGE, "منبه ريدمي")
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (intent.resolveActivity(context.getPackageManager()) == null)
            return "لم أجد تطبيق ساعة يدعم إنشاء المنبه.";
        context.startActivity(intent);
        return String.format(Locale.US, "ضبطت المنبه الساعة %d:%02d.", hour, minute);
    }

    private static String toWesternDigits(String value) {
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c >= '٠' && c <= '٩') c = (char) ('0' + c - '٠');
            else if (c >= '۰' && c <= '۹') c = (char) ('0' + c - '۰');
            out.append(c);
        }
        return out.toString();
    }
}
