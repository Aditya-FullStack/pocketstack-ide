package com.nj.pocketweb.runtime;

import com.nj.pocketweb.project.Project;
import com.nj.pocketweb.project.ProjectStore;
import com.nj.pocketweb.net.LocalServer;
import com.nj.pocketweb.settings.Settings;

import android.content.Context;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Owns every native process the app runs: Apache, and for proxy project types
 * php-fpm / Node / Python.
 *
 * <p>Binaries are shipped as {@code lib*.so} inside {@code jniLibs/arm64-v8a}, which is what
 * makes them executable on Android 10+ - files in {@code getFilesDir()} cannot be exec'd or
 * dlopen'd there. {@code LD_LIBRARY_PATH} points at {@code nativeLibraryDir} so the binaries
 * find their sibling libraries.
 */
public final class RuntimeManager {

    private static final String TAG = "RuntimeManager";
    private static final int LOG_CAPACITY = 800;

    private static RuntimeManager sInstance;

    private final Context app;
    private final List<String> lines = Collections.synchronizedList(new ArrayList<>());
    private final List<LogSink> sinks = new CopyOnWriteArrayList<>();
    private final Map<String, Process> processes = new LinkedHashMap<>();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile Project current;
    private LocalServer server;

    private RuntimeManager(Context ctx) {
        this.app = ctx.getApplicationContext();
    }

    public static synchronized RuntimeManager get(Context ctx) {
        if (sInstance == null) {
            sInstance = new RuntimeManager(ctx);
        }
        return sInstance;
    }

    /** Receives every log line. Called on a background thread. */
    public interface LogSink {
        void onLog(String line);
    }

    public void addSink(LogSink sink) {
        if (sink != null && !sinks.contains(sink)) {
            sinks.add(sink);
        }
    }

    public void removeSink(LogSink sink) {
        sinks.remove(sink);
    }

    public boolean isRunning() {
        return running.get();
    }

    public Project currentProject() {
        return current;
    }

    public String snapshot() {
        synchronized (lines) {
            StringBuilder b = new StringBuilder();
            for (String l : lines) {
                b.append(l).append('\n');
            }
            return b.toString();
        }
    }

