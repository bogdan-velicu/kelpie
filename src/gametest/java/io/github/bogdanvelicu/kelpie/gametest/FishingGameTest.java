package io.github.bogdanvelicu.kelpie.gametest;

import io.github.bogdanvelicu.kelpie.module.ModuleManager;
import io.github.bogdanvelicu.kelpie.modules.fishing.FishingMacro;
import io.github.bogdanvelicu.kelpie.setting.NumberSetting;
import io.github.bogdanvelicu.kelpie.setting.Setting;
import io.github.bogdanvelicu.kelpie.setting.StringSetting;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.phys.Vec3;

import java.util.function.Predicate;

/**
 * Fishing Macro at a pool in singleplayer. A staged countdown stand turns into "!!!": it reels once and casts again. With
 * a menu open it does nothing. A staged mob comes up with a catch: it walks around the pool, kills it, goes back to the
 * spot, casts again with the rod, and stops when the player looks away. A real vanilla bite without any stand is reeled
 * in by the dip. In lava it reels in by the stand and stops after the trophy fish asked for. Without a liquid it stops
 * after five casts.
 */
public class FishingGameTest implements FabricClientGameTest {
    private static final int FLOOR = 149;
    private static final int FEET = FLOOR + 1;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (Suites.skip("fishing")) {
            return;
        }
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            TestServerContext server = world.getServer();
            // A stone floor with a pool 5 wide and 2 deep, 3 to 8 blocks south of the player.
            server.runCommand("fill -12 " + (FLOOR - 3) + " -6 12 " + FLOOR + " 18 minecraft:stone");
            server.runCommand("fill -2 " + (FLOOR - 1) + " 3 2 " + FLOOR + " 8 minecraft:water");
            server.runCommand("clear @p");
            server.runCommand("item replace entity @p hotbar.3 with minecraft:fishing_rod");
            server.runCommand("item replace entity @p hotbar.1 with minecraft:iron_sword");
            server.runCommand("tp @p 0.5 " + FEET + " 0.5 0 15");
            world.getConnection().waitForClientboundPackets();
            context.waitTicks(20);

