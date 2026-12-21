package io.github.bogdanvelicu.kelpie.modules.common;

import io.github.bogdanvelicu.kelpie.Kelpie;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import io.github.bogdanvelicu.kelpie.util.client.ChatUtil;
import io.github.bogdanvelicu.kelpie.util.path.Pathfinder;
import io.github.bogdanvelicu.kelpie.util.render.Render3D;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The player's saved routes, which the mining macros walk by name: waypoints in order and, for macros that treat some
 * ore specially, anchor blocks. Each is a file, {@code routes/<name>.json}:
 * <pre>{"name":"Glacite 1","waypoints":[{"x":1,"y":2,"z":3}, ...],"anchors":[{"x":4,"y":5,"z":6}, ...]}</pre>
 * A waypoint is the block the player's feet are in when standing there.
 *
 * <p>Everything is under {@code /kelpie routes}. {@code new <name>} or {@code edit <name>} opens a route; standing in
 * the world, {@code add}, {@code insert <n>}, {@code remove <n>} and {@code clear} change its waypoints and
 * {@code anchor} marks (or unmarks) the block looked at. Every change is written at once, so nothing is lost when the
 * game closes or another route is opened; {@code save} closes the route and {@code cancel} puts it back as it was when
 * opened. {@code delete <name>} removes one, {@code list} names them and {@code reload} reads the files again.
 */
public final class MiningRoutes {
    private MiningRoutes() {
    }

    /** A saved route. */
    public record Route(String name, List<BlockPos> waypoints, List<BlockPos> anchors) {
    }

    private static final RouteFiles FILES = new RouteFiles(Kelpie.DIR.resolve("config").resolve("routes"),
            problem -> ChatUtil.sendPrefixed("§c" + problem));
    private static final Map<String, Route> ROUTES = new LinkedHashMap<>();
    private static boolean loaded;
    /** Test seam: routes kept in memory only (never written). */
    public static volatile boolean memoryOnlyForTest;

    // builder state
    private static String editName;
    /** The open route as it was when it was opened (cancel puts it back); null for a new one. */
    private static Route editBefore;
    private static final List<BlockPos> editWaypoints = new ArrayList<>();
    private static final List<BlockPos> editAnchors = new ArrayList<>();
    private static boolean commandsRegistered;

    /** The route named {@code name} (case-insensitive), or null. */
    public static synchronized Route get(String name) {
        ensureLoaded();
        if (name == null) {
            return null;
        }
        for (Route r : ROUTES.values()) {
            if (r.name().equalsIgnoreCase(name.trim())) {
                return r;
            }
        }
        return null;
    }

    /** The first route named in {@code names} that exists, or null (route selectors are string lists). */
    public static Route first(List<String> names) {
        if (names == null) {
            return null;
        }
        for (String n : names) {
            Route r = get(n);
            if (r != null) {
                return r;
            }
        }
        return null;
    }

    static synchronized List<String> names() {
        ensureLoaded();
        List<String> out = new ArrayList<>();
        for (Route r : ROUTES.values()) {
            out.add(r.name());
        }
        return out;
    }

    /** Stores (and unless in test mode, writes) a route. False when it could not be written. */
    static synchronized boolean put(Route r) {
        ensureLoaded();
        ROUTES.put(RouteFiles.key(r.name()), r);
        return memoryOnlyForTest || FILES.write(r);
    }

    /** Removes a route and its file. False when the file could not be deleted. */
    private static synchronized boolean drop(String name) {
        ensureLoaded();
        ROUTES.remove(RouteFiles.key(name));
        return memoryOnlyForTest || FILES.delete(name);
    }

    /** Gametest seam: adds a route in memory without touching the disk. */
    public static synchronized void putForTest(Route r) {
        loaded = true;
        ROUTES.put(RouteFiles.key(r.name()), r);
    }

    /** Reads the files again; an open route goes on from what its file says now. */
    static synchronized void reload() {
        ROUTES.clear();
        loaded = false;
        ensureLoaded();
        Route r = editName == null ? null : get(editName);
        if (r != null) {
            editWaypoints.clear();
            editWaypoints.addAll(r.waypoints());
            editAnchors.clear();
            editAnchors.addAll(r.anchors());
        }
    }

