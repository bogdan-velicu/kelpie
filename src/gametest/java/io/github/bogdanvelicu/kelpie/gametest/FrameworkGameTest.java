package io.github.bogdanvelicu.kelpie.gametest;

import io.github.bogdanvelicu.kelpie.Kelpie;
import io.github.bogdanvelicu.kelpie.module.Category;
import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.module.ModuleManager;
import io.github.bogdanvelicu.kelpie.modules.qol.FreeCam;
import io.github.bogdanvelicu.kelpie.modules.qol.NpcFinder;
import io.github.bogdanvelicu.kelpie.util.client.Scheduler;
import io.github.bogdanvelicu.kelpie.util.container.ContainerUtil;
import io.github.bogdanvelicu.kelpie.util.container.ContainerWatcher;
import io.github.bogdanvelicu.kelpie.util.event.ChatListener;
import io.github.bogdanvelicu.kelpie.util.hypixel.PlayerListUtil;
import io.github.bogdanvelicu.kelpie.util.input.InputKey;
import io.github.bogdanvelicu.kelpie.util.input.InputManager;
import io.github.bogdanvelicu.kelpie.util.input.InputSequence;
import io.github.bogdanvelicu.kelpie.util.input.UseItemEvents;
import io.github.bogdanvelicu.kelpie.util.path.Goal;
import io.github.bogdanvelicu.kelpie.util.path.PathExecutor;
import io.github.bogdanvelicu.kelpie.util.path.PathNode;
import io.github.bogdanvelicu.kelpie.util.path.PathResult;
import io.github.bogdanvelicu.kelpie.util.path.PathSettings;
import io.github.bogdanvelicu.kelpie.util.path.Pathfinder;
import io.github.bogdanvelicu.kelpie.util.path.TeleportItem;
import io.github.bogdanvelicu.kelpie.util.path.TeleportPlanner;
import io.github.bogdanvelicu.kelpie.util.path.BlockClass;
import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;
import io.github.bogdanvelicu.kelpie.util.hypixel.ManaTracker;
import io.github.bogdanvelicu.kelpie.util.hypixel.NpcDirectory;
import io.github.bogdanvelicu.kelpie.util.hypixel.NpcWatch;
import io.github.bogdanvelicu.kelpie.util.render.Render3D;
import io.github.bogdanvelicu.kelpie.util.rotation.Raycast;
import io.github.bogdanvelicu.kelpie.util.rotation.Rotation;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationManager;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationRequest;
import io.github.bogdanvelicu.kelpie.util.world.BlockScanner;
import io.github.bogdanvelicu.kelpie.util.world.EntityScanner;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.ChatFormatting;
import net.minecraft.client.CameraType;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * In-world test of the actuation framework ({@code util/input}, {@code util/rotation},
 * {@code util/path}, {@code util/world}, {@code util/container}, {@code Render3D}). Builds a small obstacle
 * course high above the spawn (wall to walk around, one-block step up, a one-block gap over a deep pit,
 * a one-block drop), then checks that the pathfinder finds it and the executor walks it, that the rotation
 * manager converges and respects priorities and Free Look, that held keys are released on module disable
 * and on screen open, that a queued container click moves an item out of a chest, and that the block and
 * entity scanners see (and stay correct after) world changes. Screenshots: {@code fw_*}.
 */
public class FrameworkGameTest implements FabricClientGameTest {
    private static final int FLOOR = 149;
    private static final int FEET = FLOOR + 1;

    /**
     * Teleport shortcuts over a synthetic strip (floor at y 99 for x 0..60, |z| at most 2): Etherwarp reaches the far end of
     * a straight path, stops short of a wall, skips a landing without headroom; Instant Transmission lands on the node
     * its range away; the lore and actionbar parsers.
     */
    private static void teleports() {
        java.util.Set<Long> solid = new java.util.HashSet<>();
        TeleportPlanner.Blocks strip = (x, y, z) -> {
            boolean s = (y == 99 && x >= 0 && x <= 60 && Math.abs(z) <= 2) || solid.contains(BlockPos.asLong(x, y, z));
            return s ? BlockClass.STANDABLE : BlockClass.PASSABLE;
        };
        List<PathNode> path = new ArrayList<>();
        for (int x = 0; x <= 40; x++) {
            path.add(new PathNode(x, 100, 0, x == 0 ? PathNode.Move.START : PathNode.Move.WALK));
        }
        Vec3 feet = new Vec3(0.5, 100, 0.5);
        TeleportItem aotv = new TeleportItem(2, 10, 45, 57, 180);
        TeleportPlanner.Hop h = TeleportPlanner.pick(strip, feet, true, path, 1, aotv, 6, true, true);
        check(h != null && h.kind() == TeleportPlanner.Kind.ETHERWARP && h.index() == 40, "etherwarp to the end: " + h);
        check(TeleportPlanner.plan(strip, path, aotv, 6).size() == 1, "one hop covers the strip");

        TeleportItem aote = new TeleportItem(2, 8, 45, 0, 0);
        h = TeleportPlanner.pick(strip, feet, true, path, 1, aote, 6, true, true);
        check(h != null && h.kind() == TeleportPlanner.Kind.INSTANT && h.index() == 8, "instant transmission 8 ahead: " + h);
        check(TeleportPlanner.pick(strip, feet, false, path, 1, aote, 6, true, true) == null, "instant needs the ground");
        check(TeleportPlanner.pick(strip, feet, true, path.subList(0, 6), 1, aotv, 6, true, true) == null,
                "a short walk is not worth a teleport");

        for (int y = 100; y <= 106; y++) {
            for (int z = -2; z <= 2; z++) {
                solid.add(BlockPos.asLong(20, y, z));
            }
        }
        h = TeleportPlanner.pick(strip, feet, true, path, 1, aotv, 6, true, false);
        check(h != null && h.index() == 19, "etherwarp stops before the wall: " + h);
        solid.clear();
        solid.add(BlockPos.asLong(40, 101, 0));
        h = TeleportPlanner.pick(strip, feet, true, path, 1, aotv, 6, true, false);
        check(h != null && h.index() < 40, "no landing without headroom: " + h);

        TeleportItem parsed = TeleportItem.parse(4, List.of("Aspect of the Void", "Ability: Instant Transmission  RIGHT CLICK",
                "Teleport 12 blocks ahead of you and gain +50 ✦ Speed for 3 seconds.", "Mana Cost: 45",
                "Ability: Ether Transmission  SNEAK RIGHT CLICK", "Teleport to your targeted block up to 61 blocks away.",
                "Mana Cost: 180"));
        check(parsed != null && parsed.instantRange() == 12 && parsed.instantMana() == 45 && parsed.etherRange() == 61
                && parsed.etherMana() == 180 && parsed.slot() == 4, "AOTV lore: " + parsed);
        check(TeleportItem.parse(0, List.of("Diamond Sword", "Damage: +35")) == null, "no ability, no teleport item");

        ManaTracker.reset();
        check(ManaTracker.canAfford(10_000, 0), "unknown mana does not block");
        ManaTracker.accept("1,234/1,234❤     500❈ Defense     1,500/2,000✎ Mana");
        check(ManaTracker.mana() == 1500 && ManaTracker.max() == 2000, "mana " + ManaTracker.mana() + "/" + ManaTracker.max());
        check(ManaTracker.canAfford(180, 0) && !ManaTracker.canAfford(1400, 200), "mana budget");
        ManaTracker.accept("2,345/2,345\ue010     612\ue008     1,820/2,400\ue003 Mana");
        check(ManaTracker.mana() == 1820 && ManaTracker.max() == 2400, "glyph mana " + ManaTracker.mana());
        ManaTracker.reset();
        log("teleports: ok");
    }

