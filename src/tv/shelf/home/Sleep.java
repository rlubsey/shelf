package tv.shelf.home;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.text.format.DateFormat;

/**
 * Sleep timer: ☰ › Sleep timer cycles Off, 30, 60, 90 and 120 minutes. A minute before the end
 * a prompt offers to keep watching (30 more minutes) or to turn off now; at the end the TV goes
 * to standby through the HOME-button service (an accessibility service may put the screen to
 * sleep). Two alarms carry it, so it works while any app plays and survives Shelf being stopped.
 */
public final class Sleep extends BroadcastReceiver {
    static final int[] MINUTES = {0, 30, 60, 90, 120};
    private static final String PREFS = "sleep", AT = "at", STEP = "step";
    private static final String WARN = "tv.shelf.home.action.SLEEP_WARN", NOW = "tv.shelf.home.action.SLEEP_NOW";
    private static final long WARN_MS = 60_000;

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** When the TV turns off (epoch millis), or 0 when the timer is off. */
    static long at(Context c) {
        long at = prefs(c).getLong(AT, 0);
        return at > System.currentTimeMillis() ? at : 0;
    }

    /** Off, 30, 60, 90, 120, Off… Returns the new label. */
    static String cycle(Context c) {
        int step = at(c) == 0 ? 0 : prefs(c).getInt(STEP, 0);
        step = (step + 1) % MINUTES.length;
        set(c, MINUTES[step]);
        prefs(c).edit().putInt(STEP, step).apply();
        return label(c);
    }

    /** "Off", or "45 min · off at 10:42 PM". */
    static String label(Context c) {
        long at = at(c);
        if (at == 0) return "Off";
        long left = Math.max(1, Math.round((at - System.currentTimeMillis()) / 60_000.0));
        return left + " min · off at " + DateFormat.getTimeFormat(c).format(new java.util.Date(at));
    }

    /** Starts the timer for this many minutes from now; 0 turns it off. */
    static void set(Context c, int minutes) {
        AlarmManager alarms = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        alarms.cancel(pending(c, WARN));
        alarms.cancel(pending(c, NOW));
        if (minutes <= 0) {
            prefs(c).edit().remove(AT).putInt(STEP, 0).apply();
            return;
        }
        long at = System.currentTimeMillis() + minutes * 60_000L;
        prefs(c).edit().putLong(AT, at).apply();
        alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at - WARN_MS, pending(c, WARN));
        alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(c, NOW));
    }

    /** "Keep watching": this many more minutes from now. */
    static void extend(Context c, int minutes) {
        set(c, minutes);
    }

    /** Turns the TV off now and clears the timer. */
    static void now(Context c) {
        set(c, 0);
        if (!Guard.sleep()) {
            Problems.record("Sleep timer couldn't turn the TV off: the Home button service isn't running."
                    + " Run ./install.sh --setup");
        }
    }

    private static PendingIntent pending(Context c, String action) {
        Intent i = new Intent(c, Sleep.class).setAction(action);
        return PendingIntent.getBroadcast(c, WARN.equals(action) ? 1 : 2, i, PendingIntent.FLAG_UPDATE_CURRENT);
    }

    @Override
    public void onReceive(Context c, Intent i) {
        long at = prefs(c).getLong(AT, 0);
        if (at == 0) return; // cancelled meanwhile
        long now = System.currentTimeMillis();
        if (WARN.equals(i.getAction())) {
            if (now < at) Prompt.sleep(c);
        } else if (NOW.equals(i.getAction())) {
            if (now >= at - 5_000) now(c);
        }
    }
}
