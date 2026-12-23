package com.pocketstack.ide.net;

/** Tiny change counter: the editor bumps it on save, the preview polls it. */
public final class LiveReload {

    private static volatile long version;

    private LiveReload() {
    }

    public static void bump() {
        version++;
    }

    public static long version() {
        return version;
    }
}
