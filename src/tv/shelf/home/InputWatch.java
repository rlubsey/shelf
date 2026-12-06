package tv.shelf.home;

import android.content.Context;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.os.Handler;
import android.text.TextUtils;

import java.util.HashMap;
import java.util.Map;

/**
 * Offers to switch when a device on HDMI wakes up (the PS5 turning on), for when HDMI-CEC
 * doesn't switch by itself. Watches the inputs' connection state from the always-on
 * HOME-button service: an input going from standby or unplugged to connected brings up
 * {@link Prompt}. Not while already on an HDMI input, not for inputs hidden in Options, and at
 * most once a minute per input.
 */
final class InputWatch extends TvInputManager.TvInputCallback {
    private static final long AGAIN_MS = 60_000;

    private final Context host;
    private final Handler handler;
    private final TvInputManager tv;
    private final Map<String, Integer> states = new HashMap<>();
    private final Map<String, Long> asked = new HashMap<>();

    InputWatch(Context host, Handler handler) {
        this.host = host;
        this.handler = handler;
        tv = (TvInputManager) host.getSystemService(Context.TV_INPUT_SERVICE);
    }

    void start() {
        if (tv == null) return;
        for (TvInputInfo in : tv.getTvInputList()) states.put(in.getId(), tv.getInputState(in.getId()));
        tv.registerCallback(this, handler);
    }

    void stop() {
        if (tv != null) tv.unregisterCallback(this);
    }

    @Override
    public void onInputAdded(String id) {
        if (tv != null) states.put(id, tv.getInputState(id));
    }

    @Override
    public void onInputRemoved(String id) {
        states.remove(id);
    }

    @Override
    public void onInputStateChanged(String id, int state) {
        Integer was = states.put(id, state);
        if (state != TvInputManager.INPUT_STATE_CONNECTED) return;
        if (was != null && was == TvInputManager.INPUT_STATE_CONNECTED) return;
        try {
            offer(id);
        } catch (RuntimeException e) {
            Problems.record("Couldn't offer to switch inputs", e);
        }
    }

    /** True when the app that plays inputs (Live TV on Google TV) is already in front. */
    private boolean watchingAnInput(String id) {
        android.content.pm.ResolveInfo r = host.getPackageManager().resolveActivity(
                Catalog.passthrough(host, id), 0);
        return r != null && r.activityInfo != null && r.activityInfo.packageName.equals(Guard.front());
    }

    private void offer(String id) {
        Config cfg = Config.get(host);
        cfg.refresh();
        if (!"on".equals(cfg.get(Config.INPUT_PROMPT))) return;
        if (watchingAnInput(id)) return;
        TvInputInfo in = tv.getTvInputInfo(id);
        if (in == null || !in.isPassthroughInput() || in.isHidden(host)) return;
        if (cfg.list(Catalog.INPUTS + ".hide").contains(id)) return;
        long now = System.currentTimeMillis();
        Long last = asked.get(id);
        if (last != null && now - last < AGAIN_MS) return;
        asked.put(id, now);
        CharSequence label = in.loadCustomLabel(host);
        if (TextUtils.isEmpty(label)) label = in.loadLabel(host);
        String name = cfg.get("name." + id, label.toString());
        android.util.Log.i("shelf-guard", "input " + id + " connected: offering " + name);
        Prompt.input(host, name, Catalog.passthrough(host, id));
    }
}
