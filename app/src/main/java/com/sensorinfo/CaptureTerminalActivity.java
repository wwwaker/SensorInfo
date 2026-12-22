package com.sensorinfo;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.WindowInsets;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Locale;

public final class CaptureTerminalActivity extends Activity {
    private static final int TEXT = 0xFF19342E;
    private static final int GREEN = 0xFF146B5D;
    private static final int BACKGROUND = 0xFFF1F5F2;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView status;
    private TextView readings;
    private String batteryReadings = "等待读数";
    private String lastReadings;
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

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(BACKGROUND);
        page.setPadding(dp(20), dp(12), dp(20), dp(12));
        if (Build.VERSION.SDK_INT >= 35) {
            page.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(bars.left + dp(20), bars.top + dp(12), bars.right + dp(20), bars.bottom + dp(12));
                return WindowInsets.CONSUMED;
            });
        }

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        ImageButton back = new ImageButton(this);
        back.setImageResource(R.drawable.ic_back);
        back.setImageTintList(ColorStateList.valueOf(GREEN));
        back.setContentDescription("返回");
        back.setBackground(surface(BACKGROUND, 12));
        back.setOnClickListener(view -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(-2, -2);
        titleParams.leftMargin = dp(8);
        header.addView(text("采集终端", 25, TEXT, true), titleParams);
        page.addView(header);

        status = text("", 13, GREEN, true);
        status.setPadding(dp(12), 0, dp(12), dp(8));
        addWithGap(page, status, -2, 6);

        ScrollView scroll = new ScrollView(this);
        readings = text("", 15, TEXT, false);
        readings.setPadding(dp(12), dp(8), dp(12), dp(12));
        readings.setLineSpacing(dp(3), 1);
        scroll.addView(readings);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(page);
        render();
    }

    private void render() {
        long rows = SensorCaptureService.recordedRows();
        String summary = rows < 0 ? "未采集" : "正在采集 · 已写入 " + rows + " 条记录";
        if (!summary.contentEquals(status.getText())) status.setText(summary);
        StringBuilder details = new StringBuilder();
        if (rows < 0) {
            details.append("开始采集后显示实时读数。");
        } else {
            appendPanel(details, "运动与姿态", SensorCaptureService.Panel.MOTION);
            appendPanel(details, "环境", SensorCaptureService.Panel.ENVIRONMENT);
            appendPanel(details, "GPS 定位", SensorCaptureService.Panel.GPS);
            appendPanel(details, "周边 Wi‑Fi", SensorCaptureService.Panel.WIFI);
        }
        details.append("\n\n电池\n").append(batteryReadings);
        String value = details.toString();
        if (value.equals(lastReadings)) return;
        lastReadings = value;
        SpannableString styled = new SpannableString(value);
        int start = 0;
        for (String block : value.split("\n\n")) {
            int end = block.indexOf('\n');
            if (end > 0) styled.setSpan(new StyleSpan(Typeface.BOLD), start, start + end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            start += block.length() + 2;
        }
        readings.setText(styled);
    }

    private static void appendPanel(StringBuilder details, String heading, SensorCaptureService.Panel panel) {
        if (details.length() > 0) details.append("\n\n");
        details.append(heading).append('\n').append(SensorCaptureService.terminalDetails(panel));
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

    private static String batterySummary(Intent intent) {
        int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        int temperature = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE);
        int voltage = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1);
        String technology = intent.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY);
        String status;
        switch (intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)) {
            case BatteryManager.BATTERY_STATUS_CHARGING: status = "充电中"; break;
            case BatteryManager.BATTERY_STATUS_DISCHARGING: status = "放电中"; break;
            case BatteryManager.BATTERY_STATUS_NOT_CHARGING: status = "未充电"; break;
            case BatteryManager.BATTERY_STATUS_FULL: status = "已充满"; break;
            default: status = "未知";
        }
        String health;
        switch (intent.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN)) {
            case BatteryManager.BATTERY_HEALTH_GOOD: health = "良好"; break;
            case BatteryManager.BATTERY_HEALTH_OVERHEAT: health = "过热"; break;
            case BatteryManager.BATTERY_HEALTH_DEAD: health = "失效"; break;
            case BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE: health = "过压"; break;
            case BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE: health = "故障"; break;
            case BatteryManager.BATTERY_HEALTH_COLD: health = "过冷"; break;
            default: health = "未知";
        }
        return String.format(Locale.US, "电量\n%s\n\n温度\n%s\n\n电压\n%s\n\n状态\n%s\n\n健康\n%s\n\n技术\n%s",
                level < 0 || scale <= 0 ? "未知" : Math.round(100f * level / scale) + "%",
                temperature == Integer.MIN_VALUE ? "未知" : String.format(Locale.US, "%.1f °C", temperature / 10f),
                voltage < 0 ? "未知" : String.format(Locale.US, "%.3f V", voltage / 1000f),
                status, health, technology == null || technology.isEmpty() ? "未知" : technology);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
