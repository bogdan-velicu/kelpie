package io.github.bogdanvelicu.kelpie.gametest;

import io.github.bogdanvelicu.kelpie.module.ModuleManager;
import io.github.bogdanvelicu.kelpie.modules.slayer.VoidgloomMacro;
import io.github.bogdanvelicu.kelpie.setting.BooleanSetting;
import io.github.bogdanvelicu.kelpie.util.client.DebugLog;
import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;
import io.github.bogdanvelicu.kelpie.util.input.InputManager;
import io.github.bogdanvelicu.kelpie.util.path.Transmission;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationManager;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * The Voidgloom Macro against a staged tier IV boss on a stone platform: an enderman with its tag and "Spawned by" stands,
 * a scripted hit shield and health, beacons that are held, thrown and go off, turning beams, heads, and another player's
 * boss in the middle of it all. The server side keeps count. What Hypixel's own entities look like is assumed.
 */
public class SlayerGameTest implements FabricClientGameTest {
    private static final int FLOOR = 149;
    private static final int FEET = FLOOR + 1;
    private static final int RADIUS = 24;
    private static final double[] LASERS = {5 / 6.0, 0.5, 1 / 6.0};
    private static final double[] SHIELDS = {1, 2 / 3.0, 1 / 3.0};
    private static final String STAND = "Invisible:1b,NoGravity:1b,Marker:1b,CustomNameVisible:1b";
    /** What each hit takes: a minute of hitting in all. */
    private static final double HIT = 1 / 420.0;
    private static final int FUSE = 100;
    /** Looks that made a head go in a recorded fight were 1.0 to 1.4 blocks above its feet; looks at its feet did not. */
    private static final double HEAD = 1.2;

    private ClientGameTestContext context;
    private TestServerContext server;
    private VoidgloomMacro macro;
    private String self;

    // Server side.
    private static volatile Stage stage;
    private static final Map<String, Integer> USES = new HashMap<>();
    private static volatile boolean orbTooSoon;
    private static volatile int foreignHits;
    private static volatile int farmed;
    /** Hits on the own miniboss, and on the boss without its shield: all, and those made sneaking. */
    private static volatile int toughHits;
    private static volatile int sneakHits;
    private static volatile boolean etherwarped;
    /** The own miniboss that teleports: hits it took, where it goes next, hits on the mobs around it meanwhile. */
    private static volatile int miniHits;
    private static volatile int decoyHits;
    private static final int[][] MINI_SPOTS = {{-10, -8}, {9, 7}, {-8, 9}, {10, -9}};

    /** The scripted boss. */
    private static final class Stage {
        final Random random = new Random(7);
        long t;
        double health = 1;
        int shield = 100;
        int shields = 1;
        int lasers;
        long sat = -1;
        long held = -1;
        long nextBeacon;
        long nextHead;
        Vec3 pos;
        Vec3 thrownTo;
        long thrown = -1;
        final Map<BlockPos, Long> placed = new HashMap<>();
        final Map<Integer, int[]> heads = new HashMap<>();
        int hits;
        int beacons;
        int exploded;
        int removed;
        int beamTicks;
        int headsMade;
        int headsGone;
        int longestHead;
        String wrong = "";
        /** The camera with the bow in hand: how much its turning changes from tick to tick, and how often it turns back. */
        float yawBefore = Float.NaN;
        float turnBefore = Float.NaN;
        final List<Float> turnChanges = new ArrayList<>();
        int turnsBack;

        void turning(ServerPlayer p) {
            if (shield <= 0 || !id(p.getMainHandItem()).equals("JUJU_SHORTBOW")) {
                yawBefore = turnBefore = Float.NaN;
                return;
            }
            float turn = net.minecraft.util.Mth.wrapDegrees(p.getYRot() - yawBefore);
            if (!Float.isNaN(turnBefore) && !Float.isNaN(turn)) {
                turnChanges.add(Math.abs(turn - turnBefore));
                turnsBack += turn * turnBefore < 0 && Math.min(Math.abs(turn), Math.abs(turnBefore)) > 0.5 ? 1 : 0;
            }
            turnBefore = turn;
            yawBefore = p.getYRot();
        }

        String turned() {
            List<Float> s = turnChanges.stream().sorted().toList();
            return s.isEmpty() ? "never" : String.format(Locale.ROOT, "turning changes by %.2f degrees a tick, %.2f at the 90th percentile, turns back in %.1f%% of %d ticks",
                    s.get(s.size() / 2), s.get(s.size() * 9 / 10), 100.0 * turnsBack / s.size(), s.size());
        }
        /** Hits the Enderman that comes after the player still takes, and when it was dead. */
        int attacker = 8;
        long attackerDied = -1;
        /** Of the hit phases after that: ticks, and those within 6 blocks of the boss. */
        int hitTicks;
        int close;
        int criesInHitPhase;
        /** What healing takes, as on Hypixel: it comes back by a twentieth of the most there can be each second. */
        double vitality = MOST_VITALITY;
        long wandUntil;
        int refused;
        /** Times Shift was pressed, and how often for less than a quarter of a second. */
        int sneaks;
        int shortSneaks;
        long sneakSince = -1;
    }

