package com.kg4bhr.callrouter;

/** Starting values; everything here is editable in the app. */
public final class Defaults {
    private Defaults() {}

    public static final String GV_AREA_CODES = "256 938";

    /** Virginia area codes. */
    public static final String CELL_AREA_CODES = "703 571 276 434 540 826 757 948 804";

    /** Dial Voice number, wait, * (skips greeting) + PIN, wait, 2 (place a call) + number + #. Voice accepts keys mid-prompt; each "," is a ~3 s pause. */
    public static final String GV_DIALIN_TEMPLATE = "{gv},*{pin},2{num}#";

    public static RouteEngine.Config config() {
        RouteEngine.Config c = new RouteEngine.Config();
        c.areaCodes(c.gvAreaCodes, GV_AREA_CODES);
        c.areaCodes(c.cellAreaCodes, CELL_AREA_CODES);
        return c;
    }
}
