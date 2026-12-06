package tv.shelf.home;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A few Home Assistant controls in the ☰ menu (lights, the AC, scenes). Talks to the Home
 * Assistant REST API on the local network with a long-lived access token; the server address,
 * token and chosen controls are ordinary settings ({@code ha.url}, {@code ha.token},
 * {@code ha.entities}). Network calls: off the UI thread.
 */
final class HomeAssistant {
    static final String URL_KEY = "ha.url", TOKEN_KEY = "ha.token", ENTITIES_KEY = "ha.entities";
    private static final int TIMEOUT_MS = 6000;

    /** Domains a single press can act on. */
    private static final List<String> TOGGLES = Arrays.asList(
            "light", "switch", "fan", "input_boolean", "climate", "media_player", "cover", "humidifier");
    private static final List<String> RUNS = Arrays.asList("scene", "script");
    private static final List<String> PRESSES = Arrays.asList("button", "input_button");

    static final class Entity {
        final String id, name, state, domain, unit;

        Entity(String id, String name, String state, String domain, String unit) {
            this.id = id;
            this.name = name;
            this.state = state;
            this.domain = domain;
            this.unit = unit;
        }

        /** What the menu shows beside the name. */
        String status() {
            if (RUNS.contains(domain) || PRESSES.contains(domain)) return "Run";
            if ("unavailable".equals(state) || "unknown".equals(state)) return "Unavailable";
            if ("climate".equals(domain) && !"off".equals(state)) return cap(state.replace('_', ' '));
            return cap(state.replace('_', ' ')) + (unit.isEmpty() ? "" : " " + unit);
        }
    }

    private HomeAssistant() {}

    static boolean configured(Config cfg) {
        return !base(cfg).isEmpty() && !cfg.get(TOKEN_KEY, "").isEmpty();
    }

    static boolean controllable(String domain) {
        return TOGGLES.contains(domain) || RUNS.contains(domain) || PRESSES.contains(domain);
    }

    /** The server address as typed, cleaned up: http:// added, no trailing slash. */
    static String base(Config cfg) {
        String u = cfg.get(URL_KEY, "").trim();
        if (u.isEmpty()) return "";
        if (!u.startsWith("http://") && !u.startsWith("https://")) u = "http://" + u;
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u;
    }

    /** Every entity this server has, controllable ones only, sorted by name. */
    static List<Entity> all(Config cfg) throws IOException {
        List<Entity> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(request(cfg, "GET", "/api/states", null));
            for (int i = 0; i < a.length(); i++) {
                Entity e = entity(a.optJSONObject(i));
                if (e != null && controllable(e.domain)) out.add(e);
            }
        } catch (JSONException e) {
            throw new IOException("Home Assistant sent something unexpected", e);
        }
        Collections.sort(out, (x, y) -> x.name.compareToIgnoreCase(y.name));
        return out;
    }

    /** The controls chosen in Options, in that order, with their current state. */
    static List<Entity> chosen(Config cfg) throws IOException {
        List<String> ids = cfg.list(ENTITIES_KEY);
        List<Entity> out = new ArrayList<>();
        if (ids.isEmpty()) return out;
        Map<String, Entity> byId = new HashMap<>();
        try {
            JSONArray a = new JSONArray(request(cfg, "GET", "/api/states", null));
            for (int i = 0; i < a.length(); i++) {
                Entity e = entity(a.optJSONObject(i));
                if (e != null) byId.put(e.id, e);
            }
        } catch (JSONException e) {
            throw new IOException("Home Assistant sent something unexpected", e);
        }
        for (String id : ids) {
            Entity e = byId.get(id);
            out.add(e != null ? e : new Entity(id, id, "unavailable", domain(id), ""));
        }
        return out;
    }

    /** Toggles a light or switch, runs a scene or script, presses a button. */
    static void press(Config cfg, Entity e) throws IOException {
        String service;
        if (RUNS.contains(e.domain)) service = e.domain + "/turn_on";
        else if (PRESSES.contains(e.domain)) service = e.domain + "/press";
        else service = "homeassistant/toggle";
        try {
            request(cfg, "POST", "/api/services/" + service, new JSONObject().put("entity_id", e.id).toString());
        } catch (JSONException ex) {
            throw new IOException(ex);
        }
    }

    /** A cheap call to check the address and token. */
    static void ping(Config cfg) throws IOException {
        request(cfg, "GET", "/api/", null);
    }

    private static Entity entity(JSONObject o) {
        if (o == null) return null;
        String id = o.optString("entity_id");
        if (id.isEmpty()) return null;
        JSONObject attrs = o.optJSONObject("attributes");
        String name = attrs == null ? "" : attrs.optString("friendly_name");
        String unit = attrs == null ? "" : attrs.optString("unit_of_measurement");
        return new Entity(id, name.isEmpty() ? id : name, o.optString("state"), domain(id), unit);
    }

    private static String domain(String id) {
        int dot = id.indexOf('.');
        return dot < 0 ? "" : id.substring(0, dot);
    }

    private static String cap(String s) {
        return s.isEmpty() ? s : s.substring(0, 1).toUpperCase(Locale.ROOT) + s.substring(1);
    }

    private static String request(Config cfg, String method, String path, String body) throws IOException {
        String base = base(cfg);
        String token = cfg.get(TOKEN_KEY, "").trim();
        if (base.isEmpty() || token.isEmpty()) throw new IOException("Home Assistant isn't set up");
        HttpURLConnection c = (HttpURLConnection) new URL(base + path).openConnection();
        try {
            c.setConnectTimeout(TIMEOUT_MS);
            c.setReadTimeout(TIMEOUT_MS);
            c.setRequestMethod(method);
            c.setRequestProperty("Authorization", "Bearer " + token);
            c.setRequestProperty("Content-Type", "application/json");
            if (body != null) {
                c.setDoOutput(true);
                try (OutputStream out = c.getOutputStream()) {
                    out.write(body.getBytes(StandardCharsets.UTF_8));
                }
            }
            int code = c.getResponseCode();
            if (code == 401) throw new IOException("Home Assistant refused the access token");
            if (code / 100 != 2) throw new IOException("Home Assistant answered " + code);
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                byte[] chunk = new byte[16 * 1024];
                for (int n; (n = in.read(chunk)) > 0; ) buf.write(chunk, 0, n);
                return new String(buf.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally {
            c.disconnect();
        }
    }
}
