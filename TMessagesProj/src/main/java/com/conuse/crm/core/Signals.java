/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm.core;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure, on-phone text checks (no AI, no network): price/payment questions, refusals, complaints,
 * promises with a day, referrals. English, Hinglish, Hindi, Bangla and Banglish words. The AI
 * can confirm or add to these later, but these run instantly and for free.
 */
public final class Signals {

    public static final int PRICE = 1;
    public static final int PAYMENT = 2;
    public static final int REFUSAL = 4;
    public static final int COMPLAINT = 8;
    public static final int PROMISE = 16;
    public static final int REFERRAL = 32;
    public static final int COURSE = 64;

    public static final class Result {
        public int bits;
        /** Days from the message day the promise is for (0 = today), -1 none. */
        public int promiseDays = -1;
        public String promiseText = "";
        public String referrer = "";

        public boolean has(int bit) {
            return (bits & bit) != 0;
        }
    }

    private static final String[] PRICE_WORDS = {
            "price", "cost", "fee", "fees", "how much", "charges", "charge", "rate", "kitna", "kitne", "kitni",
            "daam", "dam koto", "koto taka", "kot taka", "koto dam", "discount", "offer", "rs", "₹", "rupees", "inr",
            "कितना", "कितने", "कीमत", "फीस", "दाम", "रुपये", "দাম", "কত টাকা", "ফি", "ছাড়", "টাকা"};
    private static final String[] PAYMENT_WORDS = {
            "pay", "payment", "paid", "upi", "gpay", "google pay", "phonepe", "phone pe", "paytm", "qr", "scanner",
            "account number", "bank", "transfer", "bhej diya", "send money", "bkash", "nagad", "razorpay",
            "पेमेंट", "भुगतान", "पैसे भेज", "पेमेंट कर", "পেমেন্ট", "টাকা পাঠা", "বিকাশ", "নগদ"};
    private static final String[] REFUSAL_WORDS = {
            "don't message", "dont message", "do not message", "stop messaging", "stop message", "dont text",
            "don't text", "unsubscribe",
            "leave me alone", "don't disturb", "dont disturb", "block you", "mat bhejo", "message mat", "msg mat",
            "pareshan mat", "message diben na",
            "msg diben na", "मत भेजो", "मैसेज मत", "परेशान मत",
            "মেসেজ দিবেন না", "মেসেজ দেবেন না", "বিরক্ত করবেন না"};
    /** "I don't want it": a no only when the same message does not ask for something else. */
    private static final String[] NO_WORDS = {
            "not interested", "don't want", "dont want", "do not want", "no thanks", "no thank you",
            "nahi chahiye", "nahin chahiye", "nhi chahiye", "interested nahi", "lagbe na", "नहीं चाहिए", "লাগবে না", "আগ্রহী নই"};
    /** Things somebody can turn down and still buy the course. */
    private static final String[] SIDE_THINGS = {
            "demo", "discount", "emi", "certificate", "recording", "recorded", "sample", "trial", "offer", "call", "book", "notes", "hindi", "english",
            "डेमो", "ডেমো"};
    private static final String[] WANT_WORDS = {
            "chahiye", "chaiye", "want", "need", "interested", "send", "bhejo", "bhej do", "de do", "dedo", "lunga", "lungi", "lena hai", "join", "buy",
            "price", "fees", "kitna", "payment", "pay", "course", "lagbe", "चाहिए", "भेजो", "लेना है", "লাগবে", "চাই"};
    private static final Pattern CLAUSE = Pattern.compile("[,.;!?\\n।]+|\\b(?:but|par|lekin|magar|balki|only|sirf|bas|instead)\\b|लेकिन|सिर्फ|কিন্তু|শুধু");
    private static final Pattern NOT_A_NO = Pattern.compile("(?:don't|dont|do not) want (?:to )?(?:miss|lose|loose|wait|be late|delay|waste|skip|any delay)");
    private static final Pattern RUPEES = Pattern.compile("₹|(?<![\\p{L}\\p{N}])rs\\.?\\s*\\d|\\d\\s*rs(?![\\p{L}])");
    private static final String[] COMPLAINT_WORDS = {
            "fraud", "scam", "cheat", "cheated", "cheater", "refund", "worst", "waste of money", "useless",
            "not working", "complaint", "disappointed", "money back", "angry", "pathetic", "rubbish", "liar",
            "bakwas", "dhoka", "dhokha", "paisa wapas", "paise wapas", "chor", "faltu", "bekar",
            "धोखा", "बकवास", "शिकायत", "पैसा वापस", "पैसे वापस", "चोर", "बेकार", "ফ্রড", "প্রতারণা", "প্রতারক",
            "বাজে", "অভিযোগ", "টাকা ফেরত", "চোর", "ঠকিয়ে", "ফালতু"};
    private static final String[] COURSE_WORDS = {
            "course", "class", "batch", "demo", "syllabus", "module", "lecture", "admission", "enroll", "join",
            "कोर्स", "क्लास", "बैच", "কোর্স", "ক্লাস", "ব্যাচ", "ভর্তি"};

