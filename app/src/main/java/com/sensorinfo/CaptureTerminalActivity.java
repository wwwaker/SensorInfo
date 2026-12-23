package com.sensorinfo;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.WindowInsets;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;

public final class CaptureTerminalActivity extends Activity {
    private static final int TEXT = 0xFF19342E;
    private static final int GREEN = 0xFF146B5D;
    private static final int MUTED = 0xFF536B63;
    private static final int BACKGROUND = 0xFFF1F5F2;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView status;
    private TextView rate;
    private TextView motion;
    private TextView gps;
    private TextView environment;
    private TextView wifi;
    private TextView battery;
    private String batteryReadings;
    private boolean landscape;
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            render();
            handler.postDelayed(this, 500);
        }
    };
    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            batteryReadings = batterySummary(intent);
            render();
        }
    };

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(AppLanguage.context(base));
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        batteryReadings = getString(R.string.waiting_readings);
        landscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        int verticalPadding = landscape ? 6 : 12;
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(BACKGROUND);
        page.setPadding(dp(20), dp(verticalPadding), dp(20), dp(verticalPadding));
        if (Build.VERSION.SDK_INT >= 35) {
            page.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(bars.left + dp(20), bars.top + dp(verticalPadding),
                        bars.right + dp(20), bars.bottom + dp(verticalPadding));
                return WindowInsets.CONSUMED;
            });
        }

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        ImageButton back = new ImageButton(this);
        back.setImageResource(R.drawable.ic_back);
        back.setImageTintList(ColorStateList.valueOf(GREEN));
        back.setContentDescription(getString(R.string.back));
        back.setBackground(surface(BACKGROUND, 12));
        back.setOnClickListener(view -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(-2, -2);
        titleParams.leftMargin = dp(8);
        header.addView(text(getString(R.string.terminal), landscape ? 21 : 25, TEXT, true), titleParams);
        page.addView(header);

        LinearLayout metrics = new LinearLayout(this);
        metrics.setGravity(Gravity.CENTER_VERTICAL);
        metrics.setPadding(dp(10), dp(4), dp(4), dp(4));
        status = text("", 13, GREEN, true);
        status.setFontFeatureSettings("tnum");
        metrics.addView(status, new LinearLayout.LayoutParams(0, -2, 1));
        rate = text("", 12, GREEN, true);
        rate.setPadding(dp(9), dp(5), dp(9), dp(5));
        rate.setBackground(surface(0xFFE0EDE7, 8));
        LinearLayout.LayoutParams rateParams = new LinearLayout.LayoutParams(-2, -2);
        rateParams.leftMargin = dp(8);
        metrics.addView(rate, rateParams);
        if (landscape) {
            LinearLayout.LayoutParams metricsParams = new LinearLayout.LayoutParams(0, -2, 1f);
            metricsParams.leftMargin = dp(18);
            header.addView(metrics, metricsParams);
        } else {
            addWithGap(page, metrics, -2, 4);
        }

        LinearLayout dashboard = new LinearLayout(this);
        dashboard.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams dashboardParams = new LinearLayout.LayoutParams(-1, 0, 1);
        if (landscape) dashboardParams.topMargin = dp(6);
        page.addView(dashboard, dashboardParams);

        if (landscape) {
            dashboard.setOrientation(LinearLayout.HORIZONTAL);
            motion = addPanel(dashboard, R.string.motion, 1.08f);
            LinearLayout location = addColumn(dashboard, 1, true);
            gps = addPanel(location, R.string.gps, 1.30f);
            battery = addPanel(location, R.string.battery, 1);
            LinearLayout device = addColumn(dashboard, 0.92f, true);
            environment = addPanel(device, R.string.environment, 1.30f);
            wifi = addPanel(device, R.string.nearby_wifi, 1);
        } else {
            buildPortrait(dashboard);
        }
        setContentView(page);
        render();
    }

    private void buildPortrait(LinearLayout dashboard) {
        LinearLayout columns = new LinearLayout(this);
        dashboard.addView(columns, new LinearLayout.LayoutParams(-1, 0, 2.5f));
        LinearLayout sensors = addColumn(columns, 1.14f, false);
        LinearLayout device = addColumn(columns, 1, true);
        motion = addPanel(sensors, R.string.motion, 1.85f);
        environment = addPanel(sensors, R.string.environment, 1);
        gps = addPanel(device, R.string.gps, 1.25f);
        battery = addPanel(device, R.string.battery, 1);
        wifi = addPanel(dashboard, R.string.nearby_wifi, 0.46f);
    }

    private LinearLayout addColumn(LinearLayout dashboard, float weight, boolean hasLeftGap) {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -1, weight);
        if (hasLeftGap) params.leftMargin = dp(6);
        dashboard.addView(column, params);
        return column;
    }

    private LinearLayout.LayoutParams weightedRow(float weight) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, 0, weight);
        return params;
    }

    private TextView addPanel(LinearLayout row, int heading, float weight) {
        boolean wifiPanel = heading == R.string.nearby_wifi;
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(11), dp(7), dp(11), dp(6));
        panel.setBackground(surface(0xFFFFFFFF, 12));
        LinearLayout.LayoutParams params = row.getOrientation() == LinearLayout.VERTICAL
                ? weightedRow(weight) : new LinearLayout.LayoutParams(0, -1, weight);
        if (row.getOrientation() == LinearLayout.VERTICAL && (!landscape || row.getChildCount() > 0)) {
            params.topMargin = dp(6);
        }
        row.addView(panel, params);

        TextView title = text(getString(heading) + (wifiPanel ? "  ›" : ""), 14, GREEN, true);
        title.setSingleLine(true);
        panel.addView(title);
        TextView body = text("", 13, TEXT, false);
        body.setFontFeatureSettings("tnum");
        body.setIncludeFontPadding(false);
        if (Build.VERSION.SDK_INT >= 26) {
            int maxSize = landscape || heading == R.string.motion ? 13 : 14;
            body.setAutoSizeTextTypeUniformWithConfiguration(8, maxSize, 1, TypedValue.COMPLEX_UNIT_SP);
        }
        LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(-1, 0, 1);
        bodyParams.topMargin = dp(4);
        panel.addView(body, bodyParams);
        if (wifiPanel) {
            panel.setOnClickListener(view -> new AlertDialog.Builder(this)
                    .setTitle(R.string.nearby_wifi)
                    .setMessage(SensorCaptureService.terminalDetails(this, SensorCaptureService.Panel.WIFI))
                    .setPositiveButton(R.string.close, null).show());
            panel.setContentDescription(getString(R.string.wifi_details));
        }
        return body;
    }

    private void render() {
        long rows = SensorCaptureService.recordedRows();
        String activity = rows < 0 ? getString(R.string.not_recording) : getString(R.string.row_count, rows);
        setReadings(status, activity);
        status.setTextColor(rows < 0 ? MUTED : GREEN);
        setReadings(rate, SensorCaptureService.currentRate(this).label(this));
        setReadings(motion, readPanel(rows, SensorCaptureService.Panel.MOTION));
        setReadings(gps, readPanel(rows, SensorCaptureService.Panel.GPS));
        setReadings(environment, readPanel(rows, SensorCaptureService.Panel.ENVIRONMENT));
        setReadings(wifi, SensorCaptureService.wifiOverview(this));
        setReadings(battery, batteryReadings);
    }

    private CharSequence readPanel(long rows, SensorCaptureService.Panel panel) {
        if (rows < 0) return getString(R.string.no_reading);
        String details = SensorCaptureService.terminalDetails(this, panel);
        if (panel == SensorCaptureService.Panel.GPS) return details;
        SpannableStringBuilder display = new SpannableStringBuilder();
        for (String item : details.split("\n\n")) {
            if (display.length() > 0) display.append('\n');
            int lineBreak = item.indexOf('\n');
            if (lineBreak > 0) {
                int start = display.length();
                display.append(item, 0, lineBreak);
                int labelEnd = display.length();
                boolean inline = landscape && item.indexOf('\n', lineBreak + 1) < 0;
                display.append(inline ? "  " : "\n");
                int valueStart = display.length();
                display.append(item, lineBreak + 1, item.length());
                display.setSpan(new ForegroundColorSpan(MUTED), start, labelEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                display.setSpan(new RelativeSizeSpan(0.9f), start, labelEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                display.setSpan(new StyleSpan(Typeface.BOLD), valueStart, display.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else {
                display.append(item);
            }
        }
        return display;
    }

    private static void setReadings(TextView view, CharSequence value) {
        if (!android.text.TextUtils.equals(value, view.getText())) view.setText(value);
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(null, Typeface.BOLD);
        return view;
    }

    private void addWithGap(LinearLayout parent, android.view.View view, int height, int gap) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, height);
        params.topMargin = dp(gap);
        parent.addView(view, params);
    }

    private RippleDrawable surface(int color, int corners) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(corners));
        return new RippleDrawable(ColorStateList.valueOf(0x240F4036), shape, null);
    }

    @Override protected void onStart() {
        super.onStart();
        registerReceiver(batteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        handler.post(refresh);
    }

    @Override protected void onStop() {
        handler.removeCallbacks(refresh);
        unregisterReceiver(batteryReceiver);
        super.onStop();
    }

    private String batterySummary(Intent intent) {
        int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        int temperature = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE);
        int voltage = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1);
        String technology = intent.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY);
        String status;
        switch (intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)) {
            case BatteryManager.BATTERY_STATUS_CHARGING: status = getString(R.string.charging); break;
            case BatteryManager.BATTERY_STATUS_DISCHARGING: status = getString(R.string.discharging); break;
            case BatteryManager.BATTERY_STATUS_NOT_CHARGING: status = getString(R.string.not_charging); break;
            case BatteryManager.BATTERY_STATUS_FULL: status = getString(R.string.full); break;
            default: status = getString(R.string.unknown);
        }
        String health;
        switch (intent.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN)) {
            case BatteryManager.BATTERY_HEALTH_GOOD: health = getString(R.string.good); break;
            case BatteryManager.BATTERY_HEALTH_OVERHEAT: health = getString(R.string.overheat); break;
            case BatteryManager.BATTERY_HEALTH_DEAD: health = getString(R.string.dead); break;
            case BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE: health = getString(R.string.over_voltage); break;
            case BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE: health = getString(R.string.failure); break;
            case BatteryManager.BATTERY_HEALTH_COLD: health = getString(R.string.cold); break;
            default: health = getString(R.string.unknown);
        }
        return getString(R.string.battery_summary,
                level < 0 || scale <= 0 ? getString(R.string.unknown) : Math.round(100f * level / scale) + "%",
                temperature == Integer.MIN_VALUE ? getString(R.string.unknown) : String.format(Locale.US, "%.1f °C", temperature / 10f),
                voltage < 0 ? getString(R.string.unknown) : String.format(Locale.US, "%.3f V", voltage / 1000f),
                status, health, technology == null || technology.isEmpty() ? getString(R.string.unknown) : technology);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