    private static void ensureLoaded() {
        if (!loaded) {
            loaded = true;
            if (!memoryOnlyForTest) {
                ROUTES.putAll(FILES.load());
            }
        }
    }

    static JsonObject toJson(Route r) {
        JsonObject o = new JsonObject();
        o.addProperty("name", r.name());
        o.add("waypoints", points(r.waypoints()));
        o.add("anchors", points(r.anchors()));
        return o;
    }

    static Route fromJson(JsonObject o) {
        if (!o.has("name")) {
            return null;
        }
        return new Route(o.get("name").getAsString(), points(o.getAsJsonArray("waypoints")),
                points(o.getAsJsonArray("anchors")));
    }

    private static JsonArray points(List<BlockPos> ps) {
        JsonArray a = new JsonArray();
        for (BlockPos p : ps) {
            JsonObject j = new JsonObject();
            j.addProperty("x", p.getX());
            j.addProperty("y", p.getY());
            j.addProperty("z", p.getZ());
            a.add(j);
        }
        return a;
    }

    private static List<BlockPos> points(JsonArray a) {
        List<BlockPos> out = new ArrayList<>();
        if (a == null) {
            return out;
        }
        for (JsonElement e : a) {
            JsonObject j = e.getAsJsonObject();
            out.add(new BlockPos(j.get("x").getAsInt(), j.get("y").getAsInt(), j.get("z").getAsInt()));
        }
        return out;
    }

    // ------------------------------------------------------------------------------------ rendering

    /** Status rows for a route module's HUD: the selected route and the nearest waypoint. */
    public static List<MacroHud.Row> hudRows(Route r, boolean noneSelected) {
        List<MacroHud.Row> rows = new ArrayList<>();
        if (r == null) {
            rows.add(new MacroHud.Row("Route", noneSelected ? "none selected" : "not found"));
            return rows;
        }
        rows.add(new MacroHud.Row("Route", r.name() + " (" + r.waypoints().size() + " waypoints)"));
        var p = Minecraft.getInstance().player;
        if (p != null && !r.waypoints().isEmpty()) {
            int i = RouteWalker.nearestIndex(r.waypoints());
            rows.add(new MacroHud.Row("Nearest", "#" + (i + 1) + " " + String.format("%.1fm",
                    Math.sqrt(p.blockPosition().distSqr(r.waypoints().get(i))))));
        }
        return rows;
    }

    /** Draws a route: a box per waypoint (first green, last red), a line through them, anchors yellow. */
    public static void render(Route r, int color) {
        if (r == null) {
            return;
        }
        List<Vec3> pts = new ArrayList<>();
        for (int i = 0; i < r.waypoints().size(); i++) {
            BlockPos w = r.waypoints().get(i);
            int c = i == 0 ? 0xFF55FF55 : i == r.waypoints().size() - 1 ? 0xFFFF5555 : color;
            Render3D.blockBox(w, c, Render3D.withAlpha(c, 40), true);
            Render3D.text(String.valueOf(i + 1), Vec3.atCenterOf(w).add(0, 0.8, 0), 0xFFFFFFFF, 0.5f, true);
            pts.add(Vec3.atBottomCenterOf(w).add(0, 0.1, 0));
        }
        if (pts.size() > 1) {
            Render3D.polyline(pts, color, true);
        }
        for (BlockPos a : r.anchors()) {
            Render3D.blockBox(a, 0xFFFFFF55, 0, true);
        }
    }

    // ------------------------------------------------------------------------------------ builder

