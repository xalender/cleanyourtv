package com.gathin.tvhome;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * Fork only: the themes kept on the TV under the launcher's files/themes/ directory, picked with the
 * remote. Picking one copies it over the active overlay files ThemeLibrary.apply and Home rebuilds on
 * resume (the settings revision moved), so no computer and no rebuild are needed. The dock stays the one
 * in config.xml: a theme never replaces it.
 */
public final class ThemesActivity extends Activity {

    private LinearLayout rows;

    @Override
    protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(LauncherLocale.wrap(base));   // locale
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_themes);
        rows = findViewById(R.id.rows);
        build();
    }

    private void build() {
        rows.removeAllViews();
        rows.addView(title(R.string.themes_title, 34));
        TextView hint = text(getString(R.string.themes_help), 14);
        hint.setTextColor(0xFFACB8C1);
        rows.addView(hint, withTop(10));

        List<String> names = ThemeLibrary.names(this);
        String active = ThemeLibrary.active(this);
        boolean overlay = ThemeLibrary.hasOverlay(this);

        View first = null;
        TextView none = row(currentLabel(getString(R.string.theme_none), active.isEmpty() && !overlay),
                v -> pick(""));
        rows.addView(none, rowParams(28));
        first = none;

        for (String name : names) {
            final String theme = name;
            TextView row = row(currentLabel(name, name.equalsIgnoreCase(active)), v -> pick(theme));
            rows.addView(row, rowParams(8));
        }
        if (names.isEmpty()) {
            TextView empty = text(getString(R.string.themes_empty), 16);
            empty.setTextColor(0xFFACB8C1);
            rows.addView(empty, withTop(18));
        }
        if (first != null) first.requestFocus();
    }

    /** The active row is marked with a bullet so the remote user sees which theme Home is showing. */
    private String currentLabel(String label, boolean current) {
        return current ? "\u25CF  " + label : label;
    }

    private void pick(String name) {
        if (!ThemeLibrary.apply(this, name)) {
            Toast.makeText(this, R.string.themes_failed, Toast.LENGTH_LONG).show();
            return;
        }
        // Home rebuilds when it next resumes because the change count moved (LauncherSettingsActivity.changed).
        SharedPreferences prefs = getSharedPreferences(Config.SETTINGS_NAME, MODE_PRIVATE);
        prefs.edit().putLong(Config.SETTINGS_REVISION_KEY,
                prefs.getLong(Config.SETTINGS_REVISION_KEY, 0) + 1).apply();
        Toast.makeText(this, name.isEmpty() ? R.string.theme_cleared : R.string.theme_applied,
                Toast.LENGTH_SHORT).show();
        build();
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
