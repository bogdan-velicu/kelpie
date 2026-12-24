package io.github.bogdanvelicu.kelpie.gametest;

import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.modules.mining.MiningBlocks;
import io.github.bogdanvelicu.kelpie.modules.mining.MiningMacro;
import io.github.bogdanvelicu.kelpie.setting.StringListSetting;
import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * Offline tests of the mining modules. Ore patches are built from the real Skyblock block types above the
 * spawn (mithril wool / prismarine, packed ice, gold blocks …); islands are simulated with
 * {@link HypixelUtil#simulateLocation}, the sidebar with team-prefixed scoreboard lines and chat with
 * {@code tellraw}. Hypixel GUIs are server-side chest menus ({@link SolversGameTest#open}). Screenshots:
 * {@code mining_*}.
 */
public class MiningGameTest implements FabricClientGameTest {
    static final int FLOOR = 149;
    static final int FEET = FLOOR + 1;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (Suites.skip("mining")) {
            return;
        }
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            context.waitTicks(20);
            world.getServer().runCommand("gamemode survival @p");
            world.getServer().runCommand("difficulty peaceful");
            world.getServer().runCommand("time set noon");
            world.getServer().runCommand("gamerule doDaylightCycle false");
            world.getServer().runCommand("gamerule doTileDrops false");
            try {
                pureLogic();
                miningMacro(context, world);
                dwarvenCommissions(context, world);
                titaniumNobodyGetsTo(context, world);
                raffle(context, world);
                commissionAreas(context);
                miningHeat(context);
                regrowInPlace(context, world);
                stalledBlock(context, world);
                commissionLauncher(context);
                chestSolver(context, world);
                nucleusRoute(context, world);
                log("PASS");
            } finally {
                context.runOnClient(mc -> {
                    io.github.bogdanvelicu.kelpie.util.hypixel.PlayerListUtil.overrideTabLinesForTest(null);
                    HypixelUtil.overrideAreaForTest(null);
                    HypixelUtil.simulateLocation(null, null);
                });
            }
        }
    }

    // ------------------------------------------------------------------------------------ pure logic

    private static void pureLogic() {
        // Pickaxe ability: chat drives it; the cooldown's seconds and a probe after silence are fallbacks.
        var ab = new io.github.bogdanvelicu.kelpie.modules.mining.PickaxeAbility(null);
        ab.reset();
        check(ab.ready(), "ability assumed ready at start");
        ab.onChat("You used your Pickobulus Pickaxe Ability!");
        check(!ab.ready() && ab.name().equals("Pickobulus"), "used: not ready, name known");
        ab.onChat("Pickobulus is now available!");
        check(ab.ready(), "available message makes it ready");
        ab.onChat("Your pickaxe ability is on cooldown for 23s.");
        check(!ab.ready() && ab.msLeft() > 22_000 && ab.msLeft() < 24_000, "cooldown seconds give the timer: " + ab.msLeft());
        io.github.bogdanvelicu.kelpie.modules.mining.PickaxeAbility.shiftClockForTest(24_000);
        check(ab.ready(), "ready when the cooldown runs out without the available message");
        ab.onChat("You used your Pickobulus Pickaxe Ability!");
        check(!ab.ready(), "used again");
        io.github.bogdanvelicu.kelpie.modules.mining.PickaxeAbility.shiftClockForTest(126_000);
        check(ab.ready(), "probe: ready again after a long silence");
        io.github.bogdanvelicu.kelpie.modules.mining.PickaxeAbility.shiftClockForTest(0);
        var comms = io.github.bogdanvelicu.kelpie.modules.mining.commissions.CommissionsMacro.parseTab(List.of("Area: Dwarven Mines", "", "Commissions:",
                " Mithril Miner: 45%", " Goblin Slayer: DONE", " Upper Mines Titanium: 12.5%", "", "Powders:", " Mithril: 1,000"));
        check(comms.size() == 3 && comms.get(1).done() && !comms.get(0).done()
                && Math.abs(comms.get(2).fraction() - 0.125) < 1e-9 && comms.get(2).name().equals("Upper Mines Titanium"),
                "commission tab parse " + comms);
        log("pure logic ok");
    }

    // ------------------------------------------------------------------------------------ mining macro

    private static void miningMacro(ClientGameTestContext context, TestSingleplayerContext world) {
        int[] b = base(context);
        int bx = b[0] + 30;
        int bz = b[1];
        var s = world.getServer();
        MiningMacro m = (MiningMacro) SolversGameTest.module("Mining Macro");
        SolversGameTest.set(m, "Show Stats HUD", true);

        // No tool: refuses to start.
        s.runCommand("clear @p");
        pad(context, world, bx, bz);
        tp(context, world, bx + 0.5, FEET, bz + 0.5, 0, 0);
        enable(context, m, true);
        context.waitTicks(2);
        check(!context.computeOnClient(mc -> m.isEnabled()), "mining macro started without a pickaxe");

        giveTool(world);
        check(waitFor(context, () -> net.minecraft.client.Minecraft.getInstance().player.getInventory()
                .getItem(0).is(Items.DIAMOND_PICKAXE), 100), "client never received the pickaxe");

        // ---- Mithril, hardest first: light blue, then prismarine, then gray.
        BlockPos low = new BlockPos(bx + 2, FEET, bz + 1);
        BlockPos high = new BlockPos(bx - 2, FEET, bz + 1);
        BlockPos med = new BlockPos(bx, FEET + 1, bz + 2);
        placeMithril(world, low, high, med);
        check(waitFor(context, () -> !isAirNow(low) && !isAirNow(high) && !isAirNow(med), 100),
                "client never saw the mithril blocks");
        SolversGameTest.set(m, "Ore", MiningBlocks.Target.MITHRIL.ordinal());
        SolversGameTest.set(m, "Mithril First", 1);
        enable(context, m, true);
        boolean done = waitFor(context, () -> isAirNow(low) && isAirNow(high) && isAirNow(med), 400);
        context.takeScreenshot("mining_01_mithril");
        List<BlockPos> order = context.computeOnClient(mc -> List.copyOf(m.brokenLog));
        check(done, "mithril not all mined: " + order + " state " + context.computeOnClient(mc -> m.state()));
        check(order.equals(List.of(high, med, low)), "hardest-first order " + order);
        context.waitTicks(10);
        check(context.computeOnClient(mc -> m.state()) == MiningMacro.State.IDLE, "not idle after the patch");
        enable(context, m, false);

        // ---- Mithril, softest first: gray first.
        placeMithril(world, low, high, med);
        check(waitFor(context, () -> !isAirNow(low) && !isAirNow(high) && !isAirNow(med), 100),
                "client never saw the mithril blocks");
        tp(context, world, bx + 0.5, FEET, bz + 0.5, 0, 0);
        SolversGameTest.set(m, "Mithril First", 0);
        enable(context, m, true);
        done = waitFor(context, () -> isAirNow(low) && isAirNow(high) && isAirNow(med), 400);
        order = context.computeOnClient(mc -> List.copyOf(m.brokenLog));
        check(done && order.equals(List.of(low, med, high)), "softest-first order " + order);
        enable(context, m, false);
        log("mithril order ok");

        // ---- Custom targets: invalid entries are reported, none valid refuses.
        SolversGameTest.set(m, "Ore", MiningBlocks.Target.CUSTOM.ordinal());
        customTargets(m, List.of("not_a_block!"));
        enable(context, m, true);
        context.waitTicks(2);
        check(!context.computeOnClient(mc -> m.isEnabled()) && m.lastMessage().contains("Custom Targets has no block to mine"),
                "custom: " + m.lastMessage());
        // Add Looked-At Block: looking at a gold block adds "gold_block".
        s.runCommand("setblock " + (bx) + " " + FEET + " " + (bz + 2) + " minecraft:gold_block");
        world.getConnection().waitForClientboundPackets();
        tp(context, world, bx + 0.5, FEET, bz + 0.5, 0, 45);
        context.runOnClient(mc -> m.addLookedAtBlock());
        check(m.lastMessage().equals("gold_block is now a custom target."), "add block id: " + m.lastMessage());
        context.runOnClient(mc -> m.addLookedAtBlock());
        check(m.lastMessage().equals("gold_block is already a custom target."), "add twice: " + m.lastMessage());
        s.runCommand("setblock " + (bx) + " " + FEET + " " + (bz + 2) + " minecraft:air");

        // ---- Movement: walks to a gold block 9 blocks away and mines it.
        customTargets(m, List.of("gold_block"));
        SolversGameTest.set(m, "Movement", true);
        BlockPos far = new BlockPos(bx + 7, FEET, bz + 6);
        s.runCommand("setblock " + far.getX() + " " + far.getY() + " " + far.getZ() + " minecraft:gold_block");
        world.getConnection().waitForClientboundPackets();
        tp(context, world, bx + 0.5 - 2, FEET, bz + 0.5 - 2, 0, 0);
        enable(context, m, true);
        boolean sawMoving = false;
        for (int i = 0; i < 80 && !air(context, far); i++) {
            context.waitTicks(5);
            sawMoving |= context.computeOnClient(mc -> m.state()) == MiningMacro.State.MOVING;
            if (i == 4) {
                context.takeScreenshot("mining_02_movement");
            }
        }
        check(air(context, far), "movement: gold block not mined, state " + context.computeOnClient(mc -> m.state()));
        check(sawMoving, "movement: never walked");
        enable(context, m, false);
        SolversGameTest.set(m, "Movement", false);
        log("custom + movement ok");

        routeCommands(context, world, bx, bz);

        // ---- Route mode: two waypoints with packed ice next to each, in order.
        BlockPos w1 = new BlockPos(bx + 6, FEET, bz - 5);
        BlockPos w2 = new BlockPos(bx - 6, FEET, bz + 5);
        BlockPos ice1 = w1.offset(1, 1, 1);
        BlockPos ice2 = w2.offset(-1, 0, 1);
        s.runCommand("setblock " + ice1.getX() + " " + ice1.getY() + " " + ice1.getZ() + " minecraft:packed_ice");
        s.runCommand("setblock " + ice2.getX() + " " + ice2.getY() + " " + ice2.getZ() + " minecraft:packed_ice");
        context.runOnClient(mc -> MiningMacro.addRouteForTest("Test Route", List.of(w1, w2), List.of()));
        SolversGameTest.set(m, "Ore", MiningBlocks.Target.GLACITE.ordinal());
        SolversGameTest.set(m, "Route Mode", true);
        routeName(m, "Route Name", "Test Route");
        tp(context, world, bx + 0.5, FEET, bz + 0.5, 0, 0);
        enable(context, m, true);
        boolean taken = false;
        for (int i = 0; i < 120 && !(air(context, ice1) && air(context, ice2)); i++) {
            context.waitTicks(5);
            if (!taken && context.computeOnClient(mc -> m.state()) == MiningMacro.State.ROUTE && i > 2) {
                context.takeScreenshot("mining_03_route");
                taken = true;
            }
        }
        order = context.computeOnClient(mc -> List.copyOf(m.brokenLog));
        check(air(context, ice1) && air(context, ice2), "route: ice left, broke " + order);
        check(order.equals(List.of(ice1, ice2)), "route order " + order);
        enable(context, m, false);
        SolversGameTest.set(m, "Route Mode", false);
        wholeVein(context, world, m, bx, bz);
        // A missing route refuses to start.
        routeName(m, "Route Name", "Nope");
        SolversGameTest.set(m, "Route Mode", true);
        enable(context, m, true);
        context.waitTicks(2);
        check(!context.computeOnClient(mc -> m.isEnabled()) && m.lastMessage().contains("doesn't name a saved route"),
                "missing route: " + m.lastMessage());
        SolversGameTest.set(m, "Route Mode", false);
        log("route ok");

        // ---- Cold management: warps to camp at the threshold, walks the Return Route after the reset.
        sidebar(world, "Cold: -", "60");
        SolversGameTest.set(m, "Warp When Cold", true);
        routeName(m, "Return Route", "Back");
        BlockPos home = new BlockPos(bx + 3, FEET, bz - 3);
        context.runOnClient(mc -> MiningMacro.addRouteForTest("Back", List.of(home), List.of()));
        customTargets(m, List.of("gold_block"));
        SolversGameTest.set(m, "Ore", MiningBlocks.Target.CUSTOM.ordinal());
        tp(context, world, bx + 0.5, FEET, bz + 0.5, 0, 0);
        enable(context, m, true);
        context.waitTicks(5);
        check(context.computeOnClient(mc -> m.state()) == MiningMacro.State.WARPING, "cold: not warping");
        world.getServer().runCommand("scoreboard objectives remove mine");
        SolversGameTest.tellraw(world, "The warmth of the campfire reduced your ❄ Cold to 0!");
        boolean home1 = waitFor(context, () -> {
            var p = net.minecraft.client.Minecraft.getInstance().player;
            return p.blockPosition().closerThan(home, 1.5);
        }, 200);
        check(home1, "cold: did not return along the route, state " + context.computeOnClient(mc -> m.state()));
        context.waitTicks(10);
        check(context.computeOnClient(mc -> m.isEnabled() && m.state() != MiningMacro.State.RETURNING), "cold: did not resume");
        enable(context, m, false);
        SolversGameTest.set(m, "Warp When Cold", false);
        log("cold ok");

        // ---- Deployable: a lantern on the hotbar is put down at the start, then the tool is back in hand.
        SolversGameTest.set(m, "Place Deployable", true);
        s.runCommand("item replace entity @p hotbar.7 with minecraft:lantern[custom_name=\"Titanium Lantern\"]");
        world.getConnection().waitForClientboundPackets();
        enable(context, m, true);
        check(waitFor(context, () -> net.minecraft.client.Minecraft.getInstance().player.getInventory().getSelectedSlot() == 7, 40),
                "the Titanium Lantern was not taken in hand");
        check(waitFor(context, () -> net.minecraft.client.Minecraft.getInstance().player.getInventory().getSelectedSlot() != 7, 40),
                "the lantern stayed in hand");
        enable(context, m, false);
        SolversGameTest.set(m, "Place Deployable", false);
        s.runCommand("item replace entity @p hotbar.7 with minecraft:air");
        log("deployable ok");

        // ---- Goblins: a "Golden Goblin" in reach is hit.
        SolversGameTest.set(m, "Attack Rare Goblins", true);
        s.runCommand("summon minecraft:pig " + (bx + 2.5) + " " + FEET + " " + (bz + 1.5) + " {NoAI:1b,Tags:[\"gob\"]}");
        s.runCommand("summon minecraft:armor_stand " + (bx + 2.5) + " " + (FEET + 1.0) + " " + (bz + 1.5)
                + " {Invisible:1b,Marker:1b,NoGravity:1b,CustomNameVisible:1b,CustomName:\"Golden Goblin\"}");
        world.getConnection().waitForClientboundPackets();
        tp(context, world, bx + 0.5, FEET, bz + 0.5, 0, 0);
        enable(context, m, true);
        boolean hit = waitFor(context, () -> {
            var mc = net.minecraft.client.Minecraft.getInstance();
            for (var e : mc.level.entitiesForRendering()) {
                if (e instanceof net.minecraft.world.entity.animal.pig.Pig pig) {
                    return pig.getHealth() < pig.getMaxHealth() || !pig.isAlive();
                }
            }
            return true;
        }, 100);
        check(hit, "goblin: never hit, state " + context.computeOnClient(mc -> m.state()));
        enable(context, m, false);
        s.runCommand("kill @e[type=minecraft:pig]");
        s.runCommand("kill @e[type=minecraft:armor_stand]");
        SolversGameTest.set(m, "Attack Rare Goblins", false);
        log("goblin ok");
    }

    private static float foeHealth(ClientGameTestContext context) {
        return context.computeOnClient(mc -> foeHealth());
    }

    /** Health of the pig in the world; 0 without one. */
    private static float foeHealth() {
        for (var e : net.minecraft.client.Minecraft.getInstance().level.entitiesForRendering()) {
            if (e instanceof net.minecraft.world.entity.animal.pig.Pig pig) {
                return pig.getHealth();
            }
        }
        return 0;
    }

    // ------------------------------------------------------------------------------------ commissions

    static void tab(String... lines) {
        io.github.bogdanvelicu.kelpie.util.hypixel.PlayerListUtil.overrideTabLinesForTest(List.of(lines));
    }

    static void setblock(TestSingleplayerContext world, BlockPos p, String block) {
        world.getServer().runCommand("setblock " + p.getX() + " " + p.getY() + " " + p.getZ() + " minecraft:" + block);
    }

    static void namedMob(TestSingleplayerContext world, double x, double y, double z, String name) {
        var s = world.getServer();
        s.runCommand("summon minecraft:pig " + x + " " + y + " " + z + " {NoAI:1b}");
        s.runCommand("summon minecraft:armor_stand " + x + " " + (y + 1.0) + " " + z
                + " {Invisible:1b,Marker:1b,NoGravity:1b,CustomNameVisible:1b,CustomName:'" + name + "'}");
        world.getConnection().waitForClientboundPackets();
    }

    static ItemStack lored(net.minecraft.world.item.Item item, String name, String... lore) {
        ItemStack st = SolversGameTest.named(item, name);
        List<net.minecraft.network.chat.Component> l = new java.util.ArrayList<>();
        for (String x : lore) {
            l.add(net.minecraft.network.chat.Component.literal(x));
        }
        st.set(net.minecraft.core.component.DataComponents.LORE, new net.minecraft.world.item.component.ItemLore(l));
        return st;
    }

    private static void giveCommissionKit(TestSingleplayerContext world) {
        world.getServer().runOnServer(srv -> {
            var inv = SolversGameTest.player(srv).getInventory();
            inv.setItem(0, new ItemStack(Items.DIAMOND_PICKAXE));
            inv.setItem(1, SolversGameTest.lored(Items.IRON_SWORD, "Test Sword", "Damage: +50", "", "RARE SWORD"));
            inv.setItem(2, SolversGameTest.named(Items.FEATHER, "Royal Pigeon"));
        });
    }

    /** Waits for the macro to start claiming, then opens a Commissions menu whose slot 11 is claimable. */
    private static void claimMenu(ClientGameTestContext context, TestSingleplayerContext world,
                                  java.util.function.Supplier<Object> state, Object opening, Runnable onClaim) {
        check(waitFor(context, () -> state.get() == opening, 200), "never started claiming, state " + context.computeOnClient(mc -> state.get()));
        context.waitTicks(4);
        SolversGameTest.open(world, "Commissions", 3, c -> {
            c.setItem(11, lored(Items.WRITABLE_BOOK, "Commission #1", "Mithril Miner", "", "COMPLETED", "Click to claim rewards!"));
            c.setItem(12, lored(Items.WRITABLE_BOOK, "Commission #2", "Goblin Slayer", "", "20%"));
        }, (c, slot, button, input) -> {
            if (slot == 11) {
                c.setItem(11, lored(Items.WRITABLE_BOOK, "Commission #1", "Treasure Hoarder Puncher", "", "0%"));
                onClaim.run();
            }
        });
    }

    /**
     * Ore that regrows in the spot just broken (titanium replacing mithril on Hypixel) gets a fresh attack press: the
     * miner lets go of attack for a moment, then mines the new block too.
     */
    private static void regrowInPlace(ClientGameTestContext context, TestSingleplayerContext world) {
        int[] b = base(context);
        int x = b[0] + 90;
        int z = b[1];
        pad(context, world, x, z);
        BlockPos ore = new BlockPos(x + 2, FEET, z);
        setblock(world, ore, "gray_wool");
        world.getServer().runCommand("item replace entity @p weapon.mainhand with minecraft:shears[unbreakable={}]");
        tp(context, world, x + 0.5, FEET, z + 0.5, -90, 30);
        context.waitTicks(10);
        Module owner = new Module("Regrow Test Owner", io.github.bogdanvelicu.kelpie.module.Category.MISC, "gametest owner") {
        };
        context.runOnClient(mc -> owner.setEnabled(true));
        io.github.bogdanvelicu.kelpie.modules.common.BlockMiner miner = new io.github.bogdanvelicu.kelpie.modules.common.BlockMiner(owner)
                .targets(MiningBlocks.LOW_MITHRIL::matches, s -> 1);
        context.runOnClient(mc -> miner.start());
        boolean[] released = {false};
        boolean[] restarted = {false};
        boolean regrown = false;
        int startsAtRegrow = 0;
        for (int t = 0; t < 200; t++) {
            boolean mining = context.computeOnClient(mc -> miner.tick());
            context.waitTicks(1);
            int broken = miner.broken;
            if (broken == 1 && !regrown) {
                // the server puts new ore in the same spot straight away
                world.getServer().runCommand("setblock " + ore.getX() + " " + ore.getY() + " " + ore.getZ() + " gray_wool");
                regrown = true;
                startsAtRegrow = serverBreakStart(world);
            }
            if (regrown && broken == 1 && !context.computeOnClient(mc ->
                    io.github.bogdanvelicu.kelpie.util.input.InputManager.isHeldBy(owner, io.github.bogdanvelicu.kelpie.util.input.InputKey.ATTACK))) {
                released[0] = true;
            }
            // Holding attack after a release does not tell the server to start breaking again; only a click does
            // (Hypixel breaks blocks on its side and needs that start). The server notes the tick of every start.
            if (regrown && serverBreakStart(world) != startsAtRegrow) {
                restarted[0] = true;
            }
            if (broken >= 2 || (!mining && regrown && t > 150)) {
                break;
            }
        }
        context.runOnClient(mc -> {
            miner.stop();
            miner.close();
            owner.setEnabled(false);
        });
        // What the client sent: the fresh start on the regrown ore must not be aborted in the same tick (Hypixel then
        // never breaks it, though singleplayer still does from the client's own progress).
        String spot = ore.toShortString();
        java.util.List<String> sent = context.computeOnClient(mc -> io.github.bogdanvelicu.kelpie.util.client.MiningTrace.recentActions());
        // Once the first ore broke, breaking the regrown one starts once and is never aborted (a start, an abort and a
        // second start is the re-click undoing a start the game had already made).
        boolean startAborted = false;
        boolean firstBroke = false;
        for (String line : sent) {
            String[] a = line.split(" ", 3);
            if (!a[2].equals(spot)) {
                continue;
            }
            if (a[1].equals("STOP_DESTROY_BLOCK")) {
                firstBroke = true;
            } else if (firstBroke && a[1].equals("ABORT_DESTROY_BLOCK")) {
                startAborted = true;
            }
        }
        log("regrow: broken " + miner.broken + ", attack let go in between " + released[0] + ", breaking restarted "
                + restarted[0] + ", sent " + sent);
        check(!startAborted, "breaking the regrown ore was aborted and started again: " + sent);
        check(miner.broken >= 2, "the ore that regrew in the same spot was not mined (broken " + miner.broken + ")");
        check(released[0], "attack was not let go before the regrown ore");
        check(restarted[0], "breaking the regrown ore was never started afresh (the server would not break it)");
    }

    /**
     * A block whose crack does not grow (here: adventure mode, so the game never breaks it, like a Hypixel block the
     * server is not progressing) is let go once and clicked afresh, then skipped for another block.
     */
    private static void stalledBlock(ClientGameTestContext context, TestSingleplayerContext world) {
        int[] b = base(context);
        int x = b[0] + 100;
        int z = b[1];
        pad(context, world, x, z);
        BlockPos ore = new BlockPos(x + 2, FEET, z);
        setblock(world, ore, "gray_wool");
        tp(context, world, x + 0.5, FEET, z + 0.5, -90, 30);
        world.getServer().runCommand("gamemode adventure @p");
        context.waitTicks(10);
        Module owner = new Module("Stall Test Owner", io.github.bogdanvelicu.kelpie.module.Category.MISC, "gametest owner") {
        };
        context.runOnClient(mc -> owner.setEnabled(true));
        io.github.bogdanvelicu.kelpie.modules.common.BlockMiner miner = new io.github.bogdanvelicu.kelpie.modules.common.BlockMiner(owner)
                .targets(MiningBlocks.LOW_MITHRIL::matches, s -> 1);
        context.runOnClient(mc -> miner.start());
        boolean letGo = false;
        boolean heldBefore = false;
        int skippedAt = -1;
        for (int t = 0; t < 120; t++) {
            context.computeOnClient(mc -> miner.tick());
            context.waitTicks(1);
            boolean held = context.computeOnClient(mc ->
                    io.github.bogdanvelicu.kelpie.util.input.InputManager.isHeldBy(owner, io.github.bogdanvelicu.kelpie.util.input.InputKey.ATTACK));
            if (heldBefore && !held && skippedAt < 0 && t < 40) {
                letGo = true;
            }
            heldBefore |= held;
            if (context.computeOnClient(mc -> miner.target() == null) && skippedAt < 0 && t > 5) {
                skippedAt = t;
                break;
            }
        }
        context.runOnClient(mc -> {
            miner.stop();
            miner.close();
            owner.setEnabled(false);
        });
        world.getServer().runCommand("gamemode survival @p");
        log("stalled block: let go " + letGo + ", skipped after " + skippedAt + " ticks");
        check(letGo, "a block that was not breaking was not let go for a fresh click");
        check(skippedAt > 0 && skippedAt < 100, "a block that kept not breaking was not skipped (" + skippedAt + ")");
    }

    /** The server tick at which the player last started breaking a block (vanilla sets it on every start). */
    private static int serverBreakStart(TestSingleplayerContext world) {
        return world.getServer().computeOnServer(server -> {
            try {
                var mode = server.getPlayerList().getPlayers().get(0).gameMode;
                var field = net.minecraft.server.level.ServerPlayerGameMode.class.getDeclaredField("destroyProgressStart");
                field.setAccessible(true);
                return field.getInt(mode);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("cannot read the server's break start: " + e);
            }
        });
    }

    /** MiningHeat: fresh mining counts 1 per block, halves every two minutes, is local, and resets with the world. */
    private static void miningHeat(ClientGameTestContext context) {
        context.runOnClient(mc -> {
            var heat = io.github.bogdanvelicu.kelpie.modules.common.MiningHeat.class;
            long now = System.currentTimeMillis();
            io.github.bogdanvelicu.kelpie.modules.common.MiningHeat.clear();
            BlockPos a = new BlockPos(10, 70, 10);
            io.github.bogdanvelicu.kelpie.modules.common.MiningHeat.record(a, now);
            io.github.bogdanvelicu.kelpie.modules.common.MiningHeat.record(a.east(), now);
            io.github.bogdanvelicu.kelpie.modules.common.MiningHeat.record(a.north(), now - 120_000);
            double h = io.github.bogdanvelicu.kelpie.modules.common.MiningHeat.heat(10.5, 70.5, 10.5, 2.0, now);
            check(Math.abs(h - 2.5) < 0.01, "heat of two fresh + one two-minute-old block: " + h);
            check(io.github.bogdanvelicu.kelpie.modules.common.MiningHeat.heat(40.5, 70.5, 40.5, 4.0, now) == 0, "heat is local");
            check(io.github.bogdanvelicu.kelpie.modules.common.MiningHeat.heat(10.5, 70.5, 10.5, 2.0, now + 700_000) == 0,
                    "heat older than ten minutes is forgotten");
            io.github.bogdanvelicu.kelpie.modules.common.MiningHeat.clear();
            check(heat != null && io.github.bogdanvelicu.kelpie.modules.common.MiningHeat.size() == 0, "clear");
        });
    }

    /** Area commissions walk to and stay in their area; Pickobulus is thrown at a side cluster. */
    private static void commissionAreas(ClientGameTestContext context) {
        var kinds = java.util.Map.of(MiningBlocks.TITANIUM, 4);
        context.runOnClient(mc -> {
            HypixelUtil.simulateLocation("Dwarven Mines", "Dwarven Village");
            var t = io.github.bogdanvelicu.kelpie.modules.mining.commissions.DwarvenCommissionsMacro.areaTask(
                    "Upper Mines Titanium", kinds, null, "Upper Mines");
            check(t.spot() != null && t.spot().equals(new BlockPos(-130, 174, -50)), "Upper Mines task goes to " + t.spot());
            check(t.inArea(new BlockPos(-120, 170, -60)), "a block in the Upper Mines doesn't count");
            check(!t.inArea(new BlockPos(-25, 200, -120)), "the Village's decorative titanium counts for Upper Mines");
            var any = io.github.bogdanvelicu.kelpie.modules.mining.commissions.DwarvenCommissionsMacro.areaTask(
                    "Titanium Miner", kinds, null, null);
            // Sent from the Village to the nearest area, it keeps to that area.
            check(any.spot() != null && any.spot().equals(any.area()),
                    "Titanium Miner in the Village doesn't leave it for the nearest area: " + any.spot() + " / " + any.area());
            HypixelUtil.simulateLocation("Dwarven Mines", "Royal Mines");
            var here = io.github.bogdanvelicu.kelpie.modules.mining.commissions.DwarvenCommissionsMacro.areaTask(
                    "Titanium Miner", kinds, null, null);
            check(here.spot() == null && here.area() == null, "Titanium Miner in a mining area walks off: " + here.spot());
            HypixelUtil.simulateLocation(null, null);

            // Current target in front; a 5-block cluster 4 blocks to the side; a lone block right behind the target.
            BlockPos cur = new BlockPos(0, 64, 2);
            java.util.List<BlockPos> blocks = new java.util.ArrayList<>(java.util.List.of(cur, new BlockPos(0, 64, 3),
                    new BlockPos(4, 64, 1), new BlockPos(5, 64, 1), new BlockPos(4, 65, 1), new BlockPos(4, 64, 0),
                    new BlockPos(5, 65, 0)));
            BlockPos spot = io.github.bogdanvelicu.kelpie.modules.mining.commissions.CommissionMacroBase.pickobulusSpot(
                    blocks, cur, 4, b -> true);
            check(spot != null && spot.getX() >= 4, "Pickobulus not aimed at the side cluster: " + spot);
            check(io.github.bogdanvelicu.kelpie.modules.mining.commissions.CommissionMacroBase.pickobulusSpot(
                    blocks, cur, 6, b -> true) == null, "Pickobulus thrown at a cluster smaller than the minimum");
            check(io.github.bogdanvelicu.kelpie.modules.mining.commissions.CommissionMacroBase.pickobulusSpot(
                    blocks, cur, 4, b -> b.getX() < 4) == null, "Pickobulus aimed at a block it can't see");
        });
    }

    /** Titanium seen only from a ledge there is no way up to: it goes on mining here while it looks for a way, and after. */
    private static void titaniumNobodyGetsTo(ClientGameTestContext context, TestSingleplayerContext world) {
        int[] b = base(context);
        int bx = b[0] + 90;
        int bz = b[1] + 80;
        pad(context, world, bx, bz);
        world.getServer().runCommand("clear @p");
        var m = (io.github.bogdanvelicu.kelpie.modules.mining.commissions.DwarvenCommissionsMacro) SolversGameTest.module("Dwarven Commissions Macro");
        giveCommissionKit(world);
        context.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(1));
        setblock(world, new BlockPos(bx + 3, FEET + 8, bz), "polished_diorite");
        setblock(world, new BlockPos(bx + 3, FEET + 9, bz), "bedrock");
        setblock(world, new BlockPos(bx + 3, FEET + 8, bz + 1), "polished_diorite"); // one alone this far off is left
        for (int x = 5; x <= 6; x++) {
            setblock(world, new BlockPos(bx + x, FEET + 6, bz), "stone");
        }
        for (int[] at : new int[][] {{2, 0, 1}, {-2, 1, 1}, {0, 0, 3}, {-2, 0, -1}, {2, 1, -1}, {0, 1, -3}}) {
            setblock(world, new BlockPos(bx + at[0], FEET + at[1], bz + at[2]), "light_blue_wool");
        }
        tp(context, world, bx + 0.5, FEET, bz + 0.5, 0, 0);
        tab("Commissions:", " Titanium Miner: 5%", " Mithril Miner: 10%");
        int before = context.computeOnClient(mc -> m.blocksMined());
        enable(context, m, true);
        check(waitFor(context, () -> m.blocksMined() >= 4, 400), "stopped mining for titanium nobody gets to, mined "
                + context.computeOnClient(mc -> m.blocksMined()) + " (before " + before + "), " + context.computeOnClient(mc -> m.state()));
        check(waitFor(context, () -> io.github.bogdanvelicu.kelpie.util.client.DebugLog.recent(400).stream().anyMatch(l -> l.contains("no way to any of")), 200),
                "never looked for a way to the titanium");
        enable(context, m, false);
        context.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(1)); // a later test replaces what is in hand
        log("titanium nobody gets to ok");
    }

    private static void dwarvenCommissions(ClientGameTestContext context, TestSingleplayerContext world) {
        int[] b = base(context);
        int bx = b[0] + 90;
        int bz = b[1];
        var s = world.getServer();
        pad(context, world, bx, bz);
        s.runCommand("clear @p");
        var m = (io.github.bogdanvelicu.kelpie.modules.mining.commissions.DwarvenCommissionsMacro) SolversGameTest.module("Dwarven Commissions Macro");
        // Wrong island: refuses.
        context.runOnClient(mc -> HypixelUtil.simulateLocation("Hub", "Village"));
        enable(context, m, true);
        context.waitTicks(2);
        check(!context.computeOnClient(mc -> m.isEnabled()) && m.lastMessage.contains("only works in the Dwarven Mines"),
                "dwarven outside the mines: " + m.lastMessage);
        context.runOnClient(mc -> HypixelUtil.simulateLocation("Dwarven Mines", "Royal Mines"));
        giveCommissionKit(world);
        context.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(1)); // held at the start: what it hunts with

        // Mithril Miner: mines the mithril around (not the titanium); the raffle is reported unhandled.
        BlockPos[] ores = {new BlockPos(bx + 2, FEET, bz + 1), new BlockPos(bx - 2, FEET + 1, bz + 1), new BlockPos(bx, FEET, bz + 3)};
        BlockPos titanium = new BlockPos(bx + 3, FEET, bz - 2);
        setblock(world, ores[0], "light_blue_wool");
        setblock(world, ores[1], "prismarine");
        setblock(world, ores[2], "gray_wool");
        setblock(world, titanium, "polished_diorite");
        tp(context, world, bx + 0.5, FEET, bz + 0.5, 0, 0);
        tab("Commissions:", " Lucky Raffle: 0%", " Mithril Miner: 10%", " Goblin Slayer: 20%");
        enable(context, m, true);
        check(waitFor(context, () -> m.blocksMined() >= 3, 400), "dwarven mined " + context.computeOnClient(mc -> m.blocksMined())
                + " state " + context.computeOnClient(mc -> m.state()) + " " + m.lastMessage);
        context.takeScreenshot("mining_04_dwarven");
        check(m.currentCommission().equals("Mithril Miner"), "dwarven commission " + m.currentCommission());
        check(!air(context, titanium), "mithril commission mined titanium");

        // A mob that hits the player while they mine is hit back, though no commission is about it; then mining goes on.
        BlockPos more = new BlockPos(bx - 2, FEET, bz - 1);
        s.runCommand("difficulty easy"); // on peaceful nothing a mob does hurts
        s.runCommand("summon minecraft:pig " + (bx + 2.0) + " " + FEET + " " + (bz + 0.5) + " {NoAI:1b,Rotation:[90f,0f],Tags:[\"foe\"]}");
        s.runCommand("summon minecraft:armor_stand " + (bx + 2.0) + " " + (FEET + 2.1) + " " + (bz + 0.5)
                + " {Invisible:1b,Marker:1b,NoGravity:1b,CustomNameVisible:1b,Tags:[\"foe\"],CustomName:\"[Lv135] Star Sentry 10/10❤\"}");
        world.getConnection().waitForClientboundPackets();
        context.waitTicks(20);
        float full = foeHealth(context);
        check(full > 0, "no mob to hit back at");
        context.waitTicks(20);
        check(foeHealth(context) == full, "a mob that did nothing was hit");
        s.runCommand("damage @p 2 minecraft:mob_attack by @e[type=minecraft:pig,limit=1]");
        check(waitFor(context, () -> foeHealth() < full, 100), "the mob that hits the player was not hit back, state "
                + context.computeOnClient(mc -> m.state()) + " " + m.lastMessage);
        s.runCommand("kill @e[tag=foe]");
        s.runCommand("difficulty peaceful");
        int mined = context.computeOnClient(mc -> m.blocksMined());
        setblock(world, more, "light_blue_wool");
        check(waitFor(context, () -> m.blocksMined() > mined, 300), "did not go on mining after hitting back, state "
                + context.computeOnClient(mc -> m.state()));
        log("hit back ok");

        // As seen live: a player-model body (version-2 UUID) named "Goblin " under
        // a "[Lv23] Goblin 800/800❤" stand. A real player (version-4 UUID) under a Goblin tag is never hunted.
        var real = remotePlayer(context, "RealPlayer", java.util.UUID.randomUUID(), bx - 3.5, FEET, bz + 1.5);
        s.runCommand("summon minecraft:armor_stand " + (bx - 3.5) + " " + (FEET + 2.0) + " " + (bz + 1.5)
                + " {Invisible:1b,Marker:1b,NoGravity:1b,CustomNameVisible:1b,CustomName:\"[Lv23] Goblin 800/800❤\"}");
        var goblin = remotePlayer(context, "Goblin ", java.util.UUID.fromString("669e92ae-4266-22b9-a15b-fe1859e7bfe2"), bx + 4.5, FEET, bz + 4.5);
        s.runCommand("summon minecraft:armor_stand " + (bx + 4.5) + " " + (FEET + 2.0) + " " + (bz + 4.5)
                + " {Invisible:1b,Marker:1b,NoGravity:1b,CustomNameVisible:1b,CustomName:\"[Lv23] Goblin 800/800❤\"}");
        world.getConnection().waitForClientboundPackets();
        context.runOnClient(mc -> {
            check(goblin.getUUID().version() == 2 && io.github.bogdanvelicu.kelpie.util.game.EntityUtil.isMob(goblin),
                    "player-model goblin is not a mob (uuid v" + goblin.getUUID().version() + ")");
            check(!io.github.bogdanvelicu.kelpie.util.game.EntityUtil.isMob(real), "a real player counted as a mob");
        });
        // Done: claims through the Royal Pigeon menu, then goes on with Goblin Slayer: a goblin in sight comes before the
        // Treasure Hoarders, whose burrow is known but further away.
        tab("Commissions:", " Lucky Raffle: 0%", " Mithril Miner: DONE", " Goblin Slayer: 20%");
        claimMenu(context, world, () -> m.state(), io.github.bogdanvelicu.kelpie.modules.mining.commissions.CommissionMacroBase.State.CLAIMING,
                () -> tab("Commissions:", " Lucky Raffle: 0%", " Goblin Slayer: 20%", " Treasure Hoarder Puncher: 0%"));
        check(waitFor(context, () -> m.claimed() >= 1 && mcScreenClosed(), 100), "dwarven did not claim/close, claimed " + m.claimed());
        check(SolversGameTest.CLICKS.stream().anyMatch(c -> c[0] == 11) && SolversGameTest.CLICKS.stream().noneMatch(c -> c[0] == 12),
                "dwarven claim clicks");
        check(waitFor(context, () -> !m.currentCommission().equals("Mithril Miner"), 100)
                && m.currentCommission().equals("Goblin Slayer"), "goblin in sight, but went for " + m.currentCommission());
        check(waitFor(context, () -> m.hits >= 1, 300), "goblin slayer never hit, state " + context.computeOnClient(mc -> m.state())
                + " " + m.currentCommission() + " " + m.lastMessage);
        enable(context, m, false);
        check(context.computeOnClient(mc -> mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult h
                && h.getEntity() == goblin), "goblin slayer is not aiming at the goblin");
        s.runCommand("kill @e[type=minecraft:pig]");
        s.runCommand("kill @e[type=minecraft:armor_stand]");
        context.runOnClient(mc -> {
            goblin.discard();
            real.discard();
        });
        log("dwarven commissions ok");
    }

    /**
     * A Raffle (MiningEvents read from a faked sidebar) takes the Dwarven macro off its commission: it picks up the
     * Raffle Tickets lying on the pad (dropped name tags named "Raffle Ticket", as live), walks to the RAFFLE BOX's
     * jukebox with them and left-clicks it; "You registered …" counts them; when the event ends the macro reports and
     * goes back to its commissions.
     */
    private static void raffle(ClientGameTestContext context, TestSingleplayerContext world) {
        int[] b = base(context);
        int bx = b[0] + 90;
        int bz = b[1] + 40;
        var s = world.getServer();
        pad(context, world, bx, bz);
        s.runCommand("clear @p");
        giveCommissionKit(world);
        var m = (io.github.bogdanvelicu.kelpie.modules.mining.commissions.DwarvenCommissionsMacro) SolversGameTest.module("Dwarven Commissions Macro");
        context.runOnClient(mc -> HypixelUtil.simulateLocation("Dwarven Mines", "Royal Palace"));
        tab("Commissions:", " Lucky Raffle: 0%", " Mithril Miner: 10%");
        BlockPos jukebox = new BlockPos(bx + 8, FEET, bz);
        setblock(world, jukebox, "jukebox");
        setblock(world, jukebox.south(), "jukebox");
        s.runCommand("summon minecraft:armor_stand " + (bx + 8.5) + " " + (FEET + 1.0) + " " + (bz + 1.0)
                + " {Invisible:1b,Marker:1b,NoGravity:1b,CustomNameVisible:1b,CustomName:\"RAFFLE BOX\"}");
        double[][] at = {{bx - 5.5, bz + 3.5}, {bx - 7.5, bz - 4.5}, {bx + 2.5, bz - 6.5}};
        for (double[] a : at) {
            s.runCommand("summon minecraft:item " + a[0] + " " + (FEET + 0.2) + " " + a[1]
                    + " {PickupDelay:0s,Item:{id:\"minecraft:name_tag\",count:1,components:{\"minecraft:custom_name\":\"Raffle Ticket\"}}}");
        }
        tp(context, world, bx + 0.5, FEET, bz + 0.5, 0, 0);
        context.runOnClient(mc -> HypixelUtil.overrideSidebarForTest(List.of("SKYBLOCK", "Event: RAFFLE", "Zone: Royal Palace",
                "Find tickets on the", "ground and bring them", "to the raffle box")));
        check(waitFor(context, () -> io.github.bogdanvelicu.kelpie.util.hypixel.MiningEvents.current() != null, 60),
                "the tracker never saw the raffle");
        enable(context, m, true);
        check(waitFor(context, () -> raffleTickets() == 3, 600), "picked up " + context.computeOnClient(mc -> raffleTickets())
                + " of 3 raffle tickets; " + m.lastMessage);
        check(waitFor(context, () -> io.github.bogdanvelicu.kelpie.util.rotation.Raycast.isLookingAt(jukebox)
                || io.github.bogdanvelicu.kelpie.util.rotation.Raycast.isLookingAt(jukebox.south()), 400), "never aimed at the raffle box");
        context.takeScreenshot("mining_05_raffle_box");
        s.runCommand("clear @p minecraft:name_tag");
        s.runCommand("tellraw @a \"You registered 3 tickets in the raffle event!\"");
        context.waitTicks(10);
        context.runOnClient(mc -> HypixelUtil.overrideSidebarForTest(null));
        check(waitFor(context, () -> m.lastRaffleTickets == 3, 100), "raffle end: " + m.lastRaffleTickets + " " + m.lastMessage);
        check(waitFor(context, () -> m.state() != io.github.bogdanvelicu.kelpie.modules.mining.commissions.CommissionMacroBase.State.IDLE, 40),
                "macro did not go back to its commissions");
        enable(context, m, false);
        // The run left its outcome record: a raffle line, ended OK with the 3 tickets.
        io.github.bogdanvelicu.kelpie.util.feedback.Attempts.flush();
        java.nio.file.Path records = io.github.bogdanvelicu.kelpie.util.feedback.Attempts.file(
                io.github.bogdanvelicu.kelpie.util.feedback.Attempts.dir(), java.time.LocalDate.now());
        String raffleRecord;
        try {
            raffleRecord = java.nio.file.Files.readAllLines(records).stream()
                    .filter(l -> l.contains("\"kind\":\"raffle\"")).reduce((first, later) -> later).orElse("");
        } catch (java.io.IOException e) {
            raffleRecord = "unreadable: " + e;
        }
        check(raffleRecord.contains("\"outcome\":\"OK\"") && raffleRecord.contains("\"tickets\":3"),
                "raffle record: " + raffleRecord);
        s.runCommand("kill @e[type=minecraft:armor_stand]");
        s.runCommand("kill @e[type=minecraft:item]");
        log("raffle ok");
    }

    static int raffleTickets() {
        var p = net.minecraft.client.Minecraft.getInstance().player;
        int n = 0;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            var st = p.getInventory().getItem(i);
            if (st.getHoverName().getString().contains("Raffle Ticket")) {
                n += st.getCount();
            }
        }
        return n;
    }

    static boolean mcScreenClosed() {
        return !io.github.bogdanvelicu.kelpie.util.container.ContainerUtil.isOpen();
    }

    private static void commissionLauncher(ClientGameTestContext context) {
        context.runOnClient(mc -> HypixelUtil.simulateLocation("Dwarven Mines", "Royal Mines"));
        // No commissions, or those of the Glacite Tunnels: it says so and stays off.
        var launcher = (io.github.bogdanvelicu.kelpie.modules.mining.commissions.CommissionsMacro) SolversGameTest.module("Commissions Macro");
        context.runOnClient(mc -> tab("Area: Dwarven Mines"));
        enable(context, launcher, true);
        context.waitTicks(2);
        check(!context.computeOnClient(mc -> launcher.isEnabled()), "launcher ran without commissions");
        context.runOnClient(mc -> tab("Commissions:", " Tungsten Collector: 10%"));
        enable(context, launcher, true);
        context.waitTicks(3);
        Module dwarven = SolversGameTest.module("Dwarven Commissions Macro");
        check(!context.computeOnClient(mc -> launcher.isEnabled() || dwarven.isEnabled()), "launcher took a Glacite commission");
        // Glacite Walker Slayer is a Dwarven (Great Ice Wall) commission.
        context.runOnClient(mc -> {
            HypixelUtil.simulateLocation("Dwarven Mines", "Great Ice Wall");
            tab("Commissions:", " Glacite Walker Slayer: 0%", " Goblin Slayer: 0%");
        });
        enable(context, launcher, true);
        context.waitTicks(3);
        check(context.computeOnClient(mc -> dwarven.isEnabled()), "launcher did not start the Dwarven macro");
        enable(context, launcher, false);
        check(!context.computeOnClient(mc -> dwarven.isEnabled()), "launcher did not stop the Dwarven macro");
        check(io.github.bogdanvelicu.kelpie.modules.mining.commissions.CommissionsMacro.isEventCommission("Goblin Raid Slayer")
                && io.github.bogdanvelicu.kelpie.modules.mining.commissions.CommissionsMacro.isEventCommission("Lucky Raffle")
                && !io.github.bogdanvelicu.kelpie.modules.mining.commissions.CommissionsMacro.isEventCommission("Goblin Slayer"),
                "event commission classification");
        context.runOnClient(mc -> io.github.bogdanvelicu.kelpie.util.hypixel.PlayerListUtil.overrideTabLinesForTest(null));
        context.runOnClient(mc -> HypixelUtil.simulateLocation(null, null));
        log("commission launcher ok");
    }

    /** From a pocket in solid rock, through it by digging, over open ground onto the Nucleus' platform. */
    private static void nucleusRoute(ClientGameTestContext context, TestSingleplayerContext world) {
        var s = world.getServer();
        var m = (io.github.bogdanvelicu.kelpie.modules.mining.NucleusRoute) SolversGameTest.module("Nucleus Route");
        enable(context, m, true);
        context.waitTicks(2);
        check(!context.computeOnClient(mc -> m.isEnabled()) && m.lastMessage.contains("not in the Crystal Hollows"),
                "nucleus route elsewhere: " + m.lastMessage);
        s.runCommand("forceload add 520 500 590 530");
        s.runCommand(fill(530, 105, 505, 580, 105, 521, "minecraft:stone"));
        s.runCommand(fill(565, 106, 505, 580, 111, 521, "minecraft:stone"));
        s.runCommand(fill(573, 106, 513, 574, 107, 513, "minecraft:air"));
        s.runCommand("setblock 570 107 513 minecraft:coal_ore");
        tp(context, world, 574.5, 106, 513.5, 0, 0);
        s.runCommand("clear @p");
        giveTool(world);
        context.waitTicks(5);
        context.runOnClient(mc -> HypixelUtil.simulateLocation("Crystal Hollows", "Mithril Deposits"));
        enable(context, m, true);
        check(waitFor(context, () -> !m.isEnabled(), 900), "nucleus route still going: " + context.computeOnClient(mc ->
                mc.player.position() + " looking at " + mc.hitResult + " keys " + io.github.bogdanvelicu.kelpie.util.input.InputManager.heldSummary()));
        var at = context.computeOnClient(mc -> mc.player.position());
        check(m.lastMessage.contains("Here is the Crystal Nucleus") && at.x < 548.5 && at.y >= 105.9, "nucleus route: " + m.lastMessage + " at " + at);
        check(context.computeOnClient(mc -> io.github.bogdanvelicu.kelpie.util.input.InputManager.heldSummary().isEmpty()), "nucleus route left keys held");

        // Already there, and in the air when it starts: it says so as soon as the player has landed.
        tp(context, world, 540.8, 109.5, 512.2, 0, 0);
        enable(context, m, true);
        check(waitFor(context, () -> !m.isEnabled(), 100), "nucleus route in the Nucleus still going");
        check(m.lastMessage.contains("Here is the Crystal Nucleus"), "nucleus route in the Nucleus: " + m.lastMessage);

        // The floor in front goes while the walk is on its way, as with a drill that breaks what is around.
        s.runCommand(fill(565, 106, 505, 580, 111, 521, "minecraft:stone"));
        s.runCommand(fill(530, 103, 505, 580, 104, 521, "minecraft:bedrock"));
        s.runCommand(fill(573, 106, 513, 574, 107, 513, "minecraft:air"));
        tp(context, world, 574.5, 106, 513.5, 0, 0);
        enable(context, m, true);
        check(waitFor(context, () -> net.minecraft.client.Minecraft.getInstance().player.getX() < 572.8, 200), "nucleus route does not start again");
        s.runCommand(fill(568, 105, 511, 570, 105, 515, "minecraft:air"));
        check(waitFor(context, () -> !m.isEnabled(), 500), "nucleus route stuck over a gap: " + context.computeOnClient(mc ->
                mc.player.position() + " keys " + io.github.bogdanvelicu.kelpie.util.input.InputManager.heldSummary()));
        check(m.lastMessage.contains("Here is the Crystal Nucleus"), "nucleus route over a gap: " + m.lastMessage);

        // Nothing breaks (an empty drill, or a place where the server allows no digging): it says so and stops.
        s.runCommand(fill(565, 105, 505, 580, 111, 521, "minecraft:stone"));
        s.runCommand(fill(573, 106, 513, 574, 107, 513, "minecraft:air"));
        s.runCommand("gamemode adventure @p");
        tp(context, world, 574.5, 106, 513.5, 0, 0);
        enable(context, m, true);
        check(waitFor(context, () -> !m.isEnabled(), 1200), "nucleus route digs on at blocks that do not break");
        check(m.lastMessage.contains("does not break") || m.lastMessage.contains("no headway"), "nucleus route, nothing breaks: " + m.lastMessage);
        s.runCommand("gamemode survival @p");

        // The server puts back what the client broke, on every side: that is no headway either.
        int[][] walls = {{565, 105, 505, 572, 111, 521}, {575, 105, 505, 580, 111, 521}, {573, 105, 505, 574, 111, 512},
                {573, 105, 514, 574, 111, 521}, {573, 108, 513, 574, 111, 513}, {573, 105, 513, 574, 105, 513}};
        tp(context, world, 574.5, 106, 513.5, 0, 0);
        enable(context, m, true);
        for (int t = 0; t < 1200 && context.computeOnClient(mc -> m.isEnabled()); t += 2) {
            for (int[] w : walls) {
                s.runCommand(fill(w[0], w[1], w[2], w[3], w[4], w[5], "minecraft:stone"));
            }
            context.waitTicks(2);
        }
        check(!context.computeOnClient(mc -> m.isEnabled()), "nucleus route digs on at blocks that come back");
        check(m.lastMessage.contains("Can't get you"), "nucleus route, blocks come back: " + m.lastMessage);
        enable(context, m, false);

        // Jump Boost ends in front of a ledge that needs it; there are stairs further off.
        s.runCommand(fill(530, 105, 505, 580, 105, 521, "minecraft:stone"));
        s.runCommand(fill(552, 106, 505, 580, 111, 521, "minecraft:air"));
        s.runCommand(fill(552, 106, 505, 560, 108, 521, "minecraft:bedrock"));
        s.runCommand("setblock 562 106 505 minecraft:bedrock");
        s.runCommand(fill(561, 106, 505, 561, 107, 505, "minecraft:bedrock"));
        tp(context, world, 577.5, 106, 513.5, 0, 0);
        s.runCommand("effect give @p minecraft:jump_boost 600 5 true");
        world.getConnection().waitForClientboundPackets();
        context.waitTicks(3);
        enable(context, m, true);
        check(waitFor(context, () -> net.minecraft.client.Minecraft.getInstance().player.getX() < 574, 200), "nucleus route does not start with a boost");
        s.runCommand("effect clear @p minecraft:jump_boost");
        check(waitFor(context, () -> !m.isEnabled(), 500), "nucleus route stuck without its boost: " + context.computeOnClient(mc ->
                mc.player.position() + " keys " + io.github.bogdanvelicu.kelpie.util.input.InputManager.heldSummary()));
        check(m.lastMessage.contains("Here is the Crystal Nucleus"), "nucleus route without its boost: " + m.lastMessage);

        // Open ground all the way with an Aspect of the Void on the hotbar: it teleports. In the Jungle Temple, where
        // abilities do nothing, the same way is walked.
        s.runCommand(fill(530, 105, 505, 580, 105, 521, "minecraft:stone"));
        s.runCommand(fill(530, 106, 505, 580, 111, 521, "minecraft:air"));
        s.runOnServer(srv -> SolversGameTest.player(srv).getInventory().setItem(5, MinesGameTest.aotv()));
        for (String zone : new String[] {"Mithril Deposits", "Jungle Temple"}) {
            MinesGameTest.simulateAotv(true);
            context.runOnClient(mc -> HypixelUtil.simulateLocation("Crystal Hollows", zone));
            tp(context, world, 577.5, 106, 513.5, 90, 0);
            context.waitTicks(3);
            enable(context, m, true);
            long t0 = System.nanoTime();
            check(waitFor(context, () -> !m.isEnabled(), 600), "nucleus route by AOTV still going in " + zone);
            int hops = MinesGameTest.teleports;
            MinesGameTest.simulateAotv(false);
            log("nucleus route in " + zone + ": " + hops + " teleports, " + (System.nanoTime() - t0) / 1_000_000 + " ms, " + m.lastMessage);
            check(m.lastMessage.contains("Here is the Crystal Nucleus"), "nucleus route by AOTV in " + zone + ": " + m.lastMessage);
            check(zone.equals("Jungle Temple") ? hops == 0 : hops > 0, hops + " teleports in " + zone);
        }
        context.runOnClient(mc -> HypixelUtil.simulateLocation(null, null));
        s.runCommand("clear @p");
        s.runCommand("forceload remove 520 500 590 530");
        log("nucleus route ok");
    }

    /** A treasure chest as the Crystal Hollows play it: particles at each spot, a sound per lock, then the chest goes. */
    private static void chestSolver(ClientGameTestContext context, TestSingleplayerContext world) {
        int[] b = base(context);
        int bx = b[0] + 40;
        int bz = b[1];
        var s = world.getServer();
        var m = (io.github.bogdanvelicu.kelpie.modules.mining.ChestSolver) SolversGameTest.module("Chest Solver");
        pad(context, world, bx, bz);
        tp(context, world, bx + 0.5, FEET, bz + 0.5, 180, 0);
        sidebar(world, "Mithril ", "Deposits");
        context.runOnClient(mc -> HypixelUtil.simulateLocation("Crystal Hollows", "Mithril Deposits"));
        enable(context, m, true);
        BlockPos chest = new BlockPos(bx, FEET, bz + 4);
        setblock(world, chest, "chest[facing=south]");
        world.getConnection().waitForClientboundPackets();
        context.waitTicks(3);
        check(context.computeOnClient(mc -> io.github.bogdanvelicu.kelpie.util.hypixel.TreasureChests.all().isEmpty()),
                "a chest nobody announced was taken for a treasure chest");
        s.runCommand("tellraw @p \"You uncovered a treasure chest!\"");
        world.getConnection().waitForClientboundPackets();
        context.waitTicks(3);
        check(context.computeOnClient(mc -> io.github.bogdanvelicu.kelpie.util.hypixel.TreasureChests.all().size()) == 1,
                "the uncovered chest was not noticed");
        // The lock is on the far side, then on the near one, then on the far one again: around the chest and back twice.
        double[][] spots = {{0.3, 0.5, 1.05}, {0.7, 0.25, -0.05}, {0.5, 0.6, 1.05}};
        for (int i = 0; i < spots.length; i++) {
            var spot = new net.minecraft.world.phys.Vec3(chest.getX() + spots[i][0], chest.getY() + spots[i][1], chest.getZ() + spots[i][2]);
            int side = spots[i][2] > 0.5 ? 1 : -1;
            boolean aimed = false;
            for (int t = 0; t < 60 && !aimed; t++) {
                s.runOnServer(srv -> srv.overworld().sendParticles(net.minecraft.core.particles.ParticleTypes.CRIT,
                        spot.x, spot.y, spot.z, 1, 0, 0, 0, 0));
                world.getConnection().waitForClientboundPackets();
                context.waitTicks(4);
                aimed = context.computeOnClient(mc -> {
                    var eye = mc.player.getEyePosition();
                    double off = Math.toDegrees(Math.acos(Math.min(1, mc.player.getViewVector(1f).dot(spot.subtract(eye).normalize()))));
                    return off < 2 && (eye.z - spot.z) * side > 0 && eye.distanceTo(spot) <= 4;
                });
            }
            int lock = i;
            check(aimed, "lock " + (i + 1) + " not looked at: " + context.computeOnClient(mc -> mc.player.position() + " yaw "
                    + mc.player.getYRot() + " walking " + m.picker().walking() + " spot " + spot));
            s.runOnServer(srv -> srv.overworld().playSound(null, SolversGameTest.player(srv).blockPosition(),
                    net.minecraft.sounds.SoundEvents.EXPERIENCE_ORB_PICKUP, net.minecraft.sounds.SoundSource.PLAYERS, 1f, 1f));
            world.getConnection().waitForClientboundPackets();
            context.waitTicks(3);
            check(context.computeOnClient(mc -> io.github.bogdanvelicu.kelpie.util.hypixel.TreasureChests.all().getFirst().picked()) == lock + 1,
                    "lock " + (i + 1) + " was not counted");
        }
        setblock(world, chest, "air");
        world.getConnection().waitForClientboundPackets();
        context.waitTicks(3);
        check(context.computeOnClient(mc -> m.picker().chest() == null && !io.github.bogdanvelicu.kelpie.util.rotation.RotationManager.isBusy()), "the solver kept the camera after the chest opened");

        // Two chests: the lock of the nearer one is walled in, so the other one gets its turn.
        BlockPos hidden = new BlockPos(bx, FEET, bz - 3);
        BlockPos open = new BlockPos(bx + 6, FEET, bz);
        tp(context, world, bx + 0.5, FEET, bz + 0.5, 180, 0);
        setblock(world, hidden.north(), "stone");
        for (BlockPos c : new BlockPos[] {hidden, open}) {
            setblock(world, c, "chest[facing=south]");
            s.runCommand("tellraw @p \"You uncovered a treasure chest!\"");
            world.getConnection().waitForClientboundPackets();
            context.waitTicks(3);
        }
        check(context.computeOnClient(mc -> m.picker().chest() != null && m.picker().chest().pos.equals(hidden)), "the nearer chest is not first");
        boolean turned = false;
        for (int t = 0; t < 60 && !turned; t++) {
            s.runOnServer(srv -> {
                var crit = net.minecraft.core.particles.ParticleTypes.CRIT;
                srv.overworld().sendParticles(crit, hidden.getX() + 0.5, hidden.getY() + 0.5, hidden.getZ() - 0.05, 1, 0, 0, 0, 0);
                srv.overworld().sendParticles(crit, open.getX() - 0.05, open.getY() + 0.5, open.getZ() + 0.5, 1, 0, 0, 0, 0);
            });
            world.getConnection().waitForClientboundPackets();
            context.waitTicks(4);
            turned = context.computeOnClient(mc -> m.picker().chest() != null && m.picker().chest().pos.equals(open)
                    && mc.player.getEyePosition().distanceTo(net.minecraft.world.phys.Vec3.atCenterOf(open)) < 5);
        }
        check(turned, "a walled-in chest keeps the solver from the other one");
        setblock(world, hidden, "air");
        setblock(world, hidden.north(), "air");
        setblock(world, open, "air");
        world.getConnection().waitForClientboundPackets();
        context.waitTicks(3);
        enable(context, m, false);
        context.runOnClient(mc -> HypixelUtil.simulateLocation(null, null));
        log("chest solver ok");
    }

    private static int nextClientId = 900_000;

    /** Adds a client-only {@link net.minecraft.client.player.RemotePlayer} (Hypixel NPCs are remote players). */
    static net.minecraft.client.player.RemotePlayer remotePlayer(ClientGameTestContext context, String name,
                                                                java.util.UUID uuid, double x, double y, double z) {
        return context.computeOnClient(mc -> {
            var rp = new net.minecraft.client.player.RemotePlayer(mc.level, new com.mojang.authlib.GameProfile(uuid, name));
            rp.setId(nextClientId++);
            rp.snapTo(x, y, z, 180f, 0f);
            mc.level.addEntity(rp);
            return rp;
        });
    }

    static String clicks() {
        StringBuilder b = new StringBuilder();
        for (int[] c : SolversGameTest.CLICKS) {
            b.append(c[0]).append(' ');
        }
        return b.toString();
    }

    // ------------------------------------------------------------------------------------ helpers

    static void placeMithril(TestSingleplayerContext world, BlockPos low, BlockPos high, BlockPos med) {
        var s = world.getServer();
        s.runCommand("setblock " + low.getX() + " " + low.getY() + " " + low.getZ() + " minecraft:gray_wool");
        s.runCommand("setblock " + high.getX() + " " + high.getY() + " " + high.getZ() + " minecraft:light_blue_wool");
        s.runCommand("setblock " + med.getX() + " " + med.getY() + " " + med.getZ() + " minecraft:prismarine");
        world.getConnection().waitForClientboundPackets();
    }

    static void customTargets(MiningMacro m, List<String> ids) {
        ((StringListSetting) SolversGameTest.setting(m, "Custom Targets")).set(new java.util.ArrayList<>(ids));
    }

    /**
     * With Movement on, a waypoint's whole vein is mined, also what is out of reach, before the next waypoint. The first
     * waypoint hangs in the air beside a block, as saved when standing on its edge. Crouched while mining, upright on
     * the way.
     */
    private static void wholeVein(ClientGameTestContext context, TestSingleplayerContext world, MiningMacro m, int bx, int bz) {
        var s = world.getServer();
        s.runCommand("setblock " + (bx - 8) + " " + (FEET + 1) + " " + (bz - 6) + " minecraft:stone");
        BlockPos edge = new BlockPos(bx - 7, FEET + 2, bz - 6);
        BlockPos w2 = new BlockPos(bx + 6, FEET, bz + 6);
        s.runCommand(fill(bx - 6, FEET + 1, bz - 8, bx + 6, FEET + 2, bz - 8, "minecraft:packed_ice"));
        BlockPos last = w2.offset(1, 1, 1);
        s.runCommand("setblock " + last.getX() + " " + last.getY() + " " + last.getZ() + " minecraft:packed_ice");
        context.runOnClient(mc -> MiningMacro.addRouteForTest("Vein", List.of(edge, w2), List.of()));
        routeName(m, "Route Name", "Vein");
        SolversGameTest.set(m, "Route Mode", true);
        SolversGameTest.set(m, "Movement", true);
        SolversGameTest.set(m, "Sneak While Mining", true);
        tp(context, world, bx - 7.5, FEET + 2, bz - 5.5, 0, 0);
        enable(context, m, true);
        boolean crouched = false;
        boolean crouchedWalking = false;
        for (int i = 0; i < 1500 && !air(context, last); i++) {
            context.waitTicks(1);
            int now = context.computeOnClient(mc -> !mc.player.isShiftKeyDown() || !mc.options.keyShift.isDown() ? 0
                    : m.state() == MiningMacro.State.MINING ? 1
                    : m.state() == MiningMacro.State.MOVING && mc.options.keyUp.isDown() ? 2 : 0);
            crouched |= now == 1;
            crouchedWalking |= now == 2;
        }
        List<BlockPos> order = context.computeOnClient(mc -> List.copyOf(m.brokenLog));
        enable(context, m, false);
        check(order.size() == 27 && order.getLast().equals(last), "vein: " + order.size() + " of 27 mined, the last "
                + (order.isEmpty() ? null : order.getLast()) + ", " + m.lastMessage());
        check(crouched, "vein: never crouched while mining");
        check(!crouchedWalking, "vein: crouched on the way to more ore");
        SolversGameTest.set(m, "Sneak While Mining", false);
        SolversGameTest.set(m, "Movement", false);
        SolversGameTest.set(m, "Route Mode", false);
        s.runCommand("setblock " + (bx - 8) + " " + (FEET + 1) + " " + (bz - 6) + " minecraft:air");
        log("whole vein ok");
    }

    /** Building a route with the commands: every change is on disk at once, and cancel puts back what was there. */
    private static void routeCommands(ClientGameTestContext context, TestSingleplayerContext world, int bx, int bz) {
        BlockPos a = new BlockPos(bx, FEET, bz);
        BlockPos b = a.offset(3, 0, 0);
        context.runOnClient(mc -> io.github.bogdanvelicu.kelpie.modules.common.MiningRoutes.memoryOnlyForTest = false); // real files
        routes(context, ""); // on its own it explains itself instead of being an unknown command
        routes(context, " new Built");
        tp(context, world, a.getX() + 0.5, FEET, a.getZ() + 0.5, 0, 0);
        routes(context, " add");
        tp(context, world, b.getX() + 0.5, FEET, b.getZ() + 0.5, 0, 0);
        routes(context, " add");
        // No save. Starting another route and reading the files again must not lose this one.
        routes(context, " new Other");
        routes(context, " reload");
        check(List.of(a, b).equals(waypoints(context, "Built")), "commands: route on disk is " + waypoints(context, "Built"));
        check(waypoints(context, "Other") == null, "commands: a route without waypoints was written");
        // Cancel: the route as it was when it was opened.
        routes(context, " edit Built");
        routes(context, " remove 1");
        routes(context, " reload");
        check(List.of(b).equals(waypoints(context, "Built")), "commands: after remove " + waypoints(context, "Built"));
        routes(context, " cancel");
        routes(context, " reload");
        check(List.of(a, b).equals(waypoints(context, "Built")), "commands: after cancel " + waypoints(context, "Built"));
        // Delete, and cancel of a route that is new.
        routes(context, " delete Built");
        routes(context, " new Built");
        routes(context, " add");
        routes(context, " cancel");
        routes(context, " reload");
        check(waypoints(context, "Built") == null, "commands: the route is still there after delete and cancel");
        log("route commands ok");
    }

    private static void routes(ClientGameTestContext context, String rest) {
        context.runOnClient(mc -> mc.player.connection.sendCommand("kelpie routes" + rest));
        context.waitTicks(1);
    }

    private static List<BlockPos> waypoints(ClientGameTestContext context, String name) {
        return context.computeOnClient(mc -> {
            var r = io.github.bogdanvelicu.kelpie.modules.common.MiningRoutes.get(name);
            return r == null ? null : r.waypoints();
        });
    }

    static void routeName(Module m, String setting, String name) {
        ((StringListSetting) SolversGameTest.setting(m, setting)).set(new java.util.ArrayList<>(List.of(name)));
    }

    static void giveTool(TestSingleplayerContext world) {
        world.getServer().runOnServer(srv -> SolversGameTest.player(srv).getInventory().setItem(0,
                new ItemStack(Items.DIAMOND_PICKAXE)));
    }

    /** One sidebar line: team prefix + score holder (holders cannot contain spaces). */
    static void sidebar(TestSingleplayerContext world, String prefix, String holder) {
        var s = world.getServer();
        s.runCommand("scoreboard objectives add mine dummy");
        s.runCommand("scoreboard objectives setdisplay sidebar mine");
        s.runCommand("team add mn1");
        s.runCommand("team modify mn1 prefix \"" + prefix + "\"");
        s.runCommand("team join mn1 " + holder);
        s.runCommand("scoreboard players set " + holder + " mine 1");
        world.getConnection().waitForClientboundPackets();
    }

    static void pad(ClientGameTestContext context, TestSingleplayerContext world, int bx, int bz) {
        var s = world.getServer();
        s.runCommand("forceload add " + (bx - 12) + " " + (bz - 12) + " " + (bx + 12) + " " + (bz + 12));
        s.runCommand(fill(bx - 12, FLOOR, bz - 12, bx + 12, FLOOR, bz + 12, "minecraft:stone"));
        s.runCommand(fill(bx - 12, FEET, bz - 12, bx + 12, FEET + 5, bz + 12, "minecraft:air"));
        world.getConnection().waitForClientboundPackets();
    }

    static boolean waitFor(ClientGameTestContext context, BooleanSupplier cond, int ticks) {
        for (int i = 0; i < ticks / 5; i++) {
            if (context.computeOnClient(mc -> cond.getAsBoolean())) {
                return true;
            }
            context.waitTicks(5);
        }
        return context.computeOnClient(mc -> cond.getAsBoolean());
    }

    static boolean air(ClientGameTestContext context, BlockPos p) {
        return context.computeOnClient(mc -> isAirNow(p));
    }

    static boolean isAirNow(BlockPos p) {
        var mc = net.minecraft.client.Minecraft.getInstance();
        return mc.level.getBlockState(p).isAir();
    }

    static int[] base(ClientGameTestContext context) {
        return context.computeOnClient(mc -> new int[] {mc.player.getBlockX(), mc.player.getBlockZ()});
    }

    static void tp(ClientGameTestContext context, TestSingleplayerContext world, double x, double y, double z,
                   float yaw, float pitch) {
        world.getServer().runCommand("tp @p " + x + " " + y + " " + z + " " + yaw + " " + pitch);
        world.getConnection().waitForClientboundPackets();
        context.waitTicks(10);
        world.getConnection().waitForChunksRender();
    }

    static String fill(int x1, int y1, int z1, int x2, int y2, int z2, String block) {
        return "fill " + x1 + " " + y1 + " " + z1 + " " + x2 + " " + y2 + " " + z2 + " " + block;
    }

    static void enable(ClientGameTestContext context, Module m, boolean on) {
        context.runOnClient(mc -> m.setEnabled(on));
    }

    static void check(boolean ok, String message) {
        if (!ok) {
            throw new AssertionError(message);
        }
    }

    static void log(String s) {
        System.out.println("[mining-gametest] " + s);
    }
}
