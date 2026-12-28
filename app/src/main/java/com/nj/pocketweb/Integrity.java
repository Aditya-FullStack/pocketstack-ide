package com.nj.pocketweb;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;

import java.io.File;
import java.io.FileInputStream;
import java.security.MessageDigest;

/**
 * Tamper protection for the app itself.
 *
 * <ul>
 *   <li>{@link #signatureOk} - the APK must be signed with the NJ release certificate.</li>
 *   <li>{@link #verifyApkHash} - the APK file's SHA-256 is sent to the server, which answers
 *       "ok" or "bad". The accepted list never leaves the server.</li>
 * </ul>
 */
public final class Integrity {

    /** SHA-256 of the release signing certificate (upper case, no colons). */
    private static final String CERT_SHA256 =
            "6CE520E0D7B55FD7D523D4CEE36BB56D4616F2F9DFE379DA3204D775FF1372E9";

    private Integrity() {
    }

    /** True when the APK is signed with our release key. */
    public static boolean signatureOk(Context ctx) {
        try {
            PackageManager pm = ctx.getPackageManager();
            Signature[] signatures;
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                PackageInfo info = pm.getPackageInfo(ctx.getPackageName(),
                        PackageManager.GET_SIGNING_CERTIFICATES);
                if (info.signingInfo == null) {
                    return false;
                }
                signatures = info.signingInfo.getApkContentsSigners();
            } else {
                PackageInfo info = pm.getPackageInfo(ctx.getPackageName(),
                        PackageManager.GET_SIGNATURES);
                signatures = info.signatures;
            }
            if (signatures == null) {
                return false;
            }
            for (Signature sig : signatures) {
                if (CERT_SHA256.equalsIgnoreCase(sha256(sig.toByteArray()))) {
                    return true;
                }
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    /** SHA-256 of the installed APK file, or "" when it cannot be read. */
    public static String apkSha256(Context ctx) {
        try {
            return sha256File(new File(ctx.getPackageCodePath()));
        } catch (Exception e) {
            return "";
        }
    }

    /** SHA-256 of the signing certificate actually on this APK ("" when it cannot be read). */
    public static String signatureFingerprint(Context ctx) {
        try {
            PackageManager pm = ctx.getPackageManager();
            Signature[] signatures;
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                PackageInfo info = pm.getPackageInfo(ctx.getPackageName(),
                        PackageManager.GET_SIGNING_CERTIFICATES);
                signatures = info.signingInfo == null ? null
                        : info.signingInfo.getApkContentsSigners();
            } else {
                PackageInfo info = pm.getPackageInfo(ctx.getPackageName(),
                        PackageManager.GET_SIGNATURES);
                signatures = info.signatures;
            }
            if (signatures == null || signatures.length == 0) {
                return "";
            }
            return sha256(signatures[0].toByteArray());
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * Blocking: sends this APK's hash (and signature fingerprint) to the server and returns true
     * unless the server says "bad". A network failure does not block the app - the server logs
     * the mismatch and the owner sees it as a tamper report.
     */
    public static boolean verifyApkHash(Context ctx) {
        String mine = apkSha256(ctx);
        if (mine.isEmpty()) {
            return true;
        }
        String verdict = com.nj.pocketweb.cloud.SupabaseAuth.integrityCheck(ctx,
                DeviceId.get(ctx), mine, signatureFingerprint(ctx),
                com.nj.pocketweb.BuildConfig.VERSION_NAME);
        return verdict == null || !"bad".equalsIgnoreCase(verdict);
    }

    private static String sha256File(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) > 0) {
                digest.update(buffer, 0, read);
            }
        }
        return hex(digest.digest());
    }

    private static String sha256(byte[] data) throws Exception {
        return hex(MessageDigest.getInstance("SHA-256").digest(data));
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString().toUpperCase(java.util.Locale.US);
    }
}
