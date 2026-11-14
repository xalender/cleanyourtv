package com.gathin.tvhome;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Calendar;

/**
 * Holds the night filter's layer: one full-screen amber window over every app whose strength follows the
 * sun (NightGlow). It fades in from a little before sunset to the owner's chosen time after it, stays for
 * the night and fades out after sunrise, so blue light goes away little by little instead of in one step.
 *
 * <p>It never takes focus or keys, so the remote keeps controlling whatever is on screen; it draws nothing
 * during the day, and it stops itself when the owner switches the filter off. A foreground service keeps it
 * alive across apps and standby, with a silent, ongoing notification.
 *
 * <p>The layer is the same idea as the Brightness add-on's warm night mode, but driven by the sun rather
 * than by fixed hours, and living inside the launcher so it needs no second APK.
 */
public class NightGlowService extends Service {
    private static final String TAG = "NightGlow";
    private static final String CHANNEL = "night_glow";
    private static final int NOTIFICATION_ID = 2;
    /** Re-applied every minute: the ramp is slow enough that this is invisible, and it survives clock changes. */
    private static final long TICK_MS = 60_000L;

    /** SharedPreferences (Config.SETTINGS_NAME) keys, written by LauncherSettingsActivity. */
    static final String KEY_ON = "night_on";
    static final String KEY_PERCENT = "night_percent";
    static final String KEY_RAMP = "night_ramp";

    private final Handler main = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private View layer;
    private int layerColor;

    private final Runnable tick = this::apply;
    private final BroadcastReceiver refresh = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            apply();
        }
    };

    static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(Config.SETTINGS_NAME, Context.MODE_PRIVATE);
    }

    static boolean enabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_ON, true);
    }

    /** The owner's settings with config.xml's place: the same latitude and longitude the sky and moods use. */
    static NightGlow.Settings settings(Context ctx) {
        SharedPreferences prefs = prefs(ctx);
        NightGlow.Settings s = new NightGlow.Settings();
        s.on = prefs.getBoolean(KEY_ON, true);
        s.percent = prefs.getInt(KEY_PERCENT, NightGlow.DEFAULT_PERCENT);
        s.rampMinutes = prefs.getInt(KEY_RAMP, NightGlow.DEFAULT_RAMP);
        s.latitude = ctx.getString(R.string.latitude).trim();
        s.longitude = ctx.getString(R.string.longitude).trim();
        return s.clamped();
    }

    /** Starts the service when the filter is on; harmless when it is not, as it stops itself at once. */
    static void start(Context ctx) {
        if (!enabled(ctx)) {
            stop(ctx);
            return;
        }
        try {
            ctx.startForegroundService(new Intent(ctx, NightGlowService.class));
        } catch (RuntimeException e) {
            // Android 12+ refuses a foreground start from the background; the next open of Home starts it.
            Log.w(TAG, "service not started: " + e.getMessage());
        }
    }

    static void stop(Context ctx) {
        try {
            ctx.stopService(new Intent(ctx, NightGlowService.class));
        } catch (RuntimeException ignored) {
            // Nothing running.
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        wm = getSystemService(WindowManager.class);
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, getString(R.string.night_channel),
                NotificationManager.IMPORTANCE_MIN));
        Notification notification = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_night)
                .setContentTitle(getString(R.string.night_title))
                .setContentText(getString(R.string.night_text))
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_TIME_CHANGED);
        filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(refresh, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(refresh, filter);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        apply();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        main.removeCallbacks(tick);
        try {
            unregisterReceiver(refresh);
        } catch (IllegalArgumentException ignored) {
            // Already unregistered.
        }
        removeLayer();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    /** Draws what the sun says for this minute, or takes the layer away and stops when the filter is off. */
    private void apply() {
        main.removeCallbacks(tick);
        NightGlow.Settings s = settings(this);
        if (!s.on) {
            removeLayer();
            stopSelf();
            return;
        }
        int[] sun = WallpaperMood.sun(LocalDate.now(), s.latitude, s.longitude, ZoneId.systemDefault());
        double strength = NightGlow.strength(minuteNow(), sun[0], sun[1], s.rampMinutes);
        int color = NightGlow.color(strength, s.percent);
        if ((color >>> 24) == 0) removeLayer();
        else showLayer(color);
        main.postDelayed(tick, TICK_MS);
    }

    private void showLayer(int color) {
        if (!Settings.canDrawOverlays(this)) {
            removeLayer();
            return;
        }
        if (layer != null) {
            if (color != layerColor) {
                layer.setBackgroundColor(color);
                layerColor = color;
            }
            return;
        }
        View view = new View(this);
        view.setBackgroundColor(color);
        try {
            wm.addView(view, params());
            layer = view;
            layerColor = color;
        } catch (RuntimeException e) {
            Log.w(TAG, "layer not shown (display over other apps not allowed?): " + e.getMessage());
        }
    }

    private void removeLayer() {
        if (layer == null) return;
        try {
            wm.removeView(layer);
        } catch (RuntimeException ignored) {
            // Already gone with the window manager.
        }
        layer = null;
        layerColor = 0;
    }

    /** Over everything, never focused: the remote keeps reaching whatever is below, and no key is consumed. */
    private static WindowManager.LayoutParams params() {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        if (Build.VERSION.SDK_INT >= 28) {
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        p.setTitle("Night filter");
        return p;
    }

    private static int minuteNow() {
        Calendar c = Calendar.getInstance();
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
    }
}
