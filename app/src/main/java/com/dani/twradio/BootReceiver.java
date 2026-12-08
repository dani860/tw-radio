package com.dani.twradio;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Starts the radio service when the head unit boots, if the user wants that. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(i.getAction())) return;
        if (!Store.get(c).autoResume) return;
        try {
            c.startForegroundService(new Intent(c, RadioService.class));
        } catch (Exception e) {
            RadioCore.get().log("boot start failed: " + e);
        }
    }
}