    public static synchronized void registerCommands() {
        if (commandsRegistered) {
            return;
        }
        commandsRegistered = true;
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(
                ClientCommands.literal(Kelpie.COMMAND).then(ClientCommands.literal("routes").executes(c -> {
                            help();
                            return 1;
                        })
                        .then(ClientCommands.literal("list").executes(c -> {
                            List<String> n = names();
                            ChatUtil.sendPrefixed(n.isEmpty() ? "You have no routes yet. Start one with /kelpie routes new <name>." : n.size() + " saved: §e" + String.join("§7, §e", n));
                            return 1;
                        }))
                        .then(ClientCommands.literal("reload").executes(c -> {
                            reload();
                            ChatUtil.sendPrefixed("Read " + names().size() + " route files");
                            return 1;
                        }))
                        .then(ClientCommands.literal("new").then(ClientCommands.argument("name", StringArgumentType.greedyString())
                                .executes(c -> {
                                    create(StringArgumentType.getString(c, "name"));
                                    return 1;
                                })))
                        .then(ClientCommands.literal("edit").then(ClientCommands.argument("name", StringArgumentType.greedyString())
                                .executes(c -> {
                                    edit(StringArgumentType.getString(c, "name"));
                                    return 1;
                                })))
                        .then(ClientCommands.literal("add").executes(c -> {
                            addHere(-1);
                            return 1;
                        }))
                        .then(ClientCommands.literal("insert").then(ClientCommands.argument("index", IntegerArgumentType.integer(1))
                                .executes(c -> {
                                    addHere(IntegerArgumentType.getInteger(c, "index") - 1);
                                    return 1;
                                })))
                        .then(ClientCommands.literal("remove").then(ClientCommands.argument("index", IntegerArgumentType.integer(1))
                                .executes(c -> {
                                    remove(IntegerArgumentType.getInteger(c, "index"));
                                    return 1;
                                })))
                        .then(ClientCommands.literal("anchor").executes(c -> {
                            anchor();
                            return 1;
                        }))
                        .then(ClientCommands.literal("clear").executes(c -> {
                            if (editing()) {
                                editWaypoints.clear();
                                changed();
                                ChatUtil.sendPrefixed("The route has no waypoints now");
                            }
                            return 1;
                        }))
                        .then(ClientCommands.literal("save").executes(c -> {
                            save();
                            return 1;
                        }))
                        .then(ClientCommands.literal("cancel").executes(c -> {
                            cancel();
                            return 1;
                        }))
                        .then(ClientCommands.literal("delete").then(ClientCommands.argument("name", StringArgumentType.greedyString())
                                .executes(c -> {
                                    delete(StringArgumentType.getString(c, "name"));
                                    return 1;
                                }))))));
    }

    private static void help() {
        if (editName != null) {
            ChatUtil.sendPrefixed("Open: §e" + editName + "§r, " + editWaypoints.size() + " waypoints");
        }
        ChatUtil.sendPrefixed("/kelpie routes new <name>, then stand at each spot and use add. Changes save themselves; "
                + "save closes the route. To mine along it, enter its name under Route Name in Mining Macro.");
        ChatUtil.sendPrefixed("Also: list, edit <name>, delete <name>, insert <n>, remove <n>, clear, anchor, cancel, reload");
    }

    private static boolean editing() {
        if (editName == null) {
            ChatUtil.sendPrefixed("§cNo route is open. Use /kelpie routes new <name> or edit <name> first.");
            return false;
        }
        return true;
    }

    private static void resetBuilder() {
        editName = null;
        editBefore = null;
        editWaypoints.clear();
        editAnchors.clear();
    }

    /** Writes the open route after a change. A new one is written from its first waypoint or anchor on. */
    private static void changed() {
        if (!editWaypoints.isEmpty() || !editAnchors.isEmpty() || get(editName) != null) {
            put(new Route(editName, List.copyOf(editWaypoints), List.copyOf(editAnchors)));
        }
    }

    static synchronized void cancel() {
        if (!editing()) {
            return;
        }
        String name = editName;
        if (editBefore != null ? put(editBefore) : drop(name)) {
            ChatUtil.sendPrefixed(editBefore != null ? name + " is back as it was" : "Dropped the new route " + name);
        }
        resetBuilder();
    }

    static synchronized void delete(String name) {
        Route r = get(name);
        if (r == null) {
            ChatUtil.sendPrefixed("§cYou have no route called " + name + ".");
            return;
        }
        if (r.name().equalsIgnoreCase(editName)) {
            resetBuilder();
        }
        if (drop(r.name())) {
            ChatUtil.sendPrefixed("Deleted " + r.name() + ", " + r.waypoints().size() + " waypoints");
        }
    }

    static synchronized void create(String name) {
        if (name == null || name.isBlank()) {
            ChatUtil.sendPrefixed("§cGive the route a name.");
            return;
        }
        if (get(name) != null) {
            ChatUtil.sendPrefixed("§cYou already have a route called " + name + ". Use edit to change it.");
            return;
        }
        resetBuilder();
        editName = name.trim();
        ChatUtil.sendPrefixed("New route " + editName + ": stand where it starts and use add.");
    }

    static synchronized void edit(String name) {
        Route r = get(name);
        if (r == null) {
            ChatUtil.sendPrefixed("§cYou have no route called " + name + ".");
            return;
        }
        if (!r.name().equalsIgnoreCase(editName)) { // open already: cancel still goes back to the first opening
            resetBuilder();
            editBefore = r;
        }
        editName = r.name();
        editWaypoints.clear();
        editAnchors.clear();
        editWaypoints.addAll(r.waypoints());
        editAnchors.addAll(r.anchors());
        ChatUtil.sendPrefixed("Opened " + editName + ", " + editWaypoints.size() + " waypoints");
    }

    static synchronized void addHere(int index) {
        var p = Minecraft.getInstance().player;
        if (!editing() || p == null) {
            return;
        }
        if (!p.onGround() && !p.isInWater()) {
            ChatUtil.sendPrefixed("§cStand on something first: a waypoint is a place to stand.");
            return;
        }
        BlockPos at = Footing.near(p.level(), Pathfinder.playerStart(), p.position());
        if (index < 0 || index >= editWaypoints.size()) {
            editWaypoints.add(at);
            ChatUtil.sendPrefixed("Waypoint " + editWaypoints.size() + ": " + at.toShortString());
        } else {
            editWaypoints.add(index, at);
            ChatUtil.sendPrefixed("New waypoint " + (index + 1) + ": " + at.toShortString() + ", later ones moved up");
        }
        changed();
    }

    static synchronized void remove(int index) {
        if (!editing()) {
            return;
        }
        if (index < 1 || index > editWaypoints.size()) {
            ChatUtil.sendPrefixed(editWaypoints.isEmpty() ? "§cThe route has no waypoints to remove."
                    : "§cPick a waypoint from 1 to " + editWaypoints.size() + ".");
            return;
        }
        BlockPos r = editWaypoints.remove(index - 1);
        changed();
        ChatUtil.sendPrefixed("Waypoint " + index + " (" + r.toShortString() + ") is gone");
    }

    static synchronized void anchor() {
        if (!editing()) {
            return;
        }
        HitResult hit = Minecraft.getInstance().hitResult;
        if (!(hit instanceof BlockHitResult bh) || hit.getType() != HitResult.Type.BLOCK) {
            ChatUtil.sendPrefixed("§cLook at the block to mark, within reach.");
            return;
        }
        BlockPos pos = bh.getBlockPos().immutable();
        if (editAnchors.remove(pos)) {
            ChatUtil.sendPrefixed(pos.toShortString() + " is no longer an anchor");
        } else {
            editAnchors.add(pos);
            ChatUtil.sendPrefixed(pos.toShortString() + " is an anchor");
        }
        changed();
    }

    static synchronized void save() {
        if (!editing()) {
            return;
        }
        if (editWaypoints.isEmpty()) {
            ChatUtil.sendPrefixed("§cThe route has no waypoints yet: stand at each spot and use add.");
            return;
        }
        if (put(new Route(editName, List.copyOf(editWaypoints), List.copyOf(editAnchors)))) {
            ChatUtil.sendPrefixed("Saved " + editName + ", " + editWaypoints.size() + " waypoints, " + editAnchors.size()
                    + " anchors. Enter its name under Route Name to use it.");
            resetBuilder();
        }
    }
}
