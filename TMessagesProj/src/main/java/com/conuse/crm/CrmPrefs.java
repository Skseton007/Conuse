/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm;

import android.content.Context;
import android.content.SharedPreferences;

import com.conuse.crm.core.CrmTime;
import com.conuse.crm.core.Pacing;
import com.conuse.crm.core.ReminderPlan;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BuildVars;

import java.util.HashSet;
import java.util.Set;

/** CRM settings, prefs {@code conuse_crm} (in the Conuse backup). The data itself is in {@link CrmDb}. */
public final class CrmPrefs {

    public static final String NAME = "conuse_crm";

    public static final String DEF_REMINDER = "Just checking in — did you get a chance to look at the course? Reply anytime if you have a question.";
    public static final String DEF_GREETING = "Namaste {name} ji,";
    public static final String DEF_WELCOME = "Namaste {name} ji 🙏 Thank you for your message! Tell me which course you want.";
    public static final String DEF_BUSY = "Thank you for your message! I'll reply shortly.";

    private CrmPrefs() {
    }

    public static SharedPreferences p() {
        return ApplicationLoader.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    // --- master + accounts ---

    public static boolean enabled() {
        return p().getBoolean("enabled", false);
    }

    public static void setEnabled(boolean on) {
        SharedPreferences.Editor e = p().edit().putBoolean("enabled", on);
        if (on && p().getLong("enabled_ts", 0) == 0) {
            e.putLong("enabled_ts", System.currentTimeMillis());
        }
        e.apply();
    }

    /** Telegram user ids of the accounts the CRM covers. */
    public static Set<String> accounts() {
        return new HashSet<>(p().getStringSet("accounts", new HashSet<>()));
    }

    public static void setAccounts(Set<String> ids) {
        p().edit().putStringSet("accounts", new HashSet<>(ids)).apply();
    }

    // --- reminders ---

    public static boolean remindersOn() {
        return p().getBoolean("rem_on", false);
    }

    /** Switching reminders on sets the start: only conversations the owner writes in after it get reminders. */
    public static void setRemindersOn(boolean on) {
        SharedPreferences.Editor e = p().edit().putBoolean("rem_on", on);
        if (on && (!p().getBoolean("rem_on", false) || p().getLong("rem_start", 0) == 0)) { // every off→on: "from now on"
            e.putLong("rem_start", System.currentTimeMillis());
        }
        e.apply();
    }

    public static long remindersStart() {
        return p().getLong("rem_start", 0);
    }

    public static int[] reminderOffsets() {
        return ReminderPlan.parse(p().getString("rem_days", "2, 7, 15"));
    }

    /** Unit of the offsets: a day, or a minute in debug "fast test" mode. */
    public static long reminderUnitMs() {
        return BuildVars.DEBUG_VERSION && p().getBoolean("test_fast", false) ? CrmTime.MIN : CrmTime.DAY;
    }

    public static boolean useAiText() {
        return "ai".equals(p().getString("rem_mode", "fixed"));
    }

    public static String reminderText() {
        return p().getString("rem_text", DEF_REMINDER);
    }

    public static String greeting() {
        return p().getString("greeting", DEF_GREETING);
    }

    // --- safety ---

    public static Pacing.Rules rules() {
        Pacing.Rules r = new Pacing.Rules();
        SharedPreferences s = p();
        r.windowStartMin = s.getInt("win_start", 9 * 60);
        r.windowEndMin = s.getInt("win_end", 21 * 60);
        r.dailyLimit = s.getInt("daily_limit", 40);
        r.minGapMs = s.getInt("gap_min", 3) * CrmTime.MIN;
        if (BuildVars.DEBUG_VERSION && s.getBoolean("test_fast", false)) {
            r.minGapMs = Math.min(r.minGapMs, 20_000);
            r.jitterMs = 5_000;
        }
        return r;
    }

    /** Sending stopped by a Telegram limit (flood wait / spam limit); the owner resumes it. */
    public static String pausedReason() {
        return p().getString("paused", "");
    }

    public static void setPaused(String reason) {
        setPaused(reason, 0);
    }

    /** @param until when sending resumes by itself (Telegram's flood wait is over), 0 = only by hand */
    public static void setPaused(String reason, long until) {
        p().edit().putString("paused", reason == null ? "" : reason).putLong("paused_at", System.currentTimeMillis())
                .putLong("paused_until", reason == null || reason.isEmpty() ? 0 : until).apply();
    }

    /** When a flood-wait pause ends by itself (0 = pause until the owner resumes). */
    public static long pausedUntil() {
        return p().getLong("paused_until", 0);
    }

    /** Checks in a row that got no answer at all (phone offline), and until when everyone waits. */
    public static int netFailures() {
        return p().getInt("net_fail", 0);
    }

    public static long netWaitUntil() {
        return p().getLong("net_until", 0);
    }

    public static void setNetWait(int failures, long until) {
        p().edit().putInt("net_fail", failures).putLong("net_until", until).apply();
    }

    /** Test builds: speeds up the retry waits in fast test mode. */
    public static double retryScale() {
        return testFast() ? 0.1 : 1.0;
    }

    // --- automatic messages ---

    public static boolean welcomeOn() {
        return p().getBoolean("welcome_on", true);
    }

    public static String welcomeText() {
        return p().getString("welcome_text", DEF_WELCOME);
    }

    public static boolean busyOn() {
        return p().getBoolean("busy_on", false);
    }

    public static String busyText() {
        return p().getString("busy_text", DEF_BUSY);
    }

    /** Welcome text with its formatting (RichText markup); the old plain text if never formatted. */
    public static String welcomeRich() {
        String r = p().getString("welcome_rich", null);
        return r != null && !r.trim().isEmpty() ? r : com.conuse.crm.core.RichText.escape(welcomeText());
    }

    public static String busyRich() {
        String r = p().getString("busy_rich", null);
        return r != null && !r.trim().isEmpty() ? r : com.conuse.crm.core.RichText.escape(busyText());
    }

    /**
     * Saves an automatic message ("welcome" or "busy"): the markup and its plain text (shown in
     * lists). Empty = back to the default text.
     */
    public static void putRich(String which, String markup) {
        String m = markup == null ? "" : com.conuse.crm.core.RichText.trim(markup);
        SharedPreferences.Editor e = p().edit();
        if (com.conuse.crm.core.RichText.plain(m).trim().isEmpty()) {
            e.remove(which + "_rich").remove(which + "_text");
        } else {
            e.putString(which + "_rich", m).putString(which + "_text", com.conuse.crm.core.RichText.plain(m));
        }
        e.apply();
    }

    public static int busyStart() {
        return p().getInt("busy_start", 21 * 60);
    }

    public static int busyEnd() {
        return p().getInt("busy_end", 9 * 60);
    }

    // --- extras ---

    public static boolean aiTagging() {
        return p().getBoolean("ai_tags", false);
    }

    public static boolean earningsOn() {
        return p().getBoolean("earnings_on", true);
    }

    public static boolean aiSummary() {
        return p().getBoolean("ai_summary", false); // AI features off by default (consent rules)
    }

    public static boolean testFast() {
        return BuildVars.DEBUG_VERSION && p().getBoolean("test_fast", false);
    }

    public static void put(String key, Object value) {
        SharedPreferences.Editor e = p().edit();
        if (value instanceof Boolean) {
            e.putBoolean(key, (Boolean) value);
        } else if (value instanceof Integer) {
            e.putInt(key, (Integer) value);
        } else if (value instanceof Long) {
            e.putLong(key, (Long) value);
        } else {
            e.putString(key, value == null ? "" : value.toString());
        }
        e.apply();
    }
}
