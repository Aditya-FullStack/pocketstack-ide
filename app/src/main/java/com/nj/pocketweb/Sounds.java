package com.nj.pocketweb;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Build;

/**
 * Event sounds, synthesised on the phone - no audio files in the APK.
 *
 * <p>Each cue is a short tone burst built in memory and played once through a small AudioTrack.
 * A cue never throws: on a device that refuses audio the app just stays silent.
 */
public final class Sounds {

    public static final int TAP = 0;
    public static final int SAVE = 1;
    public static final int SUCCESS = 2;
    public static final int ERROR = 3;
    public static final int START = 4;
    public static final int EXPORT = 5;
    public static final int ALERT = 6;

    private static final int RATE = 22050;
    private static volatile boolean enabled = true;

    private Sounds() {
    }

    /** Turns all event sounds on or off (the choice is remembered by Settings). */
    public static void setEnabled(boolean on) {
        enabled = on;
    }

    public static boolean isEnabled() {
        return enabled;
    }

    /** Plays one cue. Safe to call from any thread. */
    public static void play(Context ctx, int cue) {
        if (!enabled || ctx == null) {
            return;
        }
        try {
            final short[] samples = samplesFor(cue);
            new Thread(() -> playSamples(samples), "sound").start();
        } catch (Exception ignored) {
            // Sound is decoration: never let it break an action.
        }
    }

    private static void playSamples(short[] samples) {
        AudioTrack track = null;
        try {
            int bytes = samples.length * 2;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                track = new AudioTrack.Builder()
                        .setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build())
                        .setAudioFormat(new AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(RATE)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                .build())
                        .setBufferSizeInBytes(bytes)
                        .setTransferMode(AudioTrack.MODE_STATIC)
                        .build();
            } else {
                track = new AudioTrack(android.media.AudioManager.STREAM_MUSIC, RATE,
                        AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT, bytes,
                        AudioTrack.MODE_STATIC);
            }
            track.write(samples, 0, samples.length);
            track.play();
            Thread.sleep(Math.max(80, samples.length * 1000L / RATE + 60));
        } catch (Exception ignored) {
            // Stay silent.
        } finally {
            if (track != null) {
                try {
                    track.stop();
                } catch (Exception ignored) {
                }
                track.release();
            }
        }
    }

    /** Tone bursts per cue: frequency in Hz, length in milliseconds. */
    private static short[] samplesFor(int cue) {
        switch (cue) {
            case SAVE:
                return tones(new int[]{880, 1320}, new int[]{45, 60});
            case SUCCESS:
                return tones(new int[]{660, 880, 1175}, new int[]{55, 55, 110});
            case ERROR:
                return tones(new int[]{300, 200}, new int[]{90, 130});
            case START:
                return tones(new int[]{520, 780}, new int[]{60, 90});
            case EXPORT:
                return tones(new int[]{784, 988, 1319, 1568}, new int[]{45, 45, 45, 120});
            case ALERT:
                return tones(new int[]{1000, 0, 1000}, new int[]{70, 50, 70});
            case TAP:
            default:
                return tones(new int[]{1200}, new int[]{25});
        }
    }

    private static short[] tones(int[] freqs, int[] millis) {
        int total = 0;
        for (int ms : millis) {
            total += RATE * ms / 1000;
        }
        short[] out = new short[total];
        int at = 0;
        for (int i = 0; i < freqs.length; i++) {
            int len = RATE * millis[i] / 1000;
            if (freqs[i] > 0) {
                for (int n = 0; n < len; n++) {
                    double t = (double) n / RATE;
                    // quick attack, gentle decay so the burst does not click
                    double env = Math.min(1.0, n / (RATE * 0.004));
                    env *= Math.max(0.0, 1.0 - (double) n / len);
                    double wave = Math.sin(2 * Math.PI * freqs[i] * t);
                    out[at + n] = (short) (wave * env * 7000);
                }
            }
            at += len;
        }
        return out;
    }
}
