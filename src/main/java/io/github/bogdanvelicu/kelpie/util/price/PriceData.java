package io.github.bogdanvelicu.kelpie.util.price;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;

/**
 * The prices {@link ItemPrices} fetched, and what an item is worth by them. Knows nothing of the network or of
 * Minecraft, so tests feed it JSON. Prices are coins for one item.
 */
public final class PriceData {
    /** A bazaar product: selling right away (to the best buy order), and with a sell offer (at the lowest one). */
    public record Bazaar(double instantSell, double sellOffer) { }

    /** How an item counts. */
    public record Rules(boolean sellOffer, boolean npcFloor) { }

    final Map<String, Bazaar> bazaar;
    final Map<String, Double> npc;
    final Map<String, String> idsByName;
    final Map<String, String> namesById;

    PriceData(Map<String, Bazaar> bazaar, Map<String, Double> npc, Map<String, String> idsByName,
            Map<String, String> namesById) {
        this.bazaar = bazaar;
        this.npc = npc;
        this.idsByName = idsByName;
        this.namesById = namesById;
    }

    static final PriceData EMPTY = new PriceData(Map.of(), Map.of(), Map.of(), Map.of());

    /** Hypixel's {@code /v2/skyblock/bazaar}. A side with no orders takes the other side's average. */
    static Map<String, Bazaar> parseBazaar(JsonObject json) {
        Map<String, Bazaar> out = new HashMap<>();
        JsonObject products = json.getAsJsonObject("products");
        if (products == null) {
            return out;
        }
        for (Map.Entry<String, JsonElement> e : products.entrySet()) {
            JsonObject p = e.getValue().getAsJsonObject();
            JsonObject quick = p.getAsJsonObject("quick_status");
            double avgSell = quick == null ? 0 : quick.get("sellPrice").getAsDouble();
            double avgBuy = quick == null ? 0 : quick.get("buyPrice").getAsDouble();
            // sell_summary: the buy orders, best first (what selling now gets); buy_summary: the sell offers, lowest first.
            double instant = first(p.getAsJsonArray("sell_summary"), avgSell);
            double offer = first(p.getAsJsonArray("buy_summary"), avgBuy);
            if (instant > 0 || offer > 0) {
                out.put(e.getKey(), new Bazaar(instant > 0 ? instant : offer, offer > 0 ? offer : instant));
            }
        }
        return out;
    }

    private static double first(JsonArray orders, double otherwise) {
        if (orders == null || orders.isEmpty()) {
            return otherwise;
        }
        return orders.get(0).getAsJsonObject().get("pricePerUnit").getAsDouble();
    }

    /** Hypixel's {@code /v2/resources/skyblock/items}: NPC sell prices, and item ids by name (names two items share are left out). */
    static PriceData withItems(PriceData data, JsonObject json) {
        Map<String, Double> npc = new HashMap<>();
        Map<String, String> byName = new HashMap<>();
        Map<String, String> names = new HashMap<>();
        Set<String> shared = new HashSet<>();
        JsonArray items = json.getAsJsonArray("items");
        if (items != null) {
            for (JsonElement el : items) {
                JsonObject i = el.getAsJsonObject();
                String id = i.get("id").getAsString();
                JsonElement price = i.get("npc_sell_price");
                if (price != null && !price.isJsonNull() && price.getAsDouble() > 0) {
                    npc.put(id, price.getAsDouble());
                }
                JsonElement name = i.get("name");
                if (name != null && !name.isJsonNull()) {
                    String n = strip(name.getAsString());
                    names.put(id, n);
                    if (byName.putIfAbsent(n, id) != null) {
                        shared.add(n);
                    }
                }
            }
        }
        shared.forEach(byName::remove);
        return new PriceData(data.bazaar, npc, byName, names);
    }

    static PriceData withBazaar(PriceData data, Map<String, Bazaar> bazaar) {
        return new PriceData(bazaar, data.npc, data.idsByName, data.namesById);
    }

    /** Prices for game tests: the instant sell (also the sell offer) of each id, and ids by name. */
    public static PriceData forTest(Map<String, Double> prices, Map<String, String> idsByName) {
        Map<String, Bazaar> b = new HashMap<>();
        prices.forEach((id, p) -> b.put(id, new Bazaar(p, p)));
        Map<String, String> names = new HashMap<>();
        idsByName.forEach((n, id) -> names.put(id, n));
        return new PriceData(b, Map.of(), Map.copyOf(idsByName), names);
    }

    /** Coflnet's {@code /api/item/price/<id>/bin}: the lowest Buy It Now, or empty. */
    static OptionalDouble parseLowestBin(JsonObject json) {
        JsonElement lowest = json.get("lowest");
        return lowest == null || lowest.isJsonNull() || lowest.getAsDouble() <= 0 ? OptionalDouble.empty()
                : OptionalDouble.of(lowest.getAsDouble());
    }

    /** The id of the item with this name (as sacks name them), or null. */
    public String idOf(String name) {
        return idsByName.get(strip(name));
    }

    /** The item's name, or its id when not known. */
    public String nameOf(String id) {
        return namesById.getOrDefault(id, id);
    }

    /** Whether the bazaar sells this item. */
    public boolean onBazaar(String id) {
        return bazaar.containsKey(id);
    }

    public boolean hasBazaar() {
        return !bazaar.isEmpty();
    }

    public boolean hasItems() {
        return !idsByName.isEmpty();
    }

    /**
     * What one {@code id} is worth: its bazaar price (the side {@code rules} picks), else its lowest BIN, and with
     * {@code npcFloor} never less than an NPC pays. Empty when nothing prices it.
     */
    public OptionalDouble value(String id, Rules rules, OptionalDouble lowestBin) {
        Bazaar b = bazaar.get(id);
        double v = b != null ? (rules.sellOffer() ? b.sellOffer() : b.instantSell()) : lowestBin.orElse(-1);
        Double n = npc.get(id);
        if (rules.npcFloor() && n != null && n > v) {
            v = n;
        }
        return v > 0 ? OptionalDouble.of(v) : OptionalDouble.empty();
    }

    private static String strip(String s) {
        return s.replaceAll("§.", "").strip();
    }
}
