package tv.shelf.home;

import android.content.Context;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The last few things that went wrong (an input that would not open, an update that failed, a
 * crash), kept on the TV so Options › Recent problems can show them without ADB. One line per
 * problem in the app's private files: {@code <millis>\t<what happened>}.
 */
final class Problems {
    private static final String FILE = "problems.log";
    private static final int KEEP = 40;

    static final class Entry {
        final long when;
        final String what;

        Entry(long when, String what) {
            this.when = when;
            this.what = what;
        }
    }

    private static Context app;

    private Problems() {}

    /** Remembers the app context and records crashes. Safe to call more than once. */
    static synchronized void init(Context c) {
        if (app != null) return;
        app = c.getApplicationContext();
        Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                record("Shelf crashed", e);
            } catch (RuntimeException ignored) {
                // never let the log stop the crash report
            }
            if (previous != null) previous.uncaughtException(t, e);
        });
    }

    static void record(String what, Throwable t) {
        String detail = t == null ? "" : t.getClass().getSimpleName()
                + (t.getMessage() == null ? "" : ": " + t.getMessage());
        record(detail.isEmpty() ? what : what + " (" + detail + ")");
    }

    static synchronized void record(String what) {
        Log.w("shelf", "problem: " + what);
        if (app == null) return;
        List<String> lines = read();
        lines.add(System.currentTimeMillis() + "\t" + what.replace('\n', ' ').replace('\t', ' '));
        while (lines.size() > KEEP) lines.remove(0);
        write(lines);
    }

    /** Newest first. */
    static synchronized List<Entry> list() {
        List<Entry> out = new ArrayList<>();
        for (String line : read()) {
            int tab = line.indexOf('\t');
            if (tab <= 0) continue;
            try {
                out.add(new Entry(Long.parseLong(line.substring(0, tab)), line.substring(tab + 1)));
            } catch (NumberFormatException ignored) {
                // a damaged line: skip it
            }
        }
        Collections.reverse(out);
        return out;
    }

    /** How many problems were recorded in the last week. */
    static int recent() {
        long since = System.currentTimeMillis() - 7 * 24 * 3600_000L;
        int n = 0;
        for (Entry e : list()) {
            if (e.when >= since) n++;
        }
        return n;
    }

    static synchronized void clear() {
        if (app != null && !file().delete()) Log.w("shelf", "could not clear " + FILE);
    }

    private static File file() {
        return new File(app.getFilesDir(), FILE);
    }

    private static List<String> read() {
        List<String> lines = new ArrayList<>();
        File f = file();
        if (!f.isFile()) return lines;
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            for (String line; (line = r.readLine()) != null; ) {
                if (!line.isEmpty()) lines.add(line);
            }
        } catch (IOException e) {
            Log.w("shelf", "could not read " + f, e);
        }
        return lines;
    }

    private static void write(List<String> lines) {
        File f = file();
        try (Writer w = new OutputStreamWriter(new FileOutputStream(f), StandardCharsets.UTF_8)) {
            for (String line : lines) w.write(line + "\n");
        } catch (IOException e) {
            Log.w("shelf", "could not write " + f, e);
        }
    }
}
