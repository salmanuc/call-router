package com.kg4bhr.callrouter;

import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Pure-Java routing rules (no Android imports) so it can be unit tested anywhere.
 *
 * Order of evaluation:
 *   0. Force prefixes (** Google Voice, *0 SIM) + number -> that line, prefix removed. Each rule below can be
 *      exempted from ** (see Rule); ** never sends 911 or 112 to Google Voice
 *   1. Service codes (* or #), letters, N11 and 988 -> pass through untouched
 *   2. Any number of 3 digits or fewer -> pass through untouched
 *   3. International (+ other than +1, or 011...) -> Google Voice if that switch is on, else international line
 *   4. Anything that isn't a full 10-digit NANP number -> pass through untouched
 *   5. Per-contact overrides
 *   6. Google Voice area codes
 *   7. Cell area codes
 *   8. Default line
 */
public final class RouteEngine {

    public enum Line { PASSTHROUGH, CELL, GOOGLE_VOICE }

    /** The routing rules the Google Voice force prefix can be allowed to override. */
    public enum Rule {
        SPECIAL("N11 and 988 numbers"),
        SHORT("Short numbers (3 digits or fewer)"),
        INTERNATIONAL("International rule"),
        NON_US("Non-US number restriction"),
        CONTACT("Contact overrides"),
        GV_AREA("Google Voice area codes"),
        CELL_AREA("SIM area codes"),
        DEFAULT("Default line");

        public final String title;
        Rule(String title) { this.title = title; }
    }

    public static final class Config {
        /** Rules that the Google Voice force prefix beats. All on by default. */
        public final Set<Rule> prefixOverrides = EnumSet.allOf(Rule.class);
        /** Send unprefixed international calls to Google Voice. */
        public boolean internationalToGv = false;
        public final Set<String> gvAreaCodes = new HashSet<>();
        public final Set<String> cellAreaCodes = new HashSet<>();
        /** key = 10-digit number, value = CELL or GOOGLE_VOICE */
        public final Map<String, Line> overrides = new HashMap<>();
        public Line defaultLine = Line.CELL;
        public Line internationalLine = Line.CELL;
        /** Dial these in front of a number to force a line for that one call. */
        public String forceGoogleVoice = "**";
        public String forceCell = "*0";

        public Config areaCodes(Set<String> target, String text) {
            target.clear();
            for (String t : text.split("[^0-9]+")) if (t.length() == 3) target.add(t);
            return this;
        }
    }

    public static final class Decision {
        public final Line line;
        /** Number to hand to the chosen line (unchanged for CELL / PASSTHROUGH). */
        public final String dial;
        public final String reason;
        /** A prefixed 911/112: never placed automatically through any app. */
        public boolean emergency;
        /** Which overridable rule made this decision (null = service code and the like). */
        Rule rule;

        Decision(Line line, String dial, String reason) {
            this.line = line;
            this.dial = dial;
            this.reason = reason;
        }

        @Override public String toString() {
            return label(line) + " → " + dial + "  (" + reason + ")";
        }
    }

    public static String label(Line l) {
        switch (l) {
            case CELL: return "SIM";
            case GOOGLE_VOICE: return "Google Voice";
            default: return "Unchanged";
        }
    }

    private static final Pattern PROTECTED = Pattern.compile("[2-9]11|988");

    private RouteEngine() {}

    public static Decision route(String raw, Config c) {
        if (raw == null) raw = "";
        String s = raw.trim();

        Decision forced = forced(s, c);
        if (forced != null) return forced;
        return normal(s, c);
    }

    /** The routing rules without any force prefix. */
    private static Decision normal(String s, Config c) {
        // Service codes, vanity letters, anything odd: leave it alone.
        if (s.indexOf('*') >= 0 || s.indexOf('#') >= 0 || s.indexOf(',') >= 0 || s.indexOf(';') >= 0) {
            return new Decision(Line.PASSTHROUGH, s, "service code");
        }
        boolean plus = s.startsWith("+");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch >= '0' && ch <= '9') sb.append(ch);
            else if (Character.isLetter(ch)) return new Decision(Line.PASSTHROUGH, s, "contains letters");
            // spaces, dashes, dots, parentheses, slashes, the leading + are formatting
        }
        String d = sb.toString();
        if (d.isEmpty()) return new Decision(Line.PASSTHROUGH, s, "no digits");
        // N11 (211-911) and 988 are never routed or prefixed, whatever the patterns say.
        if (!plus && PROTECTED.matcher(d).matches()) return tag(Rule.SPECIAL, new Decision(Line.PASSTHROUGH, s, "emergency/service code"));

        if (!plus && d.length() <= 3) return tag(Rule.SHORT, new Decision(Line.PASSTHROUGH, s, "short code"));

        // Normalize to 10-digit NANP.
        String ten = null;
        if (plus) {
            if (d.length() == 11 && d.startsWith("1")) ten = d.substring(1);
            else return tag(Rule.INTERNATIONAL, international(c, s, "international number"));
        } else if (d.startsWith("011")) {
            return tag(Rule.INTERNATIONAL, international(c, s, "international number"));
        } else if (d.length() == 11 && d.startsWith("1")) {
            ten = d.substring(1);
        } else if (d.length() == 10) {
            ten = d;
        }
        if (ten == null || ten.charAt(0) < '2' || ten.charAt(3) < '2') {
            return tag(Rule.NON_US, new Decision(Line.PASSTHROUGH, s, "not a full US number"));
        }

        Line o = c.overrides.get(ten);
        if (o != null) return tag(Rule.CONTACT, forLine(c, o, s, ten, "contact override"));

        String npa = ten.substring(0, 3);
        if (c.gvAreaCodes.contains(npa)) return tag(Rule.GV_AREA, forLine(c, Line.GOOGLE_VOICE, s, ten, "area code " + npa));
        if (c.cellAreaCodes.contains(npa)) return tag(Rule.CELL_AREA, forLine(c, Line.CELL, s, ten, "area code " + npa));
        return tag(Rule.DEFAULT, forLine(c, c.defaultLine, s, ten, "default"));
    }

    private static Decision tag(Rule rule, Decision d) {
        d.rule = rule;
        return d;
    }

    /** Handles "**2565551234" style one-call overrides. Returns null if no force prefix applies. */
    static Decision forced(String s, Config c) {
        String compact = s.replaceAll("[\\s\\-().]", "");
        String gvPre = c.forceGoogleVoice;
        if (gvPre != null && !gvPre.isEmpty() && compact.startsWith(gvPre)) {
            return forcedGv(compact.substring(gvPre.length()), c);
        }
        String[][] table = {
                {c.forceCell, Line.CELL.name()}};
        // longest prefix first so "**" isn't shadowed by a shorter one
        java.util.Arrays.sort(table, (a, b) -> b[0].length() - a[0].length());
        for (String[] t : table) {
            String pre = t[0];
            if (pre == null || pre.isEmpty() || !compact.startsWith(pre)) continue;
            String rest = compact.substring(pre.length());
            if (!rest.matches("\\+?[0-9]{7,}")) return null;
            return force(Line.valueOf(t[1]), rest, c, "forced with " + pre);
        }
        return null;
    }

    /**
     * The Google Voice prefix: goes to Google Voice unless the rule the bare number would hit
     * has its override switched off, in which case that rule applies (prefix still removed).
     * Returns null for carrier codes such as **21*...#, which are left exactly as dialed.
     */
    private static Decision forcedGv(String rest, Config c) {
        if (!rest.matches("\\+?[0-9]+")) return null;
        if (rest.matches("(\\+1?)?(911|112)")) {
            Decision d = new Decision(Line.CELL, rest.endsWith("911") ? "911" : "112", "emergency number");
            d.emergency = true;
            return d;
        }
        Decision n = normal(rest, c);
        if (n.rule == null || c.prefixOverrides.contains(n.rule)) {
            return force(Line.GOOGLE_VOICE, rest, c, "forced with " + c.forceGoogleVoice);
        }
        // "Unchanged" would dial the prefix too, so send the bare number to the cell line instead.
        if (n.line == Line.PASSTHROUGH) return new Decision(Line.CELL, rest, n.reason + ", override off");
        return n;
    }

    /** Build a decision for an explicitly chosen line (used by force prefixes and "Call with…"). */
    public static Decision force(Line line, String number, Config c, String why) {
        String n = number.replaceAll("[^0-9+]", "");
        String ten = toTen(n);
        switch (line) {
            case GOOGLE_VOICE:
                if (ten != null) return new Decision(Line.GOOGLE_VOICE, "+1" + ten, why);
                if (n.startsWith("+")) return new Decision(Line.GOOGLE_VOICE, n, why);
                if (n.startsWith("011")) return new Decision(Line.GOOGLE_VOICE, "+" + n.substring(3), why);
                return new Decision(Line.GOOGLE_VOICE, n, why);
            case CELL:
                return new Decision(Line.CELL, ten != null ? ten : n, why);
            default:
                return new Decision(Line.PASSTHROUGH, number, why);
        }
    }

    /**
     * Google Voice dial-in: build the string the cell line dials to reach your Voice number and walk its menu.
     * Template tokens: {gv} your Voice number, {pin} PIN followed by # (empty when no PIN),
     * {num} 10-digit destination, {e164} +1 destination. "," = pause (about 3 s on LTE), ";" = wait for a tap.
     * Returns null if the destination isn't a US number or the Voice number is missing.
     */
    public static String gvDialIn(String template, String gvNumber, String pin, String destination) {
        String gv = gvNumber == null ? "" : gvNumber.replaceAll("[^0-9+]", "");
        String ten = toTen(destination.replaceAll("[^0-9+]", ""));
        if (gv.isEmpty() || ten == null) return null;
        String p = pin == null ? "" : pin.replaceAll("[^0-9]", "");
        String out = template
                .replace("{gv}", gv)
                .replace("{pin}", p.isEmpty() ? "" : p + "#")
                .replace("{num}", ten)
                .replace("{e164}", "+1" + ten);
        return out.replaceAll("\\s", "");
    }

    static String toTen(String n) {
        String d = n.replace("+", "");
        boolean plus = n.startsWith("+");
        if (d.length() == 11 && d.startsWith("1")) d = d.substring(1);
        else if (plus || d.length() != 10) return null;
        if (d.charAt(0) < '2' || d.charAt(3) < '2') return null;
        return d;
    }

    private static Decision international(Config c, String raw, String why) {
        if (c.internationalToGv) return force(Line.GOOGLE_VOICE, raw, c, why);
        if (c.internationalLine == Line.CELL) return new Decision(Line.CELL, raw, why);
        return new Decision(Line.PASSTHROUGH, raw, why);
    }

    private static Decision forLine(Config c, Line l, String raw, String ten, String why) {
        switch (l) {
            case GOOGLE_VOICE: return new Decision(Line.GOOGLE_VOICE, "+1" + ten, why);
            case CELL: return new Decision(Line.CELL, raw, why);
            default: return new Decision(Line.PASSTHROUGH, raw, why);
        }
    }
}
