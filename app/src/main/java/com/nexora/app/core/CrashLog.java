package com.nexora.app.core;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.util.Log;
import android.widget.Toast;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Saves the last crash to a file and shows it on the next launch, so errors can be reported. */
public final class CrashLog {
    private CrashLog() {}

    private static File file(Context c) { return new File(c.getFilesDir(), "last_crash.txt"); }

    public static void install(Context app) {
        Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, e) -> {
            try {
                StringWriter sw = new StringWriter();
                e.printStackTrace(new PrintWriter(sw));
                try (FileOutputStream out = new FileOutputStream(file(app))) {
                    out.write(sw.toString().getBytes(StandardCharsets.UTF_8));
                }
            } catch (Exception ignored) {}
            if (previous != null) previous.uncaughtException(thread, e);
        });
    }

    /** Returns true if a crash report was shown (the caller should wait for the user). */
    public static boolean showIfAny(Activity a, Runnable afterwards) {
        File f = file(a);
        if (!f.exists()) return false;
        String text;
        try {
            text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (Exception e) {
            text = "Could not read the crash report.";
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
        Log.e("NEXORA", "Previous crash:\n" + text);
        String[] lines = text.split("\n");
        StringBuilder shortText = new StringBuilder();
        for (int i = 0; i < Math.min(14, lines.length); i++) shortText.append(lines[i].trim()).append('\n');
        String full = text;
        new MaterialAlertDialogBuilder(a)
                .setTitle("NEXORA stopped last time")
                .setMessage("Copy this and send it to the developer:\n\n" + shortText)
                .setCancelable(false)
                .setNeutralButton("Copy error", (d, w) -> {
                    ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(ClipData.newPlainText("NEXORA crash", full));
                    Toast.makeText(a, "Error copied.", Toast.LENGTH_SHORT).show();
                    afterwards.run();
                })
                .setPositiveButton("Continue", (d, w) -> afterwards.run())
                .show();
        return true;
    }
}
