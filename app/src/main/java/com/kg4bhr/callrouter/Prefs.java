package com.kg4bhr.callrouter;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/** SharedPreferences wrapper. */
public final class Prefs {
    private static final String FILE = "router";
    private final SharedPreferences sp;

    public Prefs(Context ctx) {
        sp = ctx.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public boolean enabled() { return sp.getBoolean("enabled", true); }
    public void setEnabled(boolean v) { sp.edit().putBoolean("enabled", v).apply(); }

    /** Dry run is ON for a fresh install: calls go out unchanged and a notification shows the decision. */
    public boolean dryRun() { return sp.getBoolean("dryRun", true); }
    public void setDryRun(boolean v) { sp.edit().putBoolean("dryRun", v).apply(); }


    /** How Google Voice calls are placed. */
    public enum GvMode { APP, DIAL_IN, AUTO }
    public GvMode gvMode() {
        try { return GvMode.valueOf(sp.getString("gvMode", "APP")); } catch (Exception e) { return GvMode.APP; }
    }
    public boolean gvQuiet() { return sp.getBoolean("gvQuiet", true); }
    public void setGvQuiet(boolean v) { sp.edit().putBoolean("gvQuiet", v).apply(); }
    /** Call volume to restore after a dial-in menu (-1 = nothing pending). */
    public int pendingVolume() { return sp.getInt("pendingVol", -1); }
    public void setPendingVolume(int v) { sp.edit().putInt("pendingVol", v).commit(); }
    public String gvNumber() { return sp.getString("gvNumber", ""); }
    public String gvPin() { return sp.getString("gvPin", ""); }
    public String gvTemplate() { return sp.getString("gvTemplate", Defaults.GV_DIALIN_TEMPLATE); }
    public void saveGv(GvMode mode, String number, String pin, String template) {
        sp.edit().putString("gvMode", mode.name())
                .putString("gvNumber", number.trim())
                .putString("gvPin", pin.trim())
                .putString("gvTemplate", template.trim().isEmpty() ? Defaults.GV_DIALIN_TEMPLATE : template.trim())
                .remove("gvAccount")
                .apply();
    }

    public boolean internationalToGv() { return sp.getBoolean("intlGv", false); }
    public void setInternationalToGv(boolean v) { sp.edit().putBoolean("intlGv", v).apply(); }
    public boolean prefixOverrides(RouteEngine.Rule r) { return sp.getBoolean("prefix_" + r.name(), true); }
    public void setPrefixOverrides(RouteEngine.Rule r, boolean v) { sp.edit().putBoolean("prefix_" + r.name(), v).apply(); }

    public String gvAreaCodes() { return sp.getString("gvAreas", Defaults.GV_AREA_CODES); }
    public String cellAreaCodes() { return sp.getString("cellAreas", Defaults.CELL_AREA_CODES); }
    public RouteEngine.Line defaultLine() { return line(sp.getString("defaultLine", "CELL")); }

    public void saveRules(String gv, String cell, RouteEngine.Line def) {
        sp.edit().putString("gvAreas", gv)
                .putString("cellAreas", cell)
                .putString("defaultLine", def.name())
                .apply();
    }

    // ---- per-contact overrides: number -> {line, name}
    public Map<String, String[]> overrides() {
        Map<String, String[]> out = new LinkedHashMap<>();
        try {
            JSONObject o = new JSONObject(sp.getString("overrides", "{}"));
            Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String k = it.next();
                JSONObject v = o.getJSONObject(k);
                out.put(k, new String[]{v.optString("line", "CELL"), v.optString("name", "")});
            }
        } catch (JSONException ignored) { }
        return out;
    }

    public void putOverride(String ten, RouteEngine.Line line, String name) {
        try {
            JSONObject o = new JSONObject(sp.getString("overrides", "{}"));
            o.put(ten, new JSONObject().put("line", line.name()).put("name", name));
            sp.edit().putString("overrides", o.toString()).apply();
        } catch (JSONException ignored) { }
    }

    public void removeOverride(String ten) {
        try {
            JSONObject o = new JSONObject(sp.getString("overrides", "{}"));
            o.remove(ten);
            sp.edit().putString("overrides", o.toString()).apply();
        } catch (JSONException ignored) { }
    }

    // ---- Google Voice hand-off guard (stops GV's own outgoing call from being re-routed)
    public void markHandoff() { sp.edit().putLong("handoffAt", System.currentTimeMillis()).apply(); }
    public boolean inHandoffWindow() {
        return System.currentTimeMillis() - sp.getLong("handoffAt", 0) < 15_000;
    }
    public void clearHandoff() { sp.edit().remove("handoffAt").apply(); }

    public RouteEngine.Config config() {
        RouteEngine.Config c = new RouteEngine.Config();
        c.areaCodes(c.gvAreaCodes, gvAreaCodes());
        c.areaCodes(c.cellAreaCodes, cellAreaCodes());
        c.defaultLine = defaultLine();
        c.internationalToGv = internationalToGv();
        for (RouteEngine.Rule r : RouteEngine.Rule.values()) {
            if (!prefixOverrides(r)) c.prefixOverrides.remove(r);
        }
        for (Map.Entry<String, String[]> e : overrides().entrySet()) {
            c.overrides.put(e.getKey(), line(e.getValue()[0]));
        }
        return c;
    }

    static RouteEngine.Line line(String s) {
        try { return RouteEngine.Line.valueOf(s); } catch (Exception e) { return RouteEngine.Line.CELL; }
    }
}
