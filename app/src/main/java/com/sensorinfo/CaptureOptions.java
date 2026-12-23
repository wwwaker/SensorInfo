package com.sensorinfo;

import android.content.Context;
import android.content.SharedPreferences;

enum CaptureOptions {
    ACCELEROMETER(R.string.accelerometer), GYROSCOPE(R.string.gyroscope), MAGNETIC(R.string.magnetic), GRAVITY(R.string.gravity),
    PRESSURE(R.string.pressure), LIGHT(R.string.light), TEMPERATURE(R.string.temperature),
    ATTITUDE(R.string.attitude_option), GPS(R.string.gps), WIFI(R.string.nearby_wifi);

    final int label;

    CaptureOptions(int label) { this.label = label; }

    static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("capture_options", Context.MODE_PRIVATE);
    }

    boolean enabled(SharedPreferences preferences) {
        return preferences.getBoolean(name(), true);
    }
}