    /**
     * First launch: runClientGameTest deletes the run folder's {@code Kelpie/} before the game starts, so this run is a
     * fresh install. On the title screen the default config and the built-in themes must already be on disk (written
     * during this launch, not left over), and the ClickGUI must open and close.
     */
    private static void firstLaunchWritesDefaults(ClientGameTestContext context) {
        context.waitForScreen(net.minecraft.client.gui.screens.TitleScreen.class);
        java.nio.file.Path config = Kelpie.DIR.resolve("config").resolve("kelpie.properties");
        check(java.nio.file.Files.isRegularFile(config), "no default config at " + config);
        long started = java.lang.management.ManagementFactory.getRuntimeMXBean().getStartTime();
        try {
            check(java.nio.file.Files.getLastModifiedTime(config).toMillis() >= started - 2000,
                    "config was not written by this launch");
            java.util.Properties props = new java.util.Properties();
            try (var r = java.nio.file.Files.newBufferedReader(config)) {
                props.load(r);
            }
            check(props.stringPropertyNames().stream().anyMatch(k -> k.startsWith("enabled::")),
                    "default config has no module entries");
        } catch (java.io.IOException e) {
            throw new AssertionError("cannot read " + config, e);
        }
        java.nio.file.Path theme = Kelpie.DIR.resolve("themes")
                .resolve(io.github.bogdanvelicu.kelpie.gui.theme.ThemePresets.DEFAULT_ID + ".json");
        check(java.nio.file.Files.isRegularFile(theme), "no default theme at " + theme);

        context.setScreen(io.github.bogdanvelicu.kelpie.gui.ClickGuiScreen::new);
        context.waitForScreen(io.github.bogdanvelicu.kelpie.gui.ClickGuiScreen.class);
        context.waitTicks(12); // open animation
        context.takeScreenshot("fw_first_launch_clickgui");
        context.setScreen(() -> null);
        context.waitForScreen(net.minecraft.client.gui.screens.TitleScreen.class);
        log("first launch: defaults written, ClickGUI opens and closes");
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        if (Suites.skip("framework")) {
            return;
        }
        firstLaunchWritesDefaults(context);
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            context.waitTicks(20);

            Module owner = new Module("Framework Test Owner", Category.MISC, "gametest owner") {
            };
            context.runOnClient(mc -> owner.setEnabled(true));

            int[] base = context.computeOnClient(mc -> new int[] {mc.player.getBlockX(), mc.player.getBlockZ()});
            int bx = base[0];
            int bz = base[1];
            buildCourse(world, bx, bz);
            world.getServer().runCommand("tp @p " + (bx + 0.5) + " " + FEET + " " + (bz + 0.5) + " -90 0");
            world.getConnection().waitForClientboundPackets();
            context.waitTicks(30);
            world.getConnection().waitForChunksRender();

            // ---------------------------------------------------------------- pathfinder (search only)
            BlockPos start = new BlockPos(bx, FEET, bz);
            BlockPos goalPos = new BlockPos(bx + 26, FEET, bz);
            PathResult planned = context.computeOnClient(mc ->
                    Pathfinder.find(start, Goal.block(goalPos), new PathSettings()));
            log("search: " + planned.status() + " " + planned.nodes().size() + " nodes, "
                    + planned.explored() + " explored, " + planned.millis() + " ms " + planned.reason());
            check(planned.status() == PathResult.Status.FOUND, "pathfinder did not find the course: " + planned.reason());
            List<PathNode.Move> moves = planned.nodes().stream().map(PathNode::move).toList();
            check(moves.contains(PathNode.Move.ASCEND), "path has no step-up: " + moves);
            check(moves.contains(PathNode.Move.GAP_JUMP), "path has no gap jump: " + moves);
            check(moves.contains(PathNode.Move.DESCEND), "path has no drop: " + moves);
            check(planned.nodes().stream().noneMatch(n -> n.x() == bx + 8 && n.z() <= bz + 3),
                    "path goes through the wall");
            // Unreachable goal (inside the pit) must fail or return a partial, never hang.
            PathResult impossible = context.computeOnClient(mc -> Pathfinder.find(start,
                    Goal.block(new BlockPos(bx + 17, FLOOR - 30, bz)), new PathSettings().maxNodes(5000)));
            check(impossible.status() != PathResult.Status.FOUND, "found a path into the pit");
            teleports();

            // ---------------------------------------------------------------- path executor walk
            Module pathHud = module("Pathfinder Debug HUD");
            Module rotHud = module("Rotation Debug HUD");
            context.runOnClient(mc -> {
                pathHud.setEnabled(true);
                rotHud.setEnabled(true);
            });
            PathExecutor.trace = line -> log("course " + line);
            PathExecutor walk = context.computeOnClient(mc -> PathExecutor.walkTo(owner, Goal.block(goalPos)).seed(3));
            boolean shot = false;
            for (int i = 0; i < 80; i++) {
                context.waitTicks(10);
                if (!shot && i == 4) {
                    context.takeScreenshot("fw_01_path_walk");
                    shot = true;
                }
                if (context.computeOnClient(mc -> walk.isDone())) {
                    break;
                }
            }
            PathExecutor.trace = null;
            String walkInfo = context.computeOnClient(mc -> walk.state() + " repaths=" + walk.repaths()
                    + " failure=" + walk.failure() + " at " + mc.player.position());
            log("walk: " + walkInfo);
            check(context.computeOnClient(mc -> walk.hasArrived()), "path walk did not arrive: " + walkInfo);
            double off = context.computeOnClient(mc -> mc.player.position().distanceTo(Vec3.atBottomCenterOf(goalPos)));
            check(off < 1.0, "arrived " + off + " blocks from the goal");
            context.runOnClient(mc -> {
                for (InputKey k : InputKey.values()) {
                    check(!InputManager.isHeld(k), "key still held after arrival: " + k);
                }
                check(!mc.options.keyUp.isDown(), "forward still down after arrival");
            });
            context.waitTicks(5);
            boolean hudHidden = context.computeOnClient(mc -> PathExecutor.active().isEmpty());
            check(hudHidden, "executor still active after arrival");

            // ---------------------------------------------------------------- natural walk (open field)
            // A shallow diagonal is a staircase on the block grid. A player walks it in a straight line, starts
            // moving at once (no turning in place), uses diagonal key combos, and the camera never snaps.
            world.getServer().runCommand(fill(bx - 3, FLOOR, bz + 14, bx + 24, FLOOR, bz + 34, "minecraft:stone"));
            world.getServer().runCommand(fill(bx - 3, FEET, bz + 14, bx + 24, FEET + 4, bz + 34, "minecraft:air"));
            world.getServer().runCommand("tp @p " + (bx + 0.5) + " " + FEET + " " + (bz + 16.5) + " 90 0");
            world.getConnection().waitForClientboundPackets();
            context.waitTicks(10);
            BlockPos fieldGoal = new BlockPos(bx + 18, FEET, bz + 27);
            Vec3 fieldStart = context.computeOnClient(mc -> mc.player.position());
            PathExecutor field = context.computeOnClient(mc -> PathExecutor.walkTo(owner, Goal.block(fieldGoal)).seed(42));
            List<double[]> walkTrace = new ArrayList<>(); // x, z, yaw, combo (1 = a diagonal W+A/W+D)
            int walkingSince = -1;
            for (int i = 0; i < 260 && !context.computeOnClient(mc -> field.isDone()); i++) {
                context.waitTicks(1);
                if (walkingSince < 0 && context.computeOnClient(mc -> field.state() == PathExecutor.State.WALKING)) {
                    walkingSince = walkTrace.size();
                }
                walkTrace.add(context.computeOnClient(mc -> new double[] {mc.player.getX(), mc.player.getZ(),
                        mc.player.getYRot(), InputManager.isHeld(InputKey.FORWARD)
                                && (InputManager.isHeld(InputKey.LEFT) || InputManager.isHeld(InputKey.RIGHT)) ? 1 : 0}));
            }
            check(context.computeOnClient(mc -> field.hasArrived()), "open-field walk did not arrive: " + field.failure());
            check(walkingSince >= 0, "open-field walk never started walking");
            // Facing away (yaw 90 = west, goal is south-east): moving within 3 ticks of walking means no in-place turn.
            double[] w0 = walkTrace.get(walkingSince);
            double[] w3 = walkTrace.get(Math.min(walkTrace.size() - 1, walkingSince + 3));
            double moved = Math.hypot(w3[0] - fieldStart.x, w3[1] - fieldStart.z);
            float maxStep = 0;
            int combos = 0;
            double maxOff = 0;
            double gx = fieldGoal.getX() + 0.5 - fieldStart.x;
            double gz = fieldGoal.getZ() + 0.5 - fieldStart.z;
            double glen = Math.hypot(gx, gz);
            for (int i = 0; i < walkTrace.size(); i++) {
                double[] t = walkTrace.get(i);
                if (i > 0) {
                    maxStep = Math.max(maxStep, Math.abs(Rotation.wrap((float) (t[2] - walkTrace.get(i - 1)[2]))));
                }
                combos += (int) t[3];
                maxOff = Math.max(maxOff, Math.abs((t[0] - fieldStart.x) * gz - (t[1] - fieldStart.z) * gx) / glen);
            }
            StringBuilder yaws = new StringBuilder();
            for (double[] t : walkTrace) {
                yaws.append(Math.round(t[2] * 10) / 10f).append(t[3] > 0 ? "* " : " ");
            }
            log("open-field yaw trace (* = diagonal keys): " + yaws);
            log("open-field walk: " + walkTrace.size() + " ticks, moved " + moved + " in the first 3 walking ticks, max yaw step "
                    + maxStep + ", diagonal-key ticks " + combos + ", max off-line " + maxOff);
            check(moved > 0.25, "open-field walk turned in place first (moved " + moved + ")");
            check(maxStep <= 30f, "open-field walk snapped the camera " + maxStep + " degrees in one tick");
            check(maxOff <= 1.5, "open-field walk strayed " + maxOff + " blocks off the straight line");
            check(combos > 0, "open-field walk never used a diagonal key combo");

            // ---------------------------------------------------------------- speed: fast run, no overshoot
            // SkyBlock Speed raises the movement-speed attribute; Speed IV (+80%) stands in for it. Jump timing and
            // braking scale with the measured speed: the run must stop on the goal, not sail past it.
            world.getServer().runCommand("effect give @p minecraft:speed 600 3 true");
            world.getConnection().waitForClientboundPackets();
            context.waitTicks(3);
            BlockPos runGoal = new BlockPos(bx + 1, FEET, bz + 17);
            PathExecutor run = context.computeOnClient(mc -> PathExecutor.walkTo(owner, Goal.block(runGoal)).seed(11));
            double maxPast = 0;
            for (int i = 0; i < 200 && !context.computeOnClient(mc -> run.isDone()); i++) {
                context.waitTicks(1);
                double past = context.computeOnClient(mc -> runGoal.getX() + 0.5 - mc.player.getX()); // run goes -x
                maxPast = Math.max(maxPast, past);
            }
            context.waitTicks(10);
            double runOff = context.computeOnClient(mc -> mc.player.position().distanceTo(Vec3.atBottomCenterOf(runGoal)));
            log("speed run: " + run.state() + " " + run.failure() + " overshoot " + maxPast + " settled " + runOff + " from the goal");
            check(context.computeOnClient(mc -> run.hasArrived()), "speed run did not arrive: " + run.failure());
            check(maxPast < 1.2, "speed run overshot the goal by " + maxPast);
            world.getServer().runCommand("effect clear @p minecraft:speed");
            world.getServer().runCommand("tp @p " + (bx + 18.5) + " " + FEET + " " + (bz + 27.5) + " -90 0");
            world.getConnection().waitForClientboundPackets();
            context.waitTicks(5);

            // ---------------------------------------------------------------- jump boost: big ledges
            // With Jump Boost VI (God Potion) a 4-block wall is one jump: the path climbs it instead of failing.
            world.getServer().runCommand(fill(bx + 20, FEET, bz + 15, bx + 24, FEET + 3, bz + 33, "minecraft:stone"));
            world.getServer().runCommand("effect give @p minecraft:jump_boost 600 5 true");
            world.getConnection().waitForClientboundPackets();
            context.waitTicks(5);
            BlockPos ledge = new BlockPos(bx + 22, FEET + 4, bz + 27);
            PathExecutor climb = context.computeOnClient(mc -> PathExecutor.walkTo(owner, Goal.block(ledge)).seed(7));
            for (int i = 0; i < 40 && !context.computeOnClient(mc -> climb.isDone()); i++) {
                context.waitTicks(5);
            }
            String climbInfo = context.computeOnClient(mc -> climb.state() + " " + climb.failure() + " at " + mc.player.position()
                    + " path " + climb.path());
            log("jump boost climb: " + climbInfo);
            check(context.computeOnClient(mc -> climb.hasArrived()), "jump boost climb did not arrive: " + climbInfo);
            check(context.computeOnClient(mc -> {
                List<PathNode> nodes = climb.path();
                for (int i = 1; i < nodes.size(); i++) {
                    if (nodes.get(i).y() - nodes.get(i - 1).y() >= 4) {
                        return true;
                    }
                }
                return false;
            }), "jump boost path has no 4-block ascend: " + climbInfo);
            world.getServer().runCommand("effect clear @p minecraft:jump_boost");
            world.getConnection().waitForClientboundPackets();

            // ---------------------------------------------------------------- autostep: whole blocks without a jump
            // The Autostep Talisman raises the step height: the same wall with a block cut off per step is walked up.
            for (int i = 0; i < 3; i++) {
                world.getServer().runCommand(fill(bx + 20 + i, FEET + 1 + i, bz + 15, bx + 20 + i, FEET + 3, bz + 33, "minecraft:air"));
            }
            world.getServer().runCommand("attribute @p minecraft:step_height base set 1.0");
            world.getServer().runCommand("tp @p " + (bx + 16.5) + " " + FEET + " " + (bz + 27.5) + " -90 0");
            world.getConnection().waitForClientboundPackets();
            context.waitTicks(5);
            BlockPos top = new BlockPos(bx + 23, FEET + 4, bz + 27);
            PathExecutor steps = context.computeOnClient(mc -> PathExecutor.walkTo(owner, Goal.block(top)).seed(7));
            double fastestUp = 0;
            for (int i = 0; i < 200 && !context.computeOnClient(mc -> steps.isDone()); i++) {
                context.waitTicks(1);
                fastestUp = Math.max(fastestUp, context.computeOnClient(mc -> mc.player.getDeltaMovement().y));
            }
            String stepsInfo = context.computeOnClient(mc -> steps.state() + " " + steps.failure() + " step height "
                    + mc.player.maxUpStep() + " path " + steps.path());
            log("autostep climb: " + stepsInfo);
            check(context.computeOnClient(mc -> steps.hasArrived()), "autostep climb did not arrive: " + stepsInfo);
            check(context.computeOnClient(mc -> steps.path().stream().filter(n -> n.move() == PathNode.Move.STEP).count()) == 4,
                    "autostep path does not walk up the four blocks: " + stepsInfo);
            check(fastestUp < 0.1, "jumped (" + fastestUp + " up) with autostep: " + stepsInfo);
            world.getServer().runCommand("attribute @p minecraft:step_height base reset");
            world.getConnection().waitForClientboundPackets();

            // ---------------------------------------------------------------- rotation manager
            Object rotOwner = new Object();
            context.runOnClient(mc -> {
                mc.player.setYRot(-90f);
                mc.player.setXRot(0f);
                RotationManager.lookAt(rotOwner, 45f, 30f, RotationManager.PRIORITY_NORMAL, 8f)
                        .easing(RotationRequest.Easing.LINEAR);
            });
            List<float[]> trace = new ArrayList<>();
            for (int i = 0; i < 30; i++) {
                context.waitTicks(1);
                trace.add(context.computeOnClient(mc -> new float[] {mc.player.getYRot(), mc.player.getXRot()}));
            }
            for (int i = 1; i < trace.size(); i++) {
                float dy = Rotation.wrap(trace.get(i)[0] - trace.get(i - 1)[0]);
                float dp = trace.get(i)[1] - trace.get(i - 1)[1];
                check(Math.sqrt(dy * dy + dp * dp) <= 8.05, "linear step exceeded speed at tick " + i);
            }
            check(context.computeOnClient(mc -> RotationManager.isOnTarget(0.5f)), "rotation did not converge: "
                    + trace.get(trace.size() - 1)[0] + "/" + trace.get(trace.size() - 1)[1]);
            context.takeScreenshot("fw_02_rotation_on_target");

            // Between two ticks the player's own view is drawn on the way from one rotation to the next.
            Object viewOwner = new Object();
            context.runOnClient(mc -> RotationManager.lookAt(viewOwner, 120f, 0f, RotationManager.PRIORITY_AIM, 12f));
            context.waitTicks(4);
            float[] view = context.computeOnClient(mc -> new float[] {mc.player.yRotO, mc.player.getViewYRot(0f),
                    mc.player.getViewYRot(0.5f), mc.player.getViewYRot(1f), mc.player.getYRot()});
            check(view[4] - view[0] > 1f, "not turning: " + java.util.Arrays.toString(view));
            check(Math.abs(view[1] - view[0]) < 0.01f && Math.abs(view[3] - view[4]) < 0.01f
                    && view[2] > view[0] + 0.2f && view[2] < view[4] - 0.2f, "the view jumps: " + java.util.Arrays.toString(view));
            context.runOnClient(mc -> RotationManager.cancelAll(viewOwner));
            context.waitTicks(20);

            // Higher priority wins; cancelling it falls back to the lower one.
            Object aimOwner = new Object();
            context.runOnClient(mc -> RotationManager.lookAt(aimOwner, -45f, -10f, RotationManager.PRIORITY_AIM, 30f));
            context.waitTicks(15);
            float[] hi = context.computeOnClient(mc -> new float[] {Rotation.wrap(mc.player.getYRot()), mc.player.getXRot()});
            check(Math.abs(hi[0] + 45f) < 1f && Math.abs(hi[1] + 10f) < 1f, "priority request did not win: " + hi[0] + "/" + hi[1]);
            context.runOnClient(mc -> RotationManager.cancelAll(aimOwner));
            context.waitTicks(20);
            check(context.computeOnClient(mc -> RotationManager.isOnTarget(0.5f)
                    && Math.abs(Rotation.wrap(mc.player.getYRot()) - 45f) < 0.5f), "did not fall back to lower priority");
            context.runOnClient(mc -> RotationManager.cancelAll(rotOwner));

            // Free Look: the manager turns the player, never the camera.
            Module freelook = module("Free Look");
            int slotBefore = context.computeOnClient(mc -> mc.player.getInventory().getSelectedSlot());
            context.runOnClient(mc -> freelook.setEnabled(true));
            context.waitTicks(3);
            float camBefore = context.computeOnClient(mc -> mc.gameRenderer.mainCamera().yRot());
            context.runOnClient(mc -> RotationManager.lookAt(rotOwner, 135f, 0f, RotationManager.PRIORITY_NORMAL, 20f));
            context.waitTicks(15);
            float[] fl = context.computeOnClient(mc -> new float[] {Rotation.wrap(mc.player.getYRot()),
                    mc.gameRenderer.mainCamera().yRot()});
            context.takeScreenshot("fw_03_rotation_under_freelook");
            context.runOnClient(mc -> {
                RotationManager.cancelAll(rotOwner);
                freelook.setEnabled(false);
            });
            check(Math.abs(fl[0] - 135f) < 1f, "player did not turn under Free Look: " + fl[0]);
            check(Math.abs(Rotation.wrap(fl[1] - camBefore)) < 1f, "camera moved under Free Look: " + camBefore + " -> " + fl[1]);

            // It gives back the perspective and camera distance it found; the wheel zooms instead of changing the slot.
            // The zoom glides in real time, which ticks here may outrun: wait for the distance, not a number of ticks.
            double distanceBefore = 6.5;
            for (CameraType perspective : List.of(CameraType.FIRST_PERSON, CameraType.THIRD_PERSON_FRONT)) {
                context.runOnClient(mc -> {
                    mc.options.setCameraType(perspective);
                    mc.player.getAttribute(Attributes.CAMERA_DISTANCE).setBaseValue(distanceBefore);
                    mc.player.getInventory().setSelectedSlot(4);
                    freelook.setEnabled(true);
                });
                check(context.computeOnClient(mc -> mc.options.getCameraType()) == CameraType.THIRD_PERSON_BACK,
                        "Free Look from " + perspective + " is not in third person");
                context.waitFor(mc -> Math.abs(mc.player.getAttribute(Attributes.CAMERA_DISTANCE).getBaseValue() - 4.0) < 0.05, 2000);
                context.getInput().scroll(1);
                context.waitFor(mc -> mc.player.getAttribute(Attributes.CAMERA_DISTANCE).getBaseValue() < 3.8, 2000);
                int slot = context.computeOnClient(mc -> mc.player.getInventory().getSelectedSlot());
                check(slot == 4, "scrolling under Free Look changed the hotbar slot to " + slot);
                context.runOnClient(mc -> freelook.setEnabled(false));
                CameraType perspectiveAfter = context.computeOnClient(mc -> mc.options.getCameraType());
                check(perspectiveAfter == perspective, "Free Look left " + perspectiveAfter + " instead of " + perspective);
                double distanceAfter = context.computeOnClient(mc -> mc.player.getAttribute(Attributes.CAMERA_DISTANCE).getBaseValue());
                check(distanceAfter == distanceBefore, "Free Look left the camera distance at " + distanceAfter);
            }
            context.runOnClient(mc -> {
                mc.options.setCameraType(CameraType.FIRST_PERSON);
                mc.player.getAttribute(Attributes.CAMERA_DISTANCE).setBaseValue(4.0);
                mc.player.getInventory().setSelectedSlot(slotBefore);
            });

            freeCam(context, owner);

            // ---------------------------------------------------------------- input release contract
            context.runOnClient(mc -> {
                mc.player.setYRot(90f); // face back west along the course
                check(InputManager.hold(owner, InputKey.FORWARD), "hold refused");
            });
            context.waitTicks(3);
            check(context.computeOnClient(mc -> mc.options.keyUp.isDown()), "held forward is not down");
            context.runOnClient(mc -> {
                owner.setEnabled(false);
                check(!mc.options.keyUp.isDown(), "forward still down right after module disable");
                check(!InputManager.isHeld(InputKey.FORWARD), "hold survived module disable");
            });
            context.waitTicks(2);
            check(!context.computeOnClient(mc -> mc.options.keyUp.isDown()), "forward down a tick after disable");
            context.runOnClient(mc -> {
                owner.setEnabled(true);
                InputManager.hold(owner, InputKey.SNEAK);
            });
            context.waitTicks(2);
            check(context.computeOnClient(mc -> mc.options.keyShift.isDown()), "held sneak is not down");
            context.runOnClient(mc -> mc.gui.setScreen(new InventoryScreen(mc.player)));
            context.waitTicks(2);
            context.runOnClient(mc -> {
                check(!InputManager.isHeld(InputKey.SNEAK), "hold survived a screen opening");
                check(!mc.options.keyShift.isDown(), "sneak still down with a screen open");
                check(!InputManager.hold(owner, InputKey.SNEAK), "hold accepted while a screen is open");
                mc.gui.setScreen(null);
            });
            context.waitTicks(2);

            // The camera stands still too, in the middle of a turn, and finishes the turn afterwards.
            float[] turn = context.computeOnClient(mc -> {
                float from = mc.player.getYRot();
                RotationManager.lookAt(owner, from + 120, 0, RotationManager.PRIORITY_AIM, 10f);
                return new float[] {from, 0};
            });
            context.waitTicks(4);
            context.runOnClient(mc -> {
                turn[1] = mc.player.getYRot();
                check(Math.abs(turn[1] - turn[0]) > 1 && Math.abs(turn[1] - turn[0]) < 100, "not in the middle of the turn: " + (turn[1] - turn[0]));
                mc.gui.setScreen(new InventoryScreen(mc.player));
            });
            context.waitTicks(10);
            context.runOnClient(mc -> {
                check(mc.player.getYRot() == turn[1], "the camera turned with the inventory open: " + (mc.player.getYRot() - turn[1]));
                mc.gui.setScreen(null);
            });
            context.waitTicks(30);
            context.runOnClient(mc -> {
                check(Math.abs(io.github.bogdanvelicu.kelpie.util.rotation.Rotation.wrap(mc.player.getYRot() - turn[0] - 120)) < 1, "the turn did not go on after the inventory closed");
                RotationManager.cancelAll(owner);
            });

            // ---------------------------------------------------------------- container click
            BlockPos chest = goalPos.offset(2, 0, 2);
            world.getServer().runCommand("tp @p " + (goalPos.getX() + 0.5) + " " + FEET + " " + (goalPos.getZ() + 0.5));
            world.getServer().runCommand("setblock " + chest.getX() + " " + chest.getY() + " " + chest.getZ()
                    + " minecraft:chest{Items:[{Slot:0b,id:\"minecraft:diamond\",count:5}]}");
            world.getConnection().waitForClientboundPackets();
            context.waitTicks(5);
            context.runOnClient(mc -> RotationManager.lookAt(owner, Vec3.atCenterOf(chest),
                    RotationManager.PRIORITY_AIM, 20f).cancelOnTarget(0.5f));
            context.waitTicks(15);
            check(context.computeOnClient(mc -> Raycast.isLookingAt(chest)), "not looking at the chest after aiming");
            CompletableFuture<Integer> opened = context.computeOnClient(mc -> {
                InputManager.rightClick(owner);
                return ContainerWatcher.awaitOpen(t -> t.contains("Chest"), 60);
            });
            for (int i = 0; i < 30 && !opened.isDone(); i++) {
                context.waitTicks(2);
            }
            check(opened.isDone() && opened.join() >= 0, "chest did not open via rightClick");
            context.runOnClient(mc -> check(ContainerUtil.name(0).contains("Diamond"),
                    "chest slot 0 is " + ContainerUtil.name(0)));
            context.takeScreenshot("fw_04_chest_open");
            InputSequence seq = context.computeOnClient(mc -> InputSequence.of(owner)
                    .waitForContainer(t -> t.contains("Chest"), 20)
                    .shiftClickSlot(0)
                    .waitTicks(5)
                    .closeContainer()
                    .start());
            context.waitTicks(20);
            context.runOnClient(mc -> {
                check(seq.status() == InputSequence.Status.DONE, "sequence " + seq.status() + " " + seq.failure());
                check(!ContainerUtil.isOpen(), "container still open after closeContainer");
                int diamonds = 0;
                for (int i = 0; i < mc.player.getInventory().getContainerSize(); i++) {
                    if (mc.player.getInventory().getItem(i).getItem() == Items.DIAMOND) {
                        diamonds += mc.player.getInventory().getItem(i).getCount();
                    }
                }
                check(diamonds == 5, "expected 5 diamonds moved to the inventory, got " + diamonds);
            });

            // ---------------------------------------------------------------- behind the chat
            // Macros run on behind the chat (ScreenPolicy): walking, clicks and held attack, as with no screen.
            world.getServer().runCommand("tp @p " + (goalPos.getX() + 0.5) + " " + FEET + " " + (goalPos.getZ() + 0.5) + " 90 0");
            world.getConnection().waitForClientboundPackets();
            context.waitTicks(3);
            context.runOnClient(mc -> check(InputManager.hold(owner, InputKey.FORWARD), "hold refused"));
            context.waitTicks(2);
            Vec3 chatFrom = context.computeOnClient(mc -> {
                mc.gui.setScreen(new net.minecraft.client.gui.screens.ChatScreen("", false));
                check(mc.options.keyUp.isDown(), "forward let go when the chat opened");
                return mc.player.position();
            });
            context.waitTicks(10);
            context.runOnClient(mc -> {
                double walked = mc.player.position().distanceTo(chatFrom);
                check(walked > 1.0, "did not walk on behind the chat: " + walked);
                check(InputManager.isHeld(InputKey.FORWARD), "the hold did not survive the chat");
                InputManager.release(owner, InputKey.FORWARD);
            });
            context.waitTicks(5);
            BlockPos torch = context.computeOnClient(mc -> mc.player.blockPosition().west(2));
            BlockPos between = torch.east();
            world.getServer().runCommand("fill " + between.getX() + " " + between.getY() + " " + between.getZ() + " "
                    + between.getX() + " " + (between.getY() + 1) + " " + between.getZ() + " minecraft:air"); // a course wall
            world.getServer().runCommand("setblock " + torch.getX() + " " + torch.getY() + " " + torch.getZ() + " minecraft:torch");
            world.getConnection().waitForClientboundPackets();
            context.runOnClient(mc -> RotationManager.lookAt(owner, Vec3.atCenterOf(torch).add(0, -0.3, 0),
                    RotationManager.PRIORITY_AIM, 30f).cancelOnTarget(0.5f));
            context.waitTicks(15);
            context.runOnClient(mc -> {
                check(Raycast.isLookingAt(torch), "not looking at the torch at " + torch.toShortString() + " from " + mc.player.position() + " yaw " + mc.player.getYRot() + " pitch " + mc.player.getXRot() + ", crosshair on " + io.github.bogdanvelicu.kelpie.modules.common.Engage.describe(Raycast.current()) + ", block there " + mc.level.getBlockState(torch));
                check(InputManager.leftClick(owner), "click refused behind the chat");
            });
            context.waitTicks(5);
            check(context.computeOnClient(mc -> mc.level.getBlockState(torch).isAir()), "a click behind the chat did not break the torch");
            world.getServer().runCommand("setblock " + torch.getX() + " " + torch.getY() + " " + torch.getZ() + " minecraft:dirt");
            world.getConnection().waitForClientboundPackets();
            context.runOnClient(mc -> RotationManager.lookAt(owner, Vec3.atCenterOf(torch), RotationManager.PRIORITY_AIM, 30f)
                    .cancelOnTarget(0.5f));
            context.waitTicks(10);
            context.runOnClient(mc -> check(InputManager.hold(owner, InputKey.ATTACK), "attack hold refused behind the chat"));
            boolean dug = false;
            for (int i = 0; i < 40 && !dug; i++) {
                context.waitTicks(2);
                dug = context.computeOnClient(mc -> mc.level.getBlockState(torch).isAir());
            }
            context.takeScreenshot("fw_05_behind_chat");
            context.runOnClient(mc -> {
                InputManager.release(owner, InputKey.ATTACK);
                mc.gui.setScreen(null);
            });
            check(dug, "holding attack behind the chat did not dig the dirt");
            context.waitTicks(2);

            // ---------------------------------------------------------------- block scanner
            BlockPos g1 = goalPos.offset(-2, 0, -3);
            BlockPos g2 = goalPos.offset(0, 1, -3);
            BlockPos g3 = goalPos.offset(2, 0, -3);
            for (BlockPos g : List.of(g1, g2, g3)) {
                world.getServer().runCommand("setblock " + g.getX() + " " + g.getY() + " " + g.getZ() + " minecraft:gold_block");
            }
            world.getConnection().waitForClientboundPackets();
            BlockScanner.Scan[] scan = new BlockScanner.Scan[1];
            context.runOnClient(mc -> scan[0] = BlockScanner.register(owner, Blocks.GOLD_BLOCK).want(16));
            context.waitTicks(10);
            int found = context.computeOnClient(mc -> scan[0].within(16).size());
            check(found == 3, "block scanner found " + found + " gold blocks, expected 3");
            world.getServer().runCommand("setblock " + g2.getX() + " " + g2.getY() + " " + g2.getZ() + " minecraft:air");
            world.getConnection().waitForClientboundPackets();
            context.waitTicks(3);
            int after = context.computeOnClient(mc -> scan[0].within(16).size());
            check(after == 2, "scanner not updated after a block change: " + after);
            world.getServer().runCommand("setblock " + g2.getX() + " " + g2.getY() + " " + g2.getZ() + " minecraft:gold_block");
            world.getConnection().waitForClientboundPackets();
            context.waitTicks(3);
            check(context.computeOnClient(mc -> scan[0].within(16).size()) == 3, "scanner missed a placed block");

            // ---------------------------------------------------------------- entity scanner + ESP
            BlockPos pigPos = goalPos.offset(4, 0, -1);
            world.getServer().runCommand("summon minecraft:pig " + (pigPos.getX() + 0.5) + " " + FEET + " "
                    + (pigPos.getZ() + 0.5) + " {NoAI:1b}");
            world.getServer().runCommand("summon minecraft:armor_stand " + (pigPos.getX() + 0.5) + " " + (FEET + 1.2)
                    + " " + (pigPos.getZ() + 0.5)
                    + " {CustomName:\"Test Boss 10M\",CustomNameVisible:1b,Invisible:1b,NoGravity:1b,Marker:1b}");
            world.getConnection().waitForClientboundPackets();
            context.waitTicks(10);
            Optional<Entity> tagged = context.computeOnClient(mc ->
                    EntityScanner.query().within(20).withNametag("test boss").nearest());
            check(tagged.isPresent() && tagged.get() instanceof Pig, "nametag query did not find the pig: " + tagged);
            check(context.computeOnClient(mc -> EntityScanner.query().type(Pig.class).within(20).count()) == 1,
                    "type query count");
            check(context.computeOnClient(mc -> EntityScanner.nametags("Test Boss").size()) == 1, "nametags()");

            // Wall between the player and a gold block so "through walls" is visible.
            world.getServer().runCommand("fill " + (goalPos.getX() - 3) + " " + FEET + " " + (goalPos.getZ() - 2) + " "
                    + (goalPos.getX() + 3) + " " + (FEET + 2) + " " + (goalPos.getZ() - 2) + " minecraft:glass");
            world.getConnection().waitForClientboundPackets();
            AtomicBoolean drawing = new AtomicBoolean(true);
            Entity pig = tagged.get();
            context.runOnClient(mc -> {
                mc.player.setYRot(180f + 20f);
                mc.player.setXRot(20f);
                Scheduler.repeatWhile(1, () -> {
                    for (BlockPos p : scan[0].within(16)) {
                        Render3D.blockBox(p, 0xFFFFD700, 0x40FFD700, true);
                        Render3D.text("gold", Vec3.atCenterOf(p).add(0, 0.8, 0), 0xFFFFFFFF, 0.5f, true);
                    }
                    Render3D.entityBox(pig, 0xFFFF55FF, 0x30FF55FF, true);
                    Render3D.tracerToEntity(pig, 0xFFFF55FF);
                    Render3D.nametag(pig, "ESP: pig", 0xFFFF55FF, true);
                    Render3D.line(Vec3.atCenterOf(g1), Vec3.atCenterOf(g3), 0xFF00FF00, false);
                    return drawing.get();
                });
            });
            context.waitTicks(10);
            context.takeScreenshot("fw_05_esp_primitives");
            // Shapes are drawn in every frame of the world, the HUD hidden too (F1).
            long shownBefore = context.computeOnClient(mc -> Render3D.submittedFrames());
            long framesBefore = context.computeOnClient(mc -> Render3D.worldFrames());
            context.runOnClient(mc -> { if (!mc.gui.hud.isHidden()) mc.gui.hud.toggle(); });
            context.waitTicks(10);
            long shownHidden = context.computeOnClient(mc -> Render3D.submittedFrames()) - shownBefore;
            long framesHidden = context.computeOnClient(mc -> Render3D.worldFrames()) - framesBefore;
            context.runOnClient(mc -> { if (mc.gui.hud.isHidden()) mc.gui.hud.toggle(); });
            check(framesHidden > 0 && shownHidden >= framesHidden - 1,
                    "ESP drawn in " + shownHidden + " of " + framesHidden + " frames with the HUD hidden");
            drawing.set(false);

            // ---------------------------------------------------------------- cleanup contract
            int scansBefore = context.computeOnClient(mc -> BlockScanner.activeScans());
            context.runOnClient(mc -> {
                InputManager.hold(owner, InputKey.FORWARD);
                RotationManager.lookAt(owner, 0f, 0f, RotationManager.PRIORITY_NORMAL, 5f);
            });
            context.waitTicks(2);
            context.runOnClient(mc -> {
                owner.setEnabled(false);
                check(!InputManager.holdsAny(owner), "keys survived disable");
                check(BlockScanner.activeScans() == scansBefore - 1, "scan not closed on disable");
                pathHud.setEnabled(false);
                rotHud.setEnabled(false);
            });
            context.waitTicks(2);
            check(context.computeOnClient(mc -> RotationManager.current() == null), "rotation survived disable");

            npcFinder(context, world);
            log("PASS");
        }
    }

    /** Length of the strips the NPC Finder walks along: several times the view distance it is tested with. */
    private static final int STRIP = 150;
    private static final int STRIP_VIEW = 4;

    /**
     * NPC Finder with NPCs that are not loaded: Jerry on the player's own island, seen, walked away from and found again
     * (then taken away and forgotten); one from the shipped list who has never been seen; and one on another island.
     */
    private static void npcFinder(ClientGameTestContext context, TestSingleplayerContext world) {
        NpcFinder finder = (NpcFinder) module("NPC Finder");
        TestSpeed.normal(); // chunks arrive in real time
        int view = context.computeOnClient(mc -> mc.options.renderDistance().get());
        context.runOnClient(mc -> mc.options.renderDistance().set(STRIP_VIEW));
        try {
            // --- just after a warp, before the server has said where this is
            context.runOnClient(mc -> {
                HypixelUtil.simulateLocation(null, null);
                check(NpcWatch.place().pending(), "an island is known: " + NpcWatch.place());
                finder.find("jerry");
                check(finder.lastMessage.contains("don't know yet which island") && finder.target() == null, "finder said: " + finder.lastMessage);
                finder.stop();
                check(finder.lastMessage.contains("No search is running"), "a search started by itself: " + finder.lastMessage);
            });

            // --- seen before, on the player's own island
            context.runOnClient(mc -> {
                HypixelUtil.simulateLocation("Private Island", "Your Island");
                check(NpcWatch.place().island().isEmpty(), "without a sidebar title this could be anybody's island");
            });
            title(context, world, "SKYBLOCK GUEST");
            check(context.computeOnClient(mc -> NpcWatch.place().island().isEmpty()), "a visited island taken for the own one");
            title(context, world, "SKYBLOCK");
            check(context.computeOnClient(mc -> NpcWatch.place().island().equals("private_island")), "not on the own island");
            context.runOnClient(mc -> {
                finder.find("jerry"); // only the one in the Rift is known
                check(finder.lastMessage.contains("Jerry hasn't been seen on your island yet") && finder.target() == null,
                        "finder said: " + finder.lastMessage);
                finder.stop();
                check(finder.lastMessage.contains("No search is running"), "a search started by itself: " + finder.lastMessage);
            });
            strip(world, 10, 300, "Jerry");
            goTo(context, world, 14, 300);
            waitUntil(context, 15, () -> NpcWatch.known(List.of()).stream().anyMatch(e -> e.source() == NpcDirectory.Source.REMEMBERED
                    && e.spot().name().equals("Jerry")), "Jerry was not remembered");
            goTo(context, world, 10 + STRIP, 300);
            waitUntil(context, 15, () -> !chunkLoaded(10, 300) && NpcWatch.loaded().isEmpty(), "Jerry is still loaded");
            context.runOnClient(mc -> {
                finder.find("jerry");
                check(finder.lastMessage.contains("Walking to"), "finder said: " + finder.lastMessage);
                check(finder.target() != null && !finder.targetInSight(), "nobody is marked");
            });
            context.waitTicks(20);
            context.takeScreenshot("fw_07_npc_finder_far");
            waitUntil(context, 90, () -> finder.target() == null, "never got to Jerry");
            checkArrived(context, finder, "Jerry", 10, 300);

            // --- the same, but he is gone
            world.getServer().runCommand("kill @e[type=villager]");
            world.getServer().runCommand("kill @e[type=armor_stand]");
            goTo(context, world, 10 + STRIP, 300);
            waitUntil(context, 15, () -> !chunkLoaded(10, 300), "the strip is still loaded");
            context.runOnClient(mc -> finder.find("jerry"));
            waitUntil(context, 90, () -> finder.target() == null, "did not notice that Jerry is gone");
            context.runOnClient(mc -> {
                check(finder.lastMessage.contains("forgot"), "finder said: " + finder.lastMessage);
                finder.find("jery");
                check(finder.lastMessage.contains("Did you mean Jerry") && finder.lastMessage.contains("come near"),
                        "finder said: " + finder.lastMessage);
            });

            // --- from the shipped list, never seen: Kat stands at 10, 72, -54 in the Hub
            context.runOnClient(mc -> HypixelUtil.simulateLocation("Hub", "Village"));
            strip(world, 10, -54, "Kat");
            goTo(context, world, 10 + STRIP, -54);
            waitUntil(context, 15, () -> !chunkLoaded(10, -54), "Kat's chunk is loaded at the start");
            context.runOnClient(mc -> finder.find("kat"));
            check(context.computeOnClient(mc -> finder.target() != null && finder.target().x() == 10.5), "Kat is not marked: " + finder.lastMessage);
            waitUntil(context, 90, finder::targetInSight, "Kat never came into sight");
            waitUntil(context, 90, () -> finder.target() != null && finder.target().pos().distanceTo(
                    net.minecraft.client.Minecraft.getInstance().player.position()) < 12, "never got near Kat");
            log("near Kat: " + context.computeOnClient(mc -> mc.player.position() + " on ground " + mc.player.onGround() + ", pitch " + mc.player.getXRot()));
            context.takeScreenshot("fw_08_npc_finder_in_sight");
            waitUntil(context, 90, () -> finder.target() == null, "never got to Kat");
            checkArrived(context, finder, "Kat", 10, -54);

            // --- a macro has control, also one that stands still: marked, not walked to
            goTo(context, world, 10 + STRIP, -54);
            macroInControl(context, finder);

            // --- no way there: the walk ends, the marker does not
            world.getServer().runCommand(fill(60, 72, -58, 60, 76, -50, "minecraft:stone"));
            goTo(context, world, 10 + STRIP, -54);
            context.runOnClient(mc -> finder.find("kat"));
            waitUntil(context, 120, () -> finder.walk() == null, "still walking behind a wall");
            context.runOnClient(mc -> {
                check(finder.lastMessage.contains("marker stays"), "finder said: " + finder.lastMessage);
                check(finder.target() != null, "the marker went away with the walk");
                check(mc.player.getX() < 70, "did not walk as near as it could: " + mc.player.position());
                finder.stop();
                check(finder.target() == null, "stop left the marker");
            });

            // --- two of one name: the one in sight is not taken for the listed one far from it
            context.runOnClient(mc -> HypixelUtil.simulateLocation("Hub", "Village"));
            goTo(context, world, 10 + STRIP, -54);
            tag(world, "Weaponsmith", 10 + STRIP - 6, -54);
            waitUntil(context, 15, () -> !NpcWatch.loaded().isEmpty(), "the second Weaponsmith is not in sight");
            context.runOnClient(mc -> {
                finder.find("weaponsmith");
                check(finder.lastMessage.contains("2 NPCs match") && finder.target() == null, "finder said: " + finder.lastMessage);
                finder.pick(2);
                check(finder.lastMessage.contains("about") && finder.lastMessage.contains("out of date"), "sold as certain: " + finder.lastMessage);
            });
            context.waitTicks(25);
            context.runOnClient(mc -> {
                check(finder.target() != null && finder.target().x() < 0 && !finder.targetInSight(), "went for the wrong one: " + finder.target());
                finder.stop();
                long[] us = new long[4];
                for (int i = 0; i < us.length; i++) {
                    long t = System.nanoTime();
                    NpcWatch.completions("weap".substring(0, i + 1));
                    us[i] = (System.nanoTime() - t) / 1000;
                }
                log("completing a name, microseconds per letter: " + java.util.Arrays.toString(us));
            });

            // --- a listed one who is not there any more
            world.getServer().runCommand("kill @e[type=armor_stand]");
            world.getServer().runCommand("forceload add -60 -95 -40 -75");
            world.getServer().runCommand(fill(-60, 68, -95, -40, 68, -75, "minecraft:stone"));
            world.getServer().runCommand(fill(-60, 69, -95, -40, 74, -75, "minecraft:air"));
            world.getServer().runCommand("forceload remove all");
            world.getServer().runCommand("tp @p -46.5 69 -85.5 90 0");
            waitUntil(context, 15, () -> chunkLoaded(-51, -86) && NpcWatch.loaded().isEmpty(), "not at the Weaponsmith's");
            context.runOnClient(mc -> {
                finder.find("weaponsmith");
                if (finder.target() == null) {
                    finder.pick(2); // the one from above was remembered
                }
            });
            waitUntil(context, 30, () -> finder.target() == null, "did not notice that he is gone");
            check(context.computeOnClient(mc -> finder.lastMessage.contains("isn't here any more")), "finder said: " + finder.lastMessage);
            context.runOnClient(mc -> {
                // The other one, seen above, is the only one left; the empty spot is no second match.
                long listed = NpcWatch.known(List.of()).stream().filter(e -> e.spot().name().equals("Weaponsmith") && e.spot().island().equals("hub")
                        && e.source() == NpcDirectory.Source.SHIPPED).count();
                boolean other = NpcWatch.known(List.of()).stream().anyMatch(e -> e.spot().name().equals("Weaponsmith")
                        && e.source() == NpcDirectory.Source.REMEMBERED);
                check(!other || listed == 0, "the empty spot is still offered");
                log("other Weaponsmith remembered: " + other + ", listed: " + listed);
            });

            // --- on another island: only named, and marked once the player is there
            context.runOnClient(mc -> {
                finder.find("sorhen");
                check(finder.lastMessage.contains("Dwarven Mines") && finder.target() == null, "finder said: " + finder.lastMessage);
                HypixelUtil.simulateLocation("Dwarven Mines", "Dwarven Village");
            });
            waitUntil(context, 15, () -> finder.target() != null, "did not go on after arriving");
            context.runOnClient(mc -> finder.setEnabled(false));
            areaSinceChange(context, world);
            log("npc finder: ok");
        } finally {
            context.runOnClient(mc -> {
                HypixelUtil.simulateLocation(null, null);
                mc.options.renderDistance().set(view);
            });
            TestSpeed.fast();
        }
    }

    /** The sidebar's title, sent by the server as on Hypixel. */
    private static void title(ClientGameTestContext context, TestSingleplayerContext world, String text) {
        if (context.computeOnClient(mc -> HypixelUtil.sidebarTitle().isEmpty())) {
            world.getServer().runCommand("scoreboard objectives add kelpie dummy \"" + text + "\"");
            world.getServer().runCommand("scoreboard objectives setdisplay sidebar kelpie");
        } else {
            world.getServer().runCommand("scoreboard objectives modify kelpie displayname \"" + text + "\"");
        }
        waitUntil(context, 10, () -> HypixelUtil.sidebarTitle().equals(text), "no sidebar title " + text);
    }

    private static void macroInControl(ClientGameTestContext context, NpcFinder finder) {
        enum S { IDLE }
        Module macro = new io.github.bogdanvelicu.kelpie.module.MacroModule<S>("Test Macro", Category.MISC, "stands still", S.IDLE) {
        };
        List<Module> modules = registered();
        context.runOnClient(mc -> {
            modules.add(macro);
            macro.setEnabled(true);
            finder.find("kat");
            check(finder.target() != null && finder.walk() == null, "walks while a macro runs: " + finder.lastMessage);
            check(finder.lastMessage.contains("Stop the running macro"), "finder said: " + finder.lastMessage);
            macro.setEnabled(false);
            finder.find("kat");
            check(finder.walk() != null, "does not walk: " + finder.lastMessage);
        });
        context.waitTicks(10);
        context.runOnClient(mc -> macro.setEnabled(true));
        context.waitTicks(3);
        context.runOnClient(mc -> {
            check(finder.walk() == null && finder.target() != null, "a macro was started, walk: " + finder.walk() + ", target: " + finder.target());
            check(finder.lastMessage.contains("marker stays"), "finder said: " + finder.lastMessage);
            macro.setEnabled(false);
            modules.remove(macro);
            finder.stop();
        });
    }

    @SuppressWarnings("unchecked")
    private static List<Module> registered() {
        try {
            var f = ModuleManager.class.getDeclaredField("MODULES");
            f.setAccessible(true);
            return (List<Module>) f.get(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** The tab list goes on showing the last island after a change of world; only a line sent since then counts for NPCs. */
    private static void areaSinceChange(ClientGameTestContext context, TestSingleplayerContext world) {
        context.runOnClient(mc -> {
            HypixelUtil.simulateLocation(null, null);
            check(HypixelUtil.areaSinceChange().isEmpty(), "an area without a line");
            areaLine("Area: Hub");
            check(HypixelUtil.area().equals("Hub") && HypixelUtil.areaSinceChange().equals("Hub") && NpcWatch.place().island().equals("hub"),
                    "the line was not read: " + HypixelUtil.area());
        });
        var from = context.computeOnClient(mc -> mc.level);
        world.getServer().runCommand("execute in minecraft:the_nether run tp @p 0 128 0");
        waitUntil(context, 30, () -> net.minecraft.client.Minecraft.getInstance().level != from, "did not get to the Nether");
        context.waitTicks(100); // longer than any guess at how long the server takes
        context.runOnClient(mc -> {
            check(HypixelUtil.area().equals("Hub"), "the other users' area went away");
            check(HypixelUtil.areaSinceChange().isEmpty() && NpcWatch.place().island().isEmpty(), "the last island's line still counts");
            areaLine("Dungeon: Catacombs");
            check(HypixelUtil.areaSinceChange().equals("Catacombs") && NpcWatch.place().island().isEmpty(), "a dungeon has a place for NPCs");
            areaLine("Area: Dwarven Mines");
            check(NpcWatch.place().island().equals("mining_3"), "the new line does not count");
            areaLine(null);
        });
        world.getServer().runCommand("execute in minecraft:overworld run tp @p 0.5 " + FEET + " 0.5");
        waitUntil(context, 30, () -> net.minecraft.client.Minecraft.getInstance().level.dimension()
                == net.minecraft.world.level.Level.OVERWORLD, "did not get back");
    }

    /** The packet that gives a tab-list entry its text; client thread. */
    private static void areaLine(String text) {
        var mc = net.minecraft.client.Minecraft.getInstance();
        var profile = mc.player.getGameProfile();
        var packet = new net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket(java.util.EnumSet.of(
                net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket.Action.UPDATE_DISPLAY_NAME), List.of());
        try {
            var f = packet.getClass().getDeclaredField("entries");
            f.setAccessible(true);
            f.set(packet, List.of(new net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket.Entry(profile.id(), profile,
                    true, 0, net.minecraft.world.level.GameType.SURVIVAL,
                    text == null ? null : net.minecraft.network.chat.Component.literal(text), true, 0, null)));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        mc.getConnection().handlePlayerInfoUpdate(packet);
    }

    /** A floor at y 71 from x to x + STRIP with a wall to walk around in the middle, and an NPC on its near end. */
    private static void strip(TestSingleplayerContext world, int x, int z, String npc) {
        var s = world.getServer();
        s.runCommand("forceload add " + (x - 4) + " " + (z - 4) + " " + (x + STRIP + 4) + " " + (z + 4));
        s.runCommand(fill(x - 4, 71, z - 4, x + STRIP + 4, 71, z + 4, "minecraft:stone"));
        s.runCommand(fill(x - 4, 72, z - 4, x + STRIP + 4, 80, z + 4, "minecraft:air"));
        s.runCommand(fill(x + 75, 72, z - 4, x + 75, 75, z + 2, "minecraft:stone"));
        String at = (x + 0.5) + " %s " + (z + 0.5);
        tag(world, npc, x, z);
        s.runCommand("summon minecraft:villager " + at.formatted("72") + " {NoAI:1b,Silent:1b,Invulnerable:1b}");
        s.runCommand("forceload remove all");
    }

    /** The floating name of an NPC with its "CLICK" line, over a floor at y 71. */
    private static void tag(TestSingleplayerContext world, String npc, int x, int z) {
        String[] lines = {npc, "CLICK"};
        for (int i = 0; i < lines.length; i++) {
            world.getServer().runCommand("summon minecraft:armor_stand " + (x + 0.5) + " " + (74.3 - 0.3 * i) + " " + (z + 0.5)
                    + " {Marker:1b,Invisible:1b,NoGravity:1b,CustomNameVisible:1b,CustomName:\"" + lines[i] + "\"}");
        }
    }

    private static void goTo(ClientGameTestContext context, TestSingleplayerContext world, int x, int z) {
        world.getServer().runCommand("tp @p " + (x + 0.5) + " 72 " + (z + 0.5) + " 90 0");
        world.getConnection().waitForClientboundPackets();
        context.waitTicks(20);
        world.getConnection().waitForChunksRender();
        waitUntil(context, 15, () -> chunkLoaded(x, z), "no chunk after teleporting");
    }

    private static boolean chunkLoaded(int x, int z) {
        return net.minecraft.client.Minecraft.getInstance().level.getChunkSource().getChunkNow(x >> 4, z >> 4) != null;
    }

    private static void checkArrived(ClientGameTestContext context, NpcFinder finder, String name, int x, int z) {
        context.runOnClient(mc -> {
            check(finder.lastMessage.contains("Here is " + name), "finder said: " + finder.lastMessage);
            double d = mc.player.position().distanceTo(new Vec3(x + 0.5, 72, z + 0.5));
            check(d < 4, "stopped " + d + " blocks from " + name);
        });
    }

    private static void waitUntil(ClientGameTestContext context, int seconds, java.util.function.BooleanSupplier done, String or) {
        for (int i = 0; i < seconds * 4; i++) {
            if (context.computeOnClient(mc -> done.getAsBoolean())) {
                return;
            }
            context.waitTicks(5);
        }
        throw new AssertionError(or + "; " + context.computeOnClient(mc -> "at " + mc.player.position() + ", finder: "
                + ((NpcFinder) module("NPC Finder")).lastMessage));
    }

    /**
     * Free Cam: the player's keys fly the camera and a macro's keys move the player; the player's clicks are kept from
     * the game and a macro's are not; right-clicking a player looks through their eyes until sneak or until they are gone.
     */
    private static void freeCam(ClientGameTestContext context, Module owner) {
        FreeCam cam = (FreeCam) module("Free Cam");
        AtomicInteger uses = new AtomicInteger();
        UseItemEvents.register(() -> {
            uses.incrementAndGet();
            return false;
        });
        Vec3 player = context.computeOnClient(mc -> mc.player.position());
        float yaw = context.computeOnClient(mc -> mc.player.getYRot());
        context.runOnClient(mc -> {
            cam.setEnabled(true);
            check(cam.cameraPosition().equals(mc.player.getEyePosition()), "Free Cam starts at " + cam.cameraPosition());
        });

        // 20 blocks a second is a block a tick.
        Vec3 eye = context.computeOnClient(mc -> cam.cameraPosition());
        context.getInput().holdKeyFor(o -> o.keyUp, 6);
        context.getInput().holdKeyFor(o -> o.keyJump, 3);
        context.waitTicks(2);
        Vec3 flown = context.computeOnClient(mc -> cam.cameraPosition()).subtract(eye);
        check(Math.abs(flown.horizontalDistance() - 6) < 1.1 && Math.abs(flown.y - 3) < 1.1, "Free Cam flew " + flown);
        check(context.computeOnClient(mc -> mc.player.position().equals(player) && mc.player.getYRot() == yaw),
                "the player moved with the Free Cam");
        double off = context.computeOnClient(mc -> mc.gameRenderer.mainCamera().position().distanceTo(cam.cameraPosition()));
        check(off < 1e-3, "the camera is " + off + " blocks from the Free Cam");
        context.takeScreenshot("fw_04_free_cam");

        Vec3 parked = context.computeOnClient(mc -> cam.cameraPosition());
        context.runOnClient(mc -> InputManager.hold(owner, InputKey.BACK, 5));
        context.waitTicks(8);
        check(context.computeOnClient(mc -> mc.player.position().distanceTo(player)) > 0.3, "a macro's key did not move the player");
        check(context.computeOnClient(mc -> cam.cameraPosition()).equals(parked), "a macro's key moved the Free Cam");

        uses.set(0);
        context.getInput().pressKey(o -> o.keyUse);
        context.getInput().holdKeyFor(o -> o.keyUse, 8);
        context.waitTicks(2);
        check(uses.get() == 0, "the player's right click reached the game " + uses + " times");
        context.runOnClient(mc -> InputManager.rightClick(owner));
        context.getInput().pressKey(o -> o.keyUse); // in the same tick
        context.waitTicks(2);
        check(uses.get() == 1, "a macro's right click reached the game " + uses + " times");

        // Another player four blocks in front of the camera, further than one can hit and behind a wall, looking elsewhere.
        SolversGameTest.set(cam, "Spectate on Right-Click", true);
        Vec3 at = parked.add(new Rotation(yaw, 0).direction().scale(4)).subtract(0, 1.62, 0);
        BlockPos wall = BlockPos.containing(parked.add(new Rotation(yaw, 0).direction().scale(2)));
        context.runOnClient(mc -> mc.level.setBlock(wall, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3));
        for (boolean sneak : new boolean[] {true, false}) {
            var other = MiningGameTest.remotePlayer(context, "Spectated", java.util.UUID.randomUUID(), at.x, at.y, at.z);
            context.runOnClient(mc -> {
                other.setNoGravity(true);
                other.setYHeadRot(yaw + 90);
            });
            context.waitTicks(3);
            context.getInput().pressKey(o -> o.keyUse);
            context.waitTicks(3);
            check(context.computeOnClient(mc -> cam.spectated()) == other, "right click did not look through the other player's eyes");
            context.runOnClient(mc -> {
                var camera = mc.gameRenderer.mainCamera();
                check(camera.position().distanceTo(other.getEyePosition()) < 0.05, "the camera is not in the other player's eyes");
                check(Math.abs(Rotation.wrap(camera.yRot() - yaw - 90)) < 1, "the camera does not look where they look");
                check(mc.getCameraEntity() == mc.player, "vanilla's camera entity changed, which stops the player's movement");
            });
            if (sneak) {
                context.takeScreenshot("fw_04_free_cam_spectating");
                context.getInput().holdKeyFor(o -> o.keyShift, 4);
            }
            context.runOnClient(mc -> mc.level.removeEntity(other.getId(), Entity.RemovalReason.DISCARDED));
            context.waitTicks(2);
            check(context.computeOnClient(mc -> cam.spectated()) == null, "still spectating");
            check(context.computeOnClient(mc -> cam.cameraPosition()).equals(parked), "the camera is not back where it was");
        }
        context.runOnClient(mc -> mc.level.setBlock(wall, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3));
        SolversGameTest.set(cam, "Spectate on Right-Click", false);

        context.runOnClient(mc -> cam.setEnabled(false));
        context.waitTicks(2);
        double left = context.computeOnClient(mc -> mc.gameRenderer.mainCamera().position().distanceTo(mc.player.getEyePosition()));
        check(left < 0.05, "the camera stayed " + left + " blocks from the player");
        log("free cam: ok");
    }

    private static void buildCourse(TestSingleplayerContext world, int bx, int bz) {
        var s = world.getServer();
        s.runCommand("difficulty peaceful");
        s.runCommand("gamemode survival @p");
        s.runCommand("time set noon");
        s.runCommand("weather clear");
        // Platform and headroom.
        s.runCommand(fill(bx - 3, FLOOR, bz - 6, bx + 32, FLOOR, bz + 6, "minecraft:stone"));
        s.runCommand(fill(bx - 3, FEET, bz - 6, bx + 32, FEET + 6, bz + 6, "minecraft:air"));
        // A wall across most of the width at x+8 — the path must go around it near z+4..z+6.
        s.runCommand(fill(bx + 8, FEET, bz - 6, bx + 8, FEET + 2, bz + 3, "minecraft:cobblestone"));
        // A raised section (one-block step up) from x+12 to x+22.
        s.runCommand(fill(bx + 12, FEET, bz - 6, bx + 22, FEET, bz + 6, "minecraft:oak_planks"));
        // A one-block gap over a deep pit at x+17 across the whole width.
        s.runCommand(fill(bx + 17, FLOOR - 40, bz - 6, bx + 17, FEET, bz + 6, "minecraft:air"));
        // Marker under the goal.
        s.runCommand(fill(bx + 26, FLOOR, bz, bx + 26, FLOOR, bz, "minecraft:emerald_block"));
    }

    private static String fill(int x1, int y1, int z1, int x2, int y2, int z2, String block) {
        return "fill " + x1 + " " + y1 + " " + z1 + " " + x2 + " " + y2 + " " + z2 + " " + block;
    }

    private static Module module(String name) {
        for (Module m : ModuleManager.getModules()) {
            if (m.getName().equals(name)) {
                return m;
            }
        }
        throw new AssertionError("module not registered: " + name);
    }

    private static void check(boolean ok, String message) {
        if (!ok) {
            throw new AssertionError(message);
        }
    }

    private static void log(String s) {
        System.out.println("[framework-gametest] " + s);
    }
}
