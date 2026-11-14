package com.dbbackup.util;

import java.io.PrintStream;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Minimal timestamped logger with ANSI colours on the console.
 * <p>
 * Listeners (e.g. the GUI's LogPanel) receive every message as well, so the
 * same backup code produces output in both the CLI and the GUI.
 */
public final class Logger {

    public enum Level {
        DEBUG("\u001B[90m"),   // grey
        INFO("\u001B[36m"),    // cyan
        SUCCESS("\u001B[32m"), // green
        WARN("\u001B[33m"),    // yellow
        ERROR("\u001B[31m");   // red

        final String ansi;

        Level(String ansi) {
            this.ansi = ansi;
        }
    }

    @FunctionalInterface
    public interface LogListener {
        void onLog(Level level, String timestamp, String message);
    }

    private static final String RESET = "\u001B[0m";
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final List<LogListener> LISTENERS = new CopyOnWriteArrayList<>();

    private static volatile boolean consoleEnabled = true;
    private static volatile boolean debugEnabled = false;
    private static volatile boolean ansiEnabled = System.console() != null
            && System.getenv("NO_COLOR") == null;

    private Logger() { }

    public static void debug(String msg)   { log(Level.DEBUG, msg); }
    public static void info(String msg)    { log(Level.INFO, msg); }
    public static void success(String msg) { log(Level.SUCCESS, msg); }
    public static void warn(String msg)    { log(Level.WARN, msg); }
    public static void error(String msg)   { log(Level.ERROR, msg); }

    public static void log(Level level, String msg) {
        if (level == Level.DEBUG && !debugEnabled) {
            return;
        }
        String ts = LocalTime.now().format(TS);
        if (consoleEnabled) {
            PrintStream out = level == Level.ERROR ? System.err : System.out;
            String tag = String.format("%-7s", level.name());
            if (ansiEnabled) {
                out.println("\u001B[90m" + ts + RESET + " " + level.ansi + tag + RESET + " " + msg);
            } else {
                out.println(ts + " " + tag + " " + msg);
            }
        }
        for (LogListener l : LISTENERS) {
            try {
                l.onLog(level, ts, msg);
            } catch (RuntimeException ignored) {
                // a broken listener must never break a backup
            }
        }
    }

    public static void addListener(LogListener l) { LISTENERS.add(l); }
    public static void removeListener(LogListener l) { LISTENERS.remove(l); }
    public static void setConsoleEnabled(boolean v) { consoleEnabled = v; }
    public static void setDebugEnabled(boolean v) { debugEnabled = v; }
    public static void setAnsiEnabled(boolean v) { ansiEnabled = v; }
}
