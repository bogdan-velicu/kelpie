package io.github.bogdanvelicu.kelpie.dev.bridge;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.bogdanvelicu.kelpie.Kelpie;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Development-only bridge: a localhost JSON-over-HTTP API that lets another program on this machine
 * observe the running client and, lightly, drive it. See
 * {@code docs/DEV_BRIDGE.md}.
 *
 * <p>Off unless the JVM was started with {@code -Dkelpie.devbridge=true} (set by {@code runClient
 * -Pdevbridge}, or by hand in a launcher's JVM arguments for a real-account session); without it
 * nothing starts. Binds 127.0.0.1 only; every request must carry the random token written to
 * {@code <gameDir>/kelpie-devbridge.json}. Game state is read
 * on the client thread; HTTP handling runs on a small daemon pool.
 */
public final class DevBridge {
    public static final String FLAG = "kelpie.devbridge";
    public static final String PORT_PROP = "kelpie.devbridge.port";
    public static final String INFO_FILE = "kelpie-devbridge.json";
    static final Gson GSON = new GsonBuilder().disableHtmlEscaping().serializeNulls().create();

    private static HttpServer server;
    private static ExecutorService pool;
    private static String token;
    private static Path infoFile;
    private static boolean stopHookRegistered;

    private DevBridge() {
    }

    /** True when the launch flag is set. */
    public static boolean requested() {
        return Boolean.getBoolean(FLAG);
    }

    /**
     * Called once from client init: starts the bridge only when {@link #requested()}. Never throws:
     * a Java runtime without the {@code jdk.httpserver} module just logs an error.
     */
    public static void init() {
        if (!requested()) {
            return;
        }
        try {
            start(Integer.getInteger(PORT_PROP, 0));
        } catch (LinkageError e) {
            Kelpie.LOGGER.error("[devbridge] cannot start: this Java runtime lacks the jdk.httpserver module", e);
        }
    }

    public static synchronized boolean running() {
        return server != null;
    }

    /** The bound port, or -1 when not running. */
    public static synchronized int port() {
        return server == null ? -1 : server.getAddress().getPort();
    }

    public static synchronized String token() {
        return token;
    }

    /**
     * Starts the server on {@code port} (0 = any free port) and writes the connection file. Safe to
     * call twice (second call is a no-op).
     */
    public static synchronized void start(int port) {
        if (server != null) {
            return;
        }
        if (!FabricLoader.getInstance().isDevelopmentEnvironment()) {
            Kelpie.LOGGER.warn("[devbridge] STARTING OUTSIDE A DEV ENVIRONMENT (-D{}=true): local tools holding "
                    + "the token can read game state and toggle modules. Remove the JVM argument to turn it off.", FLAG);
        }
        try {
            byte[] raw = new byte[24];
            new SecureRandom().nextBytes(raw);
            token = HexFormat.of().formatHex(raw);
            EventLog.install();
            HttpServer s = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 16);
            pool = Executors.newFixedThreadPool(4, r -> {
                Thread t = new Thread(r, "kelpie-devbridge");
                t.setDaemon(true);
                return t;
            });
            s.setExecutor(pool);
            s.createContext("/", DevBridge::handle);
            s.start();
            server = s;
            if (!stopHookRegistered) {
                // HttpServer's dispatcher is a non-daemon thread: left running it keeps the JVM alive
                // after the game loop ends, and the client shutdown watchdog then writes a "crash".
                ClientLifecycleEvents.CLIENT_STOPPING.register(client -> stop());
                stopHookRegistered = true;
            }
            infoFile = Minecraft.getInstance().gameDirectory.toPath().resolve(INFO_FILE);
            JsonObject info = new JsonObject();
            info.addProperty("port", port());
            info.addProperty("token", token);
            info.addProperty("pid", ProcessHandle.current().pid());
            info.addProperty("gameDir", Minecraft.getInstance().gameDirectory.getAbsolutePath());
            Files.writeString(infoFile, GSON.toJson(info));
            infoFile.toFile().deleteOnExit();
            Kelpie.LOGGER.info("[devbridge] listening on 127.0.0.1:{} (connection file {})", port(), infoFile);
        } catch (IOException e) {
            Kelpie.LOGGER.error("[devbridge] failed to start", e);
            stop();
        }
    }

    public static synchronized void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
        if (pool != null) {
            pool.shutdownNow();
            pool = null;
        }
        if (infoFile != null) {
            try {
                Files.deleteIfExists(infoFile);
            } catch (IOException ignored) {
                // best effort
            }
        }
    }

    // ---------------------------------------------------------------- request handling

    private static void handle(HttpExchange ex) throws IOException {
        int status = 200;
        JsonElement body;
        try {
            if (!authorised(ex)) {
                status = 401;
                body = error("missing or wrong token");
            } else {
                Map<String, String> q = query(ex);
                JsonObject in = readBody(ex);
                body = Routes.dispatch(ex.getRequestMethod(), ex.getRequestURI().getPath(), q, in);
                if (body == null) {
                    status = 404;
                    body = error("no such endpoint: " + ex.getRequestURI().getPath());
                }
            }
        } catch (IllegalArgumentException e) {
            status = 400;
            body = error(e.getMessage());
        } catch (Throwable t) {
            status = 500;
            body = error(t.toString());
            Kelpie.LOGGER.warn("[devbridge] request failed", t);
        }
        byte[] out = GSON.toJson(body).getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, out.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(out);
        }
    }

    private static boolean authorised(HttpExchange ex) {
        String t = ex.getRequestHeaders().getFirst("X-Kelpie-Token");
        if (t == null) {
            String auth = ex.getRequestHeaders().getFirst("Authorization");
            if (auth != null && auth.startsWith("Bearer ")) {
                t = auth.substring(7).trim();
            }
        }
        String expected = token();
        return t != null && expected != null && MessageDigest.isEqual(
                t.getBytes(StandardCharsets.UTF_8), expected.getBytes(StandardCharsets.UTF_8));
    }

    private static Map<String, String> query(HttpExchange ex) {
        Map<String, String> q = new HashMap<>();
        String raw = ex.getRequestURI().getRawQuery();
        if (raw == null || raw.isEmpty()) {
            return q;
        }
        for (String part : raw.split("&")) {
            int eq = part.indexOf('=');
            String k = eq < 0 ? part : part.substring(0, eq);
            String v = eq < 0 ? "" : part.substring(eq + 1);
            q.put(URLDecoder.decode(k, StandardCharsets.UTF_8), URLDecoder.decode(v, StandardCharsets.UTF_8));
        }
        return q;
    }

    private static JsonObject readBody(HttpExchange ex) throws IOException {
        try (InputStream is = ex.getRequestBody()) {
            byte[] data = is.readNBytes(1 << 20);
            String s = new String(data, StandardCharsets.UTF_8).trim();
            if (s.isEmpty()) {
                return new JsonObject();
            }
            JsonElement e = JsonParser.parseString(s);
            if (!e.isJsonObject()) {
                throw new IllegalArgumentException("body must be a JSON object");
            }
            return e.getAsJsonObject();
        }
    }

    static JsonObject error(String message) {
        JsonObject o = new JsonObject();
        o.addProperty("error", message);
        return o;
    }

    /** Runs {@code read} on the client thread and waits (up to 5 s) for its result. */
    static <T> T onClient(Supplier<T> read) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.isSameThread()) {
            return read.get();
        }
        CompletableFuture<T> f = mc.submit(read);
        try {
            return f.get(5, TimeUnit.SECONDS);
        } catch (java.util.concurrent.ExecutionException e) {
            Throwable c = e.getCause();
            if (c instanceof RuntimeException re) {
                throw re;
            }
            throw new IllegalStateException(c);
        } catch (Exception e) {
            throw new IllegalStateException("client thread did not answer: " + e, e);
        }
    }
}
