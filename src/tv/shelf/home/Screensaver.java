package tv.shelf.home;

import android.animation.ValueAnimator;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.service.dreams.DreamService;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Date;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ExecutorService;

/**
 * Shelf's screensaver: the wallpaper drifting slowly, with the time, the weather and today's
 * scores. The text moves a little every minute and the picture never stops, so nothing stays
 * still long enough to burn into the panel. Options › Screensaver turns it on, which makes it
 * the TV's screensaver (a secure setting; install.sh grants the right to change it).
 */
public final class Screensaver extends DreamService {
    private static final String SETTING = "screensaver_components";
    private static final String ENABLED = "screensaver_enabled";
    private static final String PREVIOUS = "screensaver.previous";
    private static final long DRIFT_MS = 60_000, DATA_MS = 10 * 60_000;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Random random = new Random();
    private ExecutorService net;
    private ValueAnimator pan;
    private Config cfg;
    private ImageView photo;
    /** With Background › Live sky, the screensaver shows the same sky instead of the photo. */
    private Sky sky;
    private LinearLayout info;
    private TextView clock, date, weather, scores;
    private WeatherIcon weatherIcon;
    private LinearLayout weatherRow;

    private final Runnable drift = new Runnable() {
        @Override
        public void run() {
            tick();
            info.animate().translationX(random.nextInt(dp(60)) - dp(30))
                    .translationY(-random.nextInt(dp(40))).setDuration(4000).start();
            ui.postDelayed(this, DRIFT_MS);
        }
    };

    private final Runnable data = new Runnable() {
        @Override
        public void run() {
            load();
            ui.postDelayed(this, DATA_MS);
        }
    };

    /** Makes the TV use (or stop using) this screensaver to match Options. */
    static void apply(Context c, Config cfg) {
        String ours = new ComponentName(c, Screensaver.class).flattenToString();
        android.content.ContentResolver cr = c.getContentResolver();
        try {
            String current = Settings.Secure.getString(cr, SETTING);
            if ("shelf".equals(cfg.get(Config.SCREENSAVER))) {
                if (ours.equals(current)) return;
                cfg.set(PREVIOUS, current == null ? "" : current);
                Settings.Secure.putString(cr, SETTING, ours);
                Settings.Secure.putInt(cr, ENABLED, 1);
            } else if (ours.equals(current)) {
                String previous = cfg.get(PREVIOUS, "");
                Settings.Secure.putString(cr, SETTING, previous);
                cfg.set(PREVIOUS, null);
            }
        } catch (SecurityException e) {
            Problems.record("Couldn't change the screensaver: run ./install.sh --setup", e);
            throw e;
        }
    }

    /** True when the TV's screensaver is this one. */
    static boolean active(Context c) {
        String ours = new ComponentName(c, Screensaver.class).flattenToString();
        return ours.equals(Settings.Secure.getString(c.getContentResolver(), SETTING));
    }

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        Problems.init(this);
        setInteractive(false);
        setFullscreen(true);
        cfg = Config.get(this);
        cfg.refresh();
        net = Ui.worker("shelf-screensaver");

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        photo = new ImageView(this);
        photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        root.addView(photo, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        if (cfg.sky()) {
            sky = new Sky(this);
            root.addView(sky, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
        }
        View scrim = new View(this);
        scrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                new int[] {0xB3000000, 0x33000000, 0x00000000}));
        root.addView(scrim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        clock = Ui.text(this, 84, Ui.TEXT, Ui.LIGHT);
        info.addView(clock);
        date = Ui.text(this, 20, Ui.MUTED, Ui.MEDIUM);
        date.setPadding(dp(4), dp(8), 0, dp(14));
        info.addView(date);
        weatherRow = new LinearLayout(this);
        weatherRow.setGravity(Gravity.CENTER_VERTICAL);
        weatherRow.setPadding(dp(2), 0, 0, dp(10));
        weatherIcon = new WeatherIcon(this, 30);
        weatherRow.addView(weatherIcon);
        weather = Ui.text(this, 20, Ui.TEXT, Ui.MEDIUM);
        weather.setPadding(dp(10), 0, 0, 0);
        weatherRow.addView(weather);
        weatherRow.setVisibility(View.GONE);
        info.addView(weatherRow);
        scores = Ui.text(this, 18, Ui.TEXT, Ui.MEDIUM);
        scores.setPadding(dp(4), 0, 0, 0);
        scores.setLineSpacing(dp(6), 1f);
        scores.setVisibility(View.GONE);
        info.addView(scores);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
        lp.setMargins(dp(80), 0, 0, dp(64));
        root.addView(info, lp);
        setContentView(root);

        Context app = getApplicationContext();
        if (sky == null) {
            net.execute(() -> {
                Wall.Pair p = Wall.load(app, cfg);
                ui.post(() -> {
                    if (photo != null && p != null) photo.setImageBitmap(p.image);
                });
            });
        }
        tick();
        ui.post(data);
        ui.postDelayed(drift, DRIFT_MS);
    }

