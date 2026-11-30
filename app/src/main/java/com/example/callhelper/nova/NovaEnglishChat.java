package com.example.callhelper.nova;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * محرك محادثة إنجليزية بسيط يعمل بدون إنترنت (حوار مكتوب مسبقاً): ريدمي تسأل عن الاسم والمزاج والعمر
 * والبلد والدراسة والهوايات وغيرها، وتعلّق على الجواب. لا يحتوي على أي ذكاء اصطناعي حقيقي.
 */
public final class NovaEnglishChat {
    private enum Step { NAME, FEELING, AGE, FROM, OCCUPATION, HOBBY, FOOD, DAY, FREE }

    private static final Random RND = new Random();
    private Step step = Step.NAME;
    private String name = "";
    private String currentQuestion = "";
    private String lastSpoken = "";
    private int failsOnStep = 0;
    private int exchanges = 0;
    private boolean finished = false;
    private boolean slowRequested = false;
    private String tipAr = "";
    private final List<String> freeQuestions = new ArrayList<>(Arrays.asList(
            "What is your favorite color?",
            "Do you prefer tea or coffee?",
            "What is your favorite season, and why?",
            "What time do you usually wake up?",
            "Do you have any brothers or sisters?",
            "What is your favorite subject?",
            "What do you want to do tomorrow?",
            "What kind of music do you like?",
            "Do you like to travel? Where would you like to go?",
            "What is your dream job?",
            "Can you tell me about your best friend?"));

    public NovaEnglishChat() { Collections.shuffle(freeQuestions, RND); }

    public boolean isFinished() { return finished; }
    public String name() { return name; }

    /** هل طلب المستخدم كلاماً أبطأ؟ (يُقرأ مرة واحدة). */
    public boolean consumeSlowRequest() { boolean s = slowRequested; slowRequested = false; return s; }

    /** تلميح بالعربي لعرضه في الإشعار (يُقرأ مرة واحدة). */
    public String consumeTipAr() { String t = tipAr; tipAr = ""; return t; }

    public String opening() {
        currentQuestion = "What is your name?";
        return say("Hello! I am Redmi. Let's practice English together. "
                + "You can say stop at any time. " + currentQuestion);
    }

    public String repeatLast() { return lastSpoken.isEmpty() ? currentQuestion : lastSpoken; }

    public String silenceNudge() {
        return say("I didn't hear you. " + currentQuestion);
    }

    public String goodbye() {
        finished = true;
        String who = name.isEmpty() ? "" : ", " + name;
        return say("Great job today" + who + "! Goodbye, see you next time.");
    }

    // ---------------------------------------------------------------

    public String react(String heardRaw) {
        String heard = clean(heardRaw);
        if (heard.isEmpty()) return silenceNudge();
        exchanges++;

        if (matches(heard, "stop", "exit", "quit", "bye", "goodbye", "good bye", "that's enough", "thats enough",
                "finish", "end the conversation", "i want to stop")) {
            return goodbye();
        }
        if (matches(heard, "repeat", "say again", "say that again", "pardon", "come again", "once more", "again please")) {
            return say(currentQuestion);
        }
        if (matches(heard, "slower", "slowly", "too fast", "speak slow")) {
            slowRequested = true;
            return say("Okay, I will speak slowly. " + currentQuestion);
        }
        if (matches(heard, "help", "i don't understand", "i dont understand", "what do you mean")) {
            tipAr = "قول: repeat لتعيد السؤال، slower لأبطّئ، skip لسؤال جديد، stop للإنهاء";
            return say("You can say repeat, slower, skip, or stop. " + currentQuestion);
        }
        if (matches(heard, "skip", "next question", "i don't know", "i dont know", "pass")) {
            return advance("No problem. ");
        }
        if (matches(heard, "what is your name", "what's your name", "whats your name", "your name")) {
            return say("My name is Redmi. " + currentQuestion);
        }

        switch (step) {
            case NAME: return onName(heard);
            case FEELING: return onFeeling(heard);
            case AGE: return onAge(heard);
            case FROM: return onFrom(heard);
            case OCCUPATION: return onOccupation(heard);
            case HOBBY: return onHobby(heard);
            case FOOD: return onFood(heard);
            case DAY: return onDay(heard);
            default: return onFree(heard);
        }
    }

