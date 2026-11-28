package io.github.alamingamer15ig.simplemessaging;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Small append-only diagnostic logger. Never write chat text or credentials here. */
public final class AppLogger {
    private static final String TAG = "SimpleMessaging";
    private static final long MAX_BYTES = 1024L * 1024L;
    private static final Object LOCK = new Object();
    private static final SimpleDateFormat TIME =
            new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US);
    private static File logFile;

    private AppLogger() {}

    public static void initialize(Context context) {
        synchronized (LOCK) {
            File directory = context.getExternalFilesDir(null);
            if (directory == null) {
                directory = new File(context.getFilesDir(), "logs");
            }
            if (!directory.exists() && !directory.mkdirs()) {
                Log.e(TAG, "Could not create diagnostic log directory");
                return;
            }
            logFile = new File(directory, "logs.txt");
            writeLocked("INFO", "LOGGER", "Logger initialized");
        }
    }

    public static String getLogPath() {
        synchronized (LOCK) {
            return logFile == null ? null : logFile.getAbsolutePath();
        }
    }

    public static void info(String component, String message) {
        write("INFO", component, message, null);
    }

    public static void warn(String component, String message) {
        write("WARN", component, message, null);
    }

    public static void error(String component, String message, Throwable error) {
        write("ERROR", component, message, error);
    }

    private static void write(String level, String component, String message, Throwable error) {
        synchronized (LOCK) {
            String safe = message == null ? "" : message.replace('\n', ' ').replace('\r', ' ');
            writeLocked(level, component, safe);
            if (error != null && logFile != null) {
                StringBuilder stack = new StringBuilder();
                stack.append(error.getClass().getName()).append(": ").append(error.getMessage());
                for (StackTraceElement frame : error.getStackTrace()) {
                    stack.append("\n    at ").append(frame);
                }
                writeLocked("ERROR", component, stack.toString());
            }
        }
    }

    private static void writeLocked(String level, String component, String message) {
        if (logFile == null) return;
        try {
            if (logFile.exists() && logFile.length() >= MAX_BYTES) {
                File previous = new File(logFile.getParentFile(), "logs.previous.txt");
                if (previous.exists() && !previous.delete()) {
                    Log.w(TAG, "Could not rotate previous diagnostic log");
                }
                if (!logFile.renameTo(previous)) {
                    Log.w(TAG, "Could not rotate diagnostic log");
                }
            }
            String timestamp = TIME.format(new Date());
            String safeComponent = component == null ? "APP" : component;
            String line = timestamp + " " + level + " " + safeComponent + " "
                    + (message == null ? "" : message) + "\n";
            try (FileOutputStream output = new FileOutputStream(logFile, true)) {
                output.write(line.getBytes(StandardCharsets.UTF_8));
                output.flush();
            }
        } catch (IOException | RuntimeException failure) {
            Log.e(TAG, "Failed to write diagnostic log", failure);
        }
    }
}
