package com.example.callhelper.nova;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class NovaCommandParser {
    private NovaCommandParser() {}
    public static String normalize(String input) {
        if(input==null)return "";
        String s=Normalizer.normalize(input,Normalizer.Form.NFD).replaceAll("\\p{M}+","")
          .replace('أ','ا').replace('إ','ا').replace('آ','ا').replace('ى','ي')
          .replace('ؤ','و').replace('ئ','ي').toLowerCase(Locale.ROOT);
        return s.replaceAll("[،,!?؟؛;.\\-]"," ").replaceAll("\\s+"," ").trim();
    }
        private static final String WAKE_ALT = "ريدمي|ريدمى|ريدمه|ريدمة|ريدمين|رديمي|رديمى|ردمي|ردمى|ردمه|ريد مي|ريد مى|رد مي|رد مى|redmi|red mi|red me|redme|ridmi|radmi";
    private static final String[] WAKE_CORES = {"ريدمي"};   // «ردمي» القصيرة تُقبل حرفياً فقط (قريبة من «رسمي/رحمي»)

    // كلمة قريبة جداً (فرق حرف واحد) من «ريدمي/ردمي» تُعتبر نداءً: المحرك الصوتي كثيراً ما يحرّف حرفاً.
    private static boolean fuzzyWakeToken(String tokenNorm) {
        int len = tokenNorm.length();
        if (len < 5 || len > 7 || tokenNorm.charAt(0) != 'ر') return false;
        for (String w : WAKE_CORES) if (lev(tokenNorm, w) <= 1) return true;
        return false;
    }

    private static int fuzzyWakeIndex(String[] tokens) {
        for (int i = 0; i < tokens.length; i++) if (fuzzyWakeToken(normalize(tokens[i]))) return i;
        return -1;
    }

    private static String joinWithout(String[] tokens, int skip) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < tokens.length; i++) {
            if (i == skip) continue;
            if (b.length() > 0) b.append(' ');
            b.append(tokens[i]);
        }
        return b.toString().trim();
    }

    public static boolean containsWakeWord(String text) {
        String n = normalize(text);
        if (n.matches(".*(^|\\s)(" + WAKE_ALT + ")(\\s|$).*")) return true;
        return fuzzyWakeIndex(n.split(" ")) >= 0;
    }

    public static String removeWakeWord(String text) {
        String n = normalize(text);
        String rep = n.replaceAll("(^|\\s)(" + WAKE_ALT + ")(?=\\s|$)", " ");
        if (!rep.equals(n)) return rep.replaceAll("\\s+", " ").trim();
        String[] tokens = n.split(" ");
        int idx = fuzzyWakeIndex(tokens);
        return idx >= 0 ? joinWithout(tokens, idx) : n;
    }

    private static String stripWakeWordRaw(String text) {
        if (text == null) return "";
        String rep = text.replaceFirst("(?i)(^|\\s)(" + WAKE_ALT + ")(?=\\s|$)", " ").trim();
        if (!rep.equals(text.trim())) return rep;
        String[] tokens = text.trim().split("\\s+");
        int idx = fuzzyWakeIndex(tokens);
        return idx >= 0 ? joinWithout(tokens, idx) : text.trim();
    }
    
    public static NovaCommand parse(String text) {
        String raw=stripWakeWordRaw(text);
        String c=normalize(raw);
        if(c.isEmpty())return result(NovaCommand.Type.WAKE_ONLY,text,"");
        String[] parts=c.split("\\s+(?:ثم|وبعدها|بعدها)\\s+");
        String[] rawParts=raw.split("\\s+(?:ثم|وبعدها|بعدها)\\s+");
        if(parts.length>1){
            if(parts.length>4)return result(NovaCommand.Type.UNKNOWN,text,"قسّم الطلب إلى أربع خطوات أو أقل");
            List<String> steps=new ArrayList<>();
            for(String part:parts){
                NovaCommand one=parseSingle(part,text,rawParts.length==parts.length?rawParts[steps.size()]:part);
                if(one.type==NovaCommand.Type.UNKNOWN||one.type==NovaCommand.Type.MULTI_STEP||one.type==NovaCommand.Type.WAKE_ONLY)
                    return result(NovaCommand.Type.UNKNOWN,text,"لم أستطع تحديد كل الخطوات بوضوح");
                steps.add(one.type.name()+"|"+one.argument);
            }
            return result(NovaCommand.Type.MULTI_STEP,text,join(steps));
        }
        return parseSingle(c,text,raw);
    }
    
    // يُفعَّل فقط في المحاولة الثانية (عندما تفشل المطابقة الحرفية) لتصحيح أخطاء التعرف الصوتي.
    private static final ThreadLocal<Boolean> FUZZY = new ThreadLocal<Boolean>() {
        @Override protected Boolean initialValue() { return Boolean.FALSE; }
    };

    private static NovaCommand parseSingle(String c,String original,String raw){
        FUZZY.set(Boolean.FALSE);
        NovaCommand exact=parseSingleImpl(c,original,raw);
        if(exact.type!=NovaCommand.Type.UNKNOWN) return exact;
        FUZZY.set(Boolean.TRUE);
        try{
            NovaCommand fuzzy=parseSingleImpl(c,original,raw);
            if(fuzzy.type!=NovaCommand.Type.UNKNOWN) return fuzzy;
            NovaCommand kw=keywordFallback(c,original);
            return kw!=null?kw:exact;
        } finally { FUZZY.set(Boolean.FALSE); }
    }

    private static NovaCommand keywordFallback(String c,String original){
        if(c.contains("كشاف")||c.contains("فلاش")){
            boolean off=c.contains("اطف")||c.contains("طفي")||c.contains("طفا")||c.contains("سكر")||c.contains("اغلق")||c.contains("وقف");
            return result(off?NovaCommand.Type.FLASHLIGHT_OFF:NovaCommand.Type.FLASHLIGHT_ON,original,"");
        }
        if((c.contains("ساعة")||c.contains("ساعه"))&&!c.contains("منبه")&&!c.contains("نبهني")&&!c.contains("صحيني"))
            return result(NovaCommand.Type.TIME,original,"");
        if(c.contains("بطارية")||c.contains("بطاريه")) return result(NovaCommand.Type.BATTERY,original,"");
        return null;
    }

    private static String squash(String s){
        StringBuilder b=new StringBuilder();
        for(String w:normalize(s).split(" ")){
            if(w.startsWith("ال")&&w.length()>3) w=w.substring(2);
            if(b.length()>0) b.append(' ');
            b.append(w);
        }
        return b.toString();
    }

    private static int lev(String a,String b){
        int[] p=new int[b.length()+1];
        for(int j=0;j<=b.length();j++) p[j]=j;
        for(int i=1;i<=a.length();i++){
            int[] cur=new int[b.length()+1];
            cur[0]=i;
            for(int j=1;j<=b.length();j++){
                int cost=a.charAt(i-1)==b.charAt(j-1)?0:1;
                cur[j]=Math.min(Math.min(p[j]+1,cur[j-1]+1),p[j-1]+cost);
            }
            p=cur;
        }
        return p[b.length()];
    }

    private static boolean fuzzyHas(String s,String... phrases){
        String[] words=squash(s).split(" ");
        for(String ph:phrases){
            String sp=squash(ph);
            if(sp.length()<7) continue;            // العبارات القصيرة جداً تعطي نتائج خاطئة
            int n=sp.split(" ").length;
            for(int len=Math.max(1,n-1);len<=n+1;len++){
                for(int i=0;i+len<=words.length;i++){
                    StringBuilder b=new StringBuilder();
                    for(int k=i;k<i+len;k++){ if(b.length()>0) b.append(' '); b.append(words[k]); }
                    String cand=b.toString();
                    if(cand.isEmpty()||cand.charAt(0)!=sp.charAt(0)) continue;
                    int d=lev(cand,sp);
                    int max=Math.max(cand.length(),sp.length());
                    if(max>=6&&(d<=1||(d==2&&max>=10))&&(1.0-(double)d/max)>=0.78) return true;
                }
            }
        }
        return false;
    }

    private static NovaCommand parseSingleImpl(String c,String original,String raw){
        if(has(c,"انجليزي","انجليزيه","انكليزي","انكليزيه","english")&&has(c,"احكي","احكيلي","حكي","نحكي","تحدث","اتحدث","نتحدث","محادثه","نتحادث","تحادث","كلميني","كلمني","تدريب","اتدرب","نتدرب","ممارسه","نمارس"))return result(NovaCommand.Type.ENGLISH_PRACTICE,original,"");
        if(c.startsWith("اضغطي علي ")||c.startsWith("اضغط علي ")||c.startsWith("اضغطي على ")||c.startsWith("اضغط على ")||c.startsWith("اكبسي علي ")||c.startsWith("اكبس علي ")||c.startsWith("اكبسي على ")||c.startsWith("اكبس على ")||c.startsWith("اختاري ")||c.startsWith("اختار ")){
            String target=c.replaceFirst("^(اضغطي علي|اضغط علي|اضغطي على|اضغط على|اكبسي علي|اكبس علي|اكبسي على|اكبس على|اختاري|اختار)\\s*","");
            target=target.replaceFirst("^(زر|ايقونة|عنصر)\\s*","");
            return target.isEmpty()?result(NovaCommand.Type.UNKNOWN,original,"اذكر اسم العنصر"):result(NovaCommand.Type.CLICK_TEXT,original,target);
        }
        if(c.startsWith("اكتبي ")||c.startsWith("اكتب ")||c.startsWith("املي ")){
            String value=raw.replaceFirst("^(اكتبي|اكتب|املي)\\s*","").trim();
            return value.isEmpty()?result(NovaCommand.Type.UNKNOWN,original,"ما النص الذي تريد كتابته؟"):result(NovaCommand.Type.TYPE_TEXT,original,value);
        }
        if(has(c,"شغلي كشاف","شغل كشاف","شغلي فلاش","شغل فلاش","افتحي كشاف","شغل الكشاف","شغلي الكشاف","ولع الفلاش","ولعي الفلاش","شغلي الفلاش","افتح الكشاف","شغل الضوء","شغلي الضوء","نورلي","نوريلي","شغللي الضوء"))return result(NovaCommand.Type.FLASHLIGHT_ON,original,"");
        if(has(c,"اطفي كشاف","اطفئ كشاف","اطفي فلاش","طفي كشاف","اطفئ الكشاف","اطفي الكشاف","اطفئ الفلاش","اطفي الفلاش","سكر الكشاف","اغلق الكشاف","طفي الضوء","طفي الفلاش","اطفيلي الكشاف","طفي الكشاف","اطف الكشاف","اطفاء الكشاف","قفل الكشاف","اقفل الكشاف","وقف الكشاف","سكري الكشاف","اطفي النور","طفي النور"))return result(NovaCommand.Type.FLASHLIGHT_OFF,original,"");
        if(has(c,"كم الساعة","الساعة كم","احكيلي الوقت","ما الوقت","كم الوقت","قديش الساعة","شو الوقت"))return result(NovaCommand.Type.TIME,original,"");
        if(has(c,"كم البطارية","نسبة البطارية","شحن الجوال","كم الشحن","قديش البطارية","كم نسبة الشحن","قديش شحن التلفون"))return result(NovaCommand.Type.BATTERY,original,"");
        NovaCommand ext=parseExtended(c,original,raw);
        if(ext!=null) return ext;
        if(has(c,"ارفع الصوت","ارفعي الصوت","علي الصوت","زيد الصوت","زيدي الصوت","كبري الصوت","ارفعلي الصوت"))return result(NovaCommand.Type.VOLUME_UP,original,"");
        if(has(c,"اخفض الصوت","اخفضي الصوت","نزلي الصوت","نزل الصوت","وطي الصوت","قلل الصوت","قللي الصوت","نزل الصوت","خففي الصوت","نقصي الصوت"))return result(NovaCommand.Type.VOLUME_DOWN,original,"");
        if(has(c,"اقرا الاشعارات","اقرئي الاشعارات","اقرا لي الاشعارات","شو الاشعارات","اقرا اخر اشعار","في اشعارات","شو عندي اشعارات"))return result(NovaCommand.Type.READ_NOTIFICATIONS,original,"");
        if(has(c,"افتح الاشعارات","افتحي الاشعارات","اسحب الاشعارات","لوحة الاشعارات"))return result(NovaCommand.Type.OPEN_NOTIFICATIONS,original,"");
        if(has(c,"الاعدادات السريعة","افتح الاعدادات السريعة","افتحي الاعدادات السريعة","لوحة التحكم"))return result(NovaCommand.Type.QUICK_SETTINGS,original,"");
        if(has(c,"التطبيقات الاخيرة","افتح التطبيقات الاخيرة","افتحي التطبيقات الاخيرة","المهام الاخيرة","قائمة التطبيقات"))return result(NovaCommand.Type.RECENTS,original,"");
        if(has(c,"انزلي لتحت","انزل لتحت","انزلي","انزل","مرري لتحت","اسفل"))return result(NovaCommand.Type.SCROLL_DOWN,original,"");
        if(has(c,"اطلعي لفوق","اطلع لفوق","اطلعي","اطلع","مرري لفوق","اعلى"))return result(NovaCommand.Type.SCROLL_UP,original,"");
        if(has(c,"اوقفي الاستماع","وقف الاستماع","وقفي الاستماع","توقفي عن الاستماع","اسكتي يا ريدمي","اسكتي"))return result(NovaCommand.Type.STOP_LISTENING,original,"");
        if(has(c,"استأنفي الاستماع","استأنف الاستماع","ارجعي استمعي","كملي الاستماع","تابعي الاستماع"))return result(NovaCommand.Type.RESUME_LISTENING,original,"");
        if(c.equals("اكد")||c.equals("اكدي")) return result(NovaCommand.Type.CONFIRM_SEND,original,"");
        if(has(c,"اكد ارسال الرسالة","اكد الارسال","انا اؤكد ارسال الرسالة","اؤكد ارسال الرسالة","موافق ارسل الرسالة","اكد الرد","اكدي الرد","ارسلي الرد","ارسل الرد","ارسلي الرسالة","ارسل الرسالة","اكدي الارسال"))
            return result(NovaCommand.Type.CONFIRM_SEND,original,"");
        if(c.matches("^(اتصلي|اتصل|كلمي|كلم|دقي|دق)\\s+.+")){
            String name=c.replaceFirst("^(اتصلي|اتصل|كلمي|كلم|دقي|دق)\\s+","").replaceFirst("^(علي|على|ب)\\s*","").trim();
            return name.isEmpty()?result(NovaCommand.Type.UNKNOWN,original,"بمن تريد الاتصال؟"):result(NovaCommand.Type.CALL_CONTACT,original,name);
        }
        if(has(c,"لقطة شاشة","لقطه شاشة","صوري الشاشة","صور الشاشة","سكرين شوت","خذي لقطة","خد لقطة"))return result(NovaCommand.Type.SCREENSHOT,original,"");
        if(has(c,"اقفلي الشاشة","اقفل الشاشة","قفلي الشاشة","قفل الشاشة","اطفي الشاشة","اطفئ الشاشة","طفي الشاشة"))return result(NovaCommand.Type.LOCK_SCREEN,original,"");
        if(has(c,"واي فاي","وايفاي","wifi"))return result(NovaCommand.Type.OPEN_WIFI,original,"");
        if(has(c,"بلوتوث","بلوتوس","بلوتوت","bluetooth"))return result(NovaCommand.Type.OPEN_BLUETOOTH,original,"");
        if(has(c,"شو الاوامر","ما هي الاوامر","ايش الاوامر","شو بتقدري","شو بتقدر","مساعدة","ساعديني","شو بتعرفي"))return result(NovaCommand.Type.HELP,original,"");
        if(has(c,"كرري","كرر","عيدي","اعيدي","شو قلتي","ماذا قلتي"))return result(NovaCommand.Type.REPEAT_LAST,original,"");
        if(has(c,"الشاشة الرئيسية","ارجع للرئيسية","ارجعي للرئيسية","الرئيسية","روح عالرئيسية"))return result(NovaCommand.Type.HOME,original,"");
        if(has(c,"ارجع للخلف","ارجعي للخلف","رجوع","ارجع","ارجعي","ارجع خطوة"))return result(NovaCommand.Type.BACK,original,"");
        if(c.contains("منبه")||c.contains("المنبه")||c.contains("نبهني"))return result(NovaCommand.Type.SET_ALARM,original,c);
        if(c.startsWith("افتح ")||c.startsWith("افتحي ")||c.startsWith("افتحلي ")||c.startsWith("شغل تطبيق ")||c.startsWith("شغلي تطبيق ")||c.startsWith("شغل ")||c.startsWith("شغلي ")||c.startsWith("روح علي ")||c.startsWith("روحي علي ")||c.startsWith("روح على ")||c.startsWith("روحي على ")){
            String app=c.replaceFirst("^(افتحلي|افتحي|افتح|شغلي? تطبيق|شغلي?|روح علي|روحي علي|روح على|روحي على)\\s*","");
            return result(NovaCommand.Type.OPEN_APP,original,app);
        }
        Double calc=SpokenMath.evaluate(c);
        if(calc!=null) return result(NovaCommand.Type.CALCULATE,original,c);
        return result(NovaCommand.Type.UNKNOWN,original,c);
    }

    // ======================= أوامر موسّعة: كاميرا، موسيقى، مؤقت، تذكير، رد... =======================
    private static final Pattern REPLY_C = Pattern.compile("^(?:ردي|رد)(?:\\s+(?:عليه|عليها|علي الرسالة|علي الرساله))?(?:\\s*:\\s*|\\s+)(?:ب\\s+)?(.+)$");
    private static final Pattern REPLY_RAW = Pattern.compile("^(?:ردي|رد)(?:\\s+(?:عليه|عليها|علي الرسالة|على الرسالة|علي الرساله|على الرساله))?(?:\\s*:\\s*|\\s+)(?:ب\\s+)?(.+)$");
    private static final Pattern REJECT_MSG = Pattern.compile("^(?:ارفضي|ارفض)(?:\\s+(?:المكالمه|المكالمة|الاتصال))?\\s*(?:و|ثم)?\\s*(?:ارسلي|ارسل|ابعتي|ابعت|رسلي|قولي|قول)\\s*:?\\s*(?:له|لها)?\\s*(?:رسالة|رساله)?\\s*:?\\s*(.+)$");
    private static final Pattern NAV1 = Pattern.compile("^(?:وديني|ودني|وصلني|وصليني|خذيني|خدني|وجهيني|ملاحة|ملاحه)\\s+(?:(?:الي|علي|ل)\\s+)?(.+)$");
    private static final Pattern NAV2 = Pattern.compile("^(?:كيف|كيفية)\\s+(?:اوصل|اروح)\\s+(?:(?:الي|علي|ل)\\s+)?(.+)$");
    private static final Pattern NEAREST = Pattern.compile("^(اقرب\\s+.+)$");
    private static final Pattern YT1 = Pattern.compile("^(?:ابحثي|ابحث|دوري)\\s+في\\s+يوتيوب\\s+(?:عن\\s+)?(.+)$");
    private static final Pattern YT2 = Pattern.compile("^(?:شغلي|شغل|افتحي|افتح|ابحثي عن|ابحث عن)\\s+(.+?)\\s+(?:(?:علي|في)\\s+|ب)يوتيوب$");
    private static final Pattern YT3 = Pattern.compile("^يوتيوب\\s+(.+)$");
    private static final Pattern SEARCH = Pattern.compile("^(?:ابحثي|ابحث|دوري|دور|سيرش)\\s+(?:(?:عن|علي|في جوجل عن|في جوجل|في قوقل عن|في قوقل)\\s+)?(.+)$");
    private static final Pattern CALC = Pattern.compile("^(?:احسبي|احسب|كم يساوي|كم|شو ناتج|ناتج|كام|شو)\\s+(.+)$");

    private static String joinTokens(String[] t,int from,int to){
        StringBuilder b=new StringBuilder();
        for(int i=Math.max(0,from);i<Math.min(to,t.length);i++){ if(b.length()>0)b.append(' '); b.append(t[i]); }
        return b.toString();
    }

    private static String cleanReminderText(String msg){
        String[] w=msg.trim().isEmpty()?new String[0]:msg.trim().split("\\s+");
        int a=0,b=w.length;
        while(a<b&&(w[a].equals("علي")||w[a].equals("عند")||w[a].equals("ان")||w[a].equals("انو")||w[a].equals("اني")||w[a].equals("ب")))a++;
        while(b>a&&(w[b-1].equals("علي")||w[b-1].equals("عند")||w[b-1].equals("بعد")||w[b-1].equals("الساعة")))b--;
        return joinTokens(w,a,b);
    }

    private static NovaCommand parseReminder(String[] t,String original){
        String[] rest=Arrays.copyOfRange(t,1,t.length);
        for(int i=0;i<rest.length;i++){
            if(rest[i].equals("بعد")){
                ArabicNumbers.Dur d=ArabicNumbers.readDuration(rest,i+1);
                if(d!=null&&d.seconds>0){
                    String msg=cleanReminderText(joinTokens(rest,0,i)+" "+joinTokens(rest,d.next,rest.length));
                    return result(NovaCommand.Type.REMINDER,original,"D|"+d.seconds+"|"+msg);
                }
            }
        }
        ArabicNumbers.Clock k=ArabicNumbers.findClock(rest);
        if(k!=null){
            String msg=cleanReminderText(joinTokens(rest,0,k.start)+" "+joinTokens(rest,k.next,rest.length));
            return result(NovaCommand.Type.REMINDER,original,"C|"+k.hour+"|"+k.minute+"|"+msg);
        }
        return result(NovaCommand.Type.UNKNOWN,original,"متى أذكّرك؟ قل مثلاً: ذكريني بعد ساعة أشتري خبز");
    }

    private static String firstGroup(Pattern p,String s){
        Matcher m=p.matcher(s);
        return m.matches()?m.group(1).trim():null;
    }

    private static NovaCommand parseExtended(String c,String original,String raw){
        String[] t=c.trim().split("\\s+");
        // ---------- الكاميرا ----------
        if(has(c,"سيلفي","سلفي","صوري نفسي","صورني سيلفي")) return result(NovaCommand.Type.CAMERA_SELFIE,original,"");
        if(c.startsWith("صوري بعد ")||c.startsWith("صور بعد ")||c.startsWith("صورني بعد ")||c.startsWith("التقطي صورة بعد ")||c.startsWith("خذي صورة بعد ")){
            long s=ArabicNumbers.findDurationSeconds(t);
            return s>0?result(NovaCommand.Type.CAMERA_TIMER,original,String.valueOf(s)):result(NovaCommand.Type.UNKNOWN,original,"بعد كم ثانية؟");
        }
        if(has(c,"وقفي التسجيل","وقف التسجيل","اوقفي التسجيل","انهي التسجيل","ايقاف التسجيل","وقفي الفيديو")) return result(NovaCommand.Type.VIDEO_STOP,original,"");
        if(has(c,"سجلي فيديو","صوري فيديو","ابدئي التسجيل","ابدا التسجيل","ابدئي تسجيل","شغلي التسجيل","تسجيل فيديو")||c.equals("فيديو")) return result(NovaCommand.Type.VIDEO_START,original,"");
        if(has(c,"اعرضي اخر صورة","اعرضي اخر صوره","اخر صورة","اخر صوره","وريني اخر صورة","افتحي المعرض","افتح المعرض","وريني الصور","افتحي الصور")) return result(NovaCommand.Type.SHOW_GALLERY,original,"");
        if(c.equals("صوري")||c.equals("صور")||c.equals("صورني")||has(c,"التقطي صورة","التقطي صوره","خذي صورة","خذي صوره","صوري صورة","صوري الان","اضغطي زر التصوير")) return result(NovaCommand.Type.CAMERA_SHUTTER,original,"");

        // ---------- الرد على الرسائل وإنهاء/إجابة المكالمات ----------
        if(has(c,"الغي الرد","الغي الارسال","لا ترسلي","لا تردي","الغي الرسالة")||c.equals("الغاء")||c.equals("الغي")) return result(NovaCommand.Type.CANCEL_PENDING,original,"");
        String rej=firstGroup(REJECT_MSG,c);
        if(rej!=null){
            String r2=firstGroup(REJECT_MSG,raw.trim());
            return result(NovaCommand.Type.REJECT_WITH_MESSAGE,original,r2!=null?r2:rej);
        }
        if(has(c,"ارفضي المكالمة","ارفض المكالمة","ارفضي المكالمه","ارفض المكالمه","ارفضي الاتصال","سكري المكالمة","سكري المكالمه","سكري الخط","انهي المكالمة","انهي المكالمه","اغلقي الخط","اقفلي الخط")||c.equals("ارفضي")||c.equals("ارفض"))
            return result(NovaCommand.Type.END_CALL,original,"");
        if(has(c,"ردي علي المكالمة","ردي علي المكالمه","جاوبي علي المكالمة","جاوبي علي المكالمه","اقبلي المكالمة","اقبلي المكالمه","استقبلي المكالمة")||c.equals("جاوبي")||c.equals("جاوب"))
            return result(NovaCommand.Type.ANSWER_CALL,original,"");
        String reply=firstGroup(REPLY_C,c);
        if(reply!=null&&!reply.startsWith("علي المكالم")&&!reply.startsWith("علي الرسال")&&!reply.startsWith("علي الاتصال")){
            String r2=firstGroup(REPLY_RAW,raw.trim());
            return result(NovaCommand.Type.REPLY_MESSAGE,original,r2!=null?r2:reply);
        }

        // ---------- المؤقت والتذكير ----------
        if(c.startsWith("ذكريني")||c.startsWith("ذكرني")||c.startsWith("فكريني")||c.startsWith("فكرني")) return parseReminder(t,original);
        // «مؤقت» بعد التطبيع تصبح «موقت»
        if(c.contains("موقت")||c.contains("تايمر")||c.contains("عداد تنازلي")){
            long s=ArabicNumbers.findDurationSeconds(t);
            return s>0?result(NovaCommand.Type.TIMER,original,String.valueOf(s)):result(NovaCommand.Type.UNKNOWN,original,"كم المدة؟ مثل: مؤقت خمس دقائق");
        }

        // ---------- الموسيقى ----------
        if(has(c,"وقفي الموسيقى","وقف الموسيقى","اوقفي الموسيقى","وقفي الاغنية","وقف الاغنية","وقفي الاغنيه","وقفي الاغاني","وقفي الصوت مؤقتا")||c.equals("وقفي")||c.equals("وقف")||c.equals("pause")||c.equals("بوز"))
            return result(NovaCommand.Type.MUSIC_PAUSE,original,"");
        if(has(c,"شغلي الموسيقى","شغل الموسيقى","شغلي الاغنية","شغلي الاغنيه","كملي الموسيقى","كمل الموسيقى","كملي الاغنية","تابعي الاغنية")||c.equals("كملي")||c.equals("كمل")||c.equals("تابعي")||c.equals("play"))
            return result(NovaCommand.Type.MUSIC_PLAY,original,"");
        if(has(c,"الاغنية التالية","الاغنيه التاليه","الاغنية الجاية","الاغنيه الجايه","غيري الاغنية","غيري الاغنيه","غير الاغنية","التالية","التاليه","الجاية","الجايه","next","skip"))
            return result(NovaCommand.Type.MUSIC_NEXT,original,"");
        if(has(c,"الاغنية السابقة","الاغنيه السابقه","الاغنية القبل","السابقة","السابقه","previous"))
            return result(NovaCommand.Type.MUSIC_PREV,original,"");

        // ---------- وين جوالي؟ ----------
        if(has(c,"وين تلفوني","وين جوالي","وين الجوال","وين موبايلي","وين التلفون","وين هاتفي","دوري علي جوالي","دوري علي تلفوني","دوري علي موبايلي","وينو جوالي"))
            return result(NovaCommand.Type.FIND_PHONE,original,"");
        if(has(c,"لقيته","لقيت الجوال","لقيت التلفون","لقيت جوالي","لقيت تلفوني","وقفي الرنين","كفايه","كفاية"))
            return result(NovaCommand.Type.STOP_FIND,original,"");

        // ---------- وضع الصوت والسطوع ----------
        if(has(c,"وضع الاهتزاز","خليه اهتزاز","خليه علي الاهتزاز","خلي الجوال اهتزاز","وضع الفيبريشن")||c.equals("اهتزاز"))
            return result(NovaCommand.Type.RINGER_MODE,original,"vibrate");
        if(has(c,"وضع الصامت","وضع الصمت","خليه صامت","خلي الجوال صامت","خلي التلفون صامت","خليه علي الصامت")||c.equals("صامت"))
            return result(NovaCommand.Type.RINGER_MODE,original,"silent");
        if(has(c,"الوضع العادي","رجعي الصوت","رجعي الرنين","وضع الرنين","فعلي الصوت","شغلي الرنين"))
            return result(NovaCommand.Type.RINGER_MODE,original,"normal");
        if(has(c,"اقصي سطوع","اعلي سطوع","السطوع الاقصي","سطوع كامل","اقصي اضاءة","سطوع علي الاخر"))
            return result(NovaCommand.Type.BRIGHTNESS,original,"max");
        if(has(c,"اقل سطوع","ادني سطوع","السطوع الادني","اقل اضاءة"))
            return result(NovaCommand.Type.BRIGHTNESS,original,"min");
        if(has(c,"زيدي السطوع","زيد السطوع","ارفعي السطوع","ارفع السطوع","اعلي السطوع","علي السطوع","زيدي الاضاءة","زيدي الاضاءه","السطوع اكثر"))
            return result(NovaCommand.Type.BRIGHTNESS,original,"up");
        if(has(c,"قللي السطوع","قلل السطوع","اخفضي السطوع","اخفض السطوع","خففي السطوع","نزلي السطوع","نزل السطوع","وطي السطوع","قللي الاضاءة","قللي الاضاءه","السطوع اقل"))
            return result(NovaCommand.Type.BRIGHTNESS,original,"down");

        // ---------- الخرائط والبحث ويوتيوب ----------
        String yt=firstGroup(YT1,c); if(yt==null) yt=firstGroup(YT2,c); if(yt==null) yt=firstGroup(YT3,c);
        if(yt!=null) return result(NovaCommand.Type.YOUTUBE,original,yt);
        String nav=firstGroup(NAV1,c); if(nav==null) nav=firstGroup(NAV2,c); if(nav==null) nav=firstGroup(NEAREST,c);
        if(nav!=null) return result(NovaCommand.Type.NAVIGATE,original,nav);
        String q=firstGroup(SEARCH,c);
        if(q!=null) return result(NovaCommand.Type.WEB_SEARCH,original,q);

        // ---------- المكالمات الفائتة ----------
        if(has(c,"مين اتصل","مين كلمني","مين دق","المكالمات الفائتة","المكالمات الفايتة","مكالمات فائتة","مكالمات فايتة","كم مكالمة فاتتني","شو فاتني","في مكالمات فايتة"))
            return result(NovaCommand.Type.MISSED_CALLS,original,"");

        // ---------- الحاسبة ----------
        String expr=firstGroup(CALC,c);
        if(expr!=null&&SpokenMath.evaluate(expr)!=null) return result(NovaCommand.Type.CALCULATE,original,expr);
        return null;
    }
    private static boolean has(String s,String...p){for(String x:p)if(s.contains(normalize(x)))return true;return Boolean.TRUE.equals(FUZZY.get())&&fuzzyHas(s,p);}
    private static NovaCommand result(NovaCommand.Type t,String o,String a){return new NovaCommand(t,o,a);}
    private static String join(List<String> v){StringBuilder b=new StringBuilder();for(String s:v){if(b.length()>0)b.append(";;");b.append(s);}return b.toString();}
}
