package com.nj.pocketweb.export.app;

import java.io.File;

/** The bundled project, as the shell server needs it. */
public class ShellProject {

    public static final String TYPE_HTML = "html";
    public static final String TYPE_PHP = "php";
    public static final String TYPE_NODE = "node";
    public static final String TYPE_PYTHON = "python";

    public String name;
    public String type;
    public String entryFile;
    public int port;
    public File dir;
}
