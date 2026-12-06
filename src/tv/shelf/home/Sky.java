package tv.shelf.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

import java.util.Calendar;
import java.util.Random;

/**
 * The live wallpaper: a sky that follows the time of day (dawn, day, sunset, night with stars
 * and the moon) with the current weather playing over it (drifting clouds, rain, lightning,
 * fog, snow). Everything is drawn, nothing is a video: a gradient, a sun or moon, cloud sprites
 * made once, and a few hundred short lines and dots per frame, at about 30 frames a second
 * while the home screen is in front and not at all otherwise ({@link #setRunning}).
 */
final class Sky extends View {
    /** Sky colours (top, middle, bottom) at hours of the day; in between they blend. */
    private static final float[] HOURS = {0f, 5.5f, 6.5f, 9f, 16.5f, 17.75f, 19f, 24f};
    private static final int[][] SKIES = {
        {0xFF03050C, 0xFF0B1430, 0xFF1D2D52}, // night
        {0xFF03050C, 0xFF0B1430, 0xFF1D2D52}, // night
        {0xFF4F86C6, 0xFF9CC3E6, 0xFFF6C89F}, // dawn
        {0xFF1F6FD0, 0xFF5FA2E8, 0xFFBFDDF5}, // day
        {0xFF1F6FD0, 0xFF5FA2E8, 0xFFBFDDF5}, // day
        {0xFF26285A, 0xFF9C3F78, 0xFFF08A4B}, // sunset
        {0xFF03050C, 0xFF0B1430, 0xFF1D2D52}, // night
        {0xFF03050C, 0xFF0B1430, 0xFF1D2D52}, // night
    };
    private static final long FRAME_MS = 33;

    private static final class Cloud {
        float x, y, speed, scale;
    }

    private static final class Drop {
        float x, y, speed, len;
    }

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sprite = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random random = new Random(7);
    private final float density;

    private Weather.Kind kind = Weather.Kind.CLEAR;
    private boolean running;
    private long last;
    private float hour = -1;
    private int w, h;
    private Bitmap cloudSprite;
    private int spriteTone;
    private Cloud[] clouds = new Cloud[0];
    private Drop[] drops = new Drop[0];
    private float[] stars = new float[0]; // x, y, phase, speed
    private float flash;
    private long nextFlash;
    /** Gradients change with the minute, not the frame: built once per minute and size. */
    private int shaderKey = -1;
    private Shader skyShader, glowShader, discShader, groundShader, fogShader;
    private int fogHeight;
    private float orbX, orbY, orbR;
    private boolean orbNight;

