package com.pocketstack.ide;

import android.app.Application;

/** Applies the saved theme before any activity inflates. */
public class PocketStackApp extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        Settings.applyTheme(this);
    }
}
