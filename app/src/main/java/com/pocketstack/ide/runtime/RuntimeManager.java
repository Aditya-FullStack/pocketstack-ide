package com.pocketstack.ide.runtime;

import com.pocketstack.ide.project.Project;
import com.pocketstack.ide.project.ProjectStore;
import com.pocketstack.ide.settings.Settings;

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

        File libDir = new File(app.getApplicationInfo().nativeLibraryDir);
        log("nativeLibraryDir = " + libDir.getAbsolutePath());
        AssetInstaller.ensureLayout(app);

        if (Project.TYPE_PHP.equals(p.type)) {
            File ini = HttpdConfigWriter.writePhpIni(app);
            int phpPort = Settings.phpPort(app);
            // The Termux PHP build ships php-cgi, not php-fpm; -b makes it a FastCGI server,
            // which is what mod_proxy_fcgi expects.
            launch("php-cgi", p.dir,
                    new File(libDir, "libphp-cgi.so").getAbsolutePath(),
                    "-b", "127.0.0.1:" + phpPort,
                    "-c", ini.getAbsolutePath(),
                    "-d", "doc_root=" + p.dir.getAbsolutePath());
            if (!waitForPort(phpPort, 10000)) {
                throw new IOException("php-cgi did not open port " + phpPort);
            }
            log("php-cgi ready on 127.0.0.1:" + phpPort);
        } else if (Project.TYPE_NODE.equals(p.type)) {
            installNodeModules(p);
            launch("node", p.dir,
                    new File(libDir, "libnode.so").getAbsolutePath(),
                    p.entryFileHandle().getName());
            if (!waitForPort(p.port, 12000)) {
                throw new IOException("node did not open port " + p.port);
            }
            log("node ready on " + p.port);
        } else if (Project.TYPE_PYTHON.equals(p.type)) {
            File pythonHome = AssetInstaller.pythonHome(app);
            installPythonRequirements(p);
            launch("python", p.dir,
                    new File(libDir, "libpython.so").getAbsolutePath(),
                    p.entryFileHandle().getName());
            if (!waitForPort(p.port, 12000)) {
                throw new IOException("python did not open port " + p.port);
            }
            log("python ready on " + p.port);
        }

        File conf = HttpdConfigWriter.writeHttpdConf(app, p);
        log("httpd.conf written to " + conf.getAbsolutePath());
        logConfigTest(new File(libDir, "libhttpd.so"), conf);
        launch("apache", HttpdConfigWriter.apacheRoot(app),
                new File(libDir, "libhttpd.so").getAbsolutePath(),
                "-f", conf.getAbsolutePath(),
                "-DFOREGROUND");

        int apachePort = Settings.apachePort(app);
        if (apachePort < 1024) {
            log("[apache] port " + apachePort + " is below 1024 - Android only allows 1024-65535");
        } else if (!Settings.isPortFree(apachePort)) {
            log("[apache] port " + apachePort + " is already in use by another app");
        }
        if (!waitForPort(apachePort, 15000)) {
            running.set(false);
            log("--- httpd.conf ---");
            try {
                String confText = ProjectStore.readText(
                        new File(HttpdConfigWriter.apacheRoot(app), "httpd.conf"));
                int printed = 0;
                for (String line : confText.split("\n")) {
                    if (printed++ > 45) {
                        break;
                    }
                    log("  " + line);
                }
            } catch (Exception ignored) {
                // Nothing to print.
            }
            String tail = readErrorLogTail(25);
            if (!tail.isEmpty()) {
                log("--- apache error log ---");
                for (String line : tail.split("\n")) {
                    log("  " + line);
                }
            }
            stop();
            throw new IOException("Apache did not open port " + apachePort + " - see the console drawer");
        }
        log("Apache ready at http://127.0.0.1:" + apachePort + "/");
        String lan = localIpv4();
        if (lan != null) {
            log("Apache also reachable on your network at http://" + lan + ":" + apachePort + "/");
        }
    }

    /**
     * Runs "pip install -r requirements.txt" (after bootstrapping pip once) into the project's
     * .pylibs folder, so a Python project can declare its dependencies like on a desktop.
     */
    private void installPythonRequirements(Project p) {
        File requirements = new File(p.dir, "requirements.txt");
        if (!requirements.isFile()) {
            return;
        }
        String body;
        try {
            body = ProjectStore.readText(requirements).trim();
        } catch (IOException e) {
            log("[pip] cannot read requirements.txt: " + e.getMessage());
            return;
        }
        if (body.isEmpty()) {
            return;
        }
        File libDir = new File(app.getApplicationInfo().nativeLibraryDir);
        File python = new File(libDir, "libpython.so");
        File target = new File(p.dir, ".pylibs");
        if (!target.exists() && !target.mkdirs()) {
            log("[pip] cannot create " + target);
            return;
        }

        // pip ships as a wheel inside the APK: "python pip.whl install ..." needs no bootstrap.
        File pipWheel = new File(new File(AssetInstaller.pythonHome(app), "wheels"), "pip.whl");
        if (!pipWheel.isFile()) {
            log("[pip] pip.whl missing from the app assets - skipping install");
            return;
        }
        log("[pip] installing requirements.txt");
        // "python pip.whl" needs __main__.py at the zip root; pip keeps it in pip/, so the
        // wheel is addressed as pip.whl/pip.
        int code = runPython(python, p.dir, 600000,
                pipWheel.getAbsolutePath() + "/pip", "install", "--no-input",
                "--disable-pip-version-check", "--no-warn-script-location",
                "--target", target.getAbsolutePath(), "-r", requirements.getAbsolutePath());
        if (code == 0) {
            log("[pip] dependencies ready in .pylibs");
        } else {
            log("[pip] install exited with " + code + " - the app will try to start anyway");
        }
    }

    /** Runs the bundled interpreter and streams its output into the console. */
    private int runPython(File python, File workDir, long timeoutMs, String... args) {
        java.util.List<String> command = new java.util.ArrayList<>();
        command.add(python.getAbsolutePath());
        java.util.Collections.addAll(command, args);
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.directory(workDir);
        pb.redirectErrorStream(true);
        Map<String, String> env = pb.environment();
        env.put("LD_LIBRARY_PATH", app.getApplicationInfo().nativeLibraryDir);
        env.put("HOME", app.getFilesDir().getAbsolutePath());
        env.put("TMPDIR", AssetInstaller.tmpDir(app).getAbsolutePath());
        File pythonHome = AssetInstaller.pythonHome(app);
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
                        log("[pip] " + line);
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
                log("[pip] timed out");
                return -1;
            }
            return proc.exitValue();
        } catch (Exception e) {
            log("[pip] could not run: " + e.getMessage());
            return -1;
        }
    }

    /**
     * Runs "npm install" when the project has a package.json and npm is bundled (it comes from a
     * separate Termux package). Without npm the project still runs if node_modules was vendored.
     */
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
        ProcessBuilder pb = new ProcessBuilder(node.getAbsolutePath(), npmCli.getAbsolutePath(),
                "install", "--no-audit", "--no-fund", "--loglevel=error");
        pb.directory(p.dir);
        pb.redirectErrorStream(true);
        Map<String, String> env = pb.environment();
        env.put("LD_LIBRARY_PATH", app.getApplicationInfo().nativeLibraryDir);
        env.put("HOME", app.getFilesDir().getAbsolutePath());
        env.put("TMPDIR", AssetInstaller.tmpDir(app).getAbsolutePath());
        env.put("PATH", app.getApplicationInfo().nativeLibraryDir + ":/system/bin");
        try {
            Process proc = pb.start();
            Thread pump = new Thread(() -> {
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        log("[npm] " + line);
                    }
                } catch (IOException ignored) {
                    // Stream closed.
                }
            });
            pump.setDaemon(true);
            pump.start();
            boolean done = proc.waitFor(300, java.util.concurrent.TimeUnit.SECONDS);
            if (!done) {
                proc.destroyForcibly();
                log("[npm] install timed out");
            } else if (proc.exitValue() != 0) {
                log("[npm] install exited with " + proc.exitValue());
            }
        } catch (Exception e) {
            log("[npm] could not run: " + e.getMessage());
        }
    }

    /** Runs "httpd -t" so a broken config is reported before the server tries to start. */
    private void logConfigTest(File binary, File conf) {
        try {
            ProcessBuilder pb = new ProcessBuilder(binary.getAbsolutePath(),
                    "-f", conf.getAbsolutePath(), "-t");
            pb.redirectErrorStream(true);
            pb.environment().put("LD_LIBRARY_PATH", app.getApplicationInfo().nativeLibraryDir);
            Process proc = pb.start();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    log("[httpd -t] " + line);
                }
            }
            int code = proc.waitFor();
            log("[httpd -t] exit " + code);
        } catch (Exception e) {
            log("[httpd -t] could not run: " + e.getMessage());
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
