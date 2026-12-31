package com.kg4bhr.callrouter;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.telecom.PhoneAccount;
import android.telecom.PhoneAccountHandle;
import android.telecom.TelecomManager;
import android.util.Log;

/** Helpers shared by the routing service and the "Call with…" picker. */
public final class Lines {
    private static final String TAG = "CallRouter";

    private Lines() {}

    /** The SIM calling account. */
    public static PhoneAccountHandle cellAccount(Context ctx, PhoneAccountHandle initial) {
        if (initial != null) return initial;
        TelecomManager tm = ctx.getSystemService(TelecomManager.class);
        try {
            PhoneAccountHandle def = tm.getDefaultOutgoingPhoneAccount(PhoneAccount.SCHEME_TEL);
            if (def != null) return def;
            for (PhoneAccountHandle h : tm.getCallCapablePhoneAccounts()) {
                PhoneAccount a = null;
                try { a = tm.getPhoneAccount(h); } catch (RuntimeException ignored) { }
                String pkg = h.getComponentName().getPackageName();
                if ((a != null && a.hasCapabilities(PhoneAccount.CAPABILITY_SIM_SUBSCRIPTION))
                        || pkg.equals("com.android.phone") || pkg.startsWith("com.android.services.telephony")) {
                    return h;
                }
            }
        } catch (SecurityException e) {
            Log.w(TAG, "no permission to list accounts", e);
        }
        return null;
    }

    /** Place a call on a specific account, skipping routing for it. */
    public static boolean placeOn(Context ctx, String number, PhoneAccountHandle account) {
        if (account == null) return false;
        Bundle extras = new Bundle();
        extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, account);
        new Prefs(ctx).markHandoff();
        try {
            ctx.getSystemService(TelecomManager.class).placeCall(Uri.fromParts("tel", number, null), extras);
            return true;
        } catch (SecurityException e) {
            Log.w(TAG, "placeCall denied", e);
            new Prefs(ctx).clearHandoff();
            return false;
        }
    }

    /**
     * Hold call volume down while a dial-in call works through the Voice menu, then restore it.
     * Runs in a short foreground service so Android can't freeze the app before the volume is
     * restored. If that service isn't allowed to start, the volume is left alone.
     */
    public static void quietDuringMenu(Context ctx, String dial) {
        if (!new Prefs(ctx).gvQuiet()) return;
        int commas = 0;
        for (char ch : dial.toCharArray()) if (ch == ',') commas++;
        Intent i = new Intent(ctx, QuietService.class).putExtra(QuietService.EXTRA_HOLD_MS, commas * 3000L + 1500L);
        try {
            ctx.startForegroundService(i);
        } catch (RuntimeException e) {
            Log.w(TAG, "not allowed to start quiet service; leaving volume alone", e);
        }
    }

    /** Put back a volume left lowered by an earlier dial-in whose restore never ran. */
    public static void restoreLeftoverVolume(Context ctx) {
        Prefs p = new Prefs(ctx);
        int v = p.pendingVolume();
        if (v < 0 || QuietService.running) return;
        try {
            ctx.getSystemService(android.media.AudioManager.class)
                    .setStreamVolume(android.media.AudioManager.STREAM_VOICE_CALL, v, 0);
        } catch (RuntimeException ignored) { }
        p.setPendingVolume(-1);
    }
}
