package io.github.bogdanvelicu.kelpie.util.price;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.OptionalDouble;
import org.junit.jupiter.api.Test;

class PriceDataTest {
    // Shaped like Hypixel's answers, with made-up numbers.
    private static final String BAZAAR = """
            {"success":true,"products":{
              "FTX_3070":{"product_id":"FTX_3070",
                "sell_summary":[{"amount":5,"pricePerUnit":27800.5,"orders":1}],
                "buy_summary":[{"amount":3,"pricePerUnit":35100.0,"orders":1}],
                "quick_status":{"sellPrice":27000.0,"buyPrice":36000.0}},
              "ROUGH_SAPPHIRE_GEM":{"product_id":"ROUGH_SAPPHIRE_GEM","sell_summary":[],"buy_summary":[],
                "quick_status":{"sellPrice":2.0,"buyPrice":46.0}},
              "DEAD_PRODUCT":{"product_id":"DEAD_PRODUCT","sell_summary":[],"buy_summary":[],
                "quick_status":{"sellPrice":0.0,"buyPrice":0.0}}}}
            """;
    private static final String ITEMS = """
            {"success":true,"items":[
              {"id":"FTX_3070","name":"FTX 3070","npc_sell_price":10000},
              {"id":"ROUGH_SAPPHIRE_GEM","name":"Rough Sapphire Gemstone","npc_sell_price":4},
              {"id":"HYPERION","name":"Hyperion"},
              {"id":"SMALL_BACKPACK","name":"Small Backpack"},
              {"id":"SMALL_BACKPACK_RED","name":"§cSmall Backpack"}]}
            """;

    private static PriceData data() {
        PriceData d = PriceData.withItems(PriceData.EMPTY, json(ITEMS));
        return PriceData.withBazaar(d, PriceData.parseBazaar(json(BAZAAR)));
    }

    private static JsonObject json(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    @Test
    void bazaarSidesAndFallbacks() {
        var b = PriceData.parseBazaar(json(BAZAAR));
        assertEquals(27800.5, b.get("FTX_3070").instantSell());
        assertEquals(35100.0, b.get("FTX_3070").sellOffer());
        assertEquals(2.0, b.get("ROUGH_SAPPHIRE_GEM").instantSell(), "no orders: the average");
        assertFalse(b.containsKey("DEAD_PRODUCT"));
    }

    @Test
    void namesAndValues() {
        PriceData d = data();
        assertEquals("FTX_3070", d.idOf("FTX 3070"));
        assertEquals("ROUGH_SAPPHIRE_GEM", d.idOf("Rough Sapphire Gemstone"));
        assertNull(d.idOf("Small Backpack"), "two items share the name");
        assertEquals("FTX 3070", d.nameOf("FTX_3070"));

        PriceData.Rules instant = new PriceData.Rules(false, true);
        assertEquals(27800.5, d.value("FTX_3070", instant, OptionalDouble.empty()).getAsDouble());
        assertEquals(35100.0, d.value("FTX_3070", new PriceData.Rules(true, true), OptionalDouble.empty()).getAsDouble());
        assertEquals(4.0, d.value("ROUGH_SAPPHIRE_GEM", instant, OptionalDouble.empty()).getAsDouble(), "an NPC pays more");
        assertEquals(2.0, d.value("ROUGH_SAPPHIRE_GEM", new PriceData.Rules(false, false), OptionalDouble.empty()).getAsDouble());
        assertEquals(5e8, d.value("HYPERION", instant, OptionalDouble.of(5e8)).getAsDouble(), "the lowest BIN off the bazaar");
        assertTrue(d.value("HYPERION", instant, OptionalDouble.empty()).isEmpty());
        assertTrue(d.value("NOTHING", instant, OptionalDouble.empty()).isEmpty());
    }

    @Test
    void lowestBin() {
        assertEquals(502999999.0, PriceData.parseLowestBin(json("{\"lowest\":502999999,\"secondLowest\":503000000}")).getAsDouble());
        assertTrue(PriceData.parseLowestBin(json("{\"lowest\":0}")).isEmpty());
        assertTrue(PriceData.parseLowestBin(json("{}")).isEmpty());
    }
}
