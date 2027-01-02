package io.github.bogdanvelicu.kelpie.util.client;

import com.mojang.brigadier.arguments.StringArgumentType;
import io.github.bogdanvelicu.kelpie.Kelpie;
import io.github.bogdanvelicu.kelpie.modules.mining.commissions.DwarvenEmissaries;
import io.github.bogdanvelicu.kelpie.util.game.ItemUtil;
import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;
import io.github.bogdanvelicu.kelpie.util.hypixel.ManaTracker;
import io.github.bogdanvelicu.kelpie.util.input.InputKey;
import io.github.bogdanvelicu.kelpie.util.path.Goal;
import io.github.bogdanvelicu.kelpie.util.path.NavGraph;
import io.github.bogdanvelicu.kelpie.util.path.NavPlanner;
import io.github.bogdanvelicu.kelpie.util.path.PathNode;
import io.github.bogdanvelicu.kelpie.util.path.PathResult;
import io.github.bogdanvelicu.kelpie.util.path.PathSettings;
import io.github.bogdanvelicu.kelpie.util.path.Pathfinder;
import io.github.bogdanvelicu.kelpie.util.path.TeleportItem;
import io.github.bogdanvelicu.kelpie.util.path.Transmission;
import io.github.bogdanvelicu.kelpie.util.render.Render3D;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Recorded runs to a waypoint, to learn how a player really travels. {@code /kelpie waypoint [place]} puts a marker
 * on a destination (an Emissary or a mining spot; a random one far away when no place is named) and records, every
 * tick until the player stands there: position, camera, the player's own keys, the held item, and each teleport with
 * where {@link Transmission} predicted it would land. Arriving (or {@code /kelpie waypoint stop}) writes it, with the
 * route the macro would have taken from the same start, to {@code .minecraft/Kelpie/runs/}. Nothing is sent anywhere.
 */
public final class WaypointRun {
    public record Place(String name, BlockPos pos) {
    }

    /** Arrived when this close, horizontally (blocks), and within {@link #ARRIVE_DY} up or down. */
    static final double ARRIVE_XZ = 2.5;
    static final double ARRIVE_DY = 3.0;
    /** A run that is not finished after this long is written as unfinished: 5 minutes. */
    static final int MAX_TICKS = 6000;
    /** A tick-to-tick move this long is a teleport, not walking or falling. */
    static final double TELEPORT_JUMP = 1.5;
    private static final DateTimeFormatter FILE = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private static Place place;
    private static BlockPos start;
    private static int ticks;
    private static int manaAtStart;
    private static CompletableFuture<PathResult> plan;
    private static final List<String> frames = new ArrayList<>();
    private static final List<String> teleports = new ArrayList<>();
    private static int predicted;
    private static int teleportCount;
    private static Vec3 lastPos;
    private static float lastYaw;
    private static float lastPitch;
    private static boolean lastUse;
    /** The movement speed (without sprinting) and jump boost level when the run started. */
    private static String stats;
    /** A server position set during the tick being run: where to and the velocity it left. */
    private static String serverMove;
    /** A mana reading or a refused click since the last frame, for checking the mana model against real play. */
    private static String manaSeen;
    private static boolean refusedSeen;
    /** Where the player stood and looked at the last right click this tick (what the server teleports from), or null. */
    private static double[] click;
    private static int clickTick = -100;

    private WaypointRun() {
    }

    /** Places a run can go to in the Dwarven Mines: the Emissaries and the commission mining spots. */
    public static List<Place> places() {
        List<Place> out = new ArrayList<>();
        for (DwarvenEmissaries.Emissary e : DwarvenEmissaries.ALL) {
            out.add(new Place(e.name() + " (" + e.area() + ")", e.pos()));
        }
        out.add(new Place("Upper Mines vein", new BlockPos(-140, 177, -41)));
        out.add(new Place("Cliffside Veins vein", new BlockPos(32, 129, 27)));
        out.add(new Place("Royal Mines vein", new BlockPos(139, 153, 23)));
        return out;
    }

