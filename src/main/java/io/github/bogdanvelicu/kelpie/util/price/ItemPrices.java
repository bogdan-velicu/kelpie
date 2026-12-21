package io.github.bogdanvelicu.kelpie.util.price;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.bogdanvelicu.kelpie.Kelpie;
import io.github.bogdanvelicu.kelpie.util.client.Clock;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

/**
 * Item prices from the internet, fetched only while something asks for them ({@link #want}): the bazaar from Hypixel's
 * public API every {@value #BAZAAR_EVERY_MIN} minutes, item names and NPC prices from it once, and the lowest BIN of an
 * item the bazaar doesn't sell from Coflnet, one item at a time. The requests carry no player data. All network work is
 * off the client thread; the getters never wait.
 */
public final class ItemPrices {
    static final String BAZAAR = "https://api.hypixel.net/v2/skyblock/bazaar";
    static final String ITEMS = "https://api.hypixel.net/v2/resources/skyblock/items";
    static final String LOWEST_BIN = "https://sky.coflnet.com/api/item/price/%s/bin";
    static final int BAZAAR_EVERY_MIN = 5;
    static final long BIN_KEPT_MS = 10 * 60_000L;
    /** Coflnet asks for no more than this often (ms). */
    static final long BIN_GAP_MS = 2_000;
    /** After a failed fetch, the next try waits this long (ms). */
    static final long RETRY_MS = 60_000;
    private static final Pattern ID = Pattern.compile("[A-Z0-9_:;\\-]+");

    private record Bin(OptionalDouble price, long at) { }

    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL).build();
    private static volatile PriceData data = PriceData.EMPTY;
    private static final Map<String, Bin> BINS = new ConcurrentHashMap<>();
    private static final Map<String, Boolean> BIN_WANTED = new ConcurrentHashMap<>();
    private static final AtomicBoolean BUSY = new AtomicBoolean();
    private static volatile long wantedAt = Long.MIN_VALUE / 2;
    private static volatile boolean binsAllowed = true;
    private static long bazaarAt = Long.MIN_VALUE / 2;
    private static long itemsTriedAt = Long.MIN_VALUE / 2;
    private static long binAt = Long.MIN_VALUE / 2;

    private ItemPrices() {
    }

    private static volatile boolean offline;

    /** Game tests: these prices and no fetching; null goes back to fetching. */
    public static void overrideForTest(PriceData fixed) {
        offline = fixed != null;
        data = fixed != null ? fixed : PriceData.EMPTY;
        BINS.clear();
        BIN_WANTED.clear();
    }

    /** Asks for prices to be kept fresh for the next minute; {@code bins}: whether Coflnet may be asked too. */
    public static void want(boolean bins) {
        wantedAt = Clock.now();
        binsAllowed = bins;
    }

    /** What the last fetches gave. */
    public static PriceData data() {
        return data;
    }

    /** The lowest BIN of {@code id} when fetched; otherwise asks for it and is empty for now. */
    public static OptionalDouble lowestBin(String id) {
        Bin b = BINS.get(id);
        if (b == null || Clock.now() - b.at() > BIN_KEPT_MS) {
            if (!offline && binsAllowed && ID.matcher(id).matches() && !data.onBazaar(id)) {
                BIN_WANTED.put(id, true);
            }
        }
        return b == null ? OptionalDouble.empty() : b.price();
    }

    /** Client tick: starts at most one fetch at a time. */
    public static void tick() {
        long now = Clock.now();
        if (offline || now - wantedAt > 60_000 || !BUSY.compareAndSet(false, true)) {
            return;
        }
        Runnable job = null;
        if (!data.hasItems() && now - itemsTriedAt > RETRY_MS) {
            itemsTriedAt = now;
            job = () -> fetch(ITEMS, json -> data = PriceData.withItems(data, json));
        } else if (now - bazaarAt > BAZAAR_EVERY_MIN * 60_000L) {
            bazaarAt = now;
            job = () -> fetch(BAZAAR, json -> data = PriceData.withBazaar(data, PriceData.parseBazaar(json)));
        } else if (binsAllowed && now - binAt > BIN_GAP_MS && !BIN_WANTED.isEmpty()) {
            binAt = now;
            String id = BIN_WANTED.keySet().iterator().next();
            BIN_WANTED.remove(id);
            BINS.put(id, new Bin(OptionalDouble.empty(), now)); // asked: not again for a while, whatever comes back
            job = () -> fetch(String.format(LOWEST_BIN, id),
                    json -> BINS.put(id, new Bin(PriceData.parseLowestBin(json), Clock.now())));
        }
        if (job == null) {
            BUSY.set(false);
            return;
        }
        Thread t = new Thread(job, "Kelpie prices");
        t.setDaemon(true);
        t.start();
    }

    private static void fetch(String url, java.util.function.Consumer<JsonObject> use) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30))
                    .header("User-Agent", "Kelpie").GET().build();
            HttpResponse<String> res = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() == 200) {
                use.accept(JsonParser.parseString(res.body()).getAsJsonObject());
            } else if (res.statusCode() != 404) {
                Kelpie.LOGGER.info("Prices: {} answered {}", URI.create(url).getHost(), res.statusCode());
            }
        } catch (Exception e) {
            Kelpie.LOGGER.info("Prices: {} not reached: {}", URI.create(url).getHost(), e.toString());
        } finally {
            BUSY.set(false);
        }
    }
}
