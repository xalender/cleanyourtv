package com.gathin.tvhome;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Puts the night filter back after a reboot or an update of the launcher: the service is a foreground one
 * and the system forgets it, while the owner expects the layer to keep following the sun without opening
 * anything. Harmless when the filter is off (the service stops itself at once).
 */
public class NightGlowBoot extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            NightGlowService.start(context);
        }
    }
}
