package com.pocketstack.ide.project;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;

/**
 * One user project: a folder on disk plus a {@code project.json} describing how to run it.
 */
public class Project {

    public static final String TYPE_HTML = "html";
    public static final String TYPE_PHP = "php";
    public static final String TYPE_NODE = "node";
    public static final String TYPE_PYTHON = "python";

    public static final String[] TYPES = {TYPE_HTML, TYPE_PHP, TYPE_NODE, TYPE_PYTHON};

    public String name;
    public String type;
    public String entryFile;
    /** Port the app runtime itself listens on (php-fpm / node / python). Apache always uses 8080. */
    public int port;
    public File dir;

    public Project(File dir, String name, String type, String entryFile, int port) {
        this.dir = dir;
        this.name = name;
        this.type = type;
        this.entryFile = entryFile;
        this.port = port;
    }

    public static int defaultPortFor(String type) {
        switch (type) {
            case TYPE_NODE:
                return 3000;
            case TYPE_PYTHON:
                return 5000;
            case TYPE_PHP:
                return 47438;
            default:
                return 47438;
        }
    }

    public static String defaultEntryFor(String type) {
        switch (type) {
            case TYPE_PHP:
                return "index.php";
            case TYPE_NODE:
                return "server.js";
            case TYPE_PYTHON:
                return "app.py";
            default:
                return "index.html";
        }
    }

    public boolean isProxyType() {
        return TYPE_NODE.equals(type) || TYPE_PYTHON.equals(type);
    }

    public File entryFileHandle() {
        return new File(dir, entryFile);
    }

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("name", name);
            o.put("type", type);
            o.put("entryFile", entryFile);
            o.put("port", port);
        } catch (JSONException ignored) {
            // Never thrown for plain strings/ints.
        }
        return o;
    }

    public static Project fromJson(File dir, JSONObject o) {
        String type = o.optString("type", TYPE_HTML);
        return new Project(
                dir,
                o.optString("name", dir.getName()),
                type,
                o.optString("entryFile", defaultEntryFor(type)),
                o.optInt("port", defaultPortFor(type)));
    }
}
