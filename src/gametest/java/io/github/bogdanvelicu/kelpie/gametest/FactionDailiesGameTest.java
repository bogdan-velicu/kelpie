package io.github.bogdanvelicu.kelpie.gametest;

import io.github.bogdanvelicu.kelpie.module.ModuleManager;
import io.github.bogdanvelicu.kelpie.modules.crimson.FactionDailies;
import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;
import io.github.bogdanvelicu.kelpie.util.hypixel.PlayerListUtil;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.inventory.MenuType;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * Faction Dailies in a real world, at the places it knows: it walks to Bladesoul's spot, waits for him, kills him and
 * leaves the NPC of the same name alone. The tab list keeps showing the quest as open, as it may until the claim. Then, in front of a Town Board built as the Barbarian one is, it opens the
 * icons, claims the finished quest and clicks nothing else. The menus are made up: what Hypixel's hold is not known yet.
 */
public class FactionDailiesGameTest implements FabricClientGameTest {
    private static final int DONE_ICON = 3;
    /** Icons opened and slots clicked, in order; server thread writes, read after waiting. */
    private static final List<Integer> OPENED = java.util.Collections.synchronizedList(new ArrayList<>());
    private static final List<String> CLICKED = java.util.Collections.synchronizedList(new ArrayList<>());
    private static volatile boolean running;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (Suites.skip("combat")) {
            return;
        }
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (!running || !(player instanceof ServerPlayer sp) || !(entity instanceof ItemFrame)) {
                return InteractionResult.PASS;
            }
            openQuest(sp, entity.blockPosition().getZ() + 690);
            return InteractionResult.SUCCESS;
        });
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            running = true;
            run(context, world);
        } finally {
            running = false;
            context.runOnClient(mc -> {
                HypixelUtil.simulateLocation(null, null);
                PlayerListUtil.overrideTabLinesForTest(null);
            });
        }
    }

    private static void run(ClientGameTestContext context, TestSingleplayerContext world) {
        var server = world.getServer();
        server.runCommand("tp @p -571.5 100 -687.5 90 0");
        context.waitTicks(20);
        server.runCommand("fill -590 99 -696 -566 99 -680 minecraft:spruce_planks");
        server.runCommand("fill -585 100 -692 -585 105 -684 minecraft:spruce_planks");
        for (int z = -690; z <= -686; z++) {
            server.runCommand("setblock -584 103 " + z + " minecraft:player_wall_head[facing=east]");
            server.runCommand("summon minecraft:item_frame -584 102 " + z + " {Facing:5b,Item:{id:\"minecraft:filled_map\",count:1}}");
        }
        // Bladesoul's place: a floor to walk in on.
        server.runCommand("tp @p -293.5 82 -540.5 0 0");
        context.waitTicks(20);
        server.runCommand("fill -304 81 -546 -284 81 -508 minecraft:netherrack");
        server.runCommand("tp @p -293.5 82 -540.5 0 0");
        server.runCommand("item replace entity @p hotbar.0 with minecraft:diamond_sword");
        world.getConnection().waitForChunksRender();
        FactionDailies dailies = context.computeOnClient(mc -> ModuleManager.get(FactionDailies.class));
        tab(context, "✖ Bladesoul");
        context.runOnClient(mc -> {
            HypixelUtil.simulateLocation("Crimson Isle", "Stronghold");
            dailies.setEnabled(true);
        });
        summon(server, -290, 82, -512, "Bladesoul"); // an NPC: no health in the name
        await(context, 600, () -> dailies.lastMessage().startsWith("Waiting for Bladesoul"), dailies, "waits at the spot");
        check(context.computeOnClient(mc -> mc.player.blockPosition().closerThan(new net.minecraft.core.BlockPos(-294, 82, -517), 5)),
                "waits somewhere else");
        summon(server, -297, 82, -513, "﴾ [Lv200] Bladesoul 50M/50M❤ ﴿");
        await(context, 600, () -> dailies.kills() == 1, dailies, "kills Bladesoul");
        server.runCommand("tellraw @p \"      BLADESOUL DOWN!\"");
        // To the board, which stands far off here: put the player near it.
        server.runCommand("tp @p -571.5 100 -687.5 90 0");
        tab(context, "✖ Bladesoul", "✖ Wither Soul x10", "✖ Magma Boss");
        await(context, 900, () -> !dailies.isEnabled(), dailies, "finishes");
        String end = context.computeOnClient(mc -> dailies.lastMessage());
        check(context.computeOnClient(mc -> dailies.claimed()) == 1, "claimed " + dailies.claimed() + ": " + end + ", opened " + OPENED);
        check(CLICKED.equals(List.of("icon " + DONE_ICON + " slot 22")), "clicked " + CLICKED);
        check(OPENED.equals(List.of(0, 1, 2, 3)), "each icon once, up to the claimed one; opened " + OPENED);
        check(end.contains("Left to you: Wither Soul x10, Magma Boss"), end);
        check(end.contains("Switched off in the settings: Fight Magma Boss"), end);
        check(context.computeOnClient(mc -> dailies.kills()) == 1, "killed again");
        System.out.println("[gametest] faction dailies ok, opened " + OPENED + ": " + end);
    }

    /** Icon {@code i}'s menu: a finished quest offers its reward, an open one offers to take the items. */
    private static void openQuest(ServerPlayer player, int i) {
        OPENED.add(i);
        SimpleContainer c = new SimpleContainer(36);
        c.setItem(22, i == DONE_ICON
                ? SolversGameTest.lored(SolversGameTest.item("filled_map"), "Bladesoul", "Kill the Bladesoul miniboss 1 time!", "", "Click to claim rewards!")
                : SolversGameTest.lored(SolversGameTest.item("filled_map"), "Wither Soul", "Collect 10 items", "", "Click to turn in items!"));
        player.openMenu(new SimpleMenuProvider((id, inv, p) -> new SolversGameTest.FakeMenu(MenuType.GENERIC_9x4, id, inv, c, 4,
                (cont, slot, button, input) -> {
                    CLICKED.add("icon " + i + " slot " + slot);
                    cont.setItem(slot, SolversGameTest.lored(SolversGameTest.item("map"), "Bladesoul", "COMPLETE"));
                }), Component.literal("Miniboss")));
    }

    private static void tab(ClientGameTestContext context, String... quests) {
        List<String> tab = new ArrayList<>(List.of("Area: Crimson Isle", "Faction Quests:"));
        for (String q : quests) {
            tab.add(" " + q);
        }
        tab.add("Barbarian Reputation:");
        tab.add(" 1,070");
        context.runOnClient(mc -> PlayerListUtil.overrideTabLinesForTest(tab));
    }

    private static void summon(net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext server, int x, int y, int z,
                               String name) {
        server.runCommand("summon minecraft:pig " + x + " " + y + " " + z + " {NoAI:1b,Health:1f}");
        server.runCommand("summon minecraft:armor_stand " + x + " " + (y + 1.5) + " " + z
                + " {Invisible:1b,Marker:1b,NoGravity:1b,CustomNameVisible:1b,CustomName:\"" + name + "\"}");
    }

    private static void await(ClientGameTestContext context, int ticks, BooleanSupplier done, FactionDailies dailies, String what) {
        for (int t = 0; t < ticks; t += 5) {
            if (context.computeOnClient(mc -> done.getAsBoolean())) {
                return;
            }
            context.waitTicks(5);
        }
        throw new AssertionError("not within " + ticks + " ticks: " + what + "; " + context.computeOnClient(mc -> dailies.isEnabled()
                + " " + dailies.state() + " " + dailies.lastMessage() + " at " + mc.player.position()) + ", opened " + OPENED);
    }

    private static void check(boolean ok, String message) {
        if (!ok) {
            throw new AssertionError(message);
        }
    }
}
