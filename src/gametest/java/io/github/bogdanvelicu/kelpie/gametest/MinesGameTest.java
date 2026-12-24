package io.github.bogdanvelicu.kelpie.gametest;

import io.github.bogdanvelicu.kelpie.module.Category;
import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.modules.mining.MiningBlocks;
import io.github.bogdanvelicu.kelpie.modules.mining.MiningMacro;
import io.github.bogdanvelicu.kelpie.modules.mining.commissions.CommissionMacroBase;
import io.github.bogdanvelicu.kelpie.util.path.Goal;
import io.github.bogdanvelicu.kelpie.util.path.PathExecutor;
import io.github.bogdanvelicu.kelpie.util.path.PathNode;
import io.github.bogdanvelicu.kelpie.util.path.PathResult;
import io.github.bogdanvelicu.kelpie.util.path.PathSettings;
import io.github.bogdanvelicu.kelpie.util.path.Pathfinder;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

/**
 * The Dwarven Mines, offline: the chunks of a Bobby cache of the Mines are copied into a fresh test world, and the
 * server side stands in for Hypixel's Aspect of the Void (Instant Transmission: 8 blocks along the look, stopping
 * before anything solid, 23 mana) and its actionbar (mana as {@code 540/540 Mana}, 2% regen a second). Then:
 * <ol>
 *   <li>route searches from the Dwarven Village to every Emissary and commission area, on foot and with flights
 *       (Jump Boost VI, as with a God Potion), logged as a table;</li>
 *   <li>a real walk to the Royal Mines Emissary with teleports, timed, against the same walk on foot;</li>
 *   <li>the vein-centre stand spot near the Upper Mines and Cliffside Veins.</li>
 * </ol>
 * Only runs when named ({@code -Psuites=mines}). The cache defaults to the Prism instance's Bobby folder for the
 * Mines; override with {@code -PminesCache=<folder with r.*.mca>}. Screenshots: {@code mines_*}.
 */
public class MinesGameTest implements FabricClientGameTest {
    static final String DEFAULT_CACHE = System.getenv("APPDATA")
            + "/PrismLauncher/instances/26.2 Fabric/minecraft/.bobby/hypixel.net/0/minecraft/overworld/2";
    static final Vec3 VILLAGE = new Vec3(-30.5, 200, -121.5);
    static final int MANA_MAX = 540;
    static final int MANA_HOP = 23;

    record Dest(String name, BlockPos pos, int radius) {
    }

    static final List<Dest> DESTS = List.of(
            new Dest("Lilith (Lava Springs)", new BlockPos(58, 198, -8), 3),
            new Dest("Ceanna (Cliffside Veins)", new BlockPos(42, 134, 22), 3),
            new Dest("Carlton (Rampart's Quarry)", new BlockPos(-72, 153, -10), 3),
            new Dest("Fraiser (Upper Mines)", new BlockPos(-132, 174, -50), 3),
            new Dest("Wilson (Royal Mines)", new BlockPos(171, 150, 31), 3),
            new Dest("Braum (Crystal Hollows entrance)", new BlockPos(89, 198, -92), 3),
            new Dest("area Lava Springs", new BlockPos(60, 197, -15), 4),
            new Dest("area Cliffside Veins", new BlockPos(40, 128, 40), 4),
            new Dest("area Rampart's Quarry", new BlockPos(-100, 150, -20), 4),
            new Dest("area Royal Mines", new BlockPos(130, 154, 30), 4));

    // --- server-side stand-ins for Hypixel (registered once; only active while a mines test runs) ----

    static volatile boolean simulate;
    static volatile int mana = MANA_MAX;
    static volatile int teleports;
    static Vec3 lastLanding;
    static int lastLandTick;
    private static boolean hooked;

    /** Turns the server's Aspect of the Void and mana bar on or off, with full mana, for any suite. */
    static void simulateAotv(boolean on) {
        hook();
        mana = MANA_MAX;
        teleports = 0;
        lastLanding = null;
        simulate = on;
    }

