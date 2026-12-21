package io.github.bogdanvelicu.kelpie.modules.hud;

import io.github.bogdanvelicu.kelpie.module.Category;
import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.setting.BooleanSetting;
import io.github.bogdanvelicu.kelpie.setting.ModeSetting;
import io.github.bogdanvelicu.kelpie.setting.NumberSetting;
import io.github.bogdanvelicu.kelpie.util.client.Clock;
import io.github.bogdanvelicu.kelpie.util.hud.HudCanvas;
import io.github.bogdanvelicu.kelpie.util.hud.HudComponent;
import io.github.bogdanvelicu.kelpie.util.price.ItemPrices;
import io.github.bogdanvelicu.kelpie.util.price.PriceData;
import io.github.bogdanvelicu.kelpie.util.price.ProfitSession;
import io.github.bogdanvelicu.kelpie.util.record.GainWatcher;
import java.util.ArrayList;
import java.util.List;

/**
 * What the items gained since switching it on are worth, and coins per hour: for judging a macro run (or playing by
 * hand). Prices come from {@link ItemPrices}; switching it off and on starts again.
 */
public class ProfitTracker extends Module {
    private static final int BG = 0x90000000;
    private static final int TITLE = 0xFFFFAA00;
    private static final int TEXT = 0xFFFFFFFF;
    private static final int DIM = 0xFFAAAAAA;
    private static final int PAD = 3;

    private final ModeSetting price = mode("Price",
            "Instant Sell: what selling on the bazaar right away gets. Sell Offer: what a sell offer gets, once it fills.",
            new String[]{"Instant Sell", "Sell Offer"}, 0);
    private final BooleanSetting npcFloor = bool("NPC Price Floor", "Count an item at what an NPC pays when that is more.", true);
    private final BooleanSetting lowestBin = bool("Lowest BIN",
            "Ask Coflnet for the lowest Buy It Now of items the bazaar doesn't sell.", true);
    private final NumberSetting shown = number("Items Shown", "How many of the most valuable items to list.", 6, 0, 15, 1);
    private final NumberSetting textSize = number("Text Size", "How big the panel is drawn.", 1.0, 0.5, 3.0, 0.1);
    private final NumberSetting left = number("Left", "Where the panel is, from the left edge (percent).", 1, 0, 100, 0.5);
    private final NumberSetting top = number("Top", "Where the panel is, from the top edge (percent).", 30, 0, 100, 0.5);

    private ProfitSession session = new ProfitSession();

    public ProfitTracker() {
        super("Profit Tracker", Category.QOL,
                "Shows what the items you gain are worth and the coins per hour, priced from the bazaar and the lowest BIN.");
        GainWatcher.listen((item, count, byName) -> {
            if (isEnabled()) {
                session.gain(item, count, byName, Clock.now());
            }
        });
    }

    @Override
    protected void onEnable() {
        session = new ProfitSession();
    }

    @Override
    public void onTick() {
        ItemPrices.want(lowestBin.isEnabled());
    }

    private ProfitSession.Summary summary() {
        PriceData data = ItemPrices.data();
        PriceData.Rules rules = new PriceData.Rules(price.getSelected().equals("Sell Offer"), npcFloor.isEnabled());
        return session.summary(Clock.now(), data::idOf,
                id -> data.value(id, rules, lowestBin.isEnabled() ? ItemPrices.lowestBin(id) : java.util.OptionalDouble.empty()));
    }

    /** The panel's lines (gametest view). */
    public List<String> lines() {
        ProfitSession.Summary s = summary();
        PriceData data = ItemPrices.data();
        List<String> out = new ArrayList<>();
        long min = s.activeMs() / 60_000;
        out.add("Profit " + ProfitSession.coins(s.total())
                + (Double.isNaN(s.perHour()) ? "" : "  " + ProfitSession.coins(s.perHour()) + "/h")
                + "  " + min / 60 + ":" + String.format("%02d", min % 60));
        if (!data.hasBazaar()) {
            out.add("Fetching prices...");
        }
        int n = 0;
        for (ProfitSession.Line l : s.lines()) {
            if (n++ >= shown.getInt()) {
                break;
            }
            String name = l.item().startsWith("name:") ? l.item().substring(5) : data.nameOf(l.item());
            out.add(l.count() + "x " + name + "  " + (Double.isNaN(l.worth()) ? "?" : ProfitSession.coins(l.worth())));
        }
        if (s.unpriced() > 0) {
            out.add(s.unpriced() + (s.unpriced() == 1 ? " item" : " items") + " without a price");
        }
        return out;
    }

    @Override
    public HudComponent hudComponent() {
        return canvas -> {
            List<String> rows = lines();
            float scale = (float) textSize.getDouble();
            int lh = Math.round((canvas.lineHeight() + 1) * scale);
            int w = 0;
            for (String r : rows) {
                w = Math.max(w, Math.round(canvas.textWidth(r) * scale));
            }
            int x = (int) (canvas.width() * left.getDouble() / 100);
            int y = (int) (canvas.height() * top.getDouble() / 100);
            x = Math.max(0, Math.min(x, canvas.width() - w - 2 * PAD));
            y = Math.max(0, Math.min(y, canvas.height() - rows.size() * lh - 2 * PAD));
            canvas.rect(x, y, w + 2 * PAD, rows.size() * lh + 2 * PAD, BG);
            for (int i = 0; i < rows.size(); i++) {
                int color = i == 0 ? TITLE : rows.get(i).endsWith(" without a price") || rows.get(i).startsWith("Fetching") ? DIM : TEXT;
                canvas.scaledText(rows.get(i), x + PAD, y + PAD + i * lh, color, scale);
            }
        };
    }
}
