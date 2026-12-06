package tv.shelf.home;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Environment;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Copies Shelf's settings between TVs: tile order and names, hidden apps, leagues and teams,
 * weather city, Home Assistant. Export writes {@code Download/shelf-settings.conf}; import reads
 * it back. {@code ./install.sh --copy-settings <from> <to>} moves the file between TVs over ADB,
 * or copy it with a USB stick. Android keeps Shelf's own folder out of ADB's reach, hence the
 * Downloads folder (and the storage permission install.sh grants).
 */
final class Transfer {
    static final String NAME = "shelf-settings.conf";
    /** Per-TV state that should not travel. */
    private static final String[] LOCAL = {"update.", "screensaver.previous"};

    private Transfer() {}

    static File file() {
        return new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), NAME);
    }

    /** Writes every setting to Downloads. Returns how many. */
    static int export(Context c) throws IOException {
        allowed(c);
        Map<String, String> all = Config.get(c).all();
        File f = file();
        File dir = f.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) throw new IOException("No Downloads folder");
        int n = 0;
        try (Writer w = new OutputStreamWriter(new FileOutputStream(f), StandardCharsets.UTF_8)) {
            w.write("# Shelf settings, exported " + new java.util.Date() + "\n");
            for (Map.Entry<String, String> e : all.entrySet()) {
                if (local(e.getKey())) continue;
                w.write(e.getKey() + "=" + e.getValue() + "\n");
                n++;
            }
        }
        return n;
    }

    /** Reads settings from Downloads into this TV's settings. Returns how many. */
    static int load(Context c) throws IOException {
        allowed(c);
        File f = file();
        if (!f.isFile()) throw new IOException("No " + NAME + " in Downloads");
        Map<String, String> read = new LinkedHashMap<>();
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            for (String line; (line = r.readLine()) != null; ) {
                line = line.trim();
                int eq = line.indexOf('=');
                if (line.startsWith("#") || eq <= 0) continue;
                String key = line.substring(0, eq).trim();
                if (!local(key)) read.put(key, line.substring(eq + 1).trim());
            }
        }
        if (read.isEmpty()) throw new IOException(NAME + " has no settings in it");
        Config cfg = Config.get(c);
        cfg.setAll(read);
        Screensaver.apply(c, cfg);
        return read.size();
    }

    private static boolean local(String key) {
        for (String p : LOCAL) {
            if (key.startsWith(p)) return true;
        }
        return false;
    }

    private static void allowed(Context c) throws IOException {
        if (c.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            throw new IOException("Shelf can't use the Downloads folder yet. Run ./install.sh --setup");
        }
    }
}
