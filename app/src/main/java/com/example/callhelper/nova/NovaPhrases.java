package com.example.callhelper.nova;

import java.util.Random;

/** عبارات ريدمي المتنوعة: الرد على النداء، تحية التشغيل، وتحية النوم. بلهجة فلسطينية بسيطة. */
public final class NovaPhrases {
    private NovaPhrases() {}

    private static final Random RND = new Random();

    /** ردود النداء: لما تقول «ريدمي» تردّ بواحدة منها (لا تتكرر نفس العبارة مرتين متتاليتين). */
    private static final String[] WAKE = {
            "نعم",
            "موجودة",
            "معك",
            "تفضل",
            "أنا هون",
            "سامعتك",
            "حاضرة",
            "آمرني",
            "قول",
            "أيوه موجودة",
            "نعم، معك",
            "تكرم عينك، قول",
    };

    private static final String[] MORNING = {
            "صباح الخير، أنا موجودة",
            "صباح النور، ريدمي موجودة وجاهزة",
            "صباح الخير، أنا هون إذا احتجتي إشي",
            "صباح الخير، صحيت وأنا موجودة",
    };

    private static final String[] DAY = {
            "أهلاً، أنا موجودة",
            "مرحبا، ريدمي موجودة وجاهزة",
            "أنا رجعت وموجودة",
    };

    private static final String[] EVENING = {
            "مساء الخير، أنا موجودة",
            "مساء النور، ريدمي موجودة وجاهزة",
            "مساء الخير، أنا هون إذا احتجتي إشي",
    };

    private static final String[] NIGHT = {
            "تصبحوا على خير، أنا بدي أنام",
            "تصبحوا على خير، ريدمي رايحة تنام",
            "تصبحوا على خير، بدي أرتاح شوي",
            "تصبحوا على خير، نامو بعافية",
    };

    private static final String[] DAY_END = {
            "بدي أرتاح شوي، إلى اللقاء",
            "ريدمي رايحة ترتاح، بشوفكم لاحقاً",
    };

    private static String lastWake = null;

    public static synchronized String wakeReply() {
        String pick;
        int guard = 0;
        do {
            pick = WAKE[RND.nextInt(WAKE.length)];
        } while (pick.equals(lastWake) && ++guard < 8);
        lastWake = pick;
        return pick;
    }

    /** تحية بداية التشغيل حسب ساعة البداية (0-23). */
    public static String startGreeting(int hour) {
        if (hour >= 4 && hour < 12) return pick(MORNING);
        if (hour >= 12 && hour < 17) return pick(DAY);
        return pick(EVENING);
    }

    /** تحية الإيقاف حسب ساعة الإيقاف (0-23). */
    public static String endGreeting(int hour) {
        if (hour >= 19 || hour < 4) return pick(NIGHT);
        return pick(DAY_END);
    }

    private static String pick(String[] arr) {
        return arr[RND.nextInt(arr.length)];
    }
}
