package com.pocketstack.ide.runtime;

import com.pocketstack.ide.project.ProjectStore;

import android.content.Context;
import android.content.res.AssetManager;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * First-launch extraction of everything that is data rather than code:
 * Apache modules (fallback path), php.ini, and the zipped Python standard library.
 *
 * <p>Executable binaries never live here - they are shipped as {@code lib*.so} in
 * {@code jniLibs} so that Android extracts them into {@code nativeLibraryDir} with the
 * executable bit set (see docs/SETUP_BINARIES.md).
 */
public final class AssetInstaller {

    private static final String TAG = "AssetInstaller";

    private AssetInstaller() {
    }

    public static File apacheDir(Context ctx) {
        return new File(ctx.getFilesDir(), "apache");
    }

    public static File modulesDir(Context ctx) {
        return new File(ctx.getFilesDir(), "apache_modules");
    }

    public static File pythonHome(Context ctx) {
        return new File(ctx.getFilesDir(), "python");
    }

    public static File npmHome(Context ctx) {
        return new File(ctx.getFilesDir(), "node/npm");
    }

    public static File tmpDir(Context ctx) {
        return new File(ctx.getFilesDir(), "tmp");
    }

    /** Idempotent. Safe to call on every start. */
    public static void ensureLayout(Context ctx) throws IOException {
        mkdirs(apacheDir(ctx));
        mkdirs(new File(apacheDir(ctx), "logs"));
        mkdirs(modulesDir(ctx));
        mkdirs(pythonHome(ctx));
        mkdirs(tmpDir(ctx));

        copyAssetTree(ctx, "apache_modules", modulesDir(ctx));
        // pip ships as a wheel inside the APK; running "python pip.whl install ..." works
        // without ensurepip (Termux's python has no bundled wheels).
        copyAssetFile(ctx, "pip.whl", new File(new File(pythonHome(ctx), "wheels"), "pip.whl"));
        if (!new File(npmHome(ctx), "bin/npm-cli.js").isFile()) {
            unzipAssetIfPresent(ctx, "npm.zip", new File(ctx.getFilesDir(), "node"));
        }
        copyAssetTree(ctx, "php", new File(ctx.getFilesDir(), "php"));
        // Unpack the stdlib only once: it is ~5 MB and would slow every start.
        File marker = new File(pythonHome(ctx), ".stdlib-ok");
        if (!marker.isFile()) {
            unzipAssetIfPresent(ctx, stdlibAsset(), pythonHome(ctx));
            try {
                ProjectStore.writeText(marker, stdlibAsset());
            } catch (IOException ignored) {
                // Next start simply unpacks again.
            }
        }
    }

    /** Python ships one stdlib zip per ABI because lib-dynload is architecture specific. */
    public static String stdlibAsset() {
        String abi = android.os.Build.SUPPORTED_ABIS.length > 0
                ? android.os.Build.SUPPORTED_ABIS[0] : "arm64-v8a";
        return abi.startsWith("arm64") ? "python_stdlib-arm64.zip" : "python_stdlib-arm.zip";
    }

    public static void copyAssetFile(Context ctx, String assetName, File dest) {
        if (dest.isFile() && dest.length() > 0) {
            return;
        }
        File parent = dest.getParentFile();
        if (parent != null) {
            mkdirs(parent);
        }
        try (InputStream in = ctx.getAssets().open(assetName)) {
            ProjectStore.copyStream(in, dest);
        } catch (IOException e) {
            Log.i(TAG, "Optional asset not bundled: " + assetName);
        }
    }

    public static void copyAssetTree(Context ctx, String assetPath, File dest) {
        AssetManager am = ctx.getAssets();
        String[] children;
        try {
            children = am.list(assetPath);
        } catch (IOException e) {
            Log.w(TAG, "Cannot list asset " + assetPath, e);
            return;
        }
        if (children == null || children.length == 0) {
            return;
        }
        mkdirs(dest);
        for (String child : children) {
            String childAsset = assetPath + "/" + child;
            File childDest = new File(dest, child);
            String[] grandChildren;
            try {
                grandChildren = am.list(childAsset);
            } catch (IOException e) {
                grandChildren = new String[0];
            }
            if (grandChildren != null && grandChildren.length > 0) {
                copyAssetTree(ctx, childAsset, childDest);
                continue;
            }
            try (InputStream in = am.open(childAsset)) {
                ProjectStore.copyStream(in, childDest);
            } catch (IOException e) {
                Log.w(TAG, "Cannot copy asset " + childAsset, e);
            }
        }
    }

    public static void unzipAssetIfPresent(Context ctx, String assetName, File dest) throws IOException {
        try (InputStream raw = ctx.getAssets().open(assetName)) {
            unzip(raw, dest);
        } catch (IOException missing) {
            Log.i(TAG, "Optional asset not bundled: " + assetName);
        }
    }

    public static void unzip(InputStream raw, File dest) throws IOException {
        mkdirs(dest);
        try (ZipInputStream zip = new ZipInputStream(raw)) {
            ZipEntry entry;
            byte[] buf = new byte[8192];
            while ((entry = zip.getNextEntry()) != null) {
                File out = new File(dest, entry.getName());
                if (entry.isDirectory()) {
                    mkdirs(out);
                    continue;
                }
                File parent = out.getParentFile();
                if (parent != null) {
                    mkdirs(parent);
                }
                try (FileOutputStream fos = new FileOutputStream(out)) {
                    int n;
                    while ((n = zip.read(buf)) > 0) {
                        fos.write(buf, 0, n);
                    }
                }
            }
        }
    }

    private static void mkdirs(File dir) {
        if (!dir.exists() && !dir.mkdirs()) {
            Log.w(TAG, "mkdirs failed: " + dir);
        }
    }
}
