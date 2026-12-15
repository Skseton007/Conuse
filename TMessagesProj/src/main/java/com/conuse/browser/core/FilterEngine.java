/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Ad and tracker blocker for the standard filter-list format (EasyList / EasyPrivacy, Adblock Plus
 * syntax). Supported: {@code ||domain^} rules (hash lookup), other URL patterns with {@code * ^ |}
 * (indexed by a literal token, like uBlock Origin does), {@code @@} exceptions, the options
 * {@code third-party}, {@code ~third-party}, {@code domain=}, page exceptions
 * ({@code $document}, {@code $elemhide}, {@code $generichide}), and element hiding
 * ({@code ##selector}, {@code example.com##selector}). Rules this engine can't honour exactly
 * (scriptlets, redirects, $csp, procedural selectors…) are skipped. Pure Java, unit-tested.
 */
public final class FilterEngine {

    private static final class Rule {
        String pattern;
        boolean hostAnchor;
        boolean startAnchor;
        boolean endAnchor;
        int thirdParty; // 0 any, 1 only third-party, -1 only first-party
        String[] includeDomains;
        String[] excludeDomains;
    }

    private static final Set<String> SKIP_OPTIONS = new HashSet<>(Arrays.asList(
            "popup", "csp", "redirect", "redirect-rule", "removeparam", "rewrite", "replace", "header", "permissions",
            "badfilter", "empty", "mp4", "cookie", "urltransform", "uritransform", "method", "to", "denyallow"));
    private static final Set<String> TWO_PART_SUFFIXES = new HashSet<>(Arrays.asList(
            "co.uk", "org.uk", "ac.uk", "gov.uk", "co.in", "net.in", "org.in", "gov.in", "ac.in", "co.jp", "com.au",
            "net.au", "org.au", "com.br", "com.cn", "com.tr", "com.mx", "co.za", "com.sg", "com.pk", "co.id", "co.kr"));
    private static final String[] BAD_SELECTOR_PARTS = {":has-text", ":-abp", ":xpath", ":upward", ":remove", ":style",
            ":matches-css", ":min-text-length", ":watch-attr", ":others", ":matches-path", ":matches-attr", ":contains"};

    private final HashSet<String> blockedHosts = new HashSet<>();
    private final HashSet<String> allowedHosts = new HashSet<>();
    private final HashMap<String, List<Rule>> blockByToken = new HashMap<>();
    private final List<Rule> blockNoToken = new ArrayList<>();
    private final HashMap<String, List<Rule>> allowByToken = new HashMap<>();
    private final List<Rule> allowNoToken = new ArrayList<>();
    private final HashSet<String> pageAllowed = new HashSet<>();
    private final HashSet<String> noCosmetic = new HashSet<>();
    private final HashSet<String> noGenericCosmetic = new HashSet<>();
    private final List<String> genericSelectors = new ArrayList<>();
    private final HashSet<String> genericExceptions = new HashSet<>();
    private final HashMap<String, List<String>> domainSelectors = new HashMap<>();
    private final HashMap<String, Set<String>> domainExceptions = new HashMap<>();
    private final HashMap<String, Set<String>> cosmeticExcludes = new HashMap<>();
    private int networkRules;

    /** Max generic hiding selectors (keeps the injected CSS small enough for phones). */
    public static final int MAX_GENERIC_SELECTORS = 6000;

    public int networkRuleCount() {
        return networkRules + blockedHosts.size();
    }

    public int cosmeticRuleCount() {
        int n = genericSelectors.size();
        for (List<String> l : domainSelectors.values()) {
            n += l.size();
        }
        return n;
    }

    /** Adds every line of a filter list. */
    public void addList(String text) {
        if (text == null) {
            return;
        }
        int start = 0;
        int len = text.length();
        while (start < len) {
            int end = text.indexOf('\n', start);
            if (end < 0) {
                end = len;
            }
            addRule(text.substring(start, end));
            start = end + 1;
        }
    }

    public void addRule(String raw) {
        String line = raw.trim();
        if (line.isEmpty() || line.startsWith("!") || line.startsWith("[")) {
            return;
        }
        int hide = line.indexOf("##");
        int hideEx = line.indexOf("#@#");
        if (line.contains("#?#") || line.contains("#$#") || line.contains("#%#") || line.contains("##+js") || line.contains("##^")) {
            return;
        }
        if (hideEx >= 0) {
            String sel = line.substring(hideEx + 3).trim();
            if (!sel.isEmpty()) {
                if (hideEx == 0) {
                    genericExceptions.add(sel);
                } else {
                    for (String d : line.substring(0, hideEx).split(",")) {
                        d = d.trim().toLowerCase(Locale.ROOT);
                        if (!d.isEmpty() && !d.startsWith("~")) {
                            Set<String> ex = domainExceptions.get(d);
                            if (ex == null) {
                                ex = new HashSet<>();
                                domainExceptions.put(d, ex);
                            }
                            ex.add(sel);
                        }
                    }
                }
            }
            return;
        }
        if (hide >= 0) {
            addCosmetic(line.substring(0, hide), line.substring(hide + 2).trim());
            return;
        }
        boolean exception = line.startsWith("@@");
        if (exception) {
            line = line.substring(2);
        }
        String options = null;
        int dollar = line.lastIndexOf('$');
        if (dollar >= 0 && dollar < line.length() - 1 && isOptionsSuffix(line.substring(dollar + 1))) {
            options = line.substring(dollar + 1).toLowerCase(Locale.ROOT);
            line = line.substring(0, dollar);
        }
        Rule r = new Rule();
        boolean docLevel = false;
        boolean elemHide = false;
        boolean genericHide = false;
        if (options != null) {
            for (String opt : options.split(",")) {
                String o = opt.trim();
                if (o.isEmpty()) {
                    continue;
                }
                String name = o.contains("=") ? o.substring(0, o.indexOf('=')) : o;
                if (SKIP_OPTIONS.contains(name.startsWith("~") ? name.substring(1) : name)) {
                    return;
                }
                switch (name) {
                    case "third-party":
                    case "3p":
                        r.thirdParty = 1;
                        break;
                    case "~third-party":
                    case "1p":
                    case "first-party":
                        r.thirdParty = -1;
                        break;
                    case "domain":
                    case "from": {
                        List<String> inc = new ArrayList<>();
                        List<String> exc = new ArrayList<>();
                        for (String d : o.substring(o.indexOf('=') + 1).split("\\|")) {
                            if (d.startsWith("~")) {
                                exc.add(d.substring(1));
                            } else if (!d.isEmpty()) {
                                inc.add(d);
                            }
                        }
                        r.includeDomains = inc.isEmpty() ? null : inc.toArray(new String[0]);
                        r.excludeDomains = exc.isEmpty() ? null : exc.toArray(new String[0]);
                        break;
                    }
                    case "document":
                    case "doc":
                        docLevel = true;
                        break;
                    case "elemhide":
                    case "ehide":
                        elemHide = true;
                        break;
                    case "generichide":
                    case "ghide":
                        genericHide = true;
                        break;
                    default:
                        break; // resource types and others: treated as "any request"
                }
            }
        }
        String p = line.toLowerCase(Locale.ROOT);
        if (p.startsWith("||")) {
            r.hostAnchor = true;
            p = p.substring(2);
        } else if (p.startsWith("|")) {
            r.startAnchor = true;
            p = p.substring(1);
        }
        if (p.endsWith("|")) {
            r.endAnchor = true;
            p = p.substring(0, p.length() - 1);
        }
        if (p.startsWith("/") && p.endsWith("/") && p.length() > 2) {
            return; // regex rules are not supported
        }
        if (exception && (docLevel || elemHide || genericHide)) {
            String host = simpleHost(p);
            if (r.hostAnchor && host != null) {
                if (docLevel) {
                    pageAllowed.add(host);
                }
                if (elemHide) {
                    noCosmetic.add(host);
                }
                if (genericHide) {
                    noGenericCosmetic.add(host);
                }
            }
            return;
        }
        if (docLevel) {
            return; // blocking whole pages is out of scope
        }
        if (p.isEmpty() || p.equals("*")) {
            return;
        }
        // the common case: ||example.com^ with no options
        String host = simpleHost(p);
        if (r.hostAnchor && host != null && r.thirdParty == 0 && r.includeDomains == null && r.excludeDomains == null) {
            (exception ? allowedHosts : blockedHosts).add(host);
            return;
        }
        r.pattern = p;
        networkRules++;
        String token = token(r);
        if (token == null) {
            (exception ? allowNoToken : blockNoToken).add(r);
        } else {
            HashMap<String, List<Rule>> map = exception ? allowByToken : blockByToken;
            List<Rule> list = map.get(token);
            if (list == null) {
                list = new ArrayList<>(2);
                map.put(token, list);
            }
            list.add(r);
        }
    }

    /** True when the text after '$' begins with an option name rather than a URL path. */
    private static boolean isOptionsSuffix(String afterDollar) {
        int comma = afterDollar.indexOf(',');
        String first = comma >= 0 ? afterDollar.substring(0, comma) : afterDollar;
        int eq = first.indexOf('=');
        String name = (eq >= 0 ? first.substring(0, eq) : first).trim();
        return !name.isEmpty() && !name.contains("/");
    }

    /** "example.com^" or "example.com" (domain only) → "example.com", else null. */
    private static String simpleHost(String p) {
        String h = p.endsWith("^") ? p.substring(0, p.length() - 1) : p;
        if (h.isEmpty() || !h.matches("[a-z0-9.-]+") || !h.contains(".")) {
            return null;
        }
        return h;
    }

    private static boolean isTokenChar(char c) {
        return (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '%';
    }

    /** The longest literal run that is a whole token in every URL the rule matches. */
    static String token(Rule r) {
        String p = r.pattern;
        String best = null;
        int i = 0;
        while (i < p.length()) {
            if (!isTokenChar(p.charAt(i))) {
                i++;
                continue;
            }
            int s = i;
            while (i < p.length() && isTokenChar(p.charAt(i))) {
                i++;
            }
            boolean leftOk = s > 0 ? p.charAt(s - 1) != '*' : (r.hostAnchor || r.startAnchor);
            boolean rightOk = i < p.length() ? p.charAt(i) != '*' : r.endAnchor;
            if (leftOk && rightOk && i - s >= 3 && (best == null || i - s > best.length())) {
                best = p.substring(s, i);
            }
        }
        return best;
    }

    private void addCosmetic(String domains, String selector) {
        if (selector.isEmpty()) {
            return;
        }
        for (String bad : BAD_SELECTOR_PARTS) {
            if (selector.contains(bad)) {
                return;
            }
        }
        if (domains.trim().isEmpty()) {
            if (genericSelectors.size() < MAX_GENERIC_SELECTORS) {
                genericSelectors.add(selector);
            }
            return;
        }
        for (String d : domains.split(",")) {
            d = d.trim().toLowerCase(Locale.ROOT);
            if (d.isEmpty()) {
                continue;
            }
            if (d.startsWith("~")) {
                String ex = d.substring(1).trim();
                if (!ex.isEmpty()) {
                    Set<String> set = cosmeticExcludes.get(selector);
                    if (set == null) {
                        set = new HashSet<>();
                        cosmeticExcludes.put(selector, set);
                    }
                    set.add(ex);
                }
                continue;
            }
            List<String> list = domainSelectors.get(d);
            if (list == null) {
                list = new ArrayList<>();
                domainSelectors.put(d, list);
            }
            list.add(selector);
        }
    }

    /** Registrable domain, roughly: last two labels (three for co.uk-style endings). */
    static String site(String host) {
        if (host == null || host.isEmpty()) {
            return "";
        }
        String[] parts = host.split("\\.");
        if (parts.length <= 2) {
            return host;
        }
        String lastTwo = parts[parts.length - 2] + "." + parts[parts.length - 1];
        if (TWO_PART_SUFFIXES.contains(lastTwo)) {
            return parts[parts.length - 3] + "." + lastTwo;
        }
        return lastTwo;
    }

    private static boolean hostIn(String host, Set<String> set) {
        String h = host;
        while (true) {
            if (set.contains(h)) {
                return true;
            }
            int dot = h.indexOf('.');
            if (dot < 0) {
                return false;
            }
            h = h.substring(dot + 1);
        }
    }

    /** True when the whole page is on an exception list (no blocking at all). */
    public boolean isPageAllowed(String pageUrl) {
        return hostIn(UrlInput.host(pageUrl), pageAllowed);
    }

    /** Should this request (made by the page at pageUrl) be blocked? */
    public boolean shouldBlock(String url, String pageUrl) {
        if (url == null) {
            return false;
        }
        String lower = url.toLowerCase(Locale.ROOT);
        if (!(lower.startsWith("http://") || lower.startsWith("https://"))) {
            return false;
        }
        String host = UrlInput.host(lower);
        String pageHost = UrlInput.host(pageUrl);
        if (!pageHost.isEmpty() && hostIn(pageHost, pageAllowed)) {
            return false;
        }
        boolean thirdParty = !pageHost.isEmpty() && !site(host).equals(site(pageHost));
        boolean blocked = hostIn(host, blockedHosts) || matchAny(lower, host, pageHost, thirdParty, blockByToken, blockNoToken);
        if (!blocked) {
            return false;
        }
        return !(hostIn(host, allowedHosts) || matchAny(lower, host, pageHost, thirdParty, allowByToken, allowNoToken));
    }

    private static boolean matchAny(String url, String host, String pageHost, boolean thirdParty,
                                    Map<String, List<Rule>> byToken, List<Rule> noToken) {
        int i = 0;
        int n = url.length();
        while (i < n) {
            if (!isTokenChar(url.charAt(i))) {
                i++;
                continue;
            }
            int s = i;
            while (i < n && isTokenChar(url.charAt(i))) {
                i++;
            }
            List<Rule> rules = byToken.get(url.substring(s, i));
            if (rules != null) {
                for (Rule r : rules) {
                    if (matches(r, url, host, pageHost, thirdParty)) {
                        return true;
                    }
                }
            }
        }
        for (Rule r : noToken) {
            if (matches(r, url, host, pageHost, thirdParty)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matches(Rule r, String url, String host, String pageHost, boolean thirdParty) {
        if (r.thirdParty == 1 && !thirdParty) {
            return false;
        }
        if (r.thirdParty == -1 && thirdParty) {
            return false;
        }
        if (r.includeDomains != null) {
            boolean ok = false;
            for (String d : r.includeDomains) {
                if (UrlInput.isOrUnder(pageHost, d)) {
                    ok = true;
                    break;
                }
            }
            if (!ok) {
                return false;
            }
        }
        if (r.excludeDomains != null) {
            for (String d : r.excludeDomains) {
                if (UrlInput.isOrUnder(pageHost, d)) {
                    return false;
                }
            }
        }
        if (r.hostAnchor) {
            // the pattern must start at the beginning of the host or one of its labels
            int authStart = url.indexOf("://") + 3;
            int slash = url.indexOf('/', authStart);
            int query = url.indexOf('?', authStart);
            int authEnd = slash >= 0 ? (query >= 0 ? Math.min(slash, query) : slash) : (query >= 0 ? query : url.length());
            int at = url.lastIndexOf('@', authEnd - 1);
            int hostStart = at >= authStart ? at + 1 : authStart;
            int pos = hostStart;
            int hostEnd = hostStart + host.length();
            while (pos <= hostEnd) {
                if (glob(r.pattern, 0, url, pos, r.endAnchor)) {
                    return true;
                }
                int dot = url.indexOf('.', pos);
                if (dot < 0 || dot >= hostEnd) {
                    return false;
                }
                pos = dot + 1;
            }
            return false;
        }
        if (r.startAnchor) {
            return glob(r.pattern, 0, url, 0, r.endAnchor);
        }
        for (int s = 0; s <= url.length(); s++) {
            if (glob(r.pattern, 0, url, s, r.endAnchor)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isSeparator(char c) {
        return !(Character.isLetterOrDigit(c) || c == '_' || c == '-' || c == '.' || c == '%');
    }

    /** Matches pattern[pi..] at url[ui..]: '*' = anything, '^' = separator or end. Iterative O(P*U). */
    static boolean glob(String p, int pi, String u, int ui, boolean endAnchor) {
        int starPi = -1;
        int starUi = -1;
        int pLen = p.length();
        int uLen = u.length();
        while (true) {
            if (pi < pLen) {
                char c = p.charAt(pi);
                if (c == '*') {
                    while (pi < pLen && p.charAt(pi) == '*') {
                        pi++;
                    }
                    if (pi == pLen) {
                        return true;
                    }
                    starPi = pi;
                    starUi = ui;
                    continue;
                }
                if (c == '^') {
                    if (ui == uLen) {
                        pi++;
                        continue;
                    }
                    if (isSeparator(u.charAt(ui))) {
                        pi++;
                        ui++;
                        continue;
                    }
                } else if (ui < uLen && u.charAt(ui) == c) {
                    pi++;
                    ui++;
                    continue;
                }
            } else if (!endAnchor || ui == uLen) {
                return true;
            }
            if (starPi >= 0 && starUi < uLen) {
                starUi++;
                pi = starPi;
                ui = starUi;
            } else {
                return false;
            }
        }
    }

    /** CSS that hides ads on this page (empty when hiding is off for it). */
    public String cssFor(String pageUrl) {
        String host = UrlInput.host(pageUrl);
        if (host.isEmpty() || hostIn(host, pageAllowed) || hostIn(host, noCosmetic)) {
            return "";
        }
        Set<String> exempted = new HashSet<>(genericExceptions);
        List<String> domainMatched = new ArrayList<>();
        String h = host;
        while (true) {
            Set<String> dex = domainExceptions.get(h);
            if (dex != null) {
                exempted.addAll(dex);
            }
            List<String> l = domainSelectors.get(h);
            if (l != null) {
                for (String sel : l) {
                    Set<String> exc = cosmeticExcludes.get(sel);
                    if (exc == null || !hostIn(host, exc)) {
                        domainMatched.add(sel);
                    }
                }
            }
            int dot = h.indexOf('.');
            if (dot < 0) {
                break;
            }
            h = h.substring(dot + 1);
        }
        List<String> sels = new ArrayList<>();
        if (!hostIn(host, noGenericCosmetic)) {
            for (String s : genericSelectors) {
                if (!exempted.contains(s)) {
                    sels.add(s);
                }
            }
        }
        for (String s : domainMatched) {
            if (!exempted.contains(s)) {
                sels.add(s);
            }
        }
        if (sels.isEmpty()) {
            return "";
        }
        // groups of 40, so one selector this browser doesn't know only spoils its own group
        StringBuilder css = new StringBuilder();
        for (int i = 0; i < sels.size(); i += 40) {
            List<String> group = sels.subList(i, Math.min(sels.size(), i + 40));
            css.append(String.join(",", group)).append("{display:none!important}\n");
        }
        return css.toString();
    }
}
