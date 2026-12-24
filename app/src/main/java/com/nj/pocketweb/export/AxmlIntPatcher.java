package com.nj.pocketweb.export;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Sets integer attributes inside Android's binary XML (the manifest of the exported APK).
 *
 * <p>Only attributes already present can be changed, and only their numeric value: the element
 * <uses-sdk> with android:minSdkVersion / android:targetSdkVersion is what the export form edits.
 */
public final class AxmlIntPatcher {

    private static final int CHUNK_STRING_POOL = 0x0001;
    private static final int CHUNK_START_ELEMENT = 0x0102;
    private static final int UTF8_FLAG = 0x100;
    private static final int TYPE_INT_DEC = 0x10;

    private AxmlIntPatcher() {
    }

    /**
     * @param values attribute name -> value, e.g. "minSdkVersion" -> 26
     */
    public static byte[] patch(byte[] in, Map<String, Integer> values) throws IOException {
        if (in == null || in.length < 8) {
            throw new IOException("Not a binary XML file");
        }
        List<String> strings = readStrings(in);
        byte[] out = in.clone();

        int pos = u16(out, 2);
        while (pos + 8 <= out.length) {
            int type = u16(out, pos);
            int headerSize = u16(out, pos + 2);
            int size = (int) u32(out, pos + 4);
            if (size <= 0) {
                break;
            }
            if (type == CHUNK_START_ELEMENT && headerSize >= 16) {
                String element = stringAt(strings, (int) u32(out, pos + 20));
                if ("uses-sdk".equals(element)) {
                    int attrStart = u16(out, pos + 24);
                    int attrSize = u16(out, pos + 26);
                    int attrCount = u16(out, pos + 28);
                    for (int i = 0; i < attrCount; i++) {
                        // attributes start after the 16-byte node header
                        int a = pos + 16 + attrStart + i * attrSize;
                        String name = stringAt(strings, (int) u32(out, a + 4));
                        Integer value = values.get(name);
                        if (value == null) {
                            continue;
                        }
                        writeU32At(out, a + 8, -1);          // rawValue: not a string
                        out[a + 15] = (byte) TYPE_INT_DEC;   // dataType
                        writeU32At(out, a + 16, value);      // data
                    }
                }
            }
            pos += size;
        }
        return out;
    }

    // ---- string pool (read only) -------------------------------------------

    private static List<String> readStrings(byte[] in) throws IOException {
        int poolOffset = u16(in, 2);
        if (u16(in, poolOffset) != CHUNK_STRING_POOL) {
            throw new IOException("Expected a string pool at offset " + poolOffset);
        }
        int poolHeaderSize = u16(in, poolOffset + 2);
        int stringCount = (int) u32(in, poolOffset + 8);
        int flags = (int) u32(in, poolOffset + 16);
        int stringsStart = (int) u32(in, poolOffset + 20);
        boolean utf8 = (flags & UTF8_FLAG) != 0;
        int offsetsBase = poolOffset + poolHeaderSize;

        List<String> strings = new ArrayList<>(stringCount);
        for (int i = 0; i < stringCount; i++) {
            int offset = (int) u32(in, offsetsBase + i * 4);
            strings.add(decode(in, poolOffset + stringsStart + offset, utf8));
        }
        return strings;
    }

    private static String stringAt(List<String> strings, int index) {
        return index >= 0 && index < strings.size() ? strings.get(index) : "";
    }

    private static String decode(byte[] b, int pos, boolean utf8) {
        if (utf8) {
            int[] cursor = {pos};
            readUtf8Length(b, cursor);
            int charCount = readUtf8Length(b, cursor);
            return new String(b, cursor[0], charCount, java.nio.charset.StandardCharsets.UTF_8);
        }
        int first = u16(b, pos);
        pos += 2;
        int charCount = first;
        if ((first & 0x8000) != 0) {
            charCount = ((first & 0x7FFF) << 16) | u16(b, pos);
            pos += 2;
        }
        char[] chars = new char[charCount];
        for (int i = 0; i < charCount; i++) {
            chars[i] = (char) u16(b, pos + i * 2);
        }
        return new String(chars);
    }

    private static int readUtf8Length(byte[] b, int[] cursor) {
        int first = b[cursor[0]++] & 0xFF;
        if ((first & 0x80) == 0) {
            return first;
        }
        int second = b[cursor[0]++] & 0xFF;
        return ((first & 0x7F) << 8) | second;
    }

    // ---- little endian helpers ---------------------------------------------

    private static int u16(byte[] b, int off) {
        return (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8);
    }

    private static long u32(byte[] b, int off) {
        return (b[off] & 0xFFL)
                | ((b[off + 1] & 0xFFL) << 8)
                | ((b[off + 2] & 0xFFL) << 16)
                | ((b[off + 3] & 0xFFL) << 24);
    }

    private static void writeU32At(byte[] b, int off, int v) {
        b[off] = (byte) (v & 0xFF);
        b[off + 1] = (byte) ((v >> 8) & 0xFF);
        b[off + 2] = (byte) ((v >> 16) & 0xFF);
        b[off + 3] = (byte) ((v >> 24) & 0xFF);
    }
}
