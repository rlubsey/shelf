package tv.shelf.home;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * A small card over whatever is playing, with two choices: "PS5 is on, switch to it?" and the
 * sleep timer's one-minute warning. It has its own task, so answering it returns to the app
 * underneath instead of bringing the home screen forward, and it closes itself after a while.
 */
public final class Prompt extends Activity {
    static final String KIND_INPUT = "input", KIND_SLEEP = "sleep";
    private static final String KIND = "kind", TITLE = "title", TEXT = "text", TARGET = "target";
    private static final long INPUT_MS = 20_000, SLEEP_MS = 55_000;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable close = this::finish;

    /** "<name> is on": offers to open that input. */
    static void input(Context c, String name, Intent open) {
        show(c, new Intent(c, Prompt.class).putExtra(KIND, KIND_INPUT)
                .putExtra(TITLE, name + " is on")
                .putExtra(TEXT, "Switch to it?")
                .putExtra(TARGET, open));
    }

    /** The sleep timer's last minute. */
    static void sleep(Context c) {
        show(c, new Intent(c, Prompt.class).putExtra(KIND, KIND_SLEEP)
                .putExtra(TITLE, "The TV turns off in a minute")
                .putExtra(TEXT, "Sleep timer"));
    }

    private static void show(Context c, Intent i) {
        try {
            c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK
                    | Intent.FLAG_ACTIVITY_NO_ANIMATION));
        } catch (ActivityNotFoundException | SecurityException e) {
            Problems.record("Couldn't show a prompt", e);
        }
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Intent in = getIntent();
        String kind = in.getStringExtra(KIND);
        boolean sleep = KIND_SLEEP.equals(kind);

        FrameLayout root = new FrameLayout(this);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(28), dp(22), dp(28), dp(22));
        card.setBackground(Ui.round(0xF0141519, dp(24)));
        card.setElevation(dp(12));

        TextView label = Ui.text(this, 13, Ui.MUTED, Ui.MEDIUM);
        label.setText(in.getStringExtra(TEXT));
        TextView title = Ui.text(this, 24, Ui.TEXT, Ui.LIGHT);
        title.setText(in.getStringExtra(TITLE));
        title.setPadding(0, dp(6), 0, dp(18));
        if (sleep) {
            card.addView(label);
            card.addView(title);
        } else {
            card.addView(title);
            title.setPadding(0, 0, 0, dp(4));
            card.addView(label);
            label.setPadding(0, 0, 0, dp(18));
        }

        LinearLayout buttons = new LinearLayout(this);
        TextView yes = button(sleep ? "Keep watching" : "Switch");
        TextView no = button(sleep ? "Turn off now" : "Not now");
        buttons.addView(yes);
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gap.leftMargin = dp(10);
        buttons.addView(no, gap);
        card.addView(buttons);

        if (sleep) {
            yes.setOnClickListener(v -> {
                Sleep.extend(this, 30);
                finish();
            });
            no.setOnClickListener(v -> {
                finish();
                Sleep.now(this);
            });
        } else {
            Intent target = in.getParcelableExtra(TARGET);
            yes.setOnClickListener(v -> {
                finish();
                if (target != null) Home.openInput(this, target);
            });
            no.setOnClickListener(v -> finish());
        }

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END);
        lp.setMargins(0, 0, dp(48), dp(48));
        root.addView(card, lp);
        setContentView(root);
        yes.requestFocus();
        ui.postDelayed(close, sleep ? SLEEP_MS : INPUT_MS);
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacks(close);
        super.onDestroy();
    }

    private TextView button(String text) {
        TextView b = Ui.text(this, 16, Ui.TEXT, Ui.MEDIUM);
        b.setText(text);
        b.setPadding(dp(20), dp(11), dp(20), dp(11));
        b.setFocusable(true);
        b.setClickable(true);
        Ui.focusStyle(b, 0xFFFFFFFF, 0x26FFFFFF, dp(22));
        return b;
    }

    private int dp(float v) {
        return Ui.dp(this, v);
    }
}
