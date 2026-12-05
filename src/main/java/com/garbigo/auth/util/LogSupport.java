package com.garbigo.auth.util;

import org.slf4j.Logger;

/**
 * One place that decides how a failure is written to the log, so a single problem is one readable line
 * instead of a hundred lines of stack trace.
 *
 * The line says what was being done, which exception happened, its message, the underlying cause, and the
 * first place in our own code it passed through. The full stack trace is still available: set the level of
 * {@code com.garbigo} (or just the one class) to TRACE and it is printed after the line.
 */
public final class LogSupport {

    private static final int MAX_MESSAGE = 300;

    private LogSupport() {
    }

    /** Something unexpected: logged as ERROR on one line, with the full trace only at TRACE level. */
    public static void failure(Logger log, String what, Throwable error) {
        if (log.isErrorEnabled()) {
            log.error("{}: {}", what, describe(error));
        }
        if (log.isTraceEnabled()) {
            log.trace("Full stack trace for: {}", what, error);
        }
    }

    /** Something that went wrong for an expected reason (a refusal, a timeout): logged as WARN on one line. */
    public static void problem(Logger log, String what, Throwable error) {
        if (log.isWarnEnabled()) {
            log.warn("{}: {}", what, describe(error));
        }
        if (log.isTraceEnabled()) {
            log.trace("Full stack trace for: {}", what, error);
        }
    }

    /** A short, single line description of an exception: type, message, root cause and where it came from. */
    public static String describe(Throwable error) {
        if (error == null) {
            return "unknown error";
        }
        StringBuilder line = new StringBuilder(shortName(error)).append(": ").append(clean(error.getMessage()));

        Throwable root = rootOf(error);
        if (root != error) {
            line.append(" (caused by ").append(shortName(root)).append(": ").append(clean(root.getMessage())).append(')');
        }

        String where = ourFrame(error);
        if (where == null && root != error) {
            where = ourFrame(root);
        }
        if (where != null) {
            line.append(" at ").append(where);
        }
        return line.toString();
    }

    private static String shortName(Throwable error) {
        return error.getClass().getSimpleName();
    }

    private static Throwable rootOf(Throwable error) {
        Throwable root = error;
        for (int depth = 0; root.getCause() != null && root.getCause() != root && depth < 20; depth++) {
            root = root.getCause();
        }
        return root;
    }

    private static String ourFrame(Throwable error) {
        for (StackTraceElement frame : error.getStackTrace()) {
            if (frame.getClassName().startsWith("com.garbigo")) {
                String cls = frame.getClassName().substring(frame.getClassName().lastIndexOf('.') + 1);
                return cls + "." + frame.getMethodName() + ":" + frame.getLineNumber();
            }
        }
        return null;
    }

    private static String clean(String message) {
        if (message == null || message.isBlank()) {
            return "no message";
        }
        String flat = message.replaceAll("\\s+", " ").trim();
        return flat.length() > MAX_MESSAGE ? flat.substring(0, MAX_MESSAGE) + "..." : flat;
    }
}
