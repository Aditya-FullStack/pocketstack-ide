package com.nj.pocketweb.export.app;

import android.content.Context;
import android.content.res.AssetManager;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Starts the runtime a bundled project needs (PHP, Node or Python) and the Java server in front
 * of it. Everything comes from the APK: the binaries are the lib*.so files in nativeLibraryDir
 * and the stdlib / npm archives are assets.
 */
public class ShellRuntime {

    private final Context ctx;
    private final ShellProject project;
    private final List<Process> processes = new ArrayList<>();
    private ShellServer server;
    /** Port the Java server listens on: the WebView loads this one. */
    private int frontPort;

    public ShellRuntime(Context ctx, ShellProject project) {
        this.ctx = ctx;
        this.project = project;
    }

    /** Blocking: unpack, start the runtime, start the server. Call on a worker thread. */
    public void start() throws IOException {
        try {
            startInternal();
        } catch (IOException | RuntimeException e) {
            stop();
            throw e;
        }
    }

    private void startInternal() throws IOException {
        File www = new File(ctx.getFilesDir(), "www");
        unpackWww(www);
        project.dir = www;
        File libDir = new File(ctx.getApplicationInfo().nativeLibraryDir);
        String type = project.type;

        int phpPort = 0;
        if (ShellProject.TYPE_PHP.equals(type)) {
            File ini = writePhpIni();
            launch(libDir, "php-cgi",
                    new File(libDir, "libphp-cgi.so").getAbsolutePath(),
                    "-b", "127.0.0.1:9000",
                    "-c", ini.getAbsolutePath(),
                    "-d", "memory_limit=128M",
                    "-d", "display_errors=0",
                    "-d", "display_startup_errors=0",
                    "-d", "log_errors=1");
            phpPort = 9000;
            if (!waitForPort(phpPort, 15000)) {
                throw new IOException("php-cgi did not open port " + phpPort);
            }
        } else if (ShellProject.TYPE_NODE.equals(type)) {
            launch(libDir, "node",
                    new File(libDir, "libnode.so").getAbsolutePath(),
                    new File(www, project.entryFile).getName());
            if (!waitForPort(project.port, 20000)) {
                throw new IOException("node did not open port " + project.port);
            }
        } else if (ShellProject.TYPE_PYTHON.equals(type)) {
            unpackPython();
            launch(libDir, "python",
                    new File(libDir, "libpython.so").getAbsolutePath(),
                    new File(www, project.entryFile).getName());
            if (!waitForPort(project.port, 20000)) {
                throw new IOException("python did not open port " + project.port);
            }
        }

        // Node and Python already listen on project.port themselves, so the Java server has to
        // sit on a different port and proxy to them. (Binding the same port failed the start.)
        frontPort = project.port;
        if (ShellProject.TYPE_NODE.equals(type) || ShellProject.TYPE_PYTHON.equals(type)) {
            frontPort = freePort(project.port + 1);
        }
        server = new ShellServer(project, frontPort, phpPort, line -> { });
        server.start();
    }

    /** The port the WebView should load. */
    public int frontPort() {
        return frontPort;
    }

    /** First free port at or after {@code start}, so the proxy never collides with the runtime. */
    private static int freePort(int start) {
        for (int port = start; port < start + 40; port++) {
            try (java.net.ServerSocket probe = new java.net.ServerSocket()) {
                probe.setReuseAddress(true);
                probe.bind(new java.net.InetSocketAddress("127.0.0.1", port), 1);
                return port;
            } catch (IOException ignored) {
                // taken - try the next one
            }
        }
        return start;
    }

    public void stop() {
        if (server != null) {
            server.stop();
        }
        synchronized (processes) {
            for (Process p : processes) {
                p.destroy();
            }
            processes.clear();
        }
    }

    // ---- helpers ----------------------------------------------------------