    private static final String[][] PROMISE_TIME = {
            // word, days
            {"day after tomorrow", "2"}, {"parso", "2"}, {"परसों", "2"}, {"পরশু", "2"},
            {"tomorrow", "1"}, {"tmrw", "1"}, {"tmr", "1"}, {"kal", "1"}, {"कल", "1"}, {"আগামীকাল", "1"}, {"কাল", "1"},
            {"next week", "7"}, {"agle hafte", "7"}, {"अगले हफ्ते", "7"}, {"আগামী সপ্তাহে", "7"},
            {"tonight", "0"}, {"today", "0"}, {"aaj", "0"}, {"आज", "0"}, {"আজ", "0"}, {"later today", "0"}};
    private static final String[] PROMISE_ACTION = {
            "i'll", "i will", "ill ", "will ", "let you know", "tell you", "send", "pay", "call", "confirm", "inform",
            "unga", "ungi", "denge", "dunga", "dungi", "bataunga", "batata", "bata dunga", "bata dungi", "karunga",
            "karungi", "bhejunga", "bhej dunga", "kar dunga", "de dunga",
            "दूंगा", "दूंगी", "बताऊंगा", "बताऊंगी", "भेजूंगा", "करूंगा", "करूंगी", "दे दूंगा",
            "জানাবো", "জানাব", "দিবো", "দেব", "দিব", "পাঠাবো", "পাঠাব", "করবো", "করব", "বলবো", "বলব", "janabo", "dibo", "pathabo", "korbo"};
    private static final Pattern IN_DAYS = Pattern.compile("\\bin (\\d{1,2}) days?\\b");

    private static final Pattern[] REFERRAL_BEFORE = {
            // "<name> sent me", "<name> ne bheja", ...
            Pattern.compile("(@?[\\p{L}][\\p{L}\\p{N}_.]{1,30}(?: [\\p{L}]{2,20}){0,2}) (?:sent me|referred me|told me about|recommended you|gave me your)"),
            Pattern.compile("(@?[\\p{L}][\\p{L}\\p{N}_.]{1,30}(?: [\\p{L}]{2,20}){0,2}) (?:ne bheja|ne bataya|ne refer|ne number diya|ne aapka)"),
            Pattern.compile("(@?[\\p{L}][\\p{L}\\p{N}_.]{1,30}(?: [\\p{L}]{2,20}){0,2}) (?:ने भेजा|ने बताया|ने रेफर)"),
            Pattern.compile("(@?[\\p{L}][\\p{L}\\p{N}_.]{1,30}(?: [\\p{L}]{2,20}){0,2}) (?:পাঠিয়েছে|পাঠিয়েছেন|বলেছে|বলেছেন|রেফার করেছে)")};
    private static final Pattern[] REFERRAL_AFTER = {
            Pattern.compile("(?:referred by|reference from|reference of|referral from|ref by|via) (@?[\\p{L}][\\p{L}\\p{N}_.]{1,30}(?: [\\p{L}]{2,20}){0,1})")};
    private static final String[] NOT_NAMES = {"i", "he", "she", "they", "you", "someone", "somebody", "my friend", "friend",
            "mere dost", "dost", "mera dost", "a friend", "it", "this", "that", "who", "and", "the", "please", "sir", "maam"};

    private Signals() {
    }

    static boolean containsWord(String lower, String word) {
        int from = 0;
        while (true) {
            int i = lower.indexOf(word, from);
            if (i < 0) {
                return false;
            }
            boolean startOk = i == 0 || !Character.isLetterOrDigit(lower.charAt(i - 1));
            int end = i + word.length();
            boolean endOk = end >= lower.length() || !Character.isLetterOrDigit(lower.charAt(end)) || !isAscii(word);
            // non-Latin scripts attach suffixes freely, so only the start is checked there
            if (startOk && endOk) {
                return true;
            }
            from = i + 1;
        }
    }

