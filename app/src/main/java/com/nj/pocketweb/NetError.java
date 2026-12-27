package com.nj.pocketweb;

import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;

/**
 * Turns a failed network call into the one message the user sees.
 *
 * <p>No host, refused connection, no route and a timeout all read the same: "Network Error".
 * Everything else keeps its own message so real problems stay visible.
 */
public final class NetError {

    public static final String MESSAGE = "Network Error";

    private NetError() {
    }

    /** True when the failure is a connectivity problem rather than a server answer. */
    public static boolean isNetwork(Throwable error) {
        Throwable t = error;
        while (t != null) {
            if (t instanceof UnknownHostException
                    || t instanceof SocketTimeoutException
                    || t instanceof ConnectException
                    || t instanceof NoRouteToHostException) {
                return true;
            }
            if (t.getClass().getSimpleName().equals("SSLException")
                    || t.getClass().getSimpleName().equals("SSLHandshakeException")) {
                return true;
            }
            t = t.getCause();
        }
        return false;
    }

    /** The text to show for this failure: "Network Error" for connectivity problems. */
    public static String message(Throwable error) {
        if (error == null) {
            return MESSAGE;
        }
        if (isNetwork(error)) {
            return MESSAGE;
        }
        String text = error.getMessage();
        return text == null || text.trim().isEmpty()
                ? error.getClass().getSimpleName() : text;
    }
}