    private void launch(File libDir, String label, String... command) throws IOException {
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.directory(project.dir);
        pb.redirectErrorStream(true);
        Map<String, String> env = pb.environment();
        env.put("LD_LIBRARY_PATH", libDir.getAbsolutePath());
        env.put("HOME", ctx.getFilesDir().getAbsolutePath());
        env.put("TMPDIR", new File(ctx.getFilesDir(), "tmp").getAbsolutePath());
        env.put("PORT", String.valueOf(project.port));
        File pythonHome = new File(ctx.getFilesDir(), "python");
        env.put("PYTHONHOME", pythonHome.getAbsolutePath());
        env.put("PYTHONPATH", new File(pythonHome, "lib").getAbsolutePath()
                + ":" + project.dir.getAbsolutePath());
        env.put("PATH", libDir.getAbsolutePath() + ":/system/bin");
        new File(ctx.getFilesDir(), "tmp").mkdirs();

        Process proc = pb.start();
        synchronized (processes) {
            processes.add(proc);
        }
        final String prefix = label;
        Thread pump = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    android.util.Log.d("PocketWebShell", "[" + prefix + "] " + line);
                }
            } catch (IOException ignored) {
                // stream closed
            }
        }, "pump-" + label);
        pump.setDaemon(true);
        pump.start();
    }

    private static boolean waitForPort(int port, long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress("127.0.0.1", port), 500);
                return true;
            } catch (IOException e) {
                try {
                    Thread.sleep(200);
                } catch (InterruptedException ie) {
                    return false;
                }
            }
        }
        return false;
    }

    private File writePhpIni() throws IOException {
        File dir = new File(ctx.getFilesDir(), "php");
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("Cannot create " + dir);
        }
        File ini = new File(dir, "php.ini");
        String body = "memory_limit = 128M\n"
                + "upload_max_filesize = 32M\n"
                + "post_max_size = 32M\n"
                + "display_errors = Off\n"
                + "display_startup_errors = Off\n"
                + "log_errors = On\n"
                + "error_log = \"" + new File(dir, "php-error.log").getAbsolutePath() + "\"\n"
                + "error_reporting = E_ALL\n"
                + "html_errors = Off\n"
                + "date.timezone = UTC\n"
                + "sys_temp_dir = \"" + new File(ctx.getFilesDir(), "tmp").getAbsolutePath() + "\"\n"
                + "opcache.enable = 0\n";
        try (FileOutputStream out = new FileOutputStream(ini)) {
            out.write(body.getBytes(StandardCharsets.UTF_8));
        }
        return ini;
    }

    /** Copies assets/www into filesDir/www: PHP, Node and Python need real files, not an asset. */
    private void unpackWww(File www) throws IOException {
        if (!www.exists() && !www.mkdirs()) {
            throw new IOException("Cannot create " + www);
        }
        AssetManager assets = ctx.getAssets();
        List<String> names = new ArrayList<>();
        walk(assets, "www", names);
        for (String path : names) {
            File dest = new File(ctx.getFilesDir(), path);
            File parent = dest.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                throw new IOException("Cannot create " + parent);
            }
            try (InputStream in = assets.open(path);
                 FileOutputStream out = new FileOutputStream(dest)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
            }
        }
    }

    private void walk(AssetManager assets, String path, List<String> out) {
        try {
            String[] kids = assets.list(path);
            if (kids == null || kids.length == 0) {
                out.add(path);
                return;
            }
            for (String kid : kids) {
                walk(assets, path + "/" + kid, out);
            }
        } catch (IOException e) {
            out.add(path);
        }
    }

    /** Build.SUPPORTED_ABIS is API 21; older phones only have the single CPU_ABI. */
    @SuppressWarnings("deprecation")
    private static String firstAbi() {
        if (android.os.Build.VERSION.SDK_INT >= 21
                && android.os.Build.SUPPORTED_ABIS.length > 0) {
            return android.os.Build.SUPPORTED_ABIS[0];
        }
        String abi = android.os.Build.CPU_ABI;
        return abi == null || abi.isEmpty() ? "armeabi-v7a" : abi;
    }

    private void unpackPython() throws IOException {
        File home = new File(ctx.getFilesDir(), "python");
        File marker = new File(home, ".stdlib-ok");
        if (marker.isFile()) {
            return;
        }
        if (!home.exists() && !home.mkdirs()) {
            throw new IOException("Cannot create " + home);
        }
        String abi = firstAbi();
        String asset = abi.startsWith("arm64") ? "python_stdlib-arm64.zip" : "python_stdlib-arm.zip";
        try (InputStream in = ctx.getAssets().open(asset);
             ZipInputStream zip = new ZipInputStream(in)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                File dest = new File(home, entry.getName());
                if (entry.isDirectory()) {
                    dest.mkdirs();
                    continue;
                }
                File parent = dest.getParentFile();
                if (parent != null) {
                    parent.mkdirs();
                }
                try (FileOutputStream out = new FileOutputStream(dest)) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = zip.read(buf)) > 0) {
                        out.write(buf, 0, n);
                    }
                }
            }
        }
        try (FileOutputStream out = new FileOutputStream(marker)) {
            out.write(asset.getBytes(StandardCharsets.UTF_8));
        }
    }
}