    public void log(String line) {
        String stamped = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date()) + "  " + line;
        synchronized (lines) {
            lines.add(stamped);
            if (lines.size() > LOG_CAPACITY) {
                lines.subList(0, lines.size() - LOG_CAPACITY).clear();
            }
        }
        Log.d(TAG, stamped);
        for (LogSink sink : sinks) {
            try {
                sink.onLog(stamped);
            } catch (RuntimeException ignored) {
                // A dead UI sink must never break the runtime.
            }
        }
    }

    public void clearLog() {
        synchronized (lines) {
            lines.clear();
        }
    }

    /**
     * Blocking: start every process the project needs, then wait for Apache to accept
     * connections. Call from a worker thread.
     */
    public void start(Project p) throws IOException {
        stop();
        current = p;
        clearLog();
        running.set(true);
        try {
            startInternal(p);
        } catch (IOException | RuntimeException e) {
            // A half-started runtime must not leave processes or "running" behind.
            stop();
            throw e;
        }
    }

    private void startInternal(Project p) throws IOException {

        File libDir = new File(app.getApplicationInfo().nativeLibraryDir);
        log("nativeLibraryDir = " + libDir.getAbsolutePath());
        AssetInstaller.ensureLayout(app);

        int phpPort = Settings.phpPort(app);
        if (Project.TYPE_PHP.equals(p.type)) {
            File phpCgi = PhpRuntime.resolve(app);
            if (!phpCgi.isFile()) {
                throw new IOException("php-cgi is missing - bundled runtime not found");
            }
            File ini = HttpdConfigWriter.writePhpIni(app);
            log("PHP " + PhpRuntime.describe(app) + " as FastCGI on 127.0.0.1:" + phpPort);
            log("PHP memory_limit = " + Settings.phpMemoryMb(app) + "M");
            launch("php-cgi", p.dir,
                    phpCgi.getAbsolutePath(),
                    "-b", "127.0.0.1:" + phpPort,
                    "-c", ini.getAbsolutePath(),
                    "-d", "memory_limit=" + Settings.phpMemoryMb(app) + "M",
                    // Belt and braces: an old php.ini on disk cannot re-enable error output.
                    "-d", "display_errors=" + (Settings.phpDisplayErrors(app) ? "1" : "0"),
                    "-d", "display_startup_errors=" + (Settings.phpDisplayErrors(app) ? "1" : "0"),
                    "-d", "log_errors=1");
            if (!waitForPort(phpPort, 15000)) {
                throw new IOException("php-cgi did not open port " + phpPort
                        + " - check the console for the PHP error");
            }
            log("php-cgi ready on 127.0.0.1:" + phpPort);
            selfTestPhp(p, phpPort);
        } else if (Project.TYPE_NODE.equals(p.type)) {
            installNodeModules(p);
            launch("node", p.dir,
                    new File(libDir, "libnode.so").getAbsolutePath(),
                    p.entryFileHandle().getName());
            if (!waitForPort(p.port, 20000)) {
                throw new IOException("node did not open port " + p.port
                        + " - check the console for the Node error");
            }
            log("node ready on 127.0.0.1:" + p.port);
        } else if (Project.TYPE_PYTHON.equals(p.type)) {
            String pipError = installPythonRequirements(p);
            if (pipError != null) {
                throw new IOException(pipError);
            }
            launch("python", p.dir,
                    new File(libDir, "libpython.so").getAbsolutePath(),
                    p.entryFileHandle().getName());
            if (!waitForPort(p.port, 20000)) {
                throw new IOException("python did not open port " + p.port
                        + " - check the console for the Python traceback");
            }
            log("python ready on 127.0.0.1:" + p.port);
        }

        int port = Settings.serverPort(app);
        if (port < 1024) {
            throw new IOException("Port " + port + " is below 1024 - Android only allows 1024-65535");
        }
        if (!Settings.isPortFree(port)) {
            throw new IOException("Port " + port + " is already in use by another app");
        }
        server = new LocalServer(p, port,
                Project.TYPE_PHP.equals(p.type) ? phpPort : 0, line -> log(line));
        server.setDirectoryListing(Settings.directoryListing(app));
        server.setErudaScript(readAsset("eruda.min.js"));
        server.setFavicon(readAsset("favicon.ico"));
        try {
            server.start();
        } catch (IOException e) {
            running.set(false);
            stop();
            throw new IOException("Cannot start the server on port " + port + ": " + e.getMessage());
        }
        log("Open http://127.0.0.1:" + port + "/ in the preview");
        String lan = localIpv4();
        if (lan != null) {
            log("Also reachable on your network at http://" + lan + ":" + port + "/");
        }
    }

    private static String sha256(String text) {
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : bytes) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(text.hashCode());
        }
    }

    private byte[] readAsset(String name) {
        try (java.io.InputStream in = app.getAssets().open(name)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        } catch (Exception e) {
            log("asset " + name + " unavailable: " + e.getMessage());
            return null;
        }
    }

    /** Runs a one-line script through FastCGI so a broken PHP setup shows up immediately. */
    private void selfTestPhp(Project p, int phpPort) {
        File probe = new File(p.dir, ".pocketstack-ping.php");
        try {
            ProjectStore.writeText(probe, "<?php echo 'pong';");
            java.util.Map<String, String> params = new java.util.HashMap<>();
            params.put("GATEWAY_INTERFACE", "CGI/1.1");
            params.put("REQUEST_METHOD", "GET");
            params.put("SCRIPT_FILENAME", probe.getAbsolutePath());
            params.put("SCRIPT_NAME", "/.pocketstack-ping.php");
            params.put("REQUEST_URI", "/.pocketstack-ping.php");
            params.put("QUERY_STRING", "");
            params.put("DOCUMENT_ROOT", p.dir.getAbsolutePath());
            params.put("SERVER_PROTOCOL", "HTTP/1.1");
            params.put("SERVER_SOFTWARE", "PocketWeb");
            params.put("REMOTE_ADDR", "127.0.0.1");
            java.io.ByteArrayOutputStream err = new java.io.ByteArrayOutputStream();
            byte[] raw = com.nj.pocketweb.net.FastCgi.request(phpPort, params, new byte[0],
                    8000, err);
            String text = new String(raw, StandardCharsets.UTF_8);
            String errors = err.toString("UTF-8").trim();
            if (text.contains("pong")) {
                log("PHP self-test: ok");
            } else {
                log("PHP self-test failed: " + (text.isEmpty() ? "(empty reply)" : text));
            }
            if (!errors.isEmpty()) {
                log("PHP self-test stderr: " + errors.replace("\n", " | "));
            }
        } catch (Exception e) {
            log("PHP self-test error: " + e.getMessage());
        } finally {
            //noinspection ResultOfMethodCallIgnored
            probe.delete();
        }
    }

    /** Runs "npm install" when the project has package.json and npm is bundled. */
    private void installNodeModules(Project p) {
        File packageJson = new File(p.dir, "package.json");
        if (!packageJson.isFile()) {
            return;
        }
        File npmCli = new File(AssetInstaller.npmHome(app), "bin/npm-cli.js");
        File node = new File(new File(app.getApplicationInfo().nativeLibraryDir), "libnode.so");
        if (!npmCli.isFile()) {
            log("[npm] npm is not bundled - vendored node_modules are used as-is");
            return;
        }
        log("[npm] installing dependencies");
        runTool("npm", node, p.dir, 300000, npmCli.getAbsolutePath(),
                "install", "--no-audit", "--no-fund", "--loglevel=error");
    }

    /** Runs "pip install -r requirements.txt" into the project's .pylibs folder. */
    /** @return null on success, or a message explaining why the dependencies are missing. */
    private String installPythonRequirements(Project p) {
        File requirements = new File(p.dir, "requirements.txt");
        if (!requirements.isFile()) {
            return null;
        }
        String body;
        try {
            body = ProjectStore.readText(requirements).trim();
        } catch (IOException e) {
            log("[pip] cannot read requirements.txt: " + e.getMessage());
            return null;
        }
        if (body.isEmpty()) {
            return null;
        }
        File libDir = new File(app.getApplicationInfo().nativeLibraryDir);
        File python = new File(libDir, "libpython.so");
        File target = new File(p.dir, ".pylibs");
        if (!target.exists() && !target.mkdirs()) {
            log("[pip] cannot create " + target);
            return "Cannot create " + target;
        }
        File pipWheel = new File(new File(AssetInstaller.pythonHome(app), "wheels"), "pip.whl");
        if (!pipWheel.isFile()) {
            log("[pip] pip.whl missing from the app assets");
            return "pip is missing from the app";
        }
        File pipCache = new File(new File(com.nj.pocketweb.storage.Storage.ensureRoot(app),
                "cache"), "pip");
        if (!pipCache.exists()) {
            //noinspection ResultOfMethodCallIgnored
            pipCache.mkdirs();
        }

        // Already installed for exactly these requirements? Start immediately.
        String hash = sha256(body);
        File marker = new File(target, ".req-sha");
        if (marker.isFile()) {
            try {
                if (hash.equals(ProjectStore.readText(marker).trim())) {
                    log("[pip] requirements already installed (cached) - starting");
                    return null;
                }
            } catch (IOException ignored) {
                // Reinstall.
            }
        }

        log("[pip] downloading " + body.split("\\n").length + " requirement line(s) into "
                + pipCache.getAbsolutePath());
        int code = runTool("pip", python, p.dir, 600000,
                pipWheel.getAbsolutePath() + "/pip", "install", "--no-input",
                "--disable-pip-version-check", "--no-warn-script-location",
                "--cache-dir", pipCache.getAbsolutePath(),
                "--target", target.getAbsolutePath(), "-r", requirements.getAbsolutePath());
        if (code == 0) {
            try {
                ProjectStore.writeText(marker, hash);
            } catch (IOException ignored) {
                // Next start simply installs again.
            }
            log("[pip] dependencies ready in .pylibs - starting");
            return null;
        }
        log("[pip] install exited with " + code);
        return "Dependencies could not be installed (pip exited with " + code
                + "). Open the console to see the pip output.";
    }

    /** Runs a bundled tool, streaming its output into the console with a prefix. */
    private int runTool(String prefix, File binary, File workDir, long timeoutMs, String... args) {
        java.util.List<String> command = new java.util.ArrayList<>();
        command.add(binary.getAbsolutePath());
        java.util.Collections.addAll(command, args);
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.directory(workDir);
        pb.redirectErrorStream(true);
        Map<String, String> env = pb.environment();
        File pythonHome = AssetInstaller.pythonHome(app);
        env.put("LD_LIBRARY_PATH", app.getApplicationInfo().nativeLibraryDir);
        env.put("HOME", app.getFilesDir().getAbsolutePath());
        env.put("TMPDIR", AssetInstaller.tmpDir(app).getAbsolutePath());
        env.put("PYTHONHOME", pythonHome.getAbsolutePath());
        env.put("PYTHONPATH", new File(pythonHome, "lib").getAbsolutePath()
                + ":" + new File(workDir, ".pylibs").getAbsolutePath());
        env.put("PATH", app.getApplicationInfo().nativeLibraryDir + ":/system/bin");
        try {
            Process proc = pb.start();
            Thread pump = new Thread(() -> {
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        log("[" + prefix + "] " + line);
                    }
                } catch (IOException ignored) {
                    // Stream closed.
                }
            });
            pump.setDaemon(true);
            pump.start();
            boolean finished = proc.waitFor(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS);
            if (!finished) {
                proc.destroyForcibly();
                log("[" + prefix + "] timed out");
                return -1;
            }
            return proc.exitValue();
        } catch (Exception e) {
            log("[" + prefix + "] could not run: " + e.getMessage());
            return -1;
        }
    }

    private void launch(String label, File workDir, String... command) throws IOException {
        File binary = new File(command[0]);
        if (!binary.isFile()) {
            throw new IOException("Missing binary " + binary.getName()
                    + " - see docs/SETUP_BINARIES.md");
        }
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.directory(workDir);
        pb.redirectErrorStream(true);
        Map<String, String> env = pb.environment();
        env.put("LD_LIBRARY_PATH", app.getApplicationInfo().nativeLibraryDir);
        env.put("HOME", app.getFilesDir().getAbsolutePath());
        env.put("TMPDIR", AssetInstaller.tmpDir(app).getAbsolutePath());
        env.put("PORT", String.valueOf(current == null ? 8080 : current.port));
        File pythonHome = AssetInstaller.pythonHome(app);
        env.put("PYTHONHOME", pythonHome.getAbsolutePath());
        env.put("PYTHONPATH", new File(pythonHome, "lib").getAbsolutePath()
                + (current == null ? "" : ":" + new File(current.dir, ".pylibs").getAbsolutePath()
                + ":" + current.dir.getAbsolutePath()));
        env.put("PATH", app.getApplicationInfo().nativeLibraryDir + ":/system/bin:/system/xbin");

        Process proc = pb.start();
        synchronized (processes) {
            processes.put(label, proc);
        }
        log("[" + label + "] started pid=" + pidOf(proc) + " cwd=" + workDir.getName());
        pump(label, proc);
    }

    /** {@code Process.pid()} is a Java 9 API that Android's runtime does not expose directly. */
    private static String pidOf(Process proc) {
        try {
            java.lang.reflect.Method m = Process.class.getMethod("pid");
            return String.valueOf(m.invoke(proc));
        } catch (Exception e) {
            return "?";
        }
    }

    private void pump(String label, Process proc) {
        Thread t = new Thread(() -> {
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    log("[" + label + "] " + line);
                }
            } catch (IOException e) {
                log("[" + label + "] stream closed: " + e.getMessage());
            } finally {
                log("[" + label + "] exited with code " + safeExit(proc));
            }
        }, "log-" + label);
        t.setDaemon(true);
        t.start();
    }

    private static int safeExit(Process proc) {
        try {
            return proc.exitValue();
        } catch (IllegalThreadStateException e) {
            return -1;
        }
    }

    /** Kills every child process. Safe to call when nothing is running. */
    public void stop() {
        com.nj.pocketweb.net.FastCgi.close();
        if (server != null) {
            server.stop();
            server = null;
        }
        synchronized (processes) {
            for (Map.Entry<String, Process> e : processes.entrySet()) {
                Process proc = e.getValue();
                if (proc.isAlive()) {
                    proc.destroyForcibly();
                    log("[" + e.getKey() + "] killed");
                }
            }
            processes.clear();
        }
        running.set(false);
    }

    /** TCP connect probe - a cheap readiness check that needs no root. */
    public static boolean waitForPort(int port, long timeoutMs) {
        if (port < 1 || port > 65535) {
            return false;
        }
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress("127.0.0.1", port), 400);
                return true;
            } catch (IOException notYet) {
                try {
                    Thread.sleep(120);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
        }
        return false;
    }

    /** Best-effort LAN address so the console can show a URL other devices can open. */
    private static String localIpv4() {
        try {
            java.util.Enumeration<java.net.NetworkInterface> interfaces =
                    java.net.NetworkInterface.getNetworkInterfaces();
            while (interfaces.hasMoreElements()) {
                java.net.NetworkInterface nif = interfaces.nextElement();
                if (!nif.isUp() || nif.isLoopback()) {
                    continue;
                }
                java.util.Enumeration<java.net.InetAddress> addresses = nif.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    java.net.InetAddress address = addresses.nextElement();
                    if (address instanceof java.net.Inet4Address && !address.isLoopbackAddress()) {
                        return address.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {
            // No network - the loopback URL is enough.
        }
        return null;
    }

    /** Reads the tail of Apache's error log for the console drawer. */
    public String readErrorLogTail(int maxLines) {
        File log = new File(AssetInstaller.apacheDir(app), "logs/error.log");
        if (!log.isFile()) {
            return "";
        }
        try {
            String text = ProjectStore.readText(log);
            String[] all = text.split("\n");
            int from = Math.max(0, all.length - maxLines);
            StringBuilder b = new StringBuilder();
            for (int i = from; i < all.length; i++) {
                b.append(all[i]).append('\n');
            }
            return b.toString();
        } catch (IOException e) {
            return "cannot read error log: " + e.getMessage();
        }
    }
}
