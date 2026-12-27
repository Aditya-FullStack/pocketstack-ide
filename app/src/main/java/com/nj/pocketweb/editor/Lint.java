package com.nj.pocketweb.editor;

/**
 * Very small syntax check: unbalanced brackets and unterminated strings. It is not a compiler -
 * it only catches the mistakes that are obvious from a plain scan, and reports the first one with
 * the line it is on.
 */
public final class Lint {

    private Lint() {
    }

    /** Returns "line N: message", or null when nothing obvious is wrong. */
    public static String check(String language, String text) {
        if (text == null || text.isEmpty() || "text".equals(language)) {
            return null;
        }
        if ("python".equals(language)) {
            return checkBrackets(text, true);
        }
        return checkBrackets(text, false);
    }

    private static String checkBrackets(String text, boolean python) {
        char[] open = {'(', '[', '{'};
        char[] close = {')', ']', '}'};
        int[] depth = new int[3];
        int[] lineOf = new int[3];
        int line = 1;
        char quote = 0;
        boolean lineComment = false;
        boolean blockComment = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\n') {
                line++;
                lineComment = false;
                if (quote != '`' && !(quote != 0 && python)) {
                    // A plain string cannot run over a line in JS/PHP; python triple quotes are
                    // rare enough to ignore here.
                    quote = 0;
                }
                continue;
            }
            if (lineComment) {
                continue;
            }
            if (blockComment) {
                if (c == '*' && i + 1 < text.length() && text.charAt(i + 1) == '/') {
                    blockComment = false;
                    i++;
                }
                continue;
            }
            if (quote != 0) {
                if (c == '\\') {
                    i++;
                    continue;
                }
                if (c == quote) {
                    quote = 0;
                }
                continue;
            }
            if (c == '/' && i + 1 < text.length() && text.charAt(i + 1) == '/') {
                lineComment = true;
                i++;
                continue;
            }
            if (c == '/' && i + 1 < text.length() && text.charAt(i + 1) == '*') {
                blockComment = true;
                i++;
                continue;
            }
            if (c == '#') {
                lineComment = true;
                continue;
            }
            if (c == '"' || c == '\'' || c == '`') {
                quote = c;
                continue;
            }
            for (int k = 0; k < 3; k++) {
                if (c == open[k]) {
                    depth[k]++;
                    lineOf[k] = line;
                } else if (c == close[k]) {
                    depth[k]--;
                    if (depth[k] < 0) {
                        return "line " + line + ": extra '" + c + "'";
                    }
                }
            }
        }
        for (int k = 0; k < 3; k++) {
            if (depth[k] > 0) {
                return "line " + lineOf[k] + ": missing '" + close[k] + "'";
            }
        }
        if (quote != 0) {
            return "line " + line + ": string is not closed";
        }
        return null;
    }
}
