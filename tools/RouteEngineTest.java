package com.kg4bhr.callrouter;

import static com.kg4bhr.callrouter.RouteEngine.Line.*;

import com.kg4bhr.callrouter.RouteEngine.Decision;
import com.kg4bhr.callrouter.RouteEngine.Line;

/** Plain main() test so it runs with javac/java or from Gradle's test task wrapper below. */
public class RouteEngineTest {
    static int fails = 0;

    static void check(RouteEngine.Config c, String in, Line line, String dial) {
        Decision d = RouteEngine.route(in, c);
        boolean ok = d.line == line && (dial == null || dial.equals(d.dial));
        if (!ok) fails++;
        System.out.println((ok ? "ok   " : "FAIL ") + String.format("%-18s", in) + d
                + (ok ? "" : "   expected " + line + " " + dial));
    }

    static void same(String got, String want) {
        boolean ok = want == null ? got == null : want.equals(got);
        if (!ok) fails++;
        System.out.println((ok ? "ok   " : "FAIL ") + "dial-in " + got + (ok ? "" : "   expected " + want));
    }

    static void off(RouteEngine.Config c, RouteEngine.Rule r, String in, Line line, String dial) {
        c.prefixOverrides.remove(r);
        check(c, in, line, dial);
        c.prefixOverrides.add(r);
    }

    public static void main(String[] args) {
        RouteEngine.Config c = Defaults.config();
        c.overrides.put("2565550100", CELL);

        // emergency / service codes
        check(c, "911", PASSTHROUGH, "911");
        check(c, "988", PASSTHROUGH, null);
        check(c, "*611", PASSTHROUGH, null);
        check(c, "#31#2565551234", PASSTHROUGH, null);

        // Short codes
        check(c, "611", PASSTHROUGH, "611");
        check(c, "411", PASSTHROUGH, null);
        check(c, "203", PASSTHROUGH, null);

        // Normal numbers
        check(c, "(256) 555-1234", GOOGLE_VOICE, "+12565551234");
        check(c, "+1 256-555-1234", GOOGLE_VOICE, "+12565551234");
        check(c, "12565551234", GOOGLE_VOICE, "+12565551234");
        check(c, "938-555-1234", GOOGLE_VOICE, "+19385551234");
        check(c, "703-555-1234", CELL, "703-555-1234");
        check(c, "5715551234", CELL, null);
        check(c, "2055551234", CELL, null);   // Birmingham -> default
        check(c, "5551234", PASSTHROUGH, null);

        // Overrides
        check(c, "256-555-0100", CELL, null);

        // Force prefixes
        check(c, "**7035551234", GOOGLE_VOICE, "+17035551234");
        check(c, "**+44 20 7946 0000", GOOGLE_VOICE, "+442079460000");
        check(c, "*0 256-555-1234", CELL, "2565551234");
        check(c, "*67 256 555 1234", PASSTHROUGH, null);   // caller-ID block stays a carrier code
        check(c, "**21*5551234#", PASSTHROUGH, null);     // GSM call-forwarding code untouched
        check(c, "*0611", PASSTHROUGH, null);             // too short to force

        // International
        check(c, "+44 20 7946 0000", CELL, null);
        check(c, "011442079460000", CELL, null);

        // International switch
        c.internationalToGv = true;
        check(c, "+44 20 7946 0000", GOOGLE_VOICE, "+442079460000");
        check(c, "011442079460000", GOOGLE_VOICE, "+442079460000");
        c.internationalToGv = false;

        // ** with every override on
        String[][] on = {{"**988", "988"}, {"**411", "411"}, {"**203", "203"}, {"**5551234", "5551234"},
                {"**2565550100", "+12565550100"}, {"**7035551234", "+17035551234"}};
        for (String[] t : on) check(c, t[0], GOOGLE_VOICE, t[1]);
        check(c, "**911", CELL, "911");
        check(c, "**+1911", CELL, "911");
        check(c, "**112", CELL, "112");

        // each override off: the normal rule applies to the bare number
        off(c, RouteEngine.Rule.SPECIAL, "**988", CELL, "988");
        off(c, RouteEngine.Rule.SHORT, "**123", CELL, "123");
        off(c, RouteEngine.Rule.INTERNATIONAL, "**+442079460000", CELL, "+442079460000");
        off(c, RouteEngine.Rule.NON_US, "**5551234", CELL, "5551234");
        off(c, RouteEngine.Rule.CONTACT, "**2565550100", CELL, "2565550100");
        off(c, RouteEngine.Rule.GV_AREA, "**2565551234", GOOGLE_VOICE, "+12565551234");
        off(c, RouteEngine.Rule.CELL_AREA, "**7035551234", CELL, "7035551234");
        off(c, RouteEngine.Rule.DEFAULT, "**2055551234", CELL, "2055551234");

        // Google Voice dial-in strings
        String t = Defaults.GV_DIALIN_TEMPLATE;
        same(RouteEngine.gvDialIn(t, "(256) 555-0100", "1234", "+1 703-555-1234"), "2565550100,*1234#,27035551234#");
        same(RouteEngine.gvDialIn(t, "2565550100", "", "7035551234"), "2565550100,*,27035551234#");
        same(RouteEngine.gvDialIn(t, "", "1234", "7035551234"), null);
        same(RouteEngine.gvDialIn(t, "2565550100", "", "+442079460000"), null);

        System.out.println(fails == 0 ? "\nALL PASSED" : "\n" + fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
