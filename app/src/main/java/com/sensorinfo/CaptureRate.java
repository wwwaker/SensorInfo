package com.sensorinfo;

import android.content.Context;

enum CaptureRate {
    CALLBACK(0), HZ_50(50), HZ_25(25), HZ_10(10), HZ_5(5);

    private static final String KEY = "sensor_log_rate";
    final int hz;

    CaptureRate(int hz) { this.hz = hz; }

    long intervalMs() { return hz == 0 ? 0 : 1000L / hz; }

    String label(Context context) {
        return hz == 0 ? context.getString(R.string.rate_callback) : context.getString(R.string.rate_hz, hz);
    }

    static CaptureRate selected(Context context) {
        int hz = CaptureOptions.preferences(context).getInt(KEY, 0);
        for (CaptureRate rate : values()) if (rate.hz == hz) return rate;
        return CALLBACK;
    }

    void save(Context context) {
        CaptureOptions.preferences(context).edit().putInt(KEY, hz).apply();
    }
}
