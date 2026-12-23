package com.sensorinfo;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

import java.util.Locale;

final class AppLanguage {
    private static final String ENGLISH = "english";

    private AppLanguage() { }

    static boolean isEnglish(Context context) {
        return preferences(context).getBoolean(ENGLISH, false);
    }

    static void setEnglish(Context context, boolean english) {
        preferences(context).edit().putBoolean(ENGLISH, english).apply();
    }

    static Context context(Context base) {
        Configuration config = new Configuration(base.getResources().getConfiguration());
        config.setLocale(isEnglish(base) ? Locale.ENGLISH : Locale.SIMPLIFIED_CHINESE);
        return base.createConfigurationContext(config);
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("app_language", Context.MODE_PRIVATE);
    }
}
