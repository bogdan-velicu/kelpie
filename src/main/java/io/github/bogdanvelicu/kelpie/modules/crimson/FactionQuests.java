package io.github.bogdanvelicu.kelpie.modules.crimson;

import io.github.bogdanvelicu.kelpie.module.Category;
import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.util.client.DebugLog;
import io.github.bogdanvelicu.kelpie.util.hud.HudCanvas;
import io.github.bogdanvelicu.kelpie.util.hud.HudComponent;
import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;
import io.github.bogdanvelicu.kelpie.util.hypixel.PlayerListUtil;
import io.github.bogdanvelicu.kelpie.util.render.Render3D;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * Shows the Crimson Isle daily faction quests from the tab list, what each needs, and marks where the miniboss,
 * Dojo and Kuudra ones are done. Reads only; it does nothing in the game for you.
 */
public class FactionQuests extends Module {
    private List<FactionQuest> quests = List.of();
    private int ticks;

    public FactionQuests() {
        super("Faction Quests", Category.QOL,
                "Shows your Crimson Isle daily faction quests from the tab list, what each one needs, and marks where "
                        + "the miniboss, Dojo and Kuudra quests are done.");
    }

    @Override
    public void onTick() {
        if (!"Crimson Isle".equals(HypixelUtil.area())) {
            quests = List.of();
            return;
        }
        if (ticks++ % 20 == 0) {
            List<FactionQuest> now = FactionQuest.parse(PlayerListUtil.tabLines());
            if (!now.equals(quests)) {
                DebugLog.log("faction-quests", now.toString());
            }
            quests = now;
        }
        for (FactionQuest q : quests) {
            BlockPos at = q.place();
            if (at != null && !q.done()) {
                Render3D.blockBox(at, 0xFFFF7A00, 0x30FF7A00, true);
                Render3D.text(q.name(), Vec3.atCenterOf(at).add(0, 2, 0), 0xFFFFFFFF, 1.5f, true);
            }
        }
    }

    /** The lines the panel shows (gametest and unit view). */
    public static List<String> lines(List<FactionQuest> quests) {
        List<String> out = new ArrayList<>();
        long done = quests.stream().filter(FactionQuest::done).count();
        out.add("Faction Quests " + done + "/" + quests.size());
        for (FactionQuest q : quests) {
            out.add((q.done() ? "§a✔ " : "§c✖ ") + "§f" + q.name() + (q.amount() > 1 ? " x" + q.amount() : "")
                    + " §7" + q.hint());
        }
        return out;
    }

    @Override
    public HudComponent hudComponent() {
        return new HudComponent() {
            @Override
            public void render(HudCanvas c) {
                if (quests.isEmpty()) {
                    return;
                }
                List<String> lines = lines(quests);
                int w = lines.stream().mapToInt(c::textWidth).max().orElse(0) + 6;
                int h = lines.size() * (c.lineHeight() + 1) + 4;
                int x = 4, y = c.height() / 3;
                c.rect(x, y, w, h, 0x90000000);
                for (int i = 0; i < lines.size(); i++) {
                    c.text(lines.get(i), x + 3, y + 2 + i * (c.lineHeight() + 1), 0xFFFFFFFF);
                }
            }
        };
    }
}
