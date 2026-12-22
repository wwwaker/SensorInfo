package com.sensorinfo;

import android.content.Context;
import android.content.SharedPreferences;

enum CaptureOptions {
    ACCELEROMETER("加速度"), GYROSCOPE("陀螺仪"), MAGNETIC("磁力计"), GRAVITY("重力"),
    PRESSURE("气压"), LIGHT("光照"), TEMPERATURE("环境温度"),
    ATTITUDE("姿态与旋转矩阵（需要磁力计和重力）"), GPS("GPS 定位"), WIFI("周边 Wi‑Fi");

    final String label;

    CaptureOptions(String label) { this.label = label; }

    static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("capture_options", Context.MODE_PRIVATE);
    }

    boolean enabled(SharedPreferences preferences) {
        return preferences.getBoolean(name(), true);
    }
}