    // ---------------- الخطوات ----------------

    private String onName(String h) {
        String n = null;
        Matcher m = Pattern.compile("\\b(?:my name is|my name's|i am|i'm|im|this is|call me|it is|it's|its)\\s+([a-z]+)").matcher(h);
        boolean sentence = false;
        if (m.find()) { n = m.group(1); sentence = true; }
        else {
            String[] w = h.split(" ");
            if (w.length <= 2) n = w[w.length - 1];
        }
        if (n == null || n.isEmpty() || isFiller(n)) return retryOrAdvance("Sorry, I didn't catch your name. Try: My name is Anas.");
        name = cap(n);
        if (!sentence) tipAr = "جملة كاملة أحسن: My name is " + name;
        return advance(pick("Nice to meet you, " + name + "! ", "Hello " + name + ", nice to meet you! ", "Welcome " + name + "! "));
    }

    private String onFeeling(String h) {
        String pre = "";
        if (matches(h, "and you", "what about you", "how about you", "how are you")) pre = "I am doing great, thank you for asking! ";
        if (matches(h, "not good", "not so good", "not well", "bad", "sad", "tired", "sick", "terrible", "upset", "angry", "stressed", "exhausted")) {
            return advance(pre + pick("I'm sorry to hear that. I hope your day gets better. ", "Oh no. Take a rest, you deserve it. "));
        }
        if (matches(h, "good", "great", "fine", "well", "happy", "excellent", "wonderful", "okay", "ok", "nice", "awesome", "amazing", "perfect")) {
            if (h.split(" ").length <= 2) tipAr = "جملة كاملة: I am fine, thank you";
            return advance(pre + pick("That's wonderful! ", "Great to hear that! ", "I'm glad you feel good! "));
        }
        return advance(pre + "I see. ");
    }

    private String onAge(String h) {
        int age = findNumber(h);
        if (age < 1 || age > 120) return retryOrAdvance("Sorry, I didn't catch your age. Try: I am twenty years old.");
        if (!h.contains("old") && !h.contains("i am") && !h.contains("i'm")) tipAr = "جملة كاملة: I am " + age + " years old";
        return advance(pick(age + " years old. That's great! ", "Oh, " + age + "! ", "Nice, " + age + " years old. "));
    }

    private String onFrom(String h) {
        if (h.contains("palestine") || h.contains("gaza")) {
            return advance("Palestine! A land with a rich history and strong people. ");
        }
        Matcher m = Pattern.compile("\\b(?:from|live in|living in|in)\\s+([a-z ]+)").matcher(h);
        boolean hasStem = m.find();
        String place = hasStem ? m.group(1).trim() : h;
        place = trimWords(place, 4);
        if (!hasStem) tipAr = "جملة كاملة: I am from " + place;
        return advance(pick("Oh, " + cap(place) + "! That sounds interesting. ", cap(place) + ", nice! "));
    }

    private String onOccupation(String h) {
        if (matches(h, "student", "school", "university", "college", "study", "studying", "grade")) {
            return advance(pick("Studying is important. Good luck with your studies! ", "That's great! Keep learning every day. "));
        }
        if (matches(h, "work", "job", "teacher", "engineer", "doctor", "nurse", "driver", "developer", "business")) {
            return advance(pick("Nice! Hard work pays off. ", "That sounds like an important job. "));
        }
        return advance("I see. ");
    }

    private String onHobby(String h) {
        String phrase = h;
        Matcher m2 = Pattern.compile("\\b(?:i like to|i like|i love to|i love|i enjoy|my hobby is|my hobbies are)\\s+(.+)").matcher(h);
        if (m2.find()) phrase = m2.group(1);
        else tipAr = "جملة كاملة: I like " + trimWords(phrase, 4);
        phrase = trimWords(phrase, 5);
        return advance(pick("You like " + phrase + "? That sounds fun! ", cap(phrase) + ", nice hobby! "));
    }

    private String onFood(String h) {
        Matcher m = Pattern.compile("\\b(?:favorite food is|favourite food is|i like|i love|i eat)\\s+(.+)").matcher(h);
        String food = m.find() ? m.group(1) : h;
        food = trimWords(food, 4);
        return advance(pick(cap(food) + "? Yummy! ", "Oh, " + food + "! I would love to taste it if I could eat. "));
    }