    public static void init() {
        ManaTracker.onReading((mana, max, overflow) -> manaSeen = String.format(Locale.ROOT,
                " | mana %d/%d overflow %d", mana, max, overflow));
        net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (!overlay && message.getString().contains("There are blocks in the way")) {
                refusedSeen = true;
            }
        });
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(
                ClientCommands.literal(Kelpie.COMMAND).then(ClientCommands.literal("waypoint")
                        .executes(c -> begin(null))
                        .then(ClientCommands.literal("stop").executes(c -> stop()))
                        .then(ClientCommands.literal("list").executes(c -> list()))
                        .then(ClientCommands.argument("place", StringArgumentType.greedyString())
                                .suggests((c, b) -> {
                                    for (Place p : places()) {
                                        b.suggest(p.name());
                                    }
                                    return b.buildFuture();
                                })
                                .executes(c -> begin(StringArgumentType.getString(c, "place")))))));
    }

    public static boolean active() {
        return place != null;
    }

    private static int list() {
        StringBuilder sb = new StringBuilder("§d[Kelpie] §fWaypoints: ");
        for (Place p : places()) {
            sb.append("§7").append(p.name()).append("§f, ");
        }
        say(sb.substring(0, sb.length() - 2));
        return 1;
    }

    /** The last run written, or null. */
    public static volatile Path lastSaved;

    /** Starts a run to the place whose name contains {@code name} (null: a random far one); false when none matches. */
    public static boolean start(String name) {
        return begin(name) == 1;
    }

    private static int begin(String name) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) {
            return 0;
        }
        if (place != null) {
            finish(false, "replaced by a new waypoint");
        }
        Place chosen = null;
        if (name == null) {
            // A random place at least 60 blocks away, so the run is a real trip.
            List<Place> far = new ArrayList<>();
            for (Place c : places()) {
                if (Math.sqrt(c.pos().distToCenterSqr(p.position())) > 60) {
                    far.add(c);
                }
            }
            List<Place> from = far.isEmpty() ? places() : far;
            chosen = from.get(ThreadLocalRandom.current().nextInt(from.size()));
        } else {
            for (Place c : places()) {
                if (c.name().toLowerCase(Locale.ROOT).contains(name.toLowerCase(Locale.ROOT))) {
                    chosen = c;
                    break;
                }
            }
            if (chosen == null) {
                say("§cNo waypoint matches \"" + name + "\". §7/kelpie waypoint list");
                return 0;
            }
        }
        place = chosen;
        start = p.blockPosition();
        ticks = 0;
        manaAtStart = ManaTracker.mana();
        frames.clear();
        teleports.clear();
        predicted = 0;
        teleportCount = 0;
        lastPos = p.position();
        lastYaw = p.getYRot();
        lastPitch = p.getXRot();
        lastUse = false;
        click = null;
        serverMove = null;
        stats = stats(p);
        plan = planFrom(start, place.pos());
        say(String.format(Locale.ROOT, "§d[Kelpie] §fGo to §e%s§f (%d blocks). Recording until you reach the marker; "
                + "§7/kelpie waypoint stop§f to give up.", place.name(), (int) Math.sqrt(start.distSqr(place.pos()))));
        return 1;
    }

    /** The route the macro would take from {@code from}, as the walker plans it (graph first, teleports allowed). */
    private static CompletableFuture<PathResult> planFrom(BlockPos from, BlockPos to) {
        PathSettings s = new PathSettings().teleport(true);
        TeleportItem item = TeleportItem.find();
        if (item != null && item.hasInstant()) {
            s.flight(item.instantRange(), item.instantMana()).warp(item.etherRange(), item.etherMana());
        }
        Goal goal = Goal.near(to, 2);
        NavGraph graph = NavPlanner.forArea(HypixelUtil.area());
        CompletableFuture<PathResult> viaGraph = graph == null ? null : NavPlanner.planAsync(graph, from, goal, s);
        return viaGraph != null ? viaGraph : Pathfinder.findAsync(from, goal, s);
    }

    private static int stop() {
        if (place == null) {
            say("§7[Kelpie] No waypoint run going.");
            return 0;
        }
        finish(false, "stopped with /kelpie waypoint stop");
        return 1;
    }

    /**
     * A right click is being sent: the position (the last one sent to the server) and the camera at this moment are
     * what Hypixel resolves a teleport from. A right click on a block can reach here twice in one tick; the first
     * one counts.
     */
    public static void onUse(net.minecraft.world.entity.player.Player p) {
        if (place == null || clickTick == ticks + 1) {
            return;
        }
        click = new double[] {p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot()};
        clickTick = ticks + 1; // the tick being run now is recorded as ticks + 1
    }

    /** Once per client tick, after everything else ran. */
    public static void tick() {
        if (place == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) {
            place = null; // left the world: drop the run
            return;
        }
        ticks++;
        Vec3 pos = p.position();
        boolean use = down(InputKey.USE);
        String held = ItemUtil.name(p.getMainHandItem());
        if (pos.distanceTo(lastPos) > TELEPORT_JUMP) {
            // From the exact click when there was one within the last few ticks, else from the tick before.
            if (click != null && ticks - clickTick <= 6) {
                teleport(mc, new Vec3(click[0], click[1], click[2]), (float) click[3], (float) click[4], pos, held,
                        "click t" + clickTick);
            } else {
                teleport(mc, lastPos, lastYaw, lastPitch, pos, held, "tick before");
            }
            click = null;
        }
        // Full precision: replaying a run (MoveSimReplayTest) puts the simulated player exactly here.
        frames.add(String.format(Locale.ROOT, "t%d %.5f %.5f %.5f yaw %.2f pitch %.2f %s%s slot %d%s | %s%s%s",
                ticks, pos.x, pos.y, pos.z, p.getYRot(), p.getXRot(), p.onGround() ? "ground" : "air",
                p.isInWater() ? " water" : "", p.getInventory().getSelectedSlot(), p.isSprinting() ? " sprinting" : "",
                keys(), use && !lastUse ? " | USE pressed" : "", serverMove == null ? "" : serverMove)
                + (refusedSeen ? " | refused" : "") + (manaSeen == null ? "" : manaSeen));
        serverMove = null;
        manaSeen = null;
        refusedSeen = false;
        lastPos = pos;
        lastYaw = p.getYRot();
        lastPitch = p.getXRot();
        lastUse = use;

        BlockPos to = place.pos();
        Vec3 c = Vec3.atBottomCenterOf(to);
        Render3D.waypoint(to.below(), place.name(), 0xFFFF55FF); // the block stood on is the one highlighted

        double dxz = Math.hypot(pos.x - c.x, pos.z - c.z);
        if (dxz < ARRIVE_XZ && Math.abs(pos.y - c.y) < ARRIVE_DY && p.onGround()) {
            finish(true, "reached");
        } else if (ticks > MAX_TICKS) {
            finish(false, "not reached in " + MAX_TICKS / 20 + " seconds");
        }
    }

    /**
     * A teleport from {@code from}: what Hypixel did against what the model predicts for one click with the camera
     * of the tick before (the click's own tick is not known exactly).
     */
    private static void teleport(Minecraft mc, Vec3 from, float yaw, float pitch, Vec3 to, String held, String source) {
        TeleportItem item = TeleportItem.find();
        boolean byItem = item != null && item.hasInstant() && mc.player.getInventory().getSelectedSlot() == item.slot();
        if (byItem) {
            teleportCount++;
        }
        int range = item != null && item.instantRange() > 0 ? item.instantRange() : 8;
        int[] l = Transmission.hop(Transmission.Free.of(mc.level), from.x, from.y, from.z, Transmission.dir(yaw, pitch), range);
        int ax = (int) Math.floor(to.x);
        int ay = (int) Math.floor(to.y + 0.5);
        int az = (int) Math.floor(to.z);
        boolean match = l[0] == ax && l[1] == ay && l[2] == az;
        if (match && byItem) {
            predicted++;
        }
        teleports.add(String.format(Locale.ROOT,
                "t%d from %.3f %.3f %.3f yaw %.2f pitch %.2f (%s) -> landed %.3f %.3f %.3f (%.1f blocks), model %d %d %d%s %s | %s",
                ticks, from.x, from.y, from.z, yaw, pitch, source, to.x, to.y, to.z, from.distanceTo(to), l[0], l[1], l[2],
                l[3] == 1 ? " (cut short)" : "", byItem ? (match ? "MATCH" : "MISS") : "not the teleport item", held));
    }

    /**
     * The server set the player's position (a teleport, or a correction): where to, and the velocity the player
     * carries on with, which is what a replay starts the next tick from.
     */
    public static void onServerMove(LocalPlayer p) {
        if (place == null) {
            return;
        }
        Vec3 v = p.getDeltaMovement();
        serverMove = String.format(Locale.ROOT, " | server set %.5f %.5f %.5f velocity %.5f %.5f %.5f",
                p.getX(), p.getY(), p.getZ(), v.x, v.y, v.z);
    }

    private static String stats(LocalPlayer p) {
        return io.github.bogdanvelicu.kelpie.util.path.ReportSnapshot.stats(p);
    }

    private static boolean down(InputKey k) {
        var m = k.mapping();
        return m != null && m.isDown();
    }

    /** The movement, jump, sneak, sprint and mouse keys held now (the player's own: no module runs during a run). */
    private static String keys() {
        StringBuilder sb = new StringBuilder();
        String[] names = {"W", "S", "A", "D", "JUMP", "SNEAK", "SPRINT", "LMB", "RMB"};
        InputKey[] keys = {InputKey.FORWARD, InputKey.BACK, InputKey.LEFT, InputKey.RIGHT, InputKey.JUMP,
                InputKey.SNEAK, InputKey.SPRINT, InputKey.ATTACK, InputKey.USE};
        for (int i = 0; i < keys.length; i++) {
            if (down(keys[i])) {
                sb.append(sb.isEmpty() ? "" : " ").append(names[i]);
            }
        }
        return sb.isEmpty() ? "-" : sb.toString();
    }

    private static void finish(boolean reached, String how) {
        Place done = place;
        place = null;
        if (done == null) {
            return;
        }
        List<String> out = new ArrayList<>();
        out.add("Kelpie waypoint run " + LocalDateTime.now());
        out.add("to: " + done.name() + " at " + done.pos().toShortString() + " from " + start.toShortString()
                + String.format(Locale.ROOT, " (%.0f blocks straight)", Math.sqrt(start.distSqr(done.pos()))));
        out.add(String.format(Locale.ROOT, "result: %s after %.1f s, %d teleports (model predicted %d), mana %d -> %d",
                how, ticks / 20.0, teleportCount, predicted, manaAtStart, ManaTracker.mana()));
        out.add("area: " + HypixelUtil.area());
        out.add(stats);
        out.add("mana model: " + io.github.bogdanvelicu.kelpie.util.hypixel.ManaModel.summary());
        for (String layout : ManaTracker.layouts()) {
            out.add("action bar seen: " + layout);
        }
        out.add("");
        out.add("== the route the macro would take from the same start ==");
        PathResult r = plan != null && plan.isDone() && !plan.isCompletedExceptionally() ? plan.getNow(null) : null;
        if (r == null) {
            out.add("(not planned in time)");
        } else {
            out.add(r.status() + " " + (r.reason() == null ? "" : r.reason()) + ", " + r.nodes().size() + " nodes, "
                    + r.millis() + " ms");
            for (PathNode n : r.nodes()) {
                if (n.teleport()) {
                    out.add(String.format(Locale.ROOT, "  %s to %d %d %d (%d hops, yaw %.1f, pitch %.1f)",
                            n.move(), n.x(), n.y(), n.z(), n.hops(), n.yaw(), n.pitch()));
                } else {
                    out.add("  " + n.move() + " " + n.x() + " " + n.y() + " " + n.z());
                }
            }
        }
        out.add("");
        out.add("== teleports: where the player was the tick before, where Hypixel put them, what the model says ==");
        out.addAll(teleports);
        out.add("");
        out.add("== ticks: position, camera, ground/air, hotbar, sprinting | keys held | USE pressed this tick | server set position | refused | mana reading ==");
        out.addAll(frames);
        try {
            String slug = done.name().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
            Path file = Kelpie.DIR.resolve("runs")
                    .resolve("run-" + LocalDateTime.now().format(FILE) + "-" + slug + ".txt");
            Files.createDirectories(file.getParent());
            Files.write(file, out, StandardCharsets.UTF_8);
            lastSaved = file;
            DebugLog.log("waypoint", "run saved to " + file.getFileName()); // a run's recording gets it: no folders
            LocalPlayer p = Minecraft.getInstance().player;
            if (p != null) {
                p.sendSystemMessage(Component.literal(String.format(Locale.ROOT,
                                "§d[Kelpie] §f%s %s in %.1f s, %d teleports (model %d/%d). Saved: §n%s",
                                done.name(), reached ? "§areached§f" : "§c" + how + "§f", ticks / 20.0, teleportCount,
                                predicted, teleportCount, file.getFileName()))
                        .withStyle(Style.EMPTY.withClickEvent(new ClickEvent.OpenFile(file.toAbsolutePath().toString()))));
            }
        } catch (IOException e) {
            Kelpie.LOGGER.warn("Waypoint run not saved: {}", e.toString());
            say("§c[Kelpie] Waypoint run not saved: " + e.getMessage());
        }
        frames.clear();
        teleports.clear();
    }

    private static void say(String s) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p != null) {
            p.sendSystemMessage(Component.literal(s));
        }
    }
}
