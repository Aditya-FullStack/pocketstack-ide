package com.nj.pocketweb.net;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Minimal FastCGI client.
 *
 * <p>PHP runs as a persistent {@code php-cgi -b 127.0.0.1:port} worker and this class speaks the
 * protocol to it. That avoids the CGI environment quirks ("No input file specified") and is much
 * faster than spawning php-cgi per request.
 */
public final class FastCgi {

    private static final int BEGIN_REQUEST = 1;
    private static final int END_REQUEST = 3;
    private static final int PARAMS = 4;
    private static final int STDIN = 5;
    private static final int STDOUT = 6;
    private static final int STDERR = 7;
    private static final int ROLE_RESPONDER = 1;

    /** One reused connection to the php-cgi worker: spawning a socket per request was the bulk of
     * the PHP latency on a phone. */
    private static Socket pooled;
    private static int pooledPort;

    private FastCgi() {
    }

    /** Sends one request; returns the raw CGI response (headers + blank line + body). */
    public static byte[] request(int port, Map<String, String> params, byte[] body, int timeoutMs)
            throws IOException {
        return request(port, params, body, timeoutMs, null);
    }

    /** Same, but collects STDERR into {@code stderrSink} so PHP's own messages are visible. */
    public static byte[] request(int port, Map<String, String> params, byte[] body, int timeoutMs,
                                 java.io.ByteArrayOutputStream stderrSink) throws IOException {
        IOException last = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                if (attempt > 0) {
                    closePooled();
                }
                byte[] result = send(port, params, body, timeoutMs, stderrSink);
                if (result.length > 0 || attempt == 1) {
                    return result;
                }
                // Empty reply: the pooled socket was stale. Retry on a fresh connection.
            } catch (IOException e) {
                last = e;
                closePooled();
            }
        }
        throw last != null ? last : new IOException("php-cgi gave no response");
    }

    private static byte[] send(int port, Map<String, String> params, byte[] body, int timeoutMs,
                               java.io.ByteArrayOutputStream stderrSink) throws IOException {
        Socket socket = connect(port, timeoutMs);
        try {
            socket.setSoTimeout(timeoutMs);
            OutputStream out = socket.getOutputStream();
            InputStream in = socket.getInputStream();

            byte[] begin = new byte[8];
            begin[0] = (byte) (ROLE_RESPONDER >> 8);
            begin[1] = (byte) ROLE_RESPONDER;
            begin[2] = 1; // FCGI_KEEP_CONN: php-cgi keeps the socket open for the next request
            writeRecord(out, BEGIN_REQUEST, begin);

            ByteArrayOutputStream paramBlock = new ByteArrayOutputStream();
            for (Map.Entry<String, String> entry : params.entrySet()) {
                writeLength(paramBlock, entry.getKey().length());
                writeLength(paramBlock, entry.getValue().length());
                paramBlock.write(entry.getKey().getBytes(StandardCharsets.UTF_8));
                paramBlock.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
            }
            writeChunked(out, PARAMS, paramBlock.toByteArray());
            writeRecord(out, PARAMS, new byte[0]);

            writeChunked(out, STDIN, body == null ? new byte[0] : body);
            writeRecord(out, STDIN, new byte[0]);
            out.flush();

            ByteArrayOutputStream response = new ByteArrayOutputStream();
            byte[] header = new byte[8];
            while (true) {
                if (!readFully(in, header, 8)) {
                    break;
                }
                int type = header[1] & 0xFF;
                int contentLength = ((header[4] & 0xFF) << 8) | (header[5] & 0xFF);
                int padding = header[6] & 0xFF;
                byte[] content = new byte[contentLength];
                if (contentLength > 0 && !readFully(in, content, contentLength)) {
                    break;
                }
                if (padding > 0) {
                    readFully(in, new byte[padding], padding);
                }
                if (type == STDOUT) {
                    response.write(content);
                } else if (type == STDERR) {
                    if (stderrSink != null) {
                        stderrSink.write(content);
                    }
                } else if (type == END_REQUEST) {
                    break;
                }
            }
            return response.toByteArray();
        } catch (IOException e) {
            closePooled();
            throw e;
        }
    }

    private static synchronized Socket connect(int port, int timeoutMs) throws IOException {
        if (pooled != null && pooledPort == port && pooled.isConnected() && !pooled.isClosed()) {
            return pooled;
        }
        closePooled();
        Socket socket = new Socket();
        socket.connect(new InetSocketAddress("127.0.0.1", port), timeoutMs);
        pooled = socket;
        pooledPort = port;
        return socket;
    }

    /** Drops the pooled socket; call it when the php-cgi worker is stopped. */
    public static synchronized void close() {
        closePooled();
    }

    private static synchronized void closePooled() {
        if (pooled != null) {
            try {
                pooled.close();
            } catch (IOException ignored) {
                // Nothing to do.
            }
            pooled = null;
            pooledPort = 0;
        }
    }

    private static void writeLength(ByteArrayOutputStream out, int length) {
        if (length < 128) {
            out.write(length);
        } else {
            // Spec: high bit set, then the 31-bit length big-endian.
            out.write(((length >> 24) & 0x7f) | 0x80);
            out.write((length >> 16) & 0xff);
            out.write((length >> 8) & 0xff);
            out.write(length & 0xff);
        }
    }

    private static void writeChunked(OutputStream out, int type, byte[] data) throws IOException {
        int offset = 0;
        if (data.length == 0) {
            return;
        }
        while (offset < data.length) {
            int size = Math.min(32768, data.length - offset);
            byte[] chunk = new byte[size];
            System.arraycopy(data, offset, chunk, 0, size);
            writeRecord(out, type, chunk);
            offset += size;
        }
    }

    private static void writeRecord(OutputStream out, int type, byte[] content) throws IOException {
        byte[] header = new byte[8];
        header[0] = 1;
        header[1] = (byte) type;
        header[2] = 0;
        header[3] = 1;
        header[4] = (byte) (content.length >> 8);
        header[5] = (byte) content.length;
        header[6] = 0;
        header[7] = 0;
        out.write(header);
        out.write(content);
    }

    private static boolean readFully(InputStream in, byte[] buffer, int length) throws IOException {
        int read = 0;
        while (read < length) {
            int n = in.read(buffer, read, length - read);
            if (n < 0) {
                return false;
            }
            read += n;
        }
        return true;
    }
}
