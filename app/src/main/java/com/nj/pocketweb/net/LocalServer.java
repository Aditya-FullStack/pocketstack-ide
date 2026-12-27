package com.nj.pocketweb.net;

import com.nj.pocketweb.project.Project;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The app's own web server, written in Java so it cannot fail to start the way a native binary can.
 *
 * <ul>
 *   <li>HTML/CSS/JS projects: files are served straight from the project folder.</li>
 *   <li>PHP projects: {@code .php} requests run through {@code php-cgi} in CGI mode.</li>
 *   <li>Node/Python projects: every request is proxied to the app server the project started.</li>
 * </ul>
 */
public final class LocalServer {

    public interface Logger {
        void log(String line);
    }

    private static final Map<String, String> MIME = new HashMap<>();

    static {
        MIME.put("html", "text/html; charset=utf-8");
        MIME.put("htm", "text/html; charset=utf-8");
        MIME.put("css", "text/css; charset=utf-8");
        MIME.put("js", "application/javascript; charset=utf-8");
        MIME.put("mjs", "application/javascript; charset=utf-8");
        MIME.put("json", "application/json; charset=utf-8");
        MIME.put("txt", "text/plain; charset=utf-8");
        MIME.put("svg", "image/svg+xml");
        MIME.put("png", "image/png");
        MIME.put("jpg", "image/jpeg");
        MIME.put("jpeg", "image/jpeg");
        MIME.put("gif", "image/gif");
        MIME.put("webp", "image/webp");
        MIME.put("ico", "image/x-icon");
        MIME.put("woff", "font/woff");
        MIME.put("woff2", "font/woff2");
        MIME.put("ttf", "font/ttf");
        MIME.put("map", "application/json");
        MIME.put("wasm", "application/wasm");
    }

    private final Project project;
    private final int port;
    private final Logger logger;
    private final int phpPort;
    private byte[] erudaScript;
    private byte[] favicon;
    private boolean directoryListing = true;

    private ServerSocket serverSocket;
    private ExecutorService pool;
    private volatile boolean running;

    /** When false a folder without an index answers 403 instead of a file list. */
    public void setDirectoryListing(boolean enabled) {
        this.directoryListing = enabled;
    }

    /** Serves the bundled devtools script to the page, so injection is one small tag. */
    public void setErudaScript(byte[] script) {
        this.erudaScript = script;
    }

    /** Bundled favicon, served when the project does not have its own. */
    public void setFavicon(byte[] bytes) {
        this.favicon = bytes;
    }

    public LocalServer(Project project, int port, int phpPort, Logger logger) {
        this.project = project;
        this.port = port;
        this.phpPort = phpPort;
        this.logger = logger;
    }

    public void start() throws IOException {
        serverSocket = new ServerSocket();
        serverSocket.setReuseAddress(true);
        serverSocket.bind(new InetSocketAddress("0.0.0.0", port), 64);
        running = true;
        pool = Executors.newFixedThreadPool(8);
        Thread acceptor = new Thread(() -> {
            while (running) {
                try {
                    Socket socket = serverSocket.accept();
                    pool.execute(() -> handle(socket));
                } catch (IOException e) {
                    if (running) {
                        logger.log("[server] accept failed: " + e.getMessage());
                    }
                }
            }
        }, "local-server");
        acceptor.setDaemon(true);
        acceptor.start();
        logger.log("[server] listening on 0.0.0.0:" + port + " (Java server, project " + project.name + ")");
    }

    public void stop() {
        running = false;
        try {
            if (serverSocket != null) {
                serverSocket.close();
            }
        } catch (IOException ignored) {
            // Already closed.
        }
        if (pool != null) {
            pool.shutdownNow();
        }
    }

    // ---- request handling -------------------------------------------------