    private static final int MOST_VITALITY = 125;
    /** Guardians of another player's boss. */
    private static final int OTHERS = 4;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (Suites.skip("slayer")) {
            return;
        }
        this.context = context;
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (level.isClientSide()) {
                return InteractionResult.PASS;
            }
            if (entity.entityTags().contains("mini") || entity.entityTags().contains("own") && stage != null && stage.shield == 0 && stage.sat < 0) {
                toughHits++;
                sneakHits += player.isShiftKeyDown() ? 1 : 0;
            }
            if (entity.entityTags().contains("own")) {
                struck(1);
                return InteractionResult.FAIL;
            }
            if (entity.entityTags().contains("foreign")) {
                foreignHits++;
                System.out.printf("[gametest] slayer: hit somebody else's %s, %.1f off, own boss %s, holding %s%n", entity.entityTags(),
                        entity.distanceTo(player), stage == null ? "not there" : String.format(Locale.ROOT, "%.1f from it", stage.pos.distanceTo(entity.position())),
                        id(player.getMainHandItem()));
            }
            if (entity.entityTags().contains("idle")) {
                idleHits++;
                return InteractionResult.FAIL;
            }
            if (entity.entityTags().contains("attacker") && stage != null) {
                if (--stage.attacker == 0) {
                    stage.attackerDied = stage.t;
                    tagged((ServerLevel) level, "attacker").forEach(Entity::discard);
                    tagged((ServerLevel) level, "attacker_line").forEach(Entity::discard);
                }
                return InteractionResult.FAIL;
            }
            if (entity.entityTags().contains("mini")) {
                miniHits++;
                if (miniHits % 3 == 0 && miniHits / 3 <= MINI_SPOTS.length) {
                    int[] to = MINI_SPOTS[miniHits / 3 - 1];
                    entity.setPos(to[0] + 0.5, FEET, to[1] + 0.5);
                } else if (miniHits > 3 * MINI_SPOTS.length + 2) {
                    tagged((ServerLevel) level, "mini").forEach(Entity::discard);
                    tagged((ServerLevel) level, "mini_line").forEach(Entity::discard);
                }
                return InteractionResult.FAIL;
            }
            if (entity.entityTags().contains("decoy")) {
                decoyHits += miniHits > 0 ? 1 : 0;
                return InteractionResult.FAIL;
            }
            farmed += entity.entityTags().contains("farmed") ? 1 : 0;
            return InteractionResult.PASS;
        });
        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (player instanceof ServerPlayer p && stage != null) {
                use(p, id(p.getMainHandItem()));
            }
            return InteractionResult.PASS;
        });
        net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback.EVENT.register((dispatcher, access, where) -> dispatcher.register(
                net.minecraft.commands.Commands.literal("call").then(net.minecraft.commands.Commands.literal("slayer").executes(c -> ++rung))));
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            server = world.getServer();
            for (String c : List.of("difficulty easy", "gamemode survival @p", "time set midnight", "gamerule minecraft:spawn_mobs false",
                    "effect give @p minecraft:resistance infinite 255 true", "effect give @p minecraft:saturation infinite 1 true",
                    "effect give @p minecraft:jump_boost infinite 5 true", "attribute @p minecraft:movement_speed base set 0.3",
                    "fill -" + RADIUS + " " + FEET + " -" + RADIUS + " " + RADIUS + " " + (FEET + 8) + " " + RADIUS + " minecraft:air",
                    "fill -" + RADIUS + " " + FLOOR + " -" + RADIUS + " " + RADIUS + " " + FLOOR + " " + RADIUS + " minecraft:stone",
                    "tp @p 0.5 " + FEET + " 0.5 0 0")) {
                server.runCommand(c);
            }
            hotbar();
            context.waitTicks(20);
            macro = context.computeOnClient(mc -> ModuleManager.get(VoidgloomMacro.class));
            self = server.computeOnServer(s -> s.getPlayerList().getPlayers().getFirst().getGameProfile().name());
            quest();
        } finally {
            stage = null;
            context.runOnClient(mc -> {
                HypixelUtil.overrideSidebarForTest(null);
                HypixelUtil.simulateLocation(null, null);
                if (macro != null) {
                    macro.setEnabled(false);
                }
            });
        }
        System.out.println("[gametest] slayer PASS");
    }

    private void quest() {
        // Without a quest it does not start, unless it may start one.
        context.runOnClient(mc -> {
            startQuests().set(false);
            HypixelUtil.simulateLocation("The End", "Void Sepulture");
            HypixelUtil.overrideSidebarForTest(List.of("Void Sepulture"));
            macro.setEnabled(true);
        });
        check(!context.computeOnClient(mc -> macro.isEnabled()), "started without a quest");
        phone();

        context.runOnClient(mc -> {
            HypixelUtil.overrideSidebarForTest(List.of("Slayer Quest", "Voidgloom Seraph IV", "(0/22,000) Combat"));
            macro.setEnabled(true);
        });
        // Another player's boss and miniboss stand among the mobs.
        bossEntities("foreign", "Voidgloom Seraph IV 20 Hits", "SomebodyElse", 5, 5);
        bossEntities("foreign", "[Lv448] Voidling Radical 15M/15M❤", "SomebodyElse", -4, 2);
        mob(8, 0);
        summon("armor_stand", 8.4, 3.0, 0.3, STAND + ",Tags:[\"passing\"],CustomName:\"Spawned by: SomebodyElse\"");
        summon("armor_stand", 8.4, 3.3, 0.3, STAND + ",Tags:[\"passing\"],CustomName:\"Voidgloom Seraph IV 20 Hits\"");
        mob(-9, 6);
        waitUntil(900, () -> farmedDead() == 2);
        check(farmedDead() == 2, "farming: " + farmedDead() + " of 2 killed; " + state());

        miniboss();

        check(sneakHits > toughHits / 2, "the miniboss: " + sneakHits + " of " + toughHits + " hits sneaking");
        toughHits = 0;
        sneakHits = 0;
        fight(1);
        System.out.println("[gametest] slayer: " + sneakHits + " of " + toughHits + " hits without its shield were made sneaking");
        check(sneakHits > toughHits / 2, "the boss: " + sneakHits + " of " + toughHits + " hits sneaking");
        check(!etherwarped, "teleported while sneaking");
        chat("§a§lSLAYER QUEST COMPLETE!");
        chat("§5§lSLAYER QUEST STARTED!");
        chat("§5§l» §7Slay §c22,000 Combat XP §7worth of Endermen§7.");
        context.waitTicks(10);
        check(context.computeOnClient(mc -> macro.done()) == 1, "the quest done was not counted; " + state());
        mob(6, -6);
        waitUntil(900, () -> farmedDead() == 3);
        if (farmedDead() != 3) {
            context.runOnClient(mc -> {
                DebugLog.recent(60).forEach(l -> System.out.println("[gametest]   " + l));
                System.out.println("[gametest] player " + mc.player.position() + " on ground " + mc.player.onGround());
                mc.level.entitiesForRendering().forEach(e -> System.out.println("[gametest] entity " + e.getType() + " " + e.position() + " "
                        + e.getName().getString().replace(self, "self")));
            });
        }
        check(farmedDead() == 3, "it did not go on with the next quest; " + state());

        // The next one comes with the last kill, at the edge, when the player has gone on to an open place. No line says
        // whose it is, and it ends badly: it stops, lets go of everything and says why.
        context.runOnClient(mc -> HypixelUtil.overrideSidebarForTest(List.of("Slayer Quest", "Voidgloom Seraph IV", "(31/32 Kills)")));
        context.waitTicks(30);
        mob(21, 21);
        waitUntil(900, () -> farmedDead() == 4);
        check(farmedDead() == 4, "the last mob was not killed; " + state());
        check(!state().contains("about to come"), "stops farming before the game tells of the boss: " + state());
        for (int i = 0; i < 9; i++) { // as before every recorded boss
            server.runCommand(String.format(Locale.ROOT, "playsound minecraft:entity.wither.shoot hostile @p %.1f %d %.1f 1 0.%d", 21.5, FEET, 21.5, 7 + i / 3));
            context.waitTicks(2);
        }
        System.out.println("[gametest] slayer, before the boss: " + state() + ", player " + at());
        check(state().contains("about to come"), "did not know that the boss comes: " + state());
        spawnBoss(false, 21, 21);
        for (int i = 0; i < 60; i++) {
            step();
        }
        Vec3 at = at();
        System.out.println("[gametest] slayer, 3 s into the fight: " + state() + ", player " + at + ", " + server.computeOnServer(s -> stage.hits) + " hits");
        check(Math.max(Math.abs(at.x), Math.abs(at.z)) < RADIUS - 5, "it fights at the edge: " + at);
        check(server.computeOnServer(s -> stage.hits) > 0, "a boss without an owner line is not hit within 3 s; " + state());
        for (int i = 0; i < 40; i++) {
            step();
        }
        chat("§c§lSLAYER QUEST FAILED!");
        context.waitTicks(5);
        String end = state();
        check(end.startsWith("false|IDLE|false|false"), "after the failure: " + end);
        check(end.contains("the quest failed ("), "does not say why: " + end);
        check(foreignHits == 0, foreignHits + " hits on somebody else's boss");
        System.out.println("[gametest] slayer end: " + end);
    }

    private static BooleanSetting startQuests() {
        return (BooleanSetting) ModuleManager.get(VoidgloomMacro.class).getSettings().stream().filter(s -> s.getName().equals("Start Quests")).findFirst().orElseThrow();
    }

    private static volatile int rung;

    /** Calls Maddox, who answers with his menus, and goes on when the quest has started. */
    private void phone() {
        rung = 0;
        context.runOnClient(mc -> {
            startQuests().set(true);
            macro.setEnabled(true);
        });
        waitUntil(60, () -> rung > 0);
        check(rung == 1, "did not call; " + state());
        List<String> clicked = new java.util.concurrent.CopyOnWriteArrayList<>();
        server.runOnServer(s -> menu(s, clicked, "Slayer", 13, "☠ Voidgloom Seraph", "Click to view boss!", () ->
                menu(s, clicked, "Voidgloom Seraph", 14, "Voidgloom Seraph IV", "Click to slay!", () ->
                        menu(s, clicked, "Confirm", 11, "Confirm", "", () -> clicked.add("started")))));
        waitUntil(200, () -> clicked.contains("started"));
        check(clicked.equals(List.of("Slayer 13", "Voidgloom Seraph 14", "Confirm 11", "started")), "clicked " + clicked + "; " + state());
        chat("§5§lSLAYER QUEST STARTED!");
        context.waitTicks(10);
        check(state().startsWith("true|FARM"), "after the call: " + state());
        check(context.computeOnClient(mc -> mc.gui.screen() == null), "the menu is still open");
        check(rung == 1, "called " + rung + " times");
        context.runOnClient(mc -> macro.setEnabled(false));
    }

    /** Opens a menu of 27 slots with one item to click; {@code then} runs after the click. */
    private static void menu(net.minecraft.server.MinecraftServer s, List<String> clicked, String title, int at, String name, String last, Runnable then) {
        net.minecraft.world.SimpleContainer c = new net.minecraft.world.SimpleContainer(27);
        c.setItem(at, SolversGameTest.lored(SolversGameTest.item("ender_pearl"), name, "Something else.", last));
        s.getPlayerList().getPlayers().getFirst().openMenu(new net.minecraft.world.SimpleMenuProvider((id, inv, p) ->
                new SolversGameTest.FakeMenu(net.minecraft.world.inventory.MenuType.GENERIC_9x3, id, inv, c, 3, (in, slot, button, input) -> {
                    clicked.add(title + " " + slot);
                    s.schedule(new net.minecraft.server.TickTask(s.getTickCount(), then));
                }), Component.literal(title)));
    }

    private static final int[][] IDLE = {{3, 3}, {-3, -4}, {0, 6}, {-6, 1}};
    /** One in the way of a hit on the boss may get it. */
    private int idleHits;

    private void fight(int n) {
        USES.clear();
        orbTooSoon = false;
        summon("enderman", -5, 0, 3, "NoAI:1b,PersistenceRequired:1b,Tags:[\"attacker\"]");
        summon("armor_stand", -5, 3.2, 3, STAND + ",Tags:[\"attacker_line\"],CustomName:\"[Lv200] Voidling Extremist 8M/8M❤\"");
        idleHits = 0;
        for (int[] at : IDLE) { // they only stand about, looking at the middle
            summon("enderman", at[0], 0, at[1], "NoAI:1b,PersistenceRequired:1b,Tags:[\"idle\"],Rotation:[" + (int) Math.toDegrees(Math.atan2(at[0], -at[1])) + "f,0f]");
            summon("armor_stand", at[0], 3.2, at[1], STAND + ",Tags:[\"idle\"],CustomName:\"[Lv183] Voidling Fanatic 750k/750k❤\"");
        }
        spawnBoss(true);
        int t = 0;
        while (t < 4 * 60 * 20 && server.computeOnServer(s -> stage.health > 0)) {
            step();
            t++;
        }
        int ticks = t;
        String result = server.computeOnServer(s -> String.format(Locale.ROOT, "%d ticks, %d hits, beacons %d (gone %d, exploded %d), "
                        + "beam ticks %d, short of Vitality %d times, heads %d of %d gone (longest %d ticks), uses %s, attacker dead at tick %d, hit phases %d ticks (%d close), %d Soulcries in them, hits on others %d%s", ticks, stage.hits, stage.beacons,
                stage.removed, stage.exploded, stage.beamTicks, stage.refused, stage.headsGone, stage.headsMade, stage.longestHead, USES, stage.attackerDied,
                stage.hitTicks, stage.close, stage.criesInHitPhase, foreignHits, stage.wrong));
        System.out.println("[gametest] slayer fight " + n + ": " + result);
        System.out.println("[gametest] slayer: camera with the bow: " + server.computeOnServer(s -> stage.turned()));
        System.out.println("[gametest] slayer: " + idleHits + " hits on Endermen that only stand about");
        server.runOnServer(s -> tagged(s.overworld(), "idle").forEach(Entity::discard));
        check(idleHits <= 5, idleHits + " hits on Endermen that only stand about");
        boolean good = server.computeOnServer(s -> stage.health <= 0 && stage.exploded == 0 && stage.beamTicks == 0 && stage.beacons >= 3
                && stage.headsMade >= 2 && stage.headsGone >= stage.headsMade - 1 && stage.longestHead < 100
                && stage.attackerDied >= 0 && stage.attackerDied < 300 && stage.close < 0.4 * stage.hitTicks && stage.criesInHitPhase > 0);
        if (!good || foreignHits > 0 || orbTooSoon) {
            context.runOnClient(mc -> DebugLog.recent(80).forEach(l -> System.out.println("[gametest]   " + l)));
        }
        check(good, "the fight: " + result);
        check(foreignHits == 0, foreignHits + " hits on somebody else's boss");
        check(!orbTooSoon && USES.getOrDefault("OVERFLUX_POWER_ORB", 0) >= 1, "the power orb: " + (orbTooSoon ? "in the first hit phase" : USES));
        check(USES.getOrDefault("VORPAL_KATANA", 0) >= 5, "Soulcry: " + USES);
        check(USES.getOrDefault("WAND_OF_ATONEMENT", 0) >= 3, "the wand: " + USES);
        check(server.computeOnServer(s -> stage.refused == 0), "healed without enough Vitality: " + result);
        int[] sneaks = server.computeOnServer(s -> new int[]{stage.sneaks, stage.shortSneaks});
        System.out.println("[gametest] slayer: sneaked " + sneaks[0] + " times, " + sneaks[1] + " of them for less than 5 ticks");
        check(sneaks[1] <= sneaks[0] / 4, "Shift on and off: " + sneaks[1] + " of " + sneaks[0] + " times for a moment only");
        server.runOnServer(s -> {
            stage = null;
            ServerLevel level = s.getPlayerList().getPlayers().getFirst().level();
            for (String tag : List.of("own", "own_line", "beam", "seat", "head", "thrown")) {
                tagged(level, tag).forEach(Entity::discard);
            }
        });
    }

    // ------------------------------------------------------------------ the boss

    private Vec3 at() {
        return context.computeOnClient(mc -> mc.player.position());
    }

    private void spawnBoss(boolean line) {
        spawnBoss(line, 0, 4);
    }

    private void spawnBoss(boolean line, int x, int z) {
        bossEntities("own", "Voidgloom Seraph IV 100 Hits", self, x, z);
        if (!line) {
            server.runOnServer(s -> tagged(s.getPlayerList().getPlayers().getFirst().level(), "own_line").stream()
                    .filter(e -> e.entityTags().contains("owner")).forEach(Entity::discard));
        }
        server.runOnServer(s -> {
            stage = new Stage();
            stage.pos = new Vec3(x + 0.5, FEET, z + 0.5);
        });
        chat("§5§lSLAYER BOSS! §7The §5Voidgloom Seraph IV §7spawned!");
    }

    private void step() {
        server.runOnServer(s -> tick(s.getPlayerList().getPlayers().getFirst()));
        context.waitTick();
    }

    private static void tick(ServerPlayer p) {
        ServerLevel level = p.level();
        Stage b = stage;
        long t = b.t++;
        Vec3 feet = p.position();
        b.turning(p);
        // An arrow for every swing with the bow at it, at the bow's own pace.
        if (swings(p) && t % 4 == 0 && id(p.getMainHandItem()).equals("JUJU_SHORTBOW")) {
            arrow(p);
        }
        if (b.sat >= 0 && t - b.sat >= 160) {
            b.sat = -1;
            tagged(level, "beam").forEach(Entity::discard);
            tagged(level, "seat").forEach(Entity::discard);
        }
        if (b.sat < 0 && b.shield == 0) {
            if (b.lasers < 3 && b.health <= LASERS[b.lasers]) {
                b.lasers++;
                b.sat = t;
                var seat = new net.minecraft.world.entity.decoration.ArmorStand(level, b.pos.x, b.pos.y - 1.9, b.pos.z); // the boss sits on a stand
                seat.setInvisible(true);
                seat.setNoGravity(true);
                seat.addTag("seat");
                level.addFreshEntity(seat);
                tagged(level, "own").getFirst().startRiding(seat, true, false);
            } else if (b.shields < 3 && b.health <= SHIELDS[b.shields]) {
                b.shields++;
                b.shield = 100;
            }
        }
        boolean sits = b.sat >= 0;
        if (!sits && t % 90 == 89) {
            double a = Math.toRadians(p.getYRot() + 150 + b.random.nextInt(60));
            Vec3 to = feet.add(-Math.sin(a) * 2.5, 0, Math.cos(a) * 2.5);
            if (Math.abs(to.x) < RADIUS - 2 && Math.abs(to.z) < RADIUS - 2) {
                b.pos = new Vec3(to.x, FEET, to.z);
            }
        }
        if (p.isShiftKeyDown() && b.sneakSince < 0) {
            b.sneaks++;
            b.sneakSince = t;
        } else if (!p.isShiftKeyDown() && b.sneakSince >= 0) {
            b.shortSneaks += t - b.sneakSince < 5 ? 1 : 0;
            if (t - b.sneakSince < 5) {
                System.out.printf("[gametest] slayer: Shift for %d ticks at tick %d, shield %d, sits %s, held %s, thrown %s, beacons %d, on the ground %s%n",
                        t - b.sneakSince, t, b.shield, b.sat >= 0, b.held >= 0, b.thrown >= 0, b.placed.size(), p.onGround());
            }
            b.sneakSince = -1;
        }
        vitality(p, b, t);
        beacons(level, b, t, feet);
        heads(level, b, t, p);
        if (sits) {
            beams(level, b, t, feet);
        }
        String says = b.shield > 0 ? b.shield + " Hits" : String.format(Locale.ROOT, "%.1fM❤", Math.max(0, b.health) * 210);
        for (Entity e : tagged(level, "own")) {
            e.setPos(b.pos);
            carry(e, b.held >= 0);
        }
        for (Entity e : tagged(level, "own_line")) {
            boolean owner = e.entityTags().contains("owner");
            e.setPos(b.pos.add(0, owner ? 3.0 : 3.3, 0));
            if (!owner) {
                e.setCustomName(Component.literal("§c☠ §5Voidgloom Seraph IV §e" + says));
            }
        }
        for (Entity e : tagged(level, "attacker")) {
            Vec3 way = new Vec3(feet.x - e.getX(), 0, feet.z - e.getZ());
            Vec3 at = way.length() < 1.5 ? e.position() : e.position().add(way.normalize().scale(0.2));
            e.setPos(at);
            e.setYHeadRot((float) Math.toDegrees(Math.atan2(-way.x, way.z))); // it looks at whom it is after
            ((net.minecraft.world.entity.Mob) e).setTarget(level.players().getFirst()); // which makes it angry
            tagged(level, "attacker_line").forEach(l -> l.setPos(at.add(0, 3.2, 0)));
        }
        if (b.shield > 0 && b.attackerDied >= 0) {
            b.hitTicks++;
            b.close += Math.hypot(feet.x - b.pos.x, feet.z - b.pos.z) < 6 ? 1 : 0;
        }
        // The other one walks about, and has beacons of its own.
        double a = t * 0.01;
        Vec3 other = new Vec3(0.5 + 9 * Math.cos(a), FEET, 0.5 + 9 * Math.sin(a));
        List<Entity> theirs = tagged(level, "other_boss");
        for (Entity e : theirs) {
            e.setPos(e.entityTags().contains("foreign") ? other : other.add(0, e.entityTags().contains("owner") ? 3.0 : 3.3, 0));
        }
    }

    private static void beacons(ServerLevel level, Stage b, long t, Vec3 feet) {
        if (b.health <= 2 / 3.0 && b.shield == 0 && b.held < 0 && b.thrown < 0 && t >= b.nextBeacon) {
            b.held = t;
            b.nextBeacon = t + 160;
        }
        if (b.held >= 0 && t - b.held >= 40) {
            b.held = -1;
            b.thrown = t;
            double a = b.random.nextDouble() * 2 * Math.PI;
            double r = 3 + b.random.nextDouble() * 8;
            b.thrownTo = new Vec3(Math.floor(limit(b.pos.x + Math.cos(a) * r)) + 0.5, FEET, Math.floor(limit(b.pos.z + Math.sin(a) * r)) + 0.5);
            var stand = new net.minecraft.world.entity.decoration.ArmorStand(level, b.pos.x, FEET + 2, b.pos.z);
            stand.setInvisible(true);
            stand.setNoGravity(true);
            stand.addTag("thrown");
            stand.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new ItemStack(Blocks.BEACON));
            level.addFreshEntity(stand);
        }
        if (b.thrown >= 0) {
            double f = (t - b.thrown) / 20.0;
            if (f >= 1) {
                tagged(level, "thrown").forEach(Entity::discard);
                BlockPos at = BlockPos.containing(b.thrownTo);
                level.setBlockAndUpdate(at, Blocks.BEACON.defaultBlockState());
                b.placed.put(at, t);
                b.beacons++;
                b.thrown = -1;
            } else {
                for (Entity e : tagged(level, "thrown")) {
                    e.setPos(b.pos.x + (b.thrownTo.x - b.pos.x) * f, FEET + 2 - 2 * f * f + 2 * f * (1 - f),
                            b.pos.z + (b.thrownTo.z - b.pos.z) * f);
                }
            }
        }
        for (BlockPos at : List.copyOf(b.placed.keySet())) {
            Vec3 c = Vec3.atBottomCenterOf(at);
            boolean beside = Math.hypot(c.x - feet.x, c.z - feet.z) < 1.5 && feet.y - FEET < 1.2;
            boolean off = t - b.placed.get(at) >= FUSE;
            if (beside || off) {
                b.placed.remove(at);
                level.removeBlock(at, false);
                b.removed += beside ? 1 : 0;
                if (!beside) {
                    b.exploded++;
                    b.wrong += String.format(Locale.ROOT, "; at tick %d a beacon went off %.1f blocks away%s", t, c.distanceTo(feet),
                            b.sat >= 0 ? " during the lasers" : "");
                }
            }
        }
    }

    private static double limit(double v) {
        return Math.clamp(v, -RADIUS + 3, RADIUS - 3);
    }

    private static void vitality(ServerPlayer p, Stage b, long t) {
        b.vitality = Math.min(MOST_VITALITY, b.vitality + MOST_VITALITY / 400.0);
        if (t % 10 == 0) {
            p.connection.send(new net.minecraft.network.protocol.game.ClientboundSystemChatPacket(
                    Component.literal("§4" + (int) b.vitality + "/" + MOST_VITALITY + "\ue028"), true));
        }
        if (t % 300 == 100) {
            p.setHealth(p.getMaxHealth() * 0.6f);
        } else if (t < b.wandUntil && t % 20 == 0) {
            p.setHealth(Math.min(p.getMaxHealth(), p.getHealth() + p.getMaxHealth() * 0.07f));
        }
    }

    /**
     * Four groups, from the cardinal directions, clockwise at the speed measured in recorded fights. The guardians that draw
     * them are stacked at the boss from when the beams begin. Another player's, whose beams turn since long before, are near.
     */
    private static void beams(ServerLevel level, Stage b, long t, Vec3 feet) {
        long since = t - b.sat;
        double yaw = 2.05 * Math.max(0, since - 40);
        List<Entity> guardians = tagged(level, "beam");
        if (guardians.isEmpty() || guardians.size() == OTHERS && since >= 40) {
            for (int i = 0; i < (guardians.isEmpty() ? OTHERS : 8); i++) {
                var g = new net.minecraft.world.entity.monster.Guardian(guardian(), level);
                g.setNoAi(true);
                g.setNoGravity(true);
                double a = Math.toRadians(23 + 90 * i);
                g.setPos(guardians.isEmpty() ? b.pos.add(9 - Math.sin(a) * 18, 1, Math.cos(a) * 18) : b.pos.add(0, 0.2 + 0.75 * (i % 4), 0));
                g.addTag("beam");
                level.addFreshEntity(g);
            }
        }
        double d = Math.hypot(feet.x - b.pos.x, feet.z - b.pos.z);
        double off = net.minecraft.util.Mth.positiveModulo(Math.toDegrees(Math.atan2(-(feet.x - b.pos.x), feet.z - b.pos.z)) - yaw, 90);
        off = Math.min(off, 90 - off);
        if (since >= 40 && feet.y < FEET + 3 && d < 20.4 && d * Math.sin(Math.toRadians(off)) < 0.4) {
            b.beamTicks++;
            b.wrong += b.beamTicks > 3 ? "" : String.format(Locale.ROOT, "; at tick %d (%d of the lasers) in a beam, %.1f off, y %.1f",
                    t, since, d, feet.y - FEET);
        }
    }

    @SuppressWarnings("unchecked")
    private static net.minecraft.world.entity.EntityType<net.minecraft.world.entity.monster.Guardian> guardian() {
        return (net.minecraft.world.entity.EntityType<net.minecraft.world.entity.monster.Guardian>)
                net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getValue(net.minecraft.resources.Identifier.withDefaultNamespace("guardian"));
    }

    private static void heads(ServerLevel level, Stage b, long t, ServerPlayer p) {
        if (b.health <= 1 / 3.0 && t >= b.nextHead) {
            b.nextHead = t + 150;
            double a = b.random.nextDouble() * 2 * Math.PI;
            var stand = new net.minecraft.world.entity.decoration.ArmorStand(level, p.getX() + Math.cos(a) * 4,
                    FEET - 1 + b.random.nextDouble() * 1.5, p.getZ() + Math.sin(a) * 4);
            stand.setInvisible(true);
            stand.setNoGravity(true);
            // As on Hypixel: a marker, which has its eyes at its feet, while the head is drawn far above them.
            stand.getEntityData().set(net.minecraft.world.entity.decoration.ArmorStand.DATA_CLIENT_FLAGS,
                    (byte) net.minecraft.world.entity.decoration.ArmorStand.CLIENT_FLAG_MARKER);
            stand.addTag("head");
            stand.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new ItemStack(net.minecraft.world.item.Items.PLAYER_HEAD));
            level.addFreshEntity(stand);
            b.headsMade++;
        }
        for (Entity e : tagged(level, "head")) {
            int[] n = b.heads.computeIfAbsent(e.getId(), x -> new int[2]);
            Vec3 to = e.position().add(0, HEAD, 0).subtract(p.getEyePosition());
            double along = to.dot(p.getLookAngle());
            n[0] = along > 0 && to.subtract(p.getLookAngle().scale(along)).length() < 0.4 ? n[0] + 1 : 0;
            b.longestHead = Math.max(b.longestHead, ++n[1]);
            if (n[1] >= 50 && n[1] % 10 == 0 && n[1] <= 200) {
                Vec3 miss = p.getLookAngle().scale(along).subtract(to);
                System.out.printf(Locale.ROOT, "[gametest] slayer: a head is there for %d ticks, %.1f blocks off, the look passes it by %.2f, %.2f up%n",
                        n[1], to.length(), miss.length(), miss.y);
            }
            if (n[0] >= 10) {
                e.discard();
                b.headsGone++;
            }
        }
    }

    /** An arrow where the player looks: it hits the boss if that is there. */
    private static void arrow(ServerPlayer p) {
        Vec3 eye = p.getEyePosition();
        if (tagged(p.level(), "own").getFirst().getBoundingBox().inflate(0.3).clip(eye, eye.add(p.getLookAngle().scale(30))).isPresent()) {
            struck(1);
        }
    }

    private static void struck(int hits) {
        Stage b = stage;
        if (b == null || b.sat >= 0) {
            return;
        }
        b.hits += hits;
        if (b.shield > 0) {
            b.shield = Math.max(0, b.shield - hits);
        } else {
            b.health -= HIT * hits;
        }
    }

    private static void use(ServerPlayer p, String id) {
        USES.merge(id, 1, Integer::sum);
        int cost = switch (id) {
            case "WAND_OF_ATONEMENT", "FLORID_ZOMBIE_SWORD" -> 25;
            case "OVERFLUX_POWER_ORB" -> 50;
            default -> 0;
        };
        if (stage != null && cost > stage.vitality) {
            stage.refused++;
            return;
        }
        if (stage != null) {
            stage.vitality -= cost;
            stage.wandUntil = id.equals("WAND_OF_ATONEMENT") ? stage.t + 120 : stage.wandUntil;
        }
        if (id.equals("OVERFLUX_POWER_ORB") && stage.shields == 1 && stage.shield > 0) {
            orbTooSoon = true;
        }
        stage.criesInHitPhase += id.equals("VORPAL_KATANA") && stage.shield > 0 ? 1 : 0;
        if (id.equals("JUJU_SHORTBOW")) { // up close it is shot with a right click
            arrow(p);
        }
        if (id.equals("ASPECT_OF_THE_VOID")) {
            etherwarped |= p.isShiftKeyDown();
            int[] l = Transmission.hop(Transmission.Free.of(p.level()), p.getX(), p.getY(), p.getZ(),
                    Transmission.dir(p.getYRot(), p.getXRot()), 12);
            p.teleportTo(l[0] + 0.5, l[1], l[2] + 0.5);
        }
    }

    // ------------------------------------------------------------------ staging

    private void hotbar() {
        server.runOnServer(s -> {
            var inventory = s.getPlayerList().getPlayers().getFirst().getInventory();
            inventory.setItem(0, item("diamond_sword", "VORPAL_KATANA", "Ability: Soulcry RIGHT CLICK",
                    "Gain +300 Ferocity against Endermen for 4s", "Soulflow Cost: 1", "Mana Cost: 200", "Cooldown: 4s", "", "LEGENDARY SLAYER SWORD"));
            inventory.setItem(1, item("stick", "JUJU_SHORTBOW", "Shot Cooldown: 0.5s", "", "Can damage endermen.", "",
                    "Shortbow: Instantly shoots!", "", "EPIC BOW"));
            inventory.setItem(2, item("diamond_shovel", "ASPECT_OF_THE_VOID", "Ability: Instant Transmission  RIGHT CLICK",
                    "Teleport 12 blocks ahead of you", "Mana Cost: 45"));
            inventory.setItem(3, item("blaze_rod", "WAND_OF_ATONEMENT", "Ability: Huge Heal  RIGHT CLICK", "Heal 120❤ per second for 6s.",
                    "Vitality Cost: 25", "Cooldown: 1s"));
            inventory.setItem(4, item("golden_sword", "FLORID_ZOMBIE_SWORD", "Ability: Instant Heal  RIGHT CLICK", "Heal for 500❤ and heal players within 8",
                    "blocks for 100❤.", "Vitality Cost: 25", "", "LEGENDARY SWORD"));
            inventory.setItem(5, item("nether_star", "OVERFLUX_POWER_ORB", "Ability: Deploy  RIGHT CLICK", "Place an orb for 30s buffing",
                    "up to 5 players within 18 blocks.", "Mana Cost: 50% of max", "Vitality Cost: 50"));
        });
    }

    private static ItemStack item(String type, String id, String... lore) {
        ItemStack s = SolversGameTest.lored(SolversGameTest.item(type), id.equals("ASPECT_OF_THE_VOID") ? "Aspect of the Void" : id, lore);
        CompoundTag tag = new CompoundTag();
        tag.putString("id", id);
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return s;
    }

    private static String id(ItemStack s) {
        return io.github.bogdanvelicu.kelpie.util.game.ItemUtil.skyblockId(s);
    }

    /**
     * The player's own miniboss teleports away between other mobs whenever it was hit, its tag half a second behind: it
     * is finished before any of them is touched.
     */
    private void miniboss() {
        // One's own comes where one just killed, so near the player, who is roaming here.
        waitUntil(1200, () -> context.computeOnClient(mc -> mc.player.position().distanceTo(new Vec3(4.5, FEET, -3.5))) < 10);
        chat("§c§lMINIBOSS! §fA §5Voidling Radical §fspawned!");
        summon("enderman", 4, 0, -4, "NoAI:1b,PersistenceRequired:1b,Tags:[\"mini\"]");
        summon("armor_stand", 4, 3.2, -4, STAND + ",Tags:[\"mini_line\"],CustomName:\"[Lv448] Voidling Radical 15M/15M❤\"");
        waitUntil(300, () -> miniHits > 0);
        for (int[] at : MINI_SPOTS) {
            String data = "NoAI:1b,PersistenceRequired:1b,Tags:[\"decoy\"]";
            summon("enderman", at[0] + 2.5, 0, at[1], data); // and a stray tag nearly over the miniboss
            summon("armor_stand", at[0] + 2.5, 3.2, at[1], STAND + ",Tags:[\"decoy\"],CustomName:\"[Lv183] Voidling Fanatic 750k/750k❤\"");
            summon("armor_stand", at[0] + 0.6, 3.2, at[1], STAND + ",Tags:[\"decoy\"],CustomName:\"[Lv183] Voidling Fanatic 750k/750k❤\"");
        }
        int ticks = 0;
        int late = 0;
        while (miniHits <= 3 * MINI_SPOTS.length + 2 && ticks++ < 900) {
            boolean lags = server.computeOnServer(s -> {
                ServerLevel level = s.getPlayerList().getPlayers().getFirst().level();
                List<Entity> mini = tagged(level, "mini");
                List<Entity> line = tagged(level, "mini_line");
                return !mini.isEmpty() && !line.isEmpty() && mini.getFirst().position().distanceTo(line.getFirst().position()) > 4;
            });
            late = lags ? late + 1 : 0;
            if (late > 10) {
                server.runOnServer(s -> {
                    ServerLevel level = s.getPlayerList().getPlayers().getFirst().level();
                    Vec3 at = tagged(level, "mini").getFirst().position();
                    tagged(level, "mini_line").forEach(l -> l.setPos(at.add(0, 3.2, 0)));
                });
            }
            context.waitTicks(1);
        }
        server.runCommand("kill @e[tag=decoy]");
        System.out.printf("[gametest] slayer miniboss: %d ticks, %d hits, %d on the mobs around it%n", ticks, miniHits, decoyHits);
        check(miniHits > 3 * MINI_SPOTS.length + 2, "the own miniboss was not finished: " + miniHits + " hits; " + state());
        check(decoyHits == 0, "left the own miniboss for others: " + decoyHits + " hits on them");
        context.waitTicks(5);
    }

    /** A mob with a tag and the line that says whose it is. */
    private void bossEntities(String tag, String name, String owner, int dx, int dz) {
        String other = name.contains("Seraph") && tag.equals("foreign") ? ",\"other_boss\"" : "";
        summon("enderman", dx, 0, dz, "NoAI:1b,Invulnerable:" + (tag.equals("own") ? "0b" : "1b") + ",PersistenceRequired:1b,Tags:[\"" + tag
                + "\"" + other + "]");
        summon("armor_stand", dx, 3.3, dz, STAND + ",Tags:[\"" + tag + "_line\"" + other + "],CustomName:\"" + name + "\"");
        summon("armor_stand", dx, 3.0, dz, STAND + ",Tags:[\"" + tag + "_line\",\"owner\"" + other + "],CustomName:\"" + (name.contains("Seraph") ? owner + "'s SLAYER BOSS" : "Spawned by: " + owner) + "\"");
    }

    private void mob(int dx, int dz) {
        summon("enderman", dx, 0, dz, "NoAI:1b,Health:1f,PersistenceRequired:1b,Tags:[\"farmed\"]");
        summon("armor_stand", dx, 3.2, dz, STAND + ",Tags:[\"farmed_line\"],CustomName:\"[Lv183] Voidling Fanatic 750k/750k❤\"");
    }

    private void summon(String type, double x, double y, double z, String data) {
        server.runCommand(String.format(Locale.ROOT, "summon minecraft:%s %.2f %.2f %.2f {%s}", type, 0.5 + x, FEET + y, 0.5 + z, data));
    }

    private int farmedDead() {
        int left = server.computeOnServer(s -> (int) tagged(s.getPlayerList().getPlayers().getFirst().level(), "farmed").stream()
                .filter(Entity::isAlive).count());
        int made = server.computeOnServer(s -> tagged(s.getPlayerList().getPlayers().getFirst().level(), "farmed_line").size());
        return made - left;
    }

    private void chat(String text) {
        server.runOnServer(s -> s.getPlayerList().getPlayers().getFirst().sendSystemMessage(Component.literal(text)));
    }

    private String state() {
        return context.computeOnClient(mc -> macro.isEnabled() + "|" + macro.state() + "|" + InputManager.holdsAny(macro) + "|"
                + RotationManager.isBusy() + "|" + macro.lastMessage());
    }

    private void waitUntil(int ticks, java.util.function.BooleanSupplier done) {
        for (int t = 0; t < ticks && !done.getAsBoolean(); t += 5) {
            context.waitTicks(5);
        }
    }

    private static boolean swings(ServerPlayer p) {
        //? if >=26.4 {
        return p.isSwinging();
        //?} else {
        /*return p.swinging;*/
        //?}
    }

    private static void carry(Entity e, boolean beacon) {
        var state = beacon ? Blocks.BEACON.defaultBlockState() : null;
        //? if >=26.4 {
        ((net.minecraft.world.entity.monster.Enderman) e).setCarriedBlock(state);
        //?} else {
        /*((net.minecraft.world.entity.monster.EnderMan) e).setCarriedBlock(state);*/
        //?}
    }

    private static List<Entity> tagged(ServerLevel level, String tag) {
        List<Entity> out = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e.entityTags().contains(tag)) {
                out.add(e);
            }
        }
        return out;
    }

    private static void check(boolean ok, String message) {
        if (!ok) {
            throw new AssertionError(message);
        }
    }
}
