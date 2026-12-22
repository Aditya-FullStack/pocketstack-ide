package com.pocketstack.ide.files;

import java.io.File;

/** One row in the project file browser. */
public class FileEntry {

    public final File file;
    public final String name;
    public final boolean directory;
    public final long size;
    public final long modified;

    public FileEntry(File file) {
        this.file = file;
        this.name = file.getName();
        this.directory = file.isDirectory();
        this.size = file.length();
        this.modified = file.lastModified();
    }

    public String extension() {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase();
    }
}
