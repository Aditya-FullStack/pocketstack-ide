package com.pocketstack.ide.project;

import android.content.Context;

import com.pocketstack.ide.project.Project;
import com.pocketstack.ide.project.ProjectStore;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;

/** Starter content written when a project is created. */
final class Templates {

    private Templates() {
    }

    static void scaffold(Context ctx, Project p) throws IOException {
        switch (p.type) {
            case Project.TYPE_PHP:
                write(p, "index.php", PHP_INDEX);
                write(p, ".htaccess", "# Per-directory Apache config, honoured because AllowOverride All.\n"
                        + "DirectoryIndex index.php index.html\n");
                break;
            case Project.TYPE_NODE:
                write(p, "server.js", NODE_SERVER);
                write(p, "package.json", NODE_PACKAGE);
                break;
            case Project.TYPE_PYTHON:
                write(p, "app.py", PYTHON_APP);
                write(p, "requirements.txt", "# Installed automatically with pip before the server starts.\n"
                        + "# flask\n");
                write(p, "flask_app.py", PY_FLASK);
                break;
            default:
                copyFavicon(ctx, p);
                write(p, "index.html", HTML_INDEX);
                write(p, "styles.css", CSS);
                write(p, "app.js", JS);
                break;
        }
    }

    /** Every project gets a real 16x16 favicon.ico so browsers stop 404-ing on it. */
    private static void copyFavicon(Context ctx, Project p) {
        File target = new File(p.dir, "favicon.ico");
        if (target.exists()) {
            return;
        }
        try (InputStream in = ctx.getAssets().open("favicon.ico")) {
            ProjectStore.copyStream(in, target);
        } catch (IOException ignored) {
            // A missing favicon must never block project creation.
        }
    }

    private static void write(Project p, String rel, String body) throws IOException {
        ProjectStore.writeText(new File(p.dir, rel), body);
    }

    private static final String HTML_INDEX =
            "<!doctype html>\n<html lang=\"en\">\n<head>\n"
                    + "  <meta charset=\"utf-8\">\n"
                    + "  <meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n"
                    + "  <title>PocketStack</title>\n"
                    + "  <link rel=\"icon\" href=\"favicon.ico\">\n"
                    + "  <link rel=\"stylesheet\" href=\"styles.css\">\n"
                    + "</head>\n<body>\n  <h1>It runs on the phone.</h1>\n"
                    + "  <p>Edit me, hit Run, then Export APK.</p>\n"
                    + "  <button id=\"go\">Tap me</button>\n"
                    + "  <script src=\"app.js\"></script>\n</body>\n</html>\n";

    private static final String CSS =
            ":root { color-scheme: dark; }\n"
                    + "body { margin: 0; padding: 24px; font-family: system-ui, sans-serif;\n"
                    + "  background: #121212; color: #e8e8e8; }\n"
                    + "h1 { font-size: 1.4rem; }\n"
                    + "button { padding: 12px 18px; border-radius: 10px; border: 1px solid #3a3a3a;\n"
                    + "  background: #1f6feb; color: #fff; font-size: 1rem; }\n";

    private static final String JS =
            "document.getElementById('go').addEventListener('click', function () {\n"
                    + "  alert('Local server said hello');\n"
                    + "});\n";

    private static final String PHP_INDEX =
            "<?php\n"
                    + "$now = date('H:i:s');\n"
                    + "?>\n<!doctype html>\n<html lang=\"en\">\n<head>\n"
                    + "  <meta charset=\"utf-8\">\n"
                    + "  <meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n"
                    + "  <title>PHP on Android</title>\n</head>\n<body>\n"
                    + "  <h1>PHP <?= htmlspecialchars(PHP_VERSION) ?></h1>\n"
                    + "  <p>Served by Apache + php-fpm at <?= $now ?>.</p>\n"
                    + "  <pre><?= htmlspecialchars(print_r($_SERVER['REQUEST_URI'] ?? '', true)) ?></pre>\n"
                    + "</body>\n</html>\n";

    private static final String NODE_SERVER =
            "const http = require('http');\n\n"
                    + "const port = process.env.PORT || 3000;\n\n"
                    + "http.createServer((req, res) => {\n"
                    + "  res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });\n"
                    + "  res.end('<h1>Node ' + process.version + '</h1><p>' + req.url + '</p>');\n"
                    + "}).listen(port, '127.0.0.1', () => {\n"
                    + "  console.log('node listening on ' + port);\n"
                    + "});\n";

    private static final String NODE_PACKAGE =
            "{\n  \"name\": \"pocketstack-app\",\n  \"version\": \"1.0.0\",\n"
                    + "  \"private\": true,\n  \"main\": \"server.js\"\n}\n";

    private static final String PY_FLASK =
            "# Optional Flask starter - rename to app.py or set it as the entry file.\n"
                    + "from flask import Flask\n\n"
                    + "app = Flask(__name__)\n\n\n"
                    + "@app.route('/')\n"
                    + "def home():\n"
                    + "    return '<h1>Flask on Android</h1>'\n\n\n"
                    + "if __name__ == '__main__':\n"
                    + "    # host must stay on loopback: Apache proxies to it\n"
                    + "    app.run(host='127.0.0.1', port=5000)\n";

    private static final String PYTHON_APP =
            "import os\n"
                    + "from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer\n\n\n"
                    + "class Handler(BaseHTTPRequestHandler):\n"
                    + "    def do_GET(self):\n"
                    + "        body = ('<h1>Python on Android</h1>'\n"
                    + "                '<p>You asked for %s</p>' % self.path).encode()\n"
                    + "        self.send_response(200)\n"
                    + "        self.send_header('Content-Type', 'text/html; charset=utf-8')\n"
                    + "        self.send_header('Content-Length', str(len(body)))\n"
                    + "        self.end_headers()\n"
                    + "        self.wfile.write(body)\n\n\n"
                    + "if __name__ == '__main__':\n"
                    + "    port = int(os.environ.get('PORT', '5000'))\n"
                    + "    ThreadingHTTPServer(('127.0.0.1', port), Handler).serve_forever()\n";
}
