package tv.shelf.home;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * One Home Assistant control in the top bar: a round icon (amber when on), the name and its
 * state, as a pill like the score cards. OK toggles it; holding OK renames it.
 */
final class HaPill extends LinearLayout {
    private static final int INK = 0xFF111114;

    final HomeAssistant.Entity entity;
    private final Glyph glyph;
    private final TextView state;

    HaPill(Context c, HomeAssistant.Entity e, String name) {
        super(c);
        entity = e;
        setGravity(Gravity.CENTER_VERTICAL);
        setFocusable(true);
        setClickable(true);
        setMinimumHeight(Ui.dp(c, 40));
        setPadding(Ui.dp(c, 6), 0, Ui.dp(c, 16), 0);
        // Dark glass, like the ☰ button beside it: white text stays readable on a bright sky.
        // White when focused.
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[] {android.R.attr.state_focused}, Ui.round(0xFFFFFFFF, Ui.dp(c, 20)));
        bg.addState(new int[0], Ui.round(Ui.DARK_GLASS, Ui.dp(c, 20)));
        setBackground(bg);
        setContentDescription(name + ", " + e.status());

        glyph = new Glyph(c, kind(e.domain), on(e));
        addView(glyph, new LayoutParams(Ui.dp(c, 28), Ui.dp(c, 28)));

        TextView label = text(c, Ui.TEXT);
        label.setText(name);
        LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.dp(c, 8);
        addView(label, lp);

        state = text(c, 0xA6FFFFFF);
        state.setText(e.status());
        LayoutParams sp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        sp.leftMargin = Ui.dp(c, 8);
        addView(state, sp);

        setOnFocusChangeListener((v, has) -> {
            v.animate().scaleX(has ? 1.06f : 1f).scaleY(has ? 1.06f : 1f).setDuration(140).start();
            glyph.invalidate();
        });
    }

    /** While a press is on its way. */
    void busy() {
        state.setText("…");
    }

    private TextView text(Context c, int idle) {
        TextView t = Ui.text(c, 14, idle, Ui.MEDIUM);
        t.setTextColor(new ColorStateList(new int[][] {{android.R.attr.state_focused}, {}},
                new int[] {idle == Ui.TEXT ? INK : 0xA6111114, idle}));
        t.setDuplicateParentStateEnabled(true);
        t.setSingleLine();
        return t;
    }

    private static boolean on(HomeAssistant.Entity e) {
        String s = e.state;
        return !("off".equals(s) || "unavailable".equals(s) || "unknown".equals(s) || "closed".equals(s)
                || "idle".equals(s) || "standby".equals(s) || "scening".equals(s) || s.matches("\\d{4}-.*"));
    }

    private static int kind(String domain) {
        switch (domain) {
            case "light":
            case "switch":
            case "input_boolean":
                return Glyph.LIGHT;
            case "climate":
            case "fan":
            case "humidifier":
                return Glyph.AIR;
            case "scene":
            case "script":
            case "button":
            case "input_button":
                return Glyph.RUN;
            default:
                return Glyph.POWER;
        }
    }

    /** The round icon: amber with a dark mark when on, a faint disc otherwise. */
    private static final class Glyph extends View {
        static final int LIGHT = 0, AIR = 1, RUN = 2, POWER = 3;
        private final Paint disc = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mark = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF arc = new RectF();
        private final int kind;
        private final boolean on;

        Glyph(Context c, int kind, boolean on) {
            super(c);
            this.kind = kind;
            this.on = on;
            setDuplicateParentStateEnabled(true);
            mark.setStyle(Paint.Style.STROKE);
            mark.setStrokeCap(Paint.Cap.ROUND);
            mark.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        protected void onDraw(Canvas c) {
            float s = Math.min(getWidth(), getHeight()), r = s / 2f, cx = getWidth() / 2f, cy = getHeight() / 2f;
            boolean focused = ((View) getParent()).isFocused();
            disc.setColor(on ? 0xFFFFB340 : focused ? 0x1F111114 : 0x2EFFFFFF);
            c.drawCircle(cx, cy, r, disc);
            mark.setColor(on || focused ? INK : 0xFFF2F2F3);
            mark.setStrokeWidth(Math.max(1.5f, s * 0.07f));
            float u = s * 0.26f; // half-size of the mark
            path.reset();
            switch (kind) {
                case LIGHT: // a bulb
                    c.drawCircle(cx, cy - u * 0.25f, u * 0.62f, mark);
                    c.drawLine(cx - u * 0.3f, cy + u * 0.65f, cx + u * 0.3f, cy + u * 0.65f, mark);
                    c.drawLine(cx - u * 0.2f, cy + u * 0.95f, cx + u * 0.2f, cy + u * 0.95f, mark);
                    break;
                case AIR: // a snowflake
                    for (int i = 0; i < 3; i++) {
                        double a = Math.PI / 3 * i + Math.PI / 2;
                        float dx = (float) Math.cos(a) * u, dy = (float) Math.sin(a) * u;
                        c.drawLine(cx - dx, cy - dy, cx + dx, cy + dy, mark);
                    }
                    break;
                case RUN: // play
                    mark.setStyle(Paint.Style.FILL);
                    path.moveTo(cx - u * 0.45f, cy - u * 0.7f);
                    path.lineTo(cx + u * 0.75f, cy);
                    path.lineTo(cx - u * 0.45f, cy + u * 0.7f);
                    path.close();
                    c.drawPath(path, mark);
                    mark.setStyle(Paint.Style.STROKE);
                    break;
                default: // power
                    arc.set(cx - u * 0.8f, cy - u * 0.7f, cx + u * 0.8f, cy + u * 0.9f);
                    c.drawArc(arc, -50, 280, false, mark);
                    c.drawLine(cx, cy - u, cx, cy, mark);
            }
        }
    }
}