    Sky(Context c) {
        super(c);
        density = c.getResources().getDisplayMetrics().density;
        fill.setDither(true); // no visible steps in the long, dark sky gradients
        line.setStrokeCap(Paint.Cap.ROUND);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** The weather to show (from Open-Meteo, as the clock's weather). */
    void setWeather(Weather.Kind k) {
        if (k == null || k == kind) return;
        kind = k;
        layout(w, h);
        invalidate();
    }

    Weather.Kind weather() {
        return kind;
    }

    /** Animates while true; a still picture otherwise. */
    void setRunning(boolean on) {
        if (running == on) return;
        running = on;
        last = SystemClock.uptimeMillis();
        invalidate();
    }

    @Override
    protected void onSizeChanged(int nw, int nh, int ow, int oh) {
        layout(nw, nh);
    }

    @Override
    protected void onDetachedFromWindow() {
        running = false;
        super.onDetachedFromWindow();
    }

    /** Places clouds, drops and stars for this size and weather. */
    private void layout(int nw, int nh) {
        w = nw;
        h = nh;
        if (w == 0 || h == 0) return;
        int n = cloudCount(kind);
        clouds = new Cloud[n];
        for (int i = 0; i < n; i++) {
            Cloud c = new Cloud();
            c.scale = 0.7f + random.nextFloat() * 0.8f;
            c.x = random.nextFloat() * (w + 600 * density) - 300 * density;
            c.y = h * (0.04f + random.nextFloat() * 0.34f);
            c.speed = w / (70f + random.nextFloat() * 60f); // crosses the screen in 70–130 s
            clouds[i] = c;
        }
        boolean wet = kind == Weather.Kind.RAIN || kind == Weather.Kind.STORM;
        boolean snow = kind == Weather.Kind.SNOW;
        int drop = wet ? 150 : snow ? 90 : 0;
        drops = new Drop[drop];
        for (int i = 0; i < drop; i++) {
            Drop d = new Drop();
            d.x = random.nextFloat() * w * 1.2f;
            d.y = random.nextFloat() * h;
            d.speed = (snow ? 40 : 900) * density * (0.75f + random.nextFloat() * 0.5f) / 1000f;
            d.len = (snow ? 2.5f : 14 + random.nextFloat() * 10) * density;
            drops[i] = d;
        }
        stars = new float[60 * 4];
        for (int i = 0; i < 60; i++) {
            stars[i * 4] = random.nextFloat() * w;
            stars[i * 4 + 1] = random.nextFloat() * h * 0.55f;
            stars[i * 4 + 2] = random.nextFloat() * 6.28f;
            stars[i * 4 + 3] = 0.6f + random.nextFloat() * 1.6f;
        }
        cloudSprite = null;
        nextFlash = SystemClock.uptimeMillis() + 4000;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (w == 0 || h == 0) return;
        long now = SystemClock.uptimeMillis();
        float dt = running ? Math.min(100, now - last) : 0;
        last = now;
        hour = hourNow();
        paint(canvas, w, h, hour, kind, now, dt);
        if (running) postInvalidateDelayed(FRAME_MS);
    }

    private static float hourNow() {
        Calendar c = Calendar.getInstance();
        return c.get(Calendar.HOUR_OF_DAY) + c.get(Calendar.MINUTE) / 60f;
    }

    /** One frame. {@code dt} (ms) moves the clouds and rain; 0 draws them where they are. */
    private void paint(Canvas c, int cw, int ch, float hr, Weather.Kind k, long now, float dt) {
        boolean night = hr < 6f || hr >= 18.75f;
        int key = Math.round(hr * 60) * 8192 + ch % 8192;
        if (key != shaderKey) {
            shaderKey = key;
            skyShader = new LinearGradient(0, 0, 0, ch * 0.7f, skyAt(hr), new float[] {0f, 0.55f, 1f},
                    Shader.TileMode.CLAMP);
            orbShaders(cw, ch, hr, night);
            // The lower half fades to near black, so the dock and app rows stay dark glass with
            // white text on them, whatever colour the sky is.
            groundShader = new LinearGradient(0, ch * 0.42f, 0, ch * 0.74f, 0x000B0C0F, 0xFF0B0C0F,
                    Shader.TileMode.CLAMP);
        }
        fill.setShader(skyShader);
        c.drawRect(0, 0, cw, ch, fill);
        fill.setShader(null);

        float dim = orbDim(k);
        if (night && dim > 0.3f) stars(c, now);
        orb(c, dim);
        clouds(c, cw, night, k, dt);

        float veil = veil(k);
        if (veil > 0) {
            fill.setColor(night ? 0xFF0A0E18 : 0xFF48525F);
            fill.setAlpha(Math.round(veil * 255));
            c.drawRect(0, 0, cw, ch, fill);
            fill.setAlpha(255);
        }
        if (k == Weather.Kind.FOG) fog(c, cw, ch, now);
        fill.setShader(groundShader);
        c.drawRect(0, ch * 0.42f, cw, ch, fill);
        fill.setShader(null);
        if (drops.length > 0) drops(c, cw, ch, k == Weather.Kind.SNOW, dt);
        if (k == Weather.Kind.STORM) lightning(c, cw, ch, now, dt);
    }

    static int[] skyAt(float hr) {
        int i = 0;
        while (i < HOURS.length - 2 && hr >= HOURS[i + 1]) i++;
        float span = HOURS[i + 1] - HOURS[i];
        float t = span <= 0 ? 0 : Math.max(0, Math.min(1, (hr - HOURS[i]) / span));
        int[] a = SKIES[i], b = SKIES[i + 1];
        return new int[] {mix(a[0], b[0], t), mix(a[1], b[1], t), mix(a[2], b[2], t)};
    }

    static int mix(int a, int b, float t) {
        int r = Math.round(((a >> 16) & 0xFF) + (((b >> 16) & 0xFF) - ((a >> 16) & 0xFF)) * t);
        int g = Math.round(((a >> 8) & 0xFF) + (((b >> 8) & 0xFF) - ((a >> 8) & 0xFF)) * t);
        int bl = Math.round((a & 0xFF) + ((b & 0xFF) - (a & 0xFF)) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    static int cloudCount(Weather.Kind k) {
        switch (k) {
            case CLEAR: return 2;
            case PARTLY: return 4;
            case FOG: return 5;
            case SNOW: return 6;
            case STORM: return 8;
            default: return 7; // cloudy, rain
        }
    }

    static float veil(Weather.Kind k) {
        switch (k) {
            case PARTLY: return 0.10f;
            case CLOUDY: return 0.32f;
            case FOG: return 0.42f;
            case SNOW: return 0.30f;
            case RAIN: return 0.48f;
            case STORM: return 0.62f;
            default: return 0f;
        }
    }

    /** How much the sun or moon shows through the weather (1 = fully). */
    static float orbDim(Weather.Kind k) {
        switch (k) {
            case CLEAR: return 1f;
            case PARTLY: return 0.85f;
            case CLOUDY: return 0.45f;
            case FOG: return 0.3f;
            default: return 0.15f;
        }
    }

    /** Where the sun or moon is at this hour, and its gradients. */
    private void orbShaders(int cw, int ch, float hr, boolean night) {
        float t;
        if (!night) t = (hr - 6f) / 12.75f;
        else t = ((hr < 12 ? hr + 24 : hr) - 18.75f) / 11.25f;
        t = Math.max(0, Math.min(1, t));
        orbNight = night;
        orbX = cw * (0.12f + 0.76f * t);
        orbY = ch * 0.58f - (float) Math.sin(Math.PI * t) * ch * 0.46f;
        if (night) {
            orbR = ch * 0.045f;
            glowShader = new RadialGradient(orbX, orbY, orbR * 3.2f, 0x40DCE4FF, 0x00DCE4FF, Shader.TileMode.CLAMP);
            discShader = new RadialGradient(orbX - orbR * 0.3f, orbY - orbR * 0.3f, orbR * 1.3f,
                    new int[] {0xFFFFFDF2, 0xFFD9DCE8, 0xFFB9BED0}, new float[] {0f, 0.6f, 1f}, Shader.TileMode.CLAMP);
        } else {
            boolean low = hr < 8f || hr > 16.5f;
            orbR = ch * (low ? 0.08f : 0.09f);
            int core = low ? 0xFFFFE3A3 : 0xFFFFFBE6;
            int mid = low ? 0xFFFFB36B : 0xFFFFE38A;
            glowShader = new RadialGradient(orbX, orbY, orbR * 2.2f, new int[] {core, mid, mid & 0x00FFFFFF},
                    new float[] {0f, 0.3f, 1f}, Shader.TileMode.CLAMP);
            discShader = null;
        }
    }

    private void orb(Canvas c, float dim) {
        fill.setShader(glowShader);
        fill.setAlpha(Math.round(255 * dim));
        c.drawCircle(orbX, orbY, orbR * (orbNight ? 3.2f : 2.2f), fill);
        if (discShader != null) {
            fill.setShader(discShader);
            c.drawCircle(orbX, orbY, orbR, fill);
        }
        fill.setShader(null);
        fill.setAlpha(255);
    }

    private void stars(Canvas c, long now) {
        float t = now / 1000f;
        dot.setColor(0xFFFFFFFF);
        float r = Math.max(1f, density);
        for (int i = 0; i < stars.length; i += 4) {
            float a = 0.25f + 0.75f * (0.5f + 0.5f * (float) Math.sin(t * stars[i + 3] + stars[i + 2]));
            dot.setAlpha(Math.round(a * 230));
            c.drawCircle(stars[i], stars[i + 1], r, dot);
        }
    }

    /**
     * A soft cloud made once per tone: overlapping circles with feathered edges. Every puff lies
     * wholly inside the bitmap (x, y and radius in dp below), so no cloud ever shows a cut edge.
     */
    private static final float[][] PUFFS = {
        {75, 105, 48}, {143, 82, 62}, {211, 92, 56}, {272, 108, 42}, {170, 118, 56},
    };
    private static final float SPRITE_W = 340, SPRITE_H = 180;

    private Bitmap sprite(int tone) {
        if (cloudSprite != null && spriteTone == tone) return cloudSprite;
        int sw = Math.round(SPRITE_W * density), sh = Math.round(SPRITE_H * density);
        Bitmap b = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        for (float[] f : PUFFS) {
            float cx = f[0] * density, cy = f[1] * density, r = f[2] * density;
            p.setShader(new RadialGradient(cx, cy, r, new int[] {tone, tone, tone & 0x00FFFFFF},
                    new float[] {0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, r, p);
        }
        cloudSprite = b;
        spriteTone = tone;
        return b;
    }

    static int cloudTone(Weather.Kind k, boolean night) {
        switch (k) {
            case CLEAR: return 0x38FFFFFF;
            case PARTLY: return night ? 0x40A0AAC0 : 0x73FFFFFF;
            case CLOUDY:
            case FOG:
            case SNOW: return night ? 0x8C788296 : 0xBFEBF0F5;
            default: return 0xD9464E5C; // rain, storm
        }
    }

    private void clouds(Canvas c, int cw, boolean night, Weather.Kind k, float dt) {
        if (clouds.length == 0) return;
        Bitmap s = sprite(cloudTone(k, night));
        float span = cw + s.getWidth() * 1.6f;
        for (Cloud cl : clouds) {
            cl.x += cl.speed * dt / 1000f;
            if (cl.x > cw + 20) cl.x -= span;
            c.save();
            c.translate(cl.x, cl.y);
            c.scale(cl.scale, cl.scale);
            c.drawBitmap(s, -s.getWidth() / 2f, 0, sprite);
            c.restore();
        }
    }

    /** Mist: three wide bands that fade in and out at their edges (never a hard line). */
    private void fog(Canvas c, int cw, int ch, long now) {
        float band = ch * 0.16f;
        if (fogShader == null || fogHeight != ch) {
            fogHeight = ch;
            fogShader = new LinearGradient(0, 0, 0, band, new int[] {0x00C8CDD6, 0x30C8CDD6, 0x00C8CDD6},
                    new float[] {0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
        }
        float t = now / 1000f;
        fill.setShader(fogShader);
        for (int i = 0; i < 3; i++) {
            float y = ch * (0.12f + i * 0.13f) + (float) Math.sin(t * 0.1f + i) * 10 * density;
            c.save();
            c.translate(0, y);
            c.drawRect(0, 0, cw, band, fill);
            c.restore();
        }
        fill.setShader(null);
    }

    private void drops(Canvas c, int cw, int ch, boolean snow, float dt) {
        if (snow) {
            dot.setColor(0xD9FFFFFF);
        } else {
            line.setColor(0x59DCE6FF);
            line.setStrokeWidth(Math.max(1f, 1.2f * density));
        }
        float slant = 0.22f;
        for (Drop d : drops) {
            d.y += d.speed * dt;
            d.x -= d.speed * dt * slant;
            if (d.y > ch) {
                d.y -= ch + d.len;
                d.x = random.nextFloat() * cw * 1.2f;
            }
            if (snow) c.drawCircle(d.x, d.y, d.len, dot);
            else c.drawLine(d.x, d.y, d.x + d.len * slant, d.y - d.len, line);
        }
    }

    private void lightning(Canvas c, int cw, int ch, long now, float dt) {
        if (running && now >= nextFlash) {
            flash = 0.55f;
            nextFlash = now + 6000 + random.nextInt(7000);
        }
        if (flash <= 0) return;
        fill.setColor(0xFFE8EEFF);
        fill.setAlpha(Math.round(flash * 255));
        c.drawRect(0, 0, cw, ch, fill);
        fill.setAlpha(255);
        flash -= dt / 400f;
    }

    /**
     * A small still picture of the sky as it is now, blurred, for the frosted glass panels (they
     * show a soft copy of whatever is behind them). Cheap: drawn at 320 px wide.
     */
    Bitmap frosted() {
        int sw = 320, sh = Math.max(1, Math.round(320f * Math.max(1, h) / Math.max(1, w)));
        if (w == 0 || h == 0) sh = 180;
        Bitmap b = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        float s = w == 0 ? 1f : sw / (float) w;
        c.scale(s, s);
        paint(c, w == 0 ? 1920 : w, h == 0 ? 1080 : h, hourNow(), kind, SystemClock.uptimeMillis(), 0);
        return Blur.of(b);
    }

    /** A still, blurred sky for screens without the live one (Options' backdrop). */
    static Bitmap still(Context c, Weather.Kind k) {
        Sky s = new Sky(c);
        s.kind = k == null ? Weather.Kind.CLEAR : k;
        s.layout(1280, 720);
        return s.frosted();
    }
}
