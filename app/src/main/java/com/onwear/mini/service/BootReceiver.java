package com.onwear.mini.service;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.onwear.mini.data.Prefs;

/** Starts "Stay connected" again after the phone restarted. */
public final class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction()) && Prefs.stayConnected(context)) {
            ConnectionService.start(context);
        }
    }
}
