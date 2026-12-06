package tv.shelf.home;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import java.io.IOException;

/**
 * Lets install.sh change settings over ADB. Only ADB's shell (and the system) can send these:
 * the receiver requires the DUMP permission, which no app can hold.
 * <pre>
 *   am broadcast -n tv.shelf.home/.Remote -a tv.shelf.home.action.EXPORT_SETTINGS
 *   am broadcast -n tv.shelf.home/.Remote -a tv.shelf.home.action.IMPORT_SETTINGS
 *   am broadcast -n tv.shelf.home/.Remote -a tv.shelf.home.action.SET --es key ha.url --es value http://…
 * </pre>
 * The result line {@code am broadcast} prints says what happened.
 */
public final class Remote extends BroadcastReceiver {
    private static final String P = "tv.shelf.home.action.";

    @Override
    public void onReceive(Context c, Intent i) {
        Problems.init(c);
        String action = String.valueOf(i.getAction());
        try {
            switch (action) {
                case P + "EXPORT_SETTINGS":
                    setResult(0, "exported " + Transfer.export(c) + " settings to Download/" + Transfer.NAME, null);
                    break;
                case P + "IMPORT_SETTINGS":
                    setResult(0, "imported " + Transfer.load(c) + " settings", null);
                    break;
                case P + "SET": {
                    String key = i.getStringExtra("key");
                    if (key == null || key.trim().isEmpty()) {
                        setResult(1, "error: no key", null);
                        return;
                    }
                    Config cfg = Config.get(c);
                    cfg.refresh();
                    cfg.set(key.trim(), i.getStringExtra("value"));
                    setResult(0, "set " + key.trim(), null);
                    break;
                }
                default:
                    setResult(1, "error: unknown action " + action, null);
            }
        } catch (IOException | RuntimeException e) {
            Problems.record("Settings over ADB failed", e);
            setResult(1, "error: " + e.getMessage(), null);
        }
    }
}