    @Override
    public void onDreamingStarted() {
        super.onDreamingStarted();
        if (sky != null) {
            sky.setRunning(true);
            return; // the sky moves by itself
        }
        // A slow push in and across, back and forth: the picture is never still.
        pan = ValueAnimator.ofFloat(0f, 1f);
        pan.setDuration(45_000);
        pan.setRepeatMode(ValueAnimator.REVERSE);
        pan.setRepeatCount(ValueAnimator.INFINITE);
        pan.setInterpolator(new LinearInterpolator());
        float travel = dp(40);
        pan.addUpdateListener(a -> {
            float f = (float) a.getAnimatedValue();
            photo.setScaleX(1.08f + 0.10f * f);
            photo.setScaleY(1.08f + 0.10f * f);
            photo.setTranslationX(-travel + 2 * travel * f);
        });
        pan.start();
    }

    @Override
    public void onDetachedFromWindow() {
        ui.removeCallbacksAndMessages(null);
        if (pan != null) pan.cancel();
        if (sky != null) sky.setRunning(false);
        if (net != null) net.shutdownNow();
        super.onDetachedFromWindow();
    }

    private void tick() {
        String mode = cfg.get(Config.CLOCK);
        boolean h24 = "24h".equals(mode) || "auto".equals(mode) && DateFormat.is24HourFormat(this);
        Date now = new Date();
        clock.setText(DateFormat.format(h24 ? "HH:mm" : "h:mm", now));
        date.setText(DateFormat.format("EEEE, MMMM d", now));
    }

    /** Weather and scores, as the home screen shows them. Network: on the worker. */
    private void load() {
        String temp = cfg.get(Config.TEMP);
        boolean sports = "on".equals(cfg.get(Config.SPORTS));
        net.execute(() -> {
            Weather.Now w = "off".equals(temp) && sky == null ? null
                    : Weather.now(Weather.lat(cfg), Weather.lon(cfg), "f".equals(temp));
            List<Sports.Game> games = sports
                    ? Sports.load(Sports.chosen(cfg), Sports.favorites(cfg), 3) : null;
            ui.post(() -> show(w, games));
        });
    }

    private void show(Weather.Now w, List<Sports.Game> games) {
        if (clock == null) return;
        if (w != null && sky != null) sky.setWeather(Weather.kind(w.code));
        if (w != null && !"off".equals(cfg.get(Config.TEMP))) {
            weatherIcon.set(Weather.kind(w.code), w.day);
            weather.setText(w.temp + "°  " + Weather.city(cfg));
            weatherRow.setVisibility(View.VISIBLE);
        } else {
            weatherRow.setVisibility(View.GONE);
        }
        StringBuilder s = new StringBuilder();
        if (games != null) {
            for (Sports.Game g : games) {
                if (s.length() > 0) s.append('\n');
                s.append(ScoreCard.describe(g));
                if (g.live()) s.append("   ").append(g.detail);
                else if (!g.done()) s.append("   ").append(DateFormat.getTimeFormat(this).format(new Date(g.start)));
            }
        }
        scores.setText(s);
        scores.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE);
    }

    private int dp(float v) {
        return Ui.dp(this, v);
    }
}