    private String onDay(String h) {
        if (h.split(" ").length >= 6) tipAr = "ممتاز! جملة طويلة وواضحة";
        return advance(pick("That sounds like a good day! ", "Interesting! Thank you for sharing. ", "I see. Sounds nice! "));
    }

    private String onFree(String h) {
        String praise = h.split(" ").length >= 6 ? "Wow, that was a long sentence. Great job! " : pick("Interesting! ", "I see. ", "That's nice. ", "Good answer! ");
        return advance(praise);
    }

    // ---------------- التنقل بين الأسئلة ----------------

    private String retryOrAdvance(String hint) {
        failsOnStep++;
        if (failsOnStep >= 2) return advance("That's okay, let's move on. ");
        return say(hint);
    }

    private String advance(String prefix) {
        failsOnStep = 0;
        Step next;
        switch (step) {
            case NAME: next = Step.FEELING; currentQuestion = "How are you today?"; break;
            case FEELING: next = Step.AGE; currentQuestion = "How old are you?"; break;
            case AGE: next = Step.FROM; currentQuestion = "Where are you from?"; break;
            case FROM: next = Step.OCCUPATION; currentQuestion = "Are you a student, or do you work?"; break;
            case OCCUPATION: next = Step.HOBBY; currentQuestion = "What do you like to do in your free time?"; break;
            case HOBBY: next = Step.FOOD; currentQuestion = "What is your favorite food?"; break;
            case FOOD: next = Step.DAY; currentQuestion = "What did you do today?"; break;
            default:
                next = Step.FREE;
                if (freeQuestions.isEmpty()) {
                    freeQuestions.addAll(Arrays.asList("Tell me something about your day.", "What makes you happy?"));
                }
                currentQuestion = freeQuestions.remove(0);
        }
        step = next;
        return say(prefix + currentQuestion);
    }

    // ---------------- أدوات ----------------

    private String say(String s) { lastSpoken = s.trim(); return lastSpoken; }

    private static String clean(String s) {
        if (s == null) return "";
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9' \\-]", " ").replace('-', ' ').replaceAll("\\s+", " ").trim();
    }

    private static boolean matches(String h, String... keys) {
        String padded = " " + h + " ";
        for (String k : keys) if (padded.contains(" " + k + " ")) return true;
        return false;
    }

    private static boolean isFiller(String w) {
        return Arrays.asList("is", "am", "the", "a", "my", "name", "yes", "no", "hello", "hi", "and").contains(w);
    }

    private static String cap(String s) {
        if (s == null || s.isEmpty()) return "";
        String[] parts = s.split(" ");
        StringBuilder b = new StringBuilder();
        for (String p : parts) {
            if (p.isEmpty()) continue;
            if (b.length() > 0) b.append(' ');
            b.append(Character.toUpperCase(p.charAt(0))).append(p.substring(1));
        }
        return b.toString();
    }

    private static String trimWords(String s, int max) {
        String[] w = s.trim().split(" ");
        if (w.length <= max) return s.trim();
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < max; i++) { if (i > 0) b.append(' '); b.append(w[i]); }
        return b.toString();
    }

    private static String pick(String... a) { return a[RND.nextInt(a.length)]; }

    private static final Map<String, Integer> NUM = new HashMap<>();
    static {
        String[] u = {"zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven",
                "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen"};
        for (int i = 0; i < u.length; i++) NUM.put(u[i], i);
        String[] t = {"twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety"};
        for (int i = 0; i < t.length; i++) NUM.put(t[i], (i + 2) * 10);
    }

    /** يستخرج رقماً من «20» أو «twenty five»؛ -1 إذا لم يجد. */
    static int findNumber(String h) {
        Matcher m = Pattern.compile("\\b(\\d{1,3})\\b").matcher(h);
        if (m.find()) return Integer.parseInt(m.group(1));
        int total = 0;
        boolean any = false;
        for (String tok : h.split(" ")) {
            Integer v = NUM.get(tok);
            if (v != null) { total += v; any = true; }
        }
        return any ? total : -1;
    }
}
