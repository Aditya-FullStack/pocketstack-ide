package com.nj.pocketweb;

import com.nj.pocketweb.settings.Settings;

import android.app.Application;

/** Applies the saved theme before any activity inflates. */
public class PocketWebApp extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        CrashLog.install(this);
        Settings.applyTheme(this);
        Sounds.setEnabled(Settings.soundsEnabled(this));
    }
}