            FishingMacro macro = context.computeOnClient(mc -> ModuleManager.get(FishingMacro.class));
            context.runOnClient(mc -> {
                weaponSlot(macro, 2);
                macro.setEnabled(true);
            });
            try {
                stagedBite(context, server, macro);
                staysOffBehindAMenu(context, macro);
                seaCreature(context, server, macro);
                vanillaBite(context, server, macro);
                trophyFishInLava(context, server, macro);
                noWater(context, server, macro);
            } finally {
                context.runOnClient(mc -> {
                    macro.setEnabled(false);
                    weaponSlot(macro, 0);
                });
            }
        }
    }

    private static Setting<?> setting(FishingMacro macro, String name) {
        return macro.getSettings().stream().filter(s -> s.getName().equals(name)).findFirst().orElseThrow();
    }

    private static void weaponSlot(FishingMacro macro, double slot) {
        ((NumberSetting) setting(macro, "Weapon Slot")).set(slot);
    }

    /** The countdown stand over the bobber, then "!!!" on it. */
    private static void bite(ClientGameTestContext context, TestServerContext server) {
        server.runCommand("execute at @e[type=minecraft:fishing_bobber,limit=1] run summon minecraft:armor_stand ~ ~0.5 ~ "
                + "{Invisible:1b,Marker:1b,NoGravity:1b,CustomNameVisible:1b,Tags:[\"timer\"],CustomName:\"1.4\"}");
        context.waitTicks(10);
        server.runCommand("data merge entity @e[tag=timer,limit=1] {CustomName:\"!!!\"}");
    }

    private static void stagedBite(ClientGameTestContext context, TestServerContext server, FishingMacro macro) {
        until(context, macro, 100, mc -> mc.player.fishing != null && mc.player.fishing.isInWater(), "no bobber in the water");
        context.waitTicks(20);
        bite(context, server);
        until(context, macro, 40, mc -> macro.catches() == 1, "the bite was not reeled in");
        context.takeScreenshot("fishing_01_bite");
        // The old "!!!" stays for a while: it must not count for the next cast.
        until(context, macro, 60, mc -> macro.casts() == 2 && mc.player.fishing != null, "no second cast");
        context.waitTicks(30);
        check(context.computeOnClient(mc -> macro.catches() == 1 && mc.player.fishing != null),
                "the old bite was reeled in again");
        server.runCommand("kill @e[tag=timer]");
        System.out.println("[gametest] fishing: staged bite ok");
    }

    /** With the inventory open the rod stays unused and the macro stays on. */
    private static void staysOffBehindAMenu(ClientGameTestContext context, FishingMacro macro) {
        int casts = context.computeOnClient(mc -> macro.casts());
        context.setScreen(() -> new InventoryScreen(Minecraft.getInstance().player));
        context.waitTicks(60);
        check(context.computeOnClient(mc -> macro.casts() == casts && macro.catches() == 1 && macro.isEnabled()
                && mc.player.fishing != null), "the rod was used behind the inventory");
        context.setScreen(() -> null);
        context.waitTicks(5);
        System.out.println("[gametest] fishing: menu ok");
    }

    private static void seaCreature(ClientGameTestContext context, TestServerContext server, FishingMacro macro) {
        int before = context.computeOnClient(mc -> macro.casts());
        until(context, macro, 100, mc -> mc.player.fishing != null && mc.player.fishing.isInWater(), "no bobber in the water");
        context.waitTicks(20);
        bite(context, server);
        until(context, macro, 40, mc -> macro.catches() == 2, "the second bite was not reeled in");
        // On the far shore, within reach of the bobber's place but only on foot from the player's.
        server.runCommand("summon minecraft:pig 0.5 " + FEET + " 10.5 {NoAI:1b,Health:1f,Tags:[\"creature\"]}");
        until(context, macro, 400, mc -> macro.kills() == 1, "the sea creature was not killed");
        double away = context.computeOnClient(mc -> mc.player.position().distanceTo(new Vec3(0.5, FEET, 0.5)));
        check(away > 3, "it was hit without walking, from " + away + " blocks away");
        server.runCommand("kill @e[tag=timer]");
        until(context, macro, 400, mc -> macro.casts() == before + 1 && mc.player.fishing != null, "no cast after the fight");
        away = context.computeOnClient(mc -> mc.player.position().distanceTo(new Vec3(0.5, FEET, 0.5)));
        check(away < 1, "it cast " + away + " blocks from the spot");
        check(context.computeOnClient(mc -> mc.player.getInventory().getSelectedSlot()) == 3, "the rod is not in the hand");
        float pitch = context.computeOnClient(mc -> mc.player.getXRot());
        check(Math.abs(pitch - 15) < 1, "the view did not come back, pitch " + pitch);
        context.runOnClient(mc -> mc.player.setYRot(mc.player.getYRot() + 60));
        context.waitTicks(10);
        check(context.computeOnClient(mc -> !macro.isEnabled() && macro.lastMessage().contains("looked away")),
                "it went on after the player looked away");
        System.out.println("[gametest] fishing: sea creature ok");
    }

    /** Lure V makes vanilla fish bite within seconds; there is no stand, so only the dip tells. */
    private static void vanillaBite(ClientGameTestContext context, TestServerContext server, FishingMacro macro) {
        server.runCommand("item replace entity @p hotbar.3 with minecraft:fishing_rod[minecraft:enchantments={\"minecraft:lure\":5}]");
        server.runCommand("tp @p 0.5 " + FEET + " 0.5 0 15");
        context.waitTicks(20);
        context.runOnClient(mc -> macro.setEnabled(true));
        until(context, macro, 2400, mc -> macro.catches() >= 4, "no four vanilla bites were reeled in");
        context.waitTicks(5);
        // The rod wears by one for a catch and not at all for an empty hook: waves taken for a bite would show.
        int[] seen = server.computeOnServer(s -> new int[]{
                s.getPlayerList().getPlayers().getFirst().getInventory().getItem(3).getDamageValue()});
        int reeled = context.computeOnClient(mc -> macro.catches());
        System.out.println("[gametest] fishing: " + seen[0] + " vanilla catches of " + reeled + " reeled in");
        check(seen[0] == reeled, "only " + seen[0] + " of " + reeled + " dips were bites");
        context.runOnClient(mc -> macro.setEnabled(false));
    }

    /** In lava only the stand tells of a bite. The trophy fish asked for is caught twice, and the macro stops. */
    private static void trophyFishInLava(ClientGameTestContext context, TestServerContext server, FishingMacro macro) {
        // Lava next to water turns to stone, so the water goes first.
        server.runCommand("fill -2 " + (FLOOR - 1) + " 3 2 " + FLOOR + " 8 minecraft:stone");
        server.runCommand("fill -2 " + (FLOOR - 1) + " 3 2 " + FLOOR + " 8 minecraft:lava");
        server.runCommand("item replace entity @p hotbar.3 with minecraft:fishing_rod");
        context.waitTicks(20);
        context.runOnClient(mc -> {
            ((StringSetting) setting(macro, "Stop After Fish")).set("skeleton fish");
            ((NumberSetting) setting(macro, "Stop After Count")).set(2.0);
            macro.setEnabled(true);
        });
        try {
            for (int i = 1; i <= 2; i++) {
                int catches = i;
                until(context, macro, 100, mc -> mc.player.fishing != null && mc.player.fishing.isInLava(),
                        "no bobber in the lava");
                context.waitTicks(30);
                bite(context, server);
                until(context, macro, 40, mc -> macro.catches() == catches, "the bite in lava was not reeled in");
                server.runCommand("kill @e[tag=timer]");
                check(context.computeOnClient(mc -> macro.isEnabled()), "it stopped before the second fish");
                server.runCommand("tellraw @p \"TROPHY FISH! You caught a Skeleton Fish BRONZE.\"");
            }
            until(context, macro, 40, mc -> !macro.isEnabled(), "it went on after the second Skeleton Fish");
            String end = context.computeOnClient(mc -> macro.lastMessage());
            check(end.contains("Done: 2 x Skeleton Fish"), "it stopped with: " + end);
        } finally {
            context.runOnClient(mc -> {
                ((StringSetting) setting(macro, "Stop After Fish")).set("");
                ((NumberSetting) setting(macro, "Stop After Count")).set(1.0);
            });
        }
        System.out.println("[gametest] fishing: trophy fish in lava ok");
    }

    private static void noWater(ClientGameTestContext context, TestServerContext server, FishingMacro macro) {
        server.runCommand("fill -2 " + (FLOOR - 1) + " 3 2 " + FLOOR + " 8 minecraft:stone");
        server.runCommand("tp @p 0.5 " + FEET + " 0.5 0 15");
        context.waitTicks(40);
        context.runOnClient(mc -> macro.setEnabled(true));
        int waited = 0;
        while (context.computeOnClient(mc -> macro.isEnabled()) && waited < 1200) {
            context.waitTicks(10);
            waited += 10;
        }
        String end = context.computeOnClient(mc -> macro.isEnabled() + " " + macro.casts() + " " + macro.lastMessage());
        System.out.println("[gametest] fishing: on land " + end);
        check(end.startsWith("false 5 ") && end.contains("landed on a block"), "on land: " + end);
        System.out.println("[gametest] fishing PASS");
    }

    private static void until(ClientGameTestContext context, FishingMacro macro, int ticks, Predicate<Minecraft> done,
                              String otherwise) {
        for (int i = 0; i < ticks; i++) {
            if (context.computeOnClient(done::test)) {
                return;
            }
            context.waitTicks(1);
        }
        throw new AssertionError(otherwise + "; " + context.computeOnClient(mc -> macro.isEnabled() + " " + macro.state()
                + " casts " + macro.casts() + " catches " + macro.catches() + " kills " + macro.kills() + " '"
                + macro.lastMessage() + "' at " + mc.player.position() + ", bobber "
                + (mc.player.fishing == null ? "none" : mc.player.fishing.position())));
    }

    private static void check(boolean ok, String message) {
        if (!ok) {
            throw new AssertionError(message);
        }
    }
}
