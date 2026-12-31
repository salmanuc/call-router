package com.kg4bhr.callrouter;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.role.RoleManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class MainActivity extends Activity {
    private static final int REQ_ROLE = 1, REQ_PICK_CONTACT = 2, REQ_PERMS = 3;

    private Prefs prefs;
    private LinearLayout root;
    private TextView roleStatus, overlayStatus, permStatus, gvStatus, testResult;
    private Button roleBtn, overlayBtn, permBtn;
    private EditText gvEdit, cellEdit, testEdit, gvNumberEdit, gvPinEdit, gvTemplateEdit;
    private RadioGroup gvModeGroup;
    private RadioGroup defaultGroup;
    private LinearLayout overridesList;
    private Switch enabled;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new Prefs(this);

        ScrollView scroll = new ScrollView(this);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsets.CONSUMED;
        });
        setContentView(scroll);

        title("Call Router");
        note("Picks SIM or Google Voice for every call you dial from the regular phone app.");

        // ---- Setup
        header("Setup");
        roleStatus = note("");
        roleBtn = button("Make Call Router the call-routing app", v -> requestRole());
        permStatus = note("");
        permBtn = button("Grant phone & notification permissions", v -> requestPerms());
        overlayStatus = note("");
        overlayBtn = button("Allow \"Display over other apps\"", v -> startActivity(new Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))));
        gvStatus = note("");

        // ---- Switches
        header("Routing");
        enabled = new Switch(this);
        enabled.setText("Routing on");
        enabled.setChecked(prefs.enabled());
        enabled.setOnCheckedChangeListener((CompoundButton b, boolean c) -> prefs.setEnabled(c));
        root.addView(enabled);
        Switch dry = new Switch(this);
        dry.setText("Dry run (call normally, notify what would happen)");
        dry.setChecked(prefs.dryRun());
        dry.setOnCheckedChangeListener((CompoundButton b, boolean c) -> prefs.setDryRun(c));
        root.addView(dry);

        note("One-call overrides: dial ** + number for Google Voice, *0 + number for SIM. "
                + "Long-press the Call Router icon → Call with… to pick a contact and a line. "
                + "Add the \"Call routing\" Quick Settings tile to switch routing on/off.");

        // ---- Tester
        header("Test a number");
        testEdit = edit("Number to test", false);
        testEdit.setInputType(InputType.TYPE_CLASS_PHONE);
        LinearLayout row = hrow();
        row.addView(smallButton("Check route", v -> runTest()));
        row.addView(smallButton("Try Google Voice hand-off", v -> testGv()));
        root.addView(row);
        testResult = note("");
        testResult.setTypeface(Typeface.MONOSPACE);

        // ---- Rules
        header("How Google Voice calls go out");
        gvModeGroup = new RadioGroup(this);
        String[][] modes = {
                {"APP", "Google Voice app (over data)"},
                {"DIAL_IN", "Dial-in over SIM (carrier quality)"},
                {"AUTO", "Auto: app on Wi-Fi, dial-in on cellular"}};
        for (String[] m : modes) {
            RadioButton rb = new RadioButton(this);
            rb.setText(m[1]);
            rb.setTag(m[0]);
            rb.setId(View.generateViewId());
            gvModeGroup.addView(rb);
            if (prefs.gvMode().name().equals(m[0])) gvModeGroup.check(rb.getId());
        }
        root.addView(gvModeGroup);
        note("Dial-in calls your own Voice number from your cell and works the menu for you, so the call uses carrier voice and shows your Voice number.");
        note("Your Google Voice number:");
        gvNumberEdit = edit("256 555 0100", false);
        gvNumberEdit.setInputType(InputType.TYPE_CLASS_PHONE);
        gvNumberEdit.setText(prefs.gvNumber());
        note("Voicemail PIN (leave empty if it doesn't ask):");
        gvPinEdit = edit("", false);
        gvPinEdit.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        gvPinEdit.setText(prefs.gvPin());
        note("Key sequence. {gv} Voice number, {pin} PIN + #, {num} number you dialed. Each comma waits about 3 seconds; add commas if keys go in too early.");
        gvTemplateEdit = edit("", false);
        gvTemplateEdit.setTypeface(Typeface.MONOSPACE);
        gvTemplateEdit.setText(prefs.gvTemplate());
        Switch quiet = new Switch(this);
        quiet.setText("Turn call volume down while the menu plays");
        quiet.setChecked(prefs.gvQuiet());
        quiet.setOnCheckedChangeListener((CompoundButton b, boolean c) -> prefs.setGvQuiet(c));
        root.addView(quiet);
        LinearLayout gvRow = hrow();
        gvRow.addView(smallButton("Test dial-in", v -> testDialIn()));
        gvRow.addView(smallButton("Reset sequence", v -> gvTemplateEdit.setText(Defaults.GV_DIALIN_TEMPLATE)));
        root.addView(gvRow);

        header("Area codes");
        note("Google Voice area codes:");
        gvEdit = edit("", false);
        gvEdit.setText(prefs.gvAreaCodes());
        note("SIM area codes:");
        cellEdit = edit("", false);
        cellEdit.setText(prefs.cellAreaCodes());
        note("Every other US number goes to:");
        defaultGroup = new RadioGroup(this);
        defaultGroup.setOrientation(RadioGroup.HORIZONTAL);
        RadioButton rCell = new RadioButton(this); rCell.setText("SIM"); rCell.setId(View.generateViewId());
        RadioButton rGv = new RadioButton(this); rGv.setText("Google Voice"); rGv.setId(View.generateViewId());
        defaultGroup.addView(rCell); defaultGroup.addView(rGv);
        defaultGroup.check(prefs.defaultLine() == RouteEngine.Line.GOOGLE_VOICE ? rGv.getId() : rCell.getId());
        rGv.setTag(RouteEngine.Line.GOOGLE_VOICE); rCell.setTag(RouteEngine.Line.CELL);
        root.addView(defaultGroup);
        button("Save rules", v -> saveRules());

        header("International calls");
        Switch intl = new Switch(this);
        intl.setText("Send international calls to Google Voice");
        intl.setChecked(prefs.internationalToGv());
        intl.setOnCheckedChangeListener((CompoundButton b, boolean on) -> prefs.setInternationalToGv(on));
        root.addView(intl);

        header("** prefix overrides");
        note("On: ** sends the call to Google Voice despite this rule. Off: the rule applies as usual. ** never sends 911 or 112 to Google Voice.");
        for (RouteEngine.Rule rule : RouteEngine.Rule.values()) {
            Switch sw = new Switch(this);
            sw.setText(rule.title);
            sw.setChecked(prefs.prefixOverrides(rule));
            sw.setOnCheckedChangeListener((CompoundButton b, boolean on) -> prefs.setPrefixOverrides(rule, on));
            root.addView(sw);
        }

        // ---- Overrides
        header("Contact overrides");
        note("Always use a specific line for a contact, whatever its area code.");
        overridesList = new LinearLayout(this);
        overridesList.setOrientation(LinearLayout.VERTICAL);
        root.addView(overridesList);
        button("Add contact", v -> pickContact());

        note("\nEmergency numbers, 3-digit codes and anything with * or # are never touched.");
    }

    @Override
    protected void onResume() {
        super.onResume();
        Lines.restoreLeftoverVolume(this);
        refreshStatus();
        refreshOverrides();
        enabled.setChecked(prefs.enabled()); // the Quick Settings tile may have changed it
    }

    // ------------------------------------------------------------------ status

    private void refreshStatus() {
        RoleManager rm = getSystemService(RoleManager.class);
        boolean role = rm.isRoleHeld(RoleManager.ROLE_CALL_REDIRECTION);
        roleStatus.setText(mark(role) + "Call-routing role " + (role ? "granted" : "not granted"));
        roleBtn.setVisibility(role ? View.GONE : View.VISIBLE);

        boolean perms = missingPerms().isEmpty();
        permStatus.setText(mark(perms) + "Phone & notification permissions" + (perms ? "" : " needed"));
        permBtn.setVisibility(perms ? View.GONE : View.VISIBLE);

        boolean overlay = Settings.canDrawOverlays(this);
        overlayStatus.setText(mark(overlay) + "Display over other apps "
                + (overlay ? "allowed" : "off (Google Voice calls will need a tap on a notification)"));
        overlayBtn.setVisibility(overlay ? View.GONE : View.VISIBLE);

        gvStatus.setText(mark(GoogleVoice.intent(this, "2565550100") != null)
                + "Google Voice: " + GoogleVoice.describe(this));
    }

    private static String mark(boolean ok) { return ok ? "✅ " : "⚠️ "; }

    private void requestRole() {
        RoleManager rm = getSystemService(RoleManager.class);
        startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_CALL_REDIRECTION), REQ_ROLE);
    }

    private List<String> missingPerms() {
        List<String> out = new ArrayList<>();
        for (String p : new String[]{Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_PHONE_NUMBERS, Manifest.permission.CALL_PHONE,
                Manifest.permission.POST_NOTIFICATIONS}) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) out.add(p);
        }
        return out;
    }

    private void requestPerms() {
        List<String> m = missingPerms();
        if (!m.isEmpty()) requestPermissions(m.toArray(new String[0]), REQ_PERMS);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        refreshStatus();
    }

    // ------------------------------------------------------------------ tester

    private void runTest() {
        String n = testEdit.getText().toString();
        RouteEngine.Decision d = RouteEngine.route(n, currentConfigFromScreen());
        testResult.setText(RouteEngine.label(d.line) + "\n  dials: " + d.dial + "\n  why:   " + d.reason
                + (prefs.dryRun() ? "\n  (dry run is on: real calls still go out on SIM)" : ""));
    }

    private void testGv() {
        String n = testEdit.getText().toString().trim();
        if (n.isEmpty()) n = "2565550100";
        RouteEngine.Decision d = RouteEngine.route(n, currentConfigFromScreen());
        String num = d.line == RouteEngine.Line.GOOGLE_VOICE ? d.dial : n;
        android.content.Intent i = GoogleVoice.intent(this, num);
        if (i == null) { toast("Google Voice isn't installed or won't accept call links."); return; }
        new AlertDialog.Builder(this).setTitle("Google Voice hand-off")
                .setMessage("This opens Google Voice with " + num + " using " + i.getAction()
                        + ".\nIf the action is CALL, it will place a real call.")
                .setPositiveButton("Open", (dlg, w) -> { prefs.markHandoff(); startActivity(i); })
                .setNegativeButton("Cancel", null).show();
    }

    private void testDialIn() {
        String dest = testEdit.getText().toString().trim();
        String dial = RouteEngine.gvDialIn(gvTemplateEdit.getText().toString(), gvNumberEdit.getText().toString(),
                gvPinEdit.getText().toString(), dest);
        if (dial == null) {
            toast("Enter your Voice number above, and a 10-digit number in \"Test a number\".");
            return;
        }
        String shown = gvPinEdit.getText().toString().isEmpty() ? dial
                : dial.replace(gvPinEdit.getText().toString().replaceAll("[^0-9]", "") + "#", "••••#");
        new AlertDialog.Builder(this).setTitle("Test dial-in")
                .setMessage("Places a real call on SIM:\n\n" + shown + "\n\nListen for whether each key lands after its prompt.")
                .setPositiveButton("Call", (dlg, w) -> {
                    if (Lines.placeOn(this, dial, Lines.cellAccount(this, null))) Lines.quietDuringMenu(this, dial);
                    else toast("Couldn't find the SIM account");
                })
                .setNegativeButton("Cancel", null).show();
    }

    // ------------------------------------------------------------------ rules

    private RouteEngine.Line selectedDefault() {
        View v = defaultGroup.findViewById(defaultGroup.getCheckedRadioButtonId());
        return v != null && v.getTag() instanceof RouteEngine.Line ? (RouteEngine.Line) v.getTag() : RouteEngine.Line.CELL;
    }

    private RouteEngine.Config currentConfigFromScreen() {
        RouteEngine.Config c = prefs.config();
        c.areaCodes(c.gvAreaCodes, gvEdit.getText().toString());
        c.areaCodes(c.cellAreaCodes, cellEdit.getText().toString());
        c.defaultLine = selectedDefault();
        return c;
    }

    private void saveRules() {
        View sel = gvModeGroup.findViewById(gvModeGroup.getCheckedRadioButtonId());
        Prefs.GvMode mode = sel == null ? Prefs.GvMode.APP : Prefs.GvMode.valueOf((String) sel.getTag());
        prefs.saveGv(mode, gvNumberEdit.getText().toString(), gvPinEdit.getText().toString(),
                gvTemplateEdit.getText().toString());
        prefs.saveRules(gvEdit.getText().toString(), cellEdit.getText().toString(),
                selectedDefault());
        toast("Rules saved");
    }

    // ------------------------------------------------------------------ overrides

    private void refreshOverrides() {
        overridesList.removeAllViews();
        Map<String, String[]> o = prefs.overrides();
        if (o.isEmpty()) {
            TextView t = new TextView(this);
            t.setText("None yet.");
            overridesList.addView(t);
        }
        for (Map.Entry<String, String[]> e : o.entrySet()) {
            String ten = e.getKey();
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setGravity(Gravity.CENTER_VERTICAL);
            TextView t = new TextView(this);
            String name = e.getValue()[1];
            t.setText((name.isEmpty() ? "" : name + "\n") + ten + " → " + RouteEngine.label(Prefs.line(e.getValue()[0])));
            r.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            Button del = new Button(this);
            del.setText("Remove");
            del.setOnClickListener(v -> { prefs.removeOverride(ten); refreshOverrides(); });
            r.addView(del);
            overridesList.addView(r);
        }
    }

    private void pickContact() {
        Intent i = new Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI);
        startActivityForResult(i, REQ_PICK_CONTACT);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_CONTACT && resultCode == RESULT_OK && data != null && data.getData() != null) {
            String number = null, name = "";
            try (Cursor c = getContentResolver().query(data.getData(), new String[]{
                    ContactsContract.CommonDataKinds.Phone.NUMBER,
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME}, null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    number = c.getString(0);
                    name = c.getString(1) == null ? "" : c.getString(1);
                }
            } catch (RuntimeException e) {
                toast("Couldn't read that contact");
            }
            if (number != null) chooseOverrideLine(number, name);
        }
        refreshStatus();
    }

    private void chooseOverrideLine(String number, String name) {
        String digits = number.replaceAll("[^0-9]", "");
        if (digits.length() == 11 && digits.startsWith("1")) digits = digits.substring(1);
        if (digits.length() != 10) { toast("Overrides work on 10-digit US numbers only"); return; }
        final String ten = digits;
        RouteEngine.Line[] lines = {RouteEngine.Line.CELL, RouteEngine.Line.GOOGLE_VOICE};
        String[] labels = new String[lines.length];
        for (int i = 0; i < lines.length; i++) labels[i] = RouteEngine.label(lines[i]);
        new AlertDialog.Builder(this).setTitle((name.isEmpty() ? ten : name) + " always uses…")
                .setItems(labels, (dlg, which) -> {
                    prefs.putOverride(ten, lines[which], name);
                    refreshOverrides();
                }).show();
    }

    // ------------------------------------------------------------------ tiny view helpers

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private void title(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(t);
    }

    private void header(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(20), 0, dp(4));
        root.addView(t);
    }

    private TextView note(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setPadding(0, dp(4), 0, dp(4));
        root.addView(t);
        return t;
    }

    private Button button(String s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        root.addView(b);
        return b;
    }

    private Button smallButton(String s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        b.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        return b;
    }

    private LinearLayout hrow() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        return r;
    }

    private EditText edit(String hint, boolean multi) {
        EditText e = new EditText(this);
        e.setHint(hint);
        if (multi) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            e.setMinLines(6);
            e.setGravity(Gravity.TOP);
        }
        root.addView(e);
        return e;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