    private static boolean isAscii(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) > 127) {
                return false;
            }
        }
        return true;
    }

    private static boolean any(String lower, String[] words) {
        for (String w : words) {
            if (containsWord(lower, w)) {
                return true;
            }
        }
        return false;
    }

    /** "Demo nahi chahiye, full course chahiye" and "I don't want to miss this course" are no refusals. */
    private static boolean saysNo(String lower) {
        if (!any(lower, NO_WORDS)) {
            return false;
        }
        String rest = NOT_A_NO.matcher(lower).replaceAll(" ");
        boolean no = false;
        for (String clause : CLAUSE.split(rest)) {
            if (any(clause, NO_WORDS)) {
                no |= !any(clause, SIDE_THINGS);
            } else if (any(clause, WANT_WORDS)) {
                return false; // asks for something in the same message
            }
        }
        return no;
    }

    /** {@code fromMe} = the owner wrote it (promises only; refusals/complaints only count from the customer). */
    public static Result scan(String text, boolean fromMe) {
        Result r = new Result();
        if (text == null || text.trim().isEmpty()) {
            return r;
        }
        String lower = text.toLowerCase(Locale.ROOT).replace('’', '\'');
        if (!fromMe) {
            if (any(lower, PRICE_WORDS) || RUPEES.matcher(lower).find()) {
                r.bits |= PRICE;
            }
            if (any(lower, PAYMENT_WORDS)) {
                r.bits |= PAYMENT;
            }
            if (any(lower, REFUSAL_WORDS) || saysNo(lower)) {
                r.bits |= REFUSAL;
            }
            if (any(lower, COMPLAINT_WORDS)) {
                r.bits |= COMPLAINT;
            }
            if (any(lower, COURSE_WORDS)) {
                r.bits |= COURSE;
            }
            String ref = referrer(text);
            if (!ref.isEmpty()) {
                r.bits |= REFERRAL;
                r.referrer = ref;
            }
        }
        int days = promiseDays(lower);
        if (days >= 0 && any(lower, PROMISE_ACTION)) {
            r.bits |= PROMISE;
            r.promiseDays = days;
            String t = text.trim().replace('\n', ' ');
            r.promiseText = t.length() > 140 ? t.substring(0, 140) + "…" : t;
        }
        return r;
    }

    static int promiseDays(String lower) {
        Matcher m = IN_DAYS.matcher(lower);
        if (m.find()) {
            try {
                return Math.min(60, Integer.parseInt(m.group(1)));
            } catch (NumberFormatException ignore) {
            }
        }
        for (String[] p : PROMISE_TIME) {
            if (containsWord(lower, p[0])) {
                return Integer.parseInt(p[1]);
            }
        }
        return -1;
    }

    /** Name of whoever sent this person, or "". */
    public static String referrer(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        for (Pattern p : REFERRAL_BEFORE) {
            Matcher m = p.matcher(lower);
            if (m.find()) {
                String name = clean(text.substring(m.start(1), m.end(1)));
                if (!name.isEmpty()) {
                    return name;
                }
            }
        }
        for (Pattern p : REFERRAL_AFTER) {
            Matcher m = p.matcher(lower);
            if (m.find()) {
                String name = clean(text.substring(m.start(1), m.end(1)));
                if (!name.isEmpty()) {
                    return name;
                }
            }
        }
        return "";
    }

    private static final String[] GREETINGS = {"hi", "hii", "hiii", "hello", "helo", "hey", "namaste", "namaskar", "namaskaar", "salam",
            "assalamualaikum", "dear", "sir", "ok", "okay", "yes", "haan", "ha", "ji", "good", "morning", "evening", "नमस्ते", "हेलो", "নমস্কার", "হ্যালো"};

    private static String clean(String raw) {
        String n = raw.trim();
        // drop greetings in front ("Hi Rahul sent me" -> "Rahul")
        boolean dropped = true;
        while (dropped) {
            dropped = false;
            String low = n.toLowerCase(Locale.ROOT);
            for (String g : GREETINGS) {
                if (low.startsWith(g + " ")) {
                    n = n.substring(g.length()).trim();
                    dropped = true;
                    break;
                }
            }
        }
        // keep only the last 1-2 words before the verb ("hi, Rahul ji sent me" -> "Rahul ji")
        String[] parts = n.split("\\s+");
        if (parts.length > 2) {
            n = parts[parts.length - 2] + " " + parts[parts.length - 1];
        }
        String l = n.toLowerCase(Locale.ROOT);
        for (String bad : NOT_NAMES) {
            if (l.equals(bad) || l.endsWith(" " + bad) && bad.length() > 3) {
                return "";
            }
        }
        if (l.startsWith("my ") || l.startsWith("a ") || l.startsWith("your ")) {
            return "";
        }
        return n;
    }
}
