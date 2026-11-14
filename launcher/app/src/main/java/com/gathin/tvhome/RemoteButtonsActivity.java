package com.gathin.tvhome;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The remote's buttons as the owner has them, changed with the remote itself: pick a button, pick what it
 * opens, and the accessibility helper answers it at once. Nothing is rebuilt and no ADB is needed; the
 * choices live in SharedPreferences and overlay config.xml (see RemoteButtonMap).
 *
 * <p>"Add a button" waits for the next key press, so a button the TV never mapped can be given an action
 * without knowing its scancode.
 */
public final class RemoteButtonsActivity extends Activity {

    private static final long CAPTURE_TIMEOUT_MS = 15_000L;

    private SharedPreferences choices;
    private LinearLayout rows;
    /** True while "press a button" is waiting, so a late key can't open the picker twice. */
    private boolean capturing;
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());

    @Override
    protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(LauncherLocale.wrap(base));   // locale
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_remote_buttons);
        choices = getSharedPreferences(Config.SETTINGS_NAME, MODE_PRIVATE);
        rows = findViewById(R.id.rows);
        build();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // The service list may have changed while the owner was in Settings.
        build();
    }

    @Override
    protected void onPause() {
        super.onPause();
        cancelCapture();
    }

    private void build() {
        rows.removeAllViews();
        rows.addView(title(R.string.remote_buttons, 34));
        TextView hint = text(getString(R.string.remote_buttons_help)
                + (keyboardServiceOn() ? "" : "\n\n" + getString(R.string.remote_buttons_off)), 14);
        hint.setTextColor(0xFFACB8C1);
        rows.addView(hint, withTop(10));

        View first = null;
        Map<String, String> mappings = RemoteButtonMap.mappings(Config.load(this).appKeys);
        for (Map.Entry<String, String> mapping : mappings.entrySet()) {
            final String button = mapping.getKey();
            TextView row = row(getString(R.string.remote_row, buttonLabel(button), targetLabel(mapping.getValue())),
                    v -> pickTarget(button));
            rows.addView(row, rowParams(first == null ? 28 : 10));
            if (first == null) first = row;
        }
        if (mappings.isEmpty()) {
            TextView empty = text(getString(R.string.remote_none_mapped), 16);
            empty.setTextColor(0xFFACB8C1);
            rows.addView(empty, withTop(18));
        }

        TextView add = row(getString(R.string.remote_add), v -> startCapture());
        rows.addView(add, rowParams(28));
        if (first == null) first = add;
        if (!RemoteButtonMap.parse(choices.getString(RemoteButtonMap.PREFS_KEY, "")).isEmpty()) {
            rows.addView(row(getString(R.string.remote_reset), v -> reset()), rowParams(10));
        }
        if (!keyboardServiceOn()) {
            rows.addView(row(getString(R.string.remote_enable_service), v -> openAccessibility()), rowParams(10));
        }
        if (first != null) first.requestFocus();
    }

    /** "YouTube -> SmartTube": what the owner has, one row per button, a tap to change it. */
    private void pickTarget(String button) {
        String none = getString(R.string.remote_target_none);
        String[] items = {getString(R.string.remote_change_app), getString(R.string.remote_change_action), none};
        new AlertDialog.Builder(this)
                .setTitle(buttonLabel(button))
                .setItems(items, (dialog, which) -> {
                    if (which == 0) chooseApp(button);
                    else if (which == 1) chooseAction(button);
                    else save(button, "");
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void chooseApp(String button) {
        PackageManager pm = getPackageManager();
        List<String[]> apps = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String category : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(category);
            for (ResolveInfo info : pm.queryIntentActivities(intent, 0)) {
                String pkg = info.activityInfo.packageName;
                if (pkg.equals(getPackageName()) || !seen.add(pkg)) continue;
                apps.add(new String[]{info.loadLabel(pm).toString(), pkg});
            }
        }
        Collections.sort(apps, (a, b) -> a[0].compareToIgnoreCase(b[0]));
        if (apps.isEmpty()) {
            Toast.makeText(this, R.string.not_available, Toast.LENGTH_LONG).show();
            return;
        }
        String[] labels = new String[apps.size()];
        for (int i = 0; i < apps.size(); i++) labels[i] = apps.get(i)[0];
        new AlertDialog.Builder(this)
                .setTitle(R.string.remote_pick_app)
                .setItems(labels, (dialog, which) -> save(button, apps.get(which)[1]))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void chooseAction(String button) {
        String[] targets = {"inputs", "back", "home", "recents", "mute", "sleep", "screensaver", "settings",
                "wifi", "library", "ignore"};
        String[] labels = new String[targets.length];
        for (int i = 0; i < targets.length; i++) labels[i] = targetLabel(targets[i]);
        new AlertDialog.Builder(this)
                .setTitle(R.string.remote_pick_action)
                .setItems(labels, (dialog, which) -> save(button, targets[which]))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /** Waits for the next key press: the helper swallows it and hands over keycode and scancode. */
    private void startCapture() {
        if (!keyboardServiceOn() || InputKeyService.running == null) {
            Toast.makeText(this, R.string.remote_service_needed, Toast.LENGTH_LONG).show();
            openAccessibility();
            return;
        }
        capturing = true;
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.remote_press)
                .setMessage(R.string.remote_press_help)
                .setNegativeButton(android.R.string.cancel, (d, which) -> cancelCapture())
                .create();
        dialog.setOnDismissListener(d -> cancelCapture());
        dialog.show();
        handler.postDelayed(() -> {
            if (!capturing) return;
            cancelCapture();
            dialog.dismiss();
            Toast.makeText(this, R.string.remote_press_timeout, Toast.LENGTH_LONG).show();
        }, CAPTURE_TIMEOUT_MS);
        InputKeyService.capture((keyCode, scanCode) -> {
            if (!capturing) return;
            capturing = false;
            runOnUiThread(() -> {
                if (dialog.isShowing()) dialog.dismiss();
                if (keyCode == android.view.KeyEvent.KEYCODE_BACK) return;   // Back cancels, it is not a button
                // A scancode is the more specific button: the same keycode can cover several.
                String button = scanCode > 0 ? "scan:" + scanCode : String.valueOf(keyCode);
                Toast.makeText(this, getString(R.string.remote_captured, buttonLabel(button)), Toast.LENGTH_SHORT).show();
                pickTarget(button);
            });
        });
    }

    private void cancelCapture() {
        capturing = false;
        InputKeyService.cancelCapture();
        handler.removeCallbacksAndMessages(null);
    }

    private void save(String button, String target) {
        List<String> own = RemoteButtonMap.parse(choices.getString(RemoteButtonMap.PREFS_KEY, ""));
        own.removeIf(entry -> button.equals(RemoteButtonMap.button(entry)));
        own.add(RemoteButtonMap.entry(button, target));
        choices.edit().putString(RemoteButtonMap.PREFS_KEY, RemoteButtonMap.join(own)).apply();
        apply();
        Toast.makeText(this, target.isEmpty() ? R.string.remote_removed : R.string.remote_saved,
                Toast.LENGTH_SHORT).show();
        build();
    }

    private void reset() {
        choices.edit().remove(RemoteButtonMap.PREFS_KEY).apply();
        apply();
        build();
    }

    /** The helpers re-read the list they were bound with; binding again would need a Settings visit. */
    private void apply() {
        InputKeyService.reload(this);
    }

    private boolean keyboardServiceOn() {
        try {
            String enabled = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (enabled == null) return false;
            // Android writes the service either as "package/.Service" or with the class's full name.
            String shortForm = getPackageName() + "/." + InputKeyService.class.getSimpleName();
            String longForm = getPackageName() + "/" + InputKeyService.class.getName();
            for (String service : enabled.split(":")) {
                if (service.equalsIgnoreCase(shortForm) || service.equalsIgnoreCase(longForm)) return true;
            }
        } catch (RuntimeException ignored) {
            // Settings is unreadable here: treat the helper as off.
        }
        return false;
    }

    private void openAccessibility() {
        try {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, R.string.not_available, Toast.LENGTH_LONG).show();
        }
    }

    /** "YouTube", "Rojo", ... for this remote; the raw number for a button nobody named yet. */
    private String buttonLabel(String button) {
        int scan = RemoteButtonMap.scancode(button);
        if (scan >= 0) {
            switch (scan) {
                case 379: return getString(R.string.remote_scan_379);
                case 398: return getString(R.string.remote_scan_398);
                case 399: return getString(R.string.remote_scan_399);
                case 400: return getString(R.string.remote_scan_400);
                case 401: return getString(R.string.remote_scan_401);
                default: return getString(R.string.remote_scan_button, scan);
            }
        }
        return getString(R.string.remote_key_button, button);
    }

    private String targetLabel(String target) {
        if (target == null || target.isEmpty()) return getString(R.string.remote_nothing);
        if (target.startsWith("input:")) return getString(R.string.remote_target_input);
        switch (target) {
            case "inputs": return getString(R.string.remote_target_inputs);
            case "back": return getString(R.string.remote_target_back);
            case "home": return getString(R.string.remote_target_home);
            case "recents": return getString(R.string.remote_target_recents);
            case "mute": return getString(R.string.remote_target_mute);
            case "sleep": return getString(R.string.remote_target_sleep);
            case "screensaver": return getString(R.string.remote_target_screensaver);
            case "settings": return getString(R.string.remote_target_settings);
            case "wifi": return getString(R.string.remote_target_wifi);
            case "library": return getString(R.string.remote_target_library);
            case "ignore": return getString(R.string.remote_target_ignore);
            default:
                try {
                    PackageManager pm = getPackageManager();
                    return pm.getApplicationLabel(pm.getApplicationInfo(target, 0)).toString();
                } catch (PackageManager.NameNotFoundException e) {
                    return target;
                }
        }
    }

    // ---- small view helpers, so every row looks like the rest of Launcher settings ----------------------

    private TextView title(int string, int size) {
        TextView view = text(getString(string), size);
        view.setTextColor(0xFFFFFFFF);
        view.setPadding(0, 0, 0, 0);
        return view;
    }

    private TextView row(String label, View.OnClickListener click) {
        TextView view = new TextView(this, null, 0, R.style.SettingsRow);
        view.setText(label);
        view.setOnClickListener(click);
        return view;
    }

    private TextView text(String label, int size) {
        TextView view = new TextView(this);
        view.setText(label);
        view.setTextSize(size);
        view.setGravity(Gravity.START);
        return view;
    }

    private LinearLayout.LayoutParams withTop(int dp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Math.round(dp * getResources().getDisplayMetrics().density);
        return lp;
    }

    /** The row height from SettingsRow, which a LayoutParams made here would otherwise override with wrap. */
    private LinearLayout.LayoutParams rowParams(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.round(52 * getResources().getDisplayMetrics().density));
        lp.topMargin = Math.round(topDp * getResources().getDisplayMetrics().density);
        return lp;
    }
}