    private static void hook() {
        if (hooked) {
            return;
        }
        hooked = true;
        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (!simulate || level.isClientSide() || !(player instanceof ServerPlayer sp)) {
                return InteractionResult.PASS;
            }
            ItemStack held = player.getItemInHand(hand);
            if (!held.getHoverName().getString().contains("Aspect of the Void")) {
                return InteractionResult.PASS;
            }
            if (mana < MANA_HOP) {
                sp.sendSystemMessage(Component.literal("NOT ENOUGH MANA"), true);
                return InteractionResult.FAIL;
            }
            mana -= MANA_HOP;
            // As Hypixel does it (see Transmission): block-snapped, and a quick follow-up click starts from the last
            // landing rather than where the player has fallen to.
            int now = sp.level().getServer().getTickCount();
            Vec3 from = lastLanding != null && now - lastLandTick <= 10 ? lastLanding : player.position();
            int[] l = io.github.bogdanvelicu.kelpie.util.path.Transmission.hop(io.github.bogdanvelicu.kelpie.util.path.Transmission.Free.of(level),
                    from.x, from.y, from.z, io.github.bogdanvelicu.kelpie.util.path.Transmission.dir(player.getYRot(), player.getXRot()), 8.0);
            Vec3 to = new Vec3(l[0] + 0.5, l[1], l[2] + 0.5);
            if (to.distanceTo(from) >= 0.5) {
                sp.teleportTo(to.x, to.y, to.z);
                sp.resetFallDistance();
                lastLanding = to;
                lastLandTick = now;
                teleports++;
            }
            return InteractionResult.SUCCESS;
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (!simulate || server.getTickCount() % 10 != 0) {
                return;
            }
            if (server.getTickCount() % 20 == 0) {
                mana = Math.min(MANA_MAX, mana + MANA_MAX / 50);
            }
            String bar = String.format(Locale.ROOT, "1,250/1,250     612     %d/%d Mana", mana, MANA_MAX);
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                p.sendSystemMessage(Component.literal(bar), true);
            }
        });
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        if (Suites.skipUnlessNamed("mines")) {
            return;
        }
        Path cache = Path.of(System.getProperty("kelpie.minesCache", DEFAULT_CACHE));
        if (!Files.isRegularFile(cache.resolve("r.0.0.mca"))) {
            log("no Bobby cache at " + cache + "; skipping");
            return;
        }
        hook();
        TestWorldSave save;
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            save = world.getWorldSave();
        }
        // 26.x keeps each dimension under dimensions/<namespace>/<path>; older saves had region/ at the top.
        Path regions = save.getSaveDirectory().resolve("dimensions/minecraft/overworld/region");
        copyRegions(cache, Files.isDirectory(regions) ? regions : save.getSaveDirectory().resolve("region"));
        // The whole Mines must be loaded on the client: searches only see loaded chunks.
        context.runOnClient(mc -> {
            mc.options.renderDistance().set(32);
            mc.options.simulationDistance().set(32);
        });
        try (TestSingleplayerContext world = save.open()) {
            world.getServer().runCommand("tp @p " + VILLAGE.x + " " + VILLAGE.y + " " + VILLAGE.z + " 90 0");
            for (String c : List.of("gamerule fall_damage false", "gamerule fallDamage false", "gamerule doMobSpawning false",
                    "gamerule spawn_mobs false", "gamerule doDaylightCycle false", "gamerule advance_time false",
                    "time set noon", "gamemode survival @p", "effect give @p minecraft:jump_boost infinite 5 true",
                    "effect give @p minecraft:resistance infinite 4 true")) {
                world.getServer().runCommand(c);
            }
            world.getServer().runOnServer(server -> {
                ServerPlayer p = server.getPlayerList().getPlayers().get(0);
                p.getInventory().setItem(0, new ItemStack(Items.DIAMOND_PICKAXE));
                p.getInventory().setItem(1, aotv());
                p.getInventory().setSelectedSlot(0);
            });
            world.getConnection().waitForClientboundPackets();
            // The whole Mines are loaded before they are captured: until the count stops growing for three seconds of
            // real time. A capture taken while chunks still arrive gives a smaller graph.
            int last = -1;
            int same = 0;
            for (int i = 0; i < 90 && same < 3; i++) {
                for (long t = System.nanoTime(); System.nanoTime() - t < 1_000_000_000L; ) {
                    context.waitTicks(5);
                }
                int now = context.computeOnClient(mc -> mc.level.getChunkSource().getLoadedChunksCount());
                same = now > 3500 && now == last ? same + 1 : 0;
                last = now;
            }
            check(same >= 3, "the Mines were still loading after 90 s");
            log("loaded chunks: " + context.computeOnClient(mc -> mc.level.getChunkSource().getLoadedChunksCount()));
            simulate = true;
            mana = MANA_MAX;
            context.waitTicks(20);
            context.takeScreenshot("mines_01_village");

            graph = navGraph(context, cache);
            try {
                searches(context);
                if (Boolean.getBoolean("kelpie.quick")) {
                    log("walks skipped (-Pquick)");
                } else {
                    walks(context, world);
                }
                goldRoute(context, world);
                standSpots(context);
                waypointRun(context, world);
            } finally {
                io.github.bogdanvelicu.kelpie.util.path.NavPlanner.overrideForTest(null);
                simulate = false;
            }
        }
        log("PASS");
    }

    static ItemStack aotv() {
        ItemStack s = new ItemStack(Items.DIAMOND_SHOVEL);
        s.set(DataComponents.CUSTOM_NAME, Component.literal("Aspect of the Void"));
        s.set(DataComponents.LORE, new ItemLore(List.of(
                Component.literal("Ability: Instant Transmission RIGHT CLICK"),
                Component.literal("Teleport 8 blocks ahead of you and"),
                Component.literal("gain +50 Speed for 3 seconds."),
                Component.literal("Mana Cost: 23"))));
        return s;
    }

    private static void copyRegions(Path from, Path to) {
        try (Stream<Path> files = Files.list(from)) {
            Files.createDirectories(to);
            int n = 0;
            for (Path f : files.filter(f -> f.getFileName().toString().endsWith(".mca")).toList()) {
                Files.copy(f, to.resolve(f.getFileName()), StandardCopyOption.REPLACE_EXISTING);
                n++;
            }
            log("copied " + n + " region files from " + from);
        } catch (IOException e) {
            throw new AssertionError("copying the Mines cache failed", e);
        }
    }

    // --- 1. route searches ---------------------------------------------------------------------------

    private static PathSettings settings(boolean flights) {
        PathSettings s = new PathSettings().maxRange(512).timeoutMs(8000).maxNodes(2_000_000).applyJumpBoost(5);
        s.heuristicWeight = 1.5;
        if (flights) {
            s.flight(8, MANA_HOP);
        }
        return s;
    }

    static io.github.bogdanvelicu.kelpie.util.path.NavGraph graph;

    /**
     * Builds the Mines navigation graph from the loaded copy, writes it into the mod's resources (so the jar ships
     * it) and makes every walk in this test use it.
     */
    private static io.github.bogdanvelicu.kelpie.util.path.NavGraph navGraph(ClientGameTestContext context, Path cache) {
        String dir = System.getProperty("kelpie.projectDir");
        String key = graphKey(cache);
        if (dir != null && key != null) {
            // Unchanged map, builder and settings: the shipped graph is still right, skip the minute-long build.
            Path nav = Path.of(dir, "src/main/resources/assets/kelpie/nav/dwarven_mines.nav");
            Path keyFile = Path.of(dir, "build/nav-cache/dwarven_mines.key");
            try {
                if (Files.isRegularFile(nav) && Files.isRegularFile(keyFile) && Files.readString(keyFile).equals(key)
                        && !Boolean.getBoolean("kelpie.rebuildGraph")) {
                    try (var is = Files.newInputStream(nav)) {
                        var g = io.github.bogdanvelicu.kelpie.util.path.NavGraph.read(is);
                        log("graph unchanged (same map, builder and settings): loaded " + g.nodeCount() + " nodes, "
                                + g.edgeCount() + " edges");
                        io.github.bogdanvelicu.kelpie.util.path.NavPlanner.overrideForTest(g);
                        return g;
                    }
                }
            } catch (IOException e) {
                log("graph cache unreadable, rebuilding: " + e);
            }
        }
        var built = buildGraph(context);
        if (dir != null && key != null) {
            try {
                Path keyFile = Path.of(dir, "build/nav-cache/dwarven_mines.key");
                Files.createDirectories(keyFile.getParent());
                Files.writeString(keyFile, key);
            } catch (IOException e) {
                log("graph key not written: " + e);
            }
        }
        return built;
    }

    /** The build's box and teleport range (part of the key: change them here and in buildGraph together). */
    private static final String GRAPH_BUILD = "box -240 0 -176 255 255 351, teleport 8.0";

    /**
     * What the graph depends on, hashed: the Mines region files, the compiled path classes that build it, and the
     * settings. Null when it cannot be worked out (then the graph is always built).
     */
    private static String graphKey(Path cache) {
        try {
            var md = java.security.MessageDigest.getInstance("SHA-256");
            try (Stream<Path> files = Files.list(cache)) {
                for (Path f : files.filter(f -> f.getFileName().toString().endsWith(".mca")).sorted().toList()) {
                    md.update(f.getFileName().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    md.update(Files.readAllBytes(f));
                }
            }
            java.util.ArrayDeque<Class<?>> todo = new java.util.ArrayDeque<>(List.of(
                    io.github.bogdanvelicu.kelpie.util.path.NavGraphBuilder.class, io.github.bogdanvelicu.kelpie.util.path.NavGraph.class,
                    Pathfinder.class, io.github.bogdanvelicu.kelpie.util.path.Transmission.class,
                    io.github.bogdanvelicu.kelpie.util.path.BlockClass.class, PathSettings.class, PathNode.class,
                    io.github.bogdanvelicu.kelpie.util.path.BlockSnapshot.class));
            while (!todo.isEmpty()) {
                Class<?> c = todo.poll();
                todo.addAll(List.of(c.getDeclaredClasses()));
                String res = "/" + c.getName().replace('.', '/') + ".class";
                try (var is = c.getResourceAsStream(res)) {
                    if (is == null) {
                        return null;
                    }
                    md.update(is.readAllBytes());
                }
            }
            md.update(GRAPH_BUILD.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            PathSettings s = settings(false);
            for (var f : PathSettings.class.getFields()) {
                if (!java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
                    md.update((f.getName() + "=" + f.get(s) + ";").getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
            }
            return java.util.HexFormat.of().formatHex(md.digest());
        } catch (Exception e) {
            log("no graph key: " + e);
            return null;
        }
    }

    private static io.github.bogdanvelicu.kelpie.util.path.NavGraph buildGraph(ClientGameTestContext context) {
        io.github.bogdanvelicu.kelpie.util.path.BlockSnapshot snap = context.computeOnClient(mc ->
                io.github.bogdanvelicu.kelpie.util.path.BlockSnapshot.capture(mc.level, -240, 0, -176, 255, 255, 351));
        PathSettings s = settings(false);
        var g = io.github.bogdanvelicu.kelpie.util.path.NavGraphBuilder.build("Dwarven Mines", snap, -240, 0, -176, 255, 255, 351,
                s, 8.0, MinesGameTest::log);
        log("graph: " + g.nodeCount() + " nodes, " + g.edgeCount() + " edges, " + g.teleportEdgeCount() + " teleports");
        String dir = System.getProperty("kelpie.projectDir");
        if (dir != null) {
            Path out = Path.of(dir, "src/main/resources/assets/kelpie/nav/dwarven_mines.nav");
            try {
                Files.createDirectories(out.getParent());
                try (var os = Files.newOutputStream(out)) {
                    g.write(os);
                }
                log("graph written to " + out + " (" + Files.size(out) / 1024 + " KB)");
                try (var is = Files.newInputStream(out)) {
                    var back = io.github.bogdanvelicu.kelpie.util.path.NavGraph.read(is);
                    String diff = g.diff(back);
                    check(diff == null, "the graph file does not read back the same: " + diff);
                    g = back; // walk on what the jar will ship
                }
            } catch (IOException e) {
                log("graph not written: " + e);
            }
        }
        io.github.bogdanvelicu.kelpie.util.path.NavPlanner.overrideForTest(g);
        return g;
    }

    private static void searches(ClientGameTestContext context) {
        BlockPos start = context.computeOnClient(mc -> Pathfinder.playerStart());
        log("start " + start);
        log(String.format(Locale.ROOT, "%-30s | %-34s | %-34s | %-34s", "destination", "on foot", "block search, flights", "graph"));
        int foundFoot = 0;
        int foundFly = 0;
        int foundGraph = 0;
        for (Dest d : DESTS) {
            PathResult foot = search(context, start, d, settings(false));
            PathResult fly = search(context, start, d, settings(true));
            PathResult nav = navSearch(context, start, d, settings(true));
            foundFoot += foot.status() == PathResult.Status.FOUND ? 1 : 0;
            foundFly += fly.status() == PathResult.Status.FOUND ? 1 : 0;
            foundGraph += nav.status() == PathResult.Status.FOUND ? 1 : 0;
            log(String.format(Locale.ROOT, "%-30s | %-34s | %-34s | %-34s", d.name(), describe(foot), describe(fly), describe(nav)));
        }
        log("found on foot " + foundFoot + "/" + DESTS.size() + ", block search with flights " + foundFly + "/"
                + DESTS.size() + ", graph " + foundGraph + "/" + DESTS.size());
        check(foundGraph >= DESTS.size() - 1, "the graph should reach (nearly) every destination");
    }

    private static PathResult navSearch(ClientGameTestContext context, BlockPos start, Dest d, PathSettings s) {
        CompletableFuture<PathResult> f = context.computeOnClient(mc ->
                io.github.bogdanvelicu.kelpie.util.path.NavPlanner.planAsync(graph, start, Goal.near(d.pos(), d.radius()), s));
        check(f != null, "the graph does not cover " + d.name());
        for (int i = 0; i < 400 && !f.isDone(); i++) {
            context.waitTicks(1);
        }
        check(f.isDone(), "graph search to " + d.name() + " did not finish");
        return f.join();
    }

    private static PathResult search(ClientGameTestContext context, BlockPos start, Dest d, PathSettings s) {
        CompletableFuture<PathResult> f = context.computeOnClient(mc ->
                Pathfinder.findAsync(start, Goal.near(d.pos(), d.radius()), s));
        for (int i = 0; i < 400 && !f.isDone(); i++) {
            context.waitTicks(1);
        }
        check(f.isDone(), "search to " + d.name() + " did not finish");
        return f.join();
    }

    /** status, estimated seconds, and the move mix. */
    static String describe(PathResult r) {
        if (!r.usable()) {
            return r.status() + " " + r.reason();
        }
        int jumps = 0;
        int steps = 0;
        int flights = 0;
        int hops = 0;
        double ticks = 0;
        List<PathNode> n = r.nodes();
        for (int i = 1; i < n.size(); i++) {
            PathNode a = n.get(i - 1);
            PathNode b = n.get(i);
            switch (b.move()) {
                case ASCEND, GAP_JUMP -> {
                    jumps++;
                    ticks += PathSettings.jumpTicks(5, b.y() - a.y());
                }
                case STEP -> {
                    steps++;
                    ticks += 1 / PathSettings.BLOCKS_PER_TICK;
                }
                case FLIGHT -> {
                    flights++;
                    hops += b.hops();
                    ticks += b.hops() * 3 + PathSettings.fallTicks(Math.max(0, a.y() + 8 * Math.sin(Math.toRadians(-b.pitch())) * b.hops() - b.y()));
                }
                default -> ticks += a.center().distanceTo(b.center()) / PathSettings.BLOCKS_PER_TICK;
            }
        }
        return String.format(Locale.ROOT, "%s %.0fs j%d s%d f%d/h%d (%dk, %dms%s)", r.status() == PathResult.Status.FOUND ? "ok" : "part",
                ticks / 20, jumps, steps, flights, hops, r.explored() / 1000, r.millis(),
                r.status() == PathResult.Status.FOUND ? "" : ", " + r.reason());
    }

    // --- 2. real walks -------------------------------------------------------------------------------

    private static void walks(ClientGameTestContext context, TestSingleplayerContext world) {
        Module owner = new Module("Mines Test Owner", Category.MISC, "gametest owner") {
        };
        context.runOnClient(mc -> owner.setEnabled(true));
        Dest d = DESTS.get(4); // Royal Mines Emissary
        int flyTicks = walk(context, world, owner, d, true, "mines_02_flight");
        // A failed or slow flight walk leaves the same report /bug writes (last minute of ticks and decisions).
        context.runOnClient(mc -> {
            try {
                log("bug report: " + io.github.bogdanvelicu.kelpie.util.client.ActionRecorder.dump("mines flight walk"));
            } catch (java.io.IOException e) {
                log("bug report failed: " + e);
            }
        });
        int hops = teleports;
        int footTicks = walk(context, world, owner, d, false, "mines_03_foot");
        log(String.format(Locale.ROOT, "walk to %s: with flights %.1fs (%d teleports),"
                + " on foot %.1fs", d.name(), flyTicks / 20.0, hops, footTicks / 20.0));
        check(flyTicks > 0, "the flight walk did not arrive");
        check(hops > 0, "no teleports were used");
        check(footTicks <= 0 || flyTicks < footTicks, "flights were not faster than walking");
        goesOnElsewhere(context, world, owner);
    }

    /**
     * A walk sent somewhere else while it is in the air, as a long walk's legs are: it flies on, and the new way starts where
     * the flight lands. The search used to start in mid-air, found nothing, and the player dropped out of the flight.
     */
    private static void goesOnElsewhere(ClientGameTestContext context, TestSingleplayerContext world, Module owner) {
        world.getServer().runCommand("tp @p " + VILLAGE.x + " " + VILLAGE.y + " " + VILLAGE.z + " 90 0");
        world.getConnection().waitForClientboundPackets();
        mana = MANA_MAX;
        teleports = 0;
        context.waitTicks(30);
        Dest first = DESTS.get(4);
        Dest then = DESTS.get(5);
        PathSettings s = new PathSettings().teleport(true).maxRange(512).timeoutMs(8000).maxNodes(2_000_000);
        PathExecutor ex = context.computeOnClient(mc -> PathExecutor.walkTo(owner, Goal.near(first.pos(), first.radius()), s).seed(7));
        for (int i = 0; i < 1200 && !(teleports >= 2 && context.computeOnClient(mc -> !mc.player.onGround())); i++) {
            context.waitTicks(1);
        }
        check(teleports >= 2, "no flight to change");
        context.runOnClient(mc -> ex.retarget(Goal.near(then.pos(), then.radius())));
        boolean stopped = false;
        for (int i = 0; i < 2400 && !context.computeOnClient(mc -> ex.isDone()); i++) {
            context.waitTicks(1);
            stopped |= i < 100 && context.computeOnClient(mc -> ex.state() == PathExecutor.State.SEARCHING);
        }
        String info = context.computeOnClient(mc -> ex.state() + " repaths=" + ex.repaths() + " " + ex.failure() + " at " + mc.player.position());
        log("sent elsewhere in the air: " + info);
        context.runOnClient(mc -> ex.cancel());
        check(info.startsWith("ARRIVED"), "sent elsewhere in the air: " + info);
        check(!stopped, "the flight was dropped for a new search");
    }

    /** Ticks to arrive from the village, or -1. */
    private static int walk(ClientGameTestContext context, TestSingleplayerContext world, Module owner, Dest d,
                            boolean teleport, String shot) {
        world.getServer().runCommand("tp @p " + VILLAGE.x + " " + VILLAGE.y + " " + VILLAGE.z + " 90 0");
        world.getConnection().waitForClientboundPackets();
        mana = MANA_MAX;
        teleports = 0;
        context.waitTicks(30);
        List<String> trace = new ArrayList<>();
        PathExecutor.trace = trace::add;
        PathExecutor ex = context.computeOnClient(mc -> PathExecutor.walkTo(owner, Goal.near(d.pos(), d.radius()),
                new PathSettings().teleport(teleport).maxRange(512).timeoutMs(8000).maxNodes(2_000_000)).seed(7));
        int ticks = 0;
        for (; ticks < 2400; ticks += 10) {
            context.waitTicks(10);
            if (ticks == 200) {
                context.takeScreenshot(shot);
            }
            if (context.computeOnClient(mc -> ex.isDone())) {
                break;
            }
        }
        PathExecutor.trace = null;
        String info = context.computeOnClient(mc -> ex.state() + " repaths=" + ex.repaths() + " failure=" + ex.failure()
                + " at " + mc.player.position());
        log((teleport ? "flight" : "foot") + " walk: " + info + " after " + ticks / 20.0 + "s, mana left " + mana);
        if (!context.computeOnClient(mc -> ex.hasArrived())) {
            context.runOnClient(mc -> ex.cancel());
            int n = trace.size();
            for (String line : trace.subList(Math.max(0, n - 15), n)) {
                log("  " + line);
            }
            return -1;
        }
        return ticks;
    }

    /**
     * Mining Macro, Route Mode with teleporting allowed: a gold block at each of two waypoints 120 blocks apart. It teleports
     * from one to the other, has the pickaxe back in hand to mine, and goes round again.
     */
    private static void goldRoute(ClientGameTestContext context, TestSingleplayerContext world) {
        BlockPos w1 = BlockPos.containing(VILLAGE);
        PathResult way = search(context, w1, DESTS.get(5), settings(false));
        check(way.status() == PathResult.Status.FOUND, "gold route: no way to the second waypoint");
        BlockPos w2 = way.nodes().getLast().pos();
        BlockPos g1 = w1.offset(1, 1, 1);
        BlockPos g2 = w2.offset(1, 1, 1);
        world.getServer().runCommand("tp @p " + VILLAGE.x + " " + VILLAGE.y + " " + VILLAGE.z + " 90 0");
        world.getConnection().waitForClientboundPackets();
        context.waitTicks(20);
        MiningMacro m = (MiningMacro) SolversGameTest.module("Mining Macro");
        context.runOnClient(mc -> MiningMacro.addRouteForTest("Gold", List.of(w1, w2), List.of()));
        SolversGameTest.set(m, "Ore", MiningBlocks.Target.PURE_ORES.ordinal());
        SolversGameTest.set(m, "Route Mode", true);
        MiningGameTest.routeName(m, "Route Name", "Gold");
        SolversGameTest.set(m, "Allow Teleporting", true);
        mana = MANA_MAX;
        teleports = 0;
        List<BlockPos> order = new ArrayList<>();
        int hopsToSecond = 0;
        int ticks = 0;
        boolean wrongTool = false;
        for (BlockPos g : List.of(g1, g2, g1)) {
            world.getServer().runCommand("setblock " + g.getX() + " " + g.getY() + " " + g.getZ() + " minecraft:gold_block");
            context.waitTicks(4);
            if (order.isEmpty()) {
                context.runOnClient(mc -> m.setEnabled(true));
            }
            int before = teleports;
            for (int i = 0; i < 1200 && !context.computeOnClient(mc -> mc.level.getBlockState(g).isAir()); i++, ticks++) {
                context.waitTicks(1);
                wrongTool |= context.computeOnClient(mc -> m.state() == MiningMacro.State.MINING
                        && mc.options.keyAttack.isDown() && mc.player.getInventory().getSelectedSlot() != 0);
                if (order.size() == 1 && teleports == before + 3) {
                    context.takeScreenshot("mines_04_gold_route");
                }
            }
            check(context.computeOnClient(mc -> mc.level.getBlockState(g).isAir()), "gold route: block " + (order.size() + 1)
                    + " not mined, " + context.computeOnClient(mc -> m.state() + " at " + mc.player.position() + " " + m.lastMessage()));
            order.add(g);
            if (order.size() > 1) {
                check(teleports > before, "gold route: leg " + order.size() + " did not teleport");
            }
            hopsToSecond = teleports;
        }
        context.runOnClient(mc -> m.setEnabled(false));
        check(!wrongTool, "gold route: mined with the wrong item in hand");
        SolversGameTest.set(m, "Route Mode", false);
        log(String.format(Locale.ROOT, "gold route: 3 blocks, two legs of %.0f blocks, %d teleports, %.1fs",
                Math.sqrt(w1.distSqr(w2)), hopsToSecond, ticks / 20.0));
    }

    // --- 3. stand spots ------------------------------------------------------------------------------

    /**
     * /kelpie waypoint: a run to the Royal Mines vein from the village, the player moved there in two server
     * teleports, is written with the macro's planned route and both teleports in it.
     */
    private static void waypointRun(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("tp @p " + VILLAGE.x + " " + VILLAGE.y + " " + VILLAGE.z + " 90 0");
        context.waitTicks(20);
        io.github.bogdanvelicu.kelpie.util.client.WaypointRun.lastSaved = null;
        check(context.computeOnClient(mc -> io.github.bogdanvelicu.kelpie.util.client.WaypointRun.start("Royal Mines vein")),
                "no waypoint called Royal Mines vein");
        context.waitTicks(60); // the route is planned meanwhile
        // Face the marker (228 blocks away): the beam and the label must be readable from here.
        world.getServer().runCommand("tp @p " + VILLAGE.x + " " + VILLAGE.y + " " + VILLAGE.z + " -60 -5");
        context.waitTicks(5);
        context.takeScreenshot("mines_02_waypoint_far");
        world.getServer().runCommand("tp @p 171.5 150 31.5 75 10"); // the Royal Mines Emissary, 33 blocks off
        context.waitTicks(5);
        context.takeScreenshot("mines_03_waypoint_near");
        world.getServer().runCommand("tp @p 100 200 -100");
        context.waitTicks(10);
        world.getServer().runCommand("tp @p 139.5 153 23.5");
        for (int i = 0; i < 100 && io.github.bogdanvelicu.kelpie.util.client.WaypointRun.lastSaved == null; i++) {
            context.waitTicks(1);
        }
        java.nio.file.Path file = io.github.bogdanvelicu.kelpie.util.client.WaypointRun.lastSaved;
        check(file != null, "the waypoint run was not written on arrival");
        String text;
        try {
            text = java.nio.file.Files.readString(file);
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
        log("waypoint run: " + text.lines().skip(1).limit(2).collect(java.util.stream.Collectors.joining(" | ")));
        check(text.contains("result: reached"), "the run did not end as reached");
        check(text.contains("FOUND") && text.contains("FLIGHT to"), "the macro's planned route is missing from the run");
        check(text.lines().filter(l -> l.contains("-> landed")).count() >= 3, "the teleports were not all recorded");
    }

    private static void standSpots(ClientGameTestContext context) {
        Map<MiningBlocks.Kind, Integer> kinds = new java.util.LinkedHashMap<>(MiningBlocks.Target.MITHRIL.ranks(true, false));
        kinds.put(MiningBlocks.TITANIUM, 5);
        for (Dest d : List.of(new Dest("Upper Mines", new BlockPos(-130, 174, -50), 0),
                new Dest("Cliffside Veins", new BlockPos(40, 128, 40), 0),
                new Dest("Royal Mines", new BlockPos(130, 154, 30), 0))) {
            String r = context.computeOnClient(mc -> {
                var level = mc.level;
                List<BlockPos> blocks = new ArrayList<>();
                BlockPos c = d.pos();
                for (BlockPos q : BlockPos.betweenClosed(c.offset(-20, -12, -20), c.offset(20, 12, 20))) {
                    BlockState s = level.getBlockState(q);
                    if (kinds.keySet().stream().anyMatch(k -> k.matches(s))) {
                        blocks.add(q.immutable());
                    }
                }
                java.util.function.ToIntFunction<BlockPos> w = b -> {
                    BlockState s = level.getBlockState(b);
                    return CommissionMacroBase.spotWeight(Math.min(4, kinds.entrySet().stream().filter(e -> e.getKey().matches(s))
                            .mapToInt(Map.Entry::getValue).max().orElse(1)));
                };
                Vec3 from = Vec3.atBottomCenterOf(c);
                BlockPos spot = CommissionMacroBase.standSpot(level, blocks, w, from, 4.5, new HashSet<>(), 0);
                if (spot == null) {
                    return d.name() + ": " + blocks.size() + " ore blocks, no stand spot";
                }
                double score = CommissionMacroBase.reachScore(blocks, w, new Vec3(spot.getX() + 0.5, spot.getY() + 1.62, spot.getZ() + 0.5), 4.5);
                return d.name() + ": " + blocks.size() + " ore blocks, stand at " + spot.toShortString() + " with "
                        + (int) score + " weighted in reach";
            });
            log("stand " + r);
        }
    }

    private static void check(boolean ok, String message) {
        if (!ok) {
            throw new AssertionError("[mines-gametest] " + message);
        }
    }

    private static void log(String s) {
        System.out.println("[mines-gametest] " + s);
    }
}