    private void handle(Socket socket) {
        try (Socket s = socket) {
            s.setSoTimeout(15000);
            InputStream in = new BufferedInputStream(s.getInputStream());
            OutputStream out = new BufferedOutputStream(s.getOutputStream());

            String requestLine = readLine(in);
            if (requestLine == null || requestLine.isEmpty()) {
                return;
            }
            String[] parts = requestLine.split(" ");
            if (parts.length < 2) {
                respond(out, 400, "text/plain", "Bad request".getBytes(StandardCharsets.UTF_8));
                return;
            }
            String method = parts[0];
            String target = parts[1];
            Map<String, String> headers = readHeaders(in);

            if (Project.TYPE_NODE.equals(project.type) || Project.TYPE_PYTHON.equals(project.type)) {
                proxy(method, target, headers, in, out);
                return;
            }
            serve(method, target, headers, in, out);
        } catch (Exception e) {
            logger.log("[server] " + e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    private void serve(String method, String target, Map<String, String> headers,
                       InputStream in, OutputStream out) throws IOException {
        String path = target;
        int query = path.indexOf('?');
        String queryString = "";
        if (query >= 0) {
            queryString = path.substring(query + 1);
            path = path.substring(0, query);
        }
        try {
            path = java.net.URLDecoder.decode(path, "UTF-8");
        } catch (Exception ignored) {
            // Keep the raw path.
        }
        if (favicon != null && "/favicon.ico".equals(path)
                && !new File(project.dir, "favicon.ico").isFile()) {
            respond(out, 200, "image/x-icon", favicon);
            return;
        }
        if (erudaScript != null && "/_pocketstack/eruda.js".equals(path)) {
            respond(out, 200, "application/javascript; charset=utf-8", erudaScript);
            return;
        }
        File file = resolve(path);
        if (file == null) {
            respond(out, 403, "text/plain; charset=utf-8",
                    ("403 - " + path + " is outside the project").getBytes(StandardCharsets.UTF_8));
            return;
        }
        if (file.isDirectory()) {
            File index = firstIndexIn(file);
            if (index != null) {
                file = index;
            } else if (directoryListing) {
                respond(out, 200, "text/html; charset=utf-8",
                        listing(file, path).getBytes(StandardCharsets.UTF_8));
                return;
            } else {
                respond(out, 403, "text/plain; charset=utf-8",
                        "403 - directory listing is off".getBytes(StandardCharsets.UTF_8));
                return;
            }
        }
        if (!file.isFile()) {
            File index = firstIndexIn(project.dir);
            if (index != null && "/".equals(path)) {
                file = index;
            } else {
                respond(out, 404, "text/plain; charset=utf-8",
                        notFoundBody(path, file).getBytes(StandardCharsets.UTF_8));
                return;
            }
        }
        logger.log("[server] " + method + " " + path + " -> " + file.getName());
        if (Project.TYPE_PHP.equals(project.type) && file.getName().endsWith(".php")) {
            runPhp(method, file, path, queryString, headers, in, out);
            return;
        }
        String etag = "W/\"" + file.length() + "-" + file.lastModified() + "\"";
        String ifNoneMatch = headers.get("if-none-match");
        if (etag.equals(ifNoneMatch)) {
            // Not modified: the WebView reuses its copy, so a reload costs one round trip.
            out.write(("HTTP/1.1 304 Not Modified\r\n"
                    + "ETag: " + etag + "\r\n"
                    + "Cache-Control: no-cache\r\n"
                    + "Connection: close\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
            out.flush();
            return;
        }
        byte[] body = readAll(new FileInputStream(file));
        String type = mimeFor(file.getName());
        if ("HEAD".equals(method)) {
            writeHead(out, 200, type, body.length);
            return;
        }
        String head = "HTTP/1.1 200 OK\r\n"
                + "Content-Type: " + type + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "ETag: " + etag + "\r\n"
                + "Cache-Control: no-cache\r\n"
                + "Connection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.ISO_8859_1));
        out.write(body);
        out.flush();
    }

    /** Sends the request to the persistent php-cgi FastCGI worker. */
    private void runPhp(String method, File script, String path, String queryString,
                        Map<String, String> headers, InputStream in, OutputStream out) throws IOException {
        if (phpPort <= 0) {
            respond(out, 500, "text/plain; charset=utf-8",
                    "php-cgi is not running".getBytes(StandardCharsets.UTF_8));
            return;
        }
        Map<String, String> params = new HashMap<>();
        params.put("GATEWAY_INTERFACE", "CGI/1.1");
        params.put("REQUEST_METHOD", method);
        params.put("SCRIPT_FILENAME", script.getAbsolutePath());
        params.put("SCRIPT_NAME", path);
        params.put("REQUEST_URI", path + (queryString.isEmpty() ? "" : "?" + queryString));
        params.put("QUERY_STRING", queryString);
        params.put("DOCUMENT_ROOT", project.dir.getAbsolutePath());
        params.put("SERVER_PROTOCOL", "HTTP/1.1");
        params.put("SERVER_SOFTWARE", "PocketWeb");
        params.put("SERVER_NAME", "localhost");
        params.put("SERVER_PORT", String.valueOf(port));
        params.put("SERVER_ADDR", "127.0.0.1");
        params.put("REMOTE_ADDR", "127.0.0.1");
        params.put("HTTPS", "off");
        params.put("REDIRECT_STATUS", "200");
        if (headers.containsKey("content-type")) {
            params.put("CONTENT_TYPE", headers.get("content-type"));
        }
        for (Map.Entry<String, String> header : headers.entrySet()) {
            String key = header.getKey().toUpperCase(Locale.US).replace('-', '_');
            if (key.equals("CONTENT_TYPE") || key.equals("CONTENT_LENGTH")) {
                continue;
            }
            params.put("HTTP_" + key, header.getValue());
        }

        byte[] body = new byte[0];
        if (headers.containsKey("content-length")) {
            int length;
            try {
                length = Integer.parseInt(headers.get("content-length").trim());
            } catch (NumberFormatException e) {
                length = 0;
            }
            body = new byte[Math.max(length, 0)];
            int read = 0;
            while (read < body.length) {
                int n = in.read(body, read, body.length - read);
                if (n <= 0) {
                    break;
                }
                read += n;
            }
            params.put("CONTENT_LENGTH", String.valueOf(body.length));
        }

        byte[] raw;
        java.io.ByteArrayOutputStream phpStderr = new java.io.ByteArrayOutputStream();
        try {
            raw = FastCgi.request(phpPort, params, body, 30000, phpStderr);
            String errors = phpStderr.toString("UTF-8").trim();
            if (!errors.isEmpty()) {
                logger.log("[php] " + errors.replace("\n", " | "));
            }
        } catch (IOException e) {
            logger.log("[php] " + e.getMessage());
            respond(out, 502, "text/plain; charset=utf-8",
                    ("php-cgi is not answering on port " + phpPort + "\n\n" + e.getMessage())
                            .getBytes(StandardCharsets.UTF_8));
            return;
        }
        int split = indexOfHeaderEnd(raw);
        if (split < 0) {
            respond(out, 500, "text/plain; charset=utf-8",
                    ("php-cgi returned no headers\n\nscript: " + script.getAbsolutePath()
                            + "\n\n" + new String(raw, StandardCharsets.UTF_8))
                            .getBytes(StandardCharsets.UTF_8));
            return;
        }
        String head = new String(raw, 0, split, StandardCharsets.ISO_8859_1);
        int status = 200;
        StringBuilder extra = new StringBuilder();
        String contentType = "text/html; charset=utf-8";
        for (String line : head.split("\r?\n")) {
            String lower = line.toLowerCase(Locale.US);
            if (lower.startsWith("status:")) {
                try {
                    status = Integer.parseInt(line.substring(7).trim().split(" ")[0]);
                } catch (Exception ignored) {
                    status = 200;
                }
            } else if (lower.startsWith("content-type:")) {
                contentType = line.substring(13).trim();
            } else if (lower.startsWith("location:") || lower.startsWith("set-cookie:")
                    || lower.startsWith("cache-control:")) {
                extra.append(line).append("\r\n");
            }
        }
        byte[] responseBody = java.util.Arrays.copyOfRange(raw, split + 4, raw.length);
        writeResponse(out, status, contentType, extra.toString(), responseBody);
    }

    /** Forwards the request to the Node/Python app server and copies the reply back. */
    private void proxy(String method, String target, Map<String, String> headers,
                       InputStream in, OutputStream out) throws IOException {
        try (Socket backend = new Socket()) {
            backend.connect(new InetSocketAddress("127.0.0.1", project.port), 5000);
            backend.setSoTimeout(30000);
            OutputStream bout = backend.getOutputStream();
            StringBuilder request = new StringBuilder();
            request.append(method).append(' ').append(target).append(" HTTP/1.1\r\n");
            request.append("Host: 127.0.0.1:").append(project.port).append("\r\n");
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                String key = entry.getKey();
                if (key.equals("host") || key.equals("connection")) {
                    continue;
                }
                request.append(key).append(": ").append(entry.getValue()).append("\r\n");
            }
            request.append("Connection: close\r\n\r\n");
            bout.write(request.toString().getBytes(StandardCharsets.ISO_8859_1));
            if (headers.containsKey("content-length")) {
                int length;
                try {
                    length = Integer.parseInt(headers.get("content-length").trim());
                } catch (NumberFormatException e) {
                    length = 0;
                }
                byte[] buffer = new byte[8192];
                int remaining = length;
                while (remaining > 0) {
                    int read = in.read(buffer, 0, Math.min(buffer.length, remaining));
                    if (read <= 0) {
                        break;
                    }
                    bout.write(buffer, 0, read);
                    remaining -= read;
                }
            }
            bout.flush();
            byte[] response = readAll(backend.getInputStream());
            if (response.length == 0) {
                logger.log("[server] " + project.type + " returned nothing for " + target
                        + " (port " + project.port + ")");
                respond(out, 502, "text/plain; charset=utf-8",
                        ("The " + project.type + " app closed the connection without answering.\n\n"
                                + "requested: " + target + "\n"
                                + "backend: 127.0.0.1:" + project.port + "\n"
                                + "entry file: " + project.entryFile + "\n\n"
                                + "Check the server log for the " + project.type + " output.")
                                .getBytes(StandardCharsets.UTF_8));
                return;
            }
            int firstLineEnd = indexOfCrLf(response);
            logger.log("[server] " + method + " " + target + " -> "
                    + (firstLineEnd > 0
                    ? new String(response, 0, firstLineEnd, StandardCharsets.ISO_8859_1)
                    : response.length + " bytes"));
            out.write(response);
            out.flush();
        } catch (IOException e) {
            respond(out, 502, "text/plain; charset=utf-8",
                    ("The " + project.type + " app is not answering on port " + project.port
                            + "\n" + e.getMessage()).getBytes(StandardCharsets.UTF_8));
        }
    }

    // ---- helpers ----------------------------------------------------------

    /** Which index files this project type may use. Node/Python never use one - they are proxied. */
    private String[] indexCandidates() {
        if (Project.TYPE_PHP.equals(project.type)) {
            return new String[]{"index.php", "index.html", "index.htm"};
        }
        if (Project.TYPE_HTML.equals(project.type)) {
            return new String[]{"index.html", "index.htm"};
        }
        return new String[0];
    }

    private File firstIndexIn(File dir) {
        for (String name : indexCandidates()) {
            File candidate = new File(dir, name);
            if (candidate.isFile()) {
                return candidate;
            }
        }
        return null;
    }

    /** Explains a 404 instead of leaving a blank page: what was asked, and what exists. */
    private String notFoundBody(String path, File resolved) {
        StringBuilder body = new StringBuilder();
        body.append("404 - ").append(path).append(" not found\n\n");
        body.append("project: ").append(project.dir.getAbsolutePath()).append('\n');
        body.append("looked at: ").append(resolved == null ? "-" : resolved.getAbsolutePath()).append('\n');
        body.append("exists: ").append(resolved != null && resolved.exists()).append('\n');
        body.append("readable: ").append(resolved != null && resolved.canRead()).append("\n\n");
        body.append("files in project root:\n");
        File[] children = project.dir.listFiles();
        if (children == null) {
            body.append("  (cannot list the folder)\n");
        } else {
            for (File child : children) {
                body.append("  ").append(child.getName()).append(child.isDirectory() ? "/" : "").append('\n');
            }
        }
        return body.toString();
    }

    private String listing(File dir, String path) {
        StringBuilder body = new StringBuilder();
        body.append("<!doctype html><meta name=viewport content='width=device-width,initial-scale=1'>");
        body.append("<h3>Index of ").append(path).append("</h3><ul>");
        File[] children = dir.listFiles();
        if (children != null) {
            java.util.Arrays.sort(children, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
            for (File child : children) {
                String name = child.getName();
                if (name.startsWith(".")) {
                    continue;
                }
                body.append("<li><a href=\"").append(name).append(child.isDirectory() ? "/" : "")
                        .append("\">").append(name).append("</a></li>");
            }
        }
        body.append("</ul>");
        return body.toString();
    }

    private File resolve(String path) {
        String cleaned = path.replace('\\', '/');
        while (cleaned.startsWith("/")) {
            cleaned = cleaned.substring(1);
        }
        if (cleaned.contains("..")) {
            return null;
        }
        File file = new File(project.dir, cleaned);
        try {
            String root = project.dir.getCanonicalPath();
            if (!file.getCanonicalPath().startsWith(root)) {
                return null;
            }
        } catch (IOException e) {
            return null;
        }
        return file;
    }

    private static String mimeFor(String name) {
        int dot = name.lastIndexOf('.');
        String ext = dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.US);
        String type = MIME.get(ext);
        return type == null ? "application/octet-stream" : type;
    }

    private static Map<String, String> readHeaders(InputStream in) throws IOException {
        Map<String, String> headers = new HashMap<>();
        String line;
        while ((line = readLine(in)) != null && !line.isEmpty()) {
            int colon = line.indexOf(':');
            if (colon > 0) {
                headers.put(line.substring(0, colon).trim().toLowerCase(Locale.US),
                        line.substring(colon + 1).trim());
            }
        }
        return headers;
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') {
                break;
            }
            if (c != '\r') {
                buffer.write(c);
            }
            if (buffer.size() > 8192) {
                break;
            }
        }
        if (c == -1 && buffer.size() == 0) {
            return null;
        }
        return buffer.toString(StandardCharsets.UTF_8.name());
    }

    private static byte[] readAll(InputStream in) throws IOException {
        try (InputStream src = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = src.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        }
    }

    private static int indexOfCrLf(byte[] data) {
        for (int i = 0; i + 1 < data.length; i++) {
            if (data[i] == '\r' && data[i + 1] == '\n') {
                return i;
            }
        }
        return -1;
    }

    private static int indexOfHeaderEnd(byte[] data) {
        for (int i = 0; i + 3 < data.length; i++) {
            if (data[i] == '\r' && data[i + 1] == '\n' && data[i + 2] == '\r' && data[i + 3] == '\n') {
                return i;
            }
        }
        return -1;
    }

    private static void respond(OutputStream out, int status, String type, byte[] body)
            throws IOException {
        writeResponse(out, status, type, "", body);
    }

    private static void writeHead(OutputStream out, int status, String type, int length)
            throws IOException {
        String head = "HTTP/1.1 " + status + " " + reason(status) + "\r\n"
                + "Content-Type: " + type + "\r\n"
                + "Content-Length: " + length + "\r\n"
                + "Connection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.ISO_8859_1));
        out.flush();
    }

    private static void writeResponse(OutputStream out, int status, String type, String extraHeaders,
                                      byte[] body) throws IOException {
        String head = "HTTP/1.1 " + status + " " + reason(status) + "\r\n"
                + "Content-Type: " + type + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + extraHeaders
                + "Connection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.ISO_8859_1));
        out.write(body);
        out.flush();
    }

    private static int safeExit(Process proc) {
        try {
            return proc.exitValue();
        } catch (IllegalThreadStateException e) {
            return -1;
        }
    }

    private static String reason(int status) {
        switch (status) {
            case 200:
                return "OK";
            case 301:
                return "Moved Permanently";
            case 302:
                return "Found";
            case 400:
                return "Bad Request";
            case 403:
                return "Forbidden";
            case 404:
                return "Not Found";
            case 500:
                return "Internal Server Error";
            case 502:
                return "Bad Gateway";
            default:
                return "OK";
        }
    }
}
