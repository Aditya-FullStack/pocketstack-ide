package com.pocketstack.ide.export;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Rewrites strings inside an Android binary XML file (AndroidManifest.xml inside an APK).
 *
 * <p>Android stores the manifest as a chunked binary format whose first chunk after the file
 * header is a string pool. Element chunks only reference strings by index, so the pool can be
 * rebuilt with different string contents as long as the number of strings and their order stay
 * the same - which is exactly what renaming a package, label or version does.
 *
 * <p>This is deliberately conservative: no new strings are added, so every attribute that
 * already pointed at a string keeps pointing at the same index.
 */
public final class AxmlStringPatcher {

    private static final int CHUNK_STRING_POOL = 0x0001;
    private static final int UTF8_FLAG = 0x100;

    private AxmlStringPatcher() {
    }

    public static byte[] patch(byte[] in, Map<String, String> replacements) throws IOException {
        if (in == null || in.length < 8) {
            throw new IOException("Not a binary XML file");
        }
        int fileHeaderSize = u16(in, 2);
        int poolOffset = fileHeaderSize;
        if (u16(in, poolOffset) != CHUNK_STRING_POOL) {
            throw new IOException("Expected a string pool at offset " + poolOffset);
        }
        int poolHeaderSize = u16(in, poolOffset + 2);
        int poolSize = (int) u32(in, poolOffset + 4);
        int stringCount = (int) u32(in, poolOffset + 8);
        int styleCount = (int) u32(in, poolOffset + 12);
        int flags = (int) u32(in, poolOffset + 16);
        int stringsStart = (int) u32(in, poolOffset + 20);
        int stylesStart = (int) u32(in, poolOffset + 24);
        boolean utf8 = (flags & UTF8_FLAG) != 0;
        int offsetsBase = poolOffset + poolHeaderSize;

        List<String> strings = new ArrayList<>(stringCount);
        boolean changed = false;
        for (int i = 0; i < stringCount; i++) {
            int offset = (int) u32(in, offsetsBase + i * 4);
            String value = decode(in, poolOffset + stringsStart + offset, utf8);
            String replacement = replacements.get(value);
            if (replacement != null) {
                value = replacement;
                changed = true;
            }
            strings.add(value);
        }
        if (!changed) {
            return in;
        }

        ByteArrayOutputStream stringData = new ByteArrayOutputStream();
        int[] offsets = new int[stringCount];
        for (int i = 0; i < stringCount; i++) {
            offsets[i] = stringData.size();
            encode(stringData, strings.get(i), utf8);
        }
        while (stringData.size() % 4 != 0) {
            stringData.write(0);
        }
        byte[] styles = new byte[0];
        if (styleCount > 0 && stylesStart > 0 && stylesStart < poolSize) {
            int len = poolSize - stylesStart;
            styles = new byte[len];
            System.arraycopy(in, poolOffset + stylesStart, styles, 0, len);
        }

        int newStringsStart = poolHeaderSize + stringCount * 4 + styleCount * 4;
        int newStylesStart = styleCount > 0 ? newStringsStart + stringData.size() : 0;
        int newPoolSize = newStringsStart + stringData.size() + styles.length;

        ByteArrayOutputStream out = new ByteArrayOutputStream(in.length + stringData.size());
        // File header: type, headerSize, total size (patched at the end).
        out.write(in, 0, fileHeaderSize);
        writeU16(out, CHUNK_STRING_POOL);
        writeU16(out, poolHeaderSize);
        writeU32(out, newPoolSize);
        writeU32(out, stringCount);
        writeU32(out, styleCount);
        writeU32(out, flags);
        writeU32(out, newStringsStart);
        writeU32(out, newStylesStart);
        for (int offset : offsets) {
            writeU32(out, offset);
        }
        if (styleCount > 0) {
            int stylesOffsetBase = poolOffset + poolHeaderSize + stringCount * 4;
            out.write(in, stylesOffsetBase, styleCount * 4);
        }
        out.write(stringData.toByteArray());
        out.write(styles);

        int tailStart = poolOffset + poolSize;
        if (tailStart < in.length) {
            out.write(in, tailStart, in.length - tailStart);
        }

        byte[] result = out.toByteArray();
        writeU32At(result, 4, result.length);
        return result;
    }

    // ---- string codec -----------------------------------------------------

    private static String decode(byte[] b, int pos, boolean utf8) {
        if (utf8) {
            int[] cursor = {pos};
            readUtf8Length(b, cursor);      // byte length, unused
            int charCount = readUtf8Length(b, cursor);
            return new String(b, cursor[0], charCount, StandardCharsets.UTF_8);
        }
        int pos16 = pos;
        int first = u16(b, pos16);
        pos16 += 2;
        int charCount = first;
        if ((first & 0x8000) != 0) {
            charCount = ((first & 0x7FFF) << 16) | u16(b, pos16);
            pos16 += 2;
        }
        char[] chars = new char[charCount];
        for (int i = 0; i < charCount; i++) {
            chars[i] = (char) u16(b, pos16 + i * 2);
        }
        return new String(chars);
    }

    private static void encode(ByteArrayOutputStream out, String s, boolean utf8) {
        if (utf8) {
            byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
            writeUtf8Length(out, bytes.length);
            writeUtf8Length(out, s.length());
            out.write(bytes, 0, bytes.length);
            out.write(0);
        } else {
            writeU16(out, s.length());
            for (int i = 0; i < s.length(); i++) {
                writeU16(out, s.charAt(i));
            }
            writeU16(out, 0);
        }
    }

    private static int readUtf8Length(byte[] b, int[] cursor) {
        int first = b[cursor[0]++] & 0xFF;
        if ((first & 0x80) == 0) {
            return first;
        }
        int second = b[cursor[0]++] & 0xFF;
        return ((first & 0x7F) << 8) | second;
    }

    private static void writeUtf8Length(ByteArrayOutputStream out, int length) {
        if (length > 0x7F) {
            out.write(((length >> 8) & 0x7F) | 0x80);
            out.write(length & 0xFF);
        } else {
            out.write(length & 0x7F);
        }
    }

    // ---- little endian helpers -------------------------------------------

    private static int u16(byte[] b, int off) {
        return (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8);
    }

    private static long u32(byte[] b, int off) {
        return (b[off] & 0xFFL)
                | ((b[off + 1] & 0xFFL) << 8)
                | ((b[off + 2] & 0xFFL) << 16)
                | ((b[off + 3] & 0xFFL) << 24);
    }

    private static void writeU16(ByteArrayOutputStream out, int v) {
        out.write(v & 0xFF);
        out.write((v >> 8) & 0xFF);
    }

    private static void writeU32(ByteArrayOutputStream out, int v) {
        out.write(v & 0xFF);
        out.write((v >> 8) & 0xFF);
        out.write((v >> 16) & 0xFF);
        out.write((v >> 24) & 0xFF);
    }

    private static void writeU32At(byte[] b, int off, int v) {
        b[off] = (byte) (v & 0xFF);
        b[off + 1] = (byte) ((v >> 8) & 0xFF);
        b[off + 2] = (byte) ((v >> 16) & 0xFF);
        b[off + 3] = (byte) ((v >> 24) & 0xFF);
    }
}
