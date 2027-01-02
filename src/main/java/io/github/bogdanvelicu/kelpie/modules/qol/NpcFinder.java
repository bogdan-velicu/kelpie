package io.github.bogdanvelicu.kelpie.modules.qol;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import io.github.bogdanvelicu.kelpie.Kelpie;
import io.github.bogdanvelicu.kelpie.module.Category;
import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.modules.common.SharedSettings;
import io.github.bogdanvelicu.kelpie.modules.common.Travel;
import io.github.bogdanvelicu.kelpie.setting.BooleanSetting;
import io.github.bogdanvelicu.kelpie.util.client.ChatUtil;
import io.github.bogdanvelicu.kelpie.util.client.Clock;
import io.github.bogdanvelicu.kelpie.util.event.WorldListener;
import io.github.bogdanvelicu.kelpie.util.hypixel.NpcDirectory;
import io.github.bogdanvelicu.kelpie.util.hypixel.NpcMemory;
import io.github.bogdanvelicu.kelpie.util.hypixel.NpcPlace;
import io.github.bogdanvelicu.kelpie.util.hypixel.NpcSearch;
import io.github.bogdanvelicu.kelpie.util.hypixel.NpcSpot;
import io.github.bogdanvelicu.kelpie.util.hypixel.NpcWatch;
import io.github.bogdanvelicu.kelpie.util.hypixel.SkyblockIsland;
import io.github.bogdanvelicu.kelpie.util.input.Actuation;
import io.github.bogdanvelicu.kelpie.util.path.FarWalk;
import io.github.bogdanvelicu.kelpie.util.render.Render3D;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Marks an NPC and walks you there: {@code /kelpie findnpc <name>}. It knows the NPCs in sight, those seen before and
 * the list that comes with the mod ({@link NpcWatch}), so the NPC need not be loaded. When several fit they are listed
 * in chat to click (which runs {@code findnpc pick <n>}). For one on another island it offers the warp, and goes on once
 * you are there. While a macro has control ({@link Actuation#othersInControl}) it only marks.
 *
 * <p>The marker stays until you are there or {@code findnpc stop}, also when no way there on foot is found.
 */
public class NpcFinder extends Module {
    /** The marker and tracer (aqua). */
    static final int COLOR = 0xFF55FFFF;
    /** Close enough to right-click it. */
    static final double ARRIVE = 3.0;
    /** The walk ends within this many blocks of the NPC's own block. */
    private static final int WALK_RADIUS = 2;
    /** An NPC that moved this far (blocks) from where the walk leads is walked to anew. */
    private static final double MOVED = 2.0;
    /** How long (ms) to stand at the spot without seeing the NPC before saying that it is not there. */
    private static final long ABSENT_MS = 5_000;
    /** How long (ms) a search waits for the player to get to the NPC's island. */
    private static final long WAIT_MS = 5 * 60_000;
    /** Ticks between two looks for an NPC that is not in sight yet. */
    private static final int LOOK_TICKS = 10;
    /** Matches listed at most. */
    private static final int MAX_LISTED = 10;

    /** Stops walking after this many seconds without getting anywhere; the marker stays. */
    private static final int GIVE_UP = 10;
    private final BooleanSetting tracer = bool("Tracer", "Draw a line from the crosshair to the NPC.", true);
    private final BooleanSetting allowTeleporting = shared(SharedSettings.ALLOW_TELEPORTING);

    private List<NpcDirectory.Entry> lastMatches = List.of();
    /** Who is marked, at the last known position; null when nobody is. */
    private NpcSpot target;
    /** Where {@link #target} was known from when the walk began; the memory may drop it before the finder notices. */
    private NpcDirectory.Entry known;
    /** Whether it was remembered then, also when it was in sight. */
    private boolean remembered;
    /** Spots of this search where nobody was. */
    private final List<NpcSpot> lookedAt = new ArrayList<>();
    /** The marked NPC once it is in sight, else null. */
    private NpcWatch.Loaded inSight;
    private int nextLook;
    private FarWalk walk;
    private Vec3 walkTo;
    private long absentSince = -1;
    /** Who to go on to once the player is on their island. */
    private NpcDirectory.Entry waiting;
    private long waitingSince;
    /** The last message the finder printed (gametest seam). */
    public String lastMessage = "";

    public NpcFinder() {
        super("NPC Finder", Category.QOL, "Marks an NPC and walks you there: /kelpie findnpc <name>.");
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(
                ClientCommands.literal(Kelpie.COMMAND).then(ClientCommands.literal("findnpc")
                        .then(ClientCommands.literal("stop").executes(c -> {
                            stop();
                            return 1;
                        }))
                        .then(ClientCommands.literal("pick")
                                .then(ClientCommands.argument("n", IntegerArgumentType.integer(1))
                                        .executes(c -> {
                                            pick(IntegerArgumentType.getInteger(c, "n"));
                                            return 1;
                                        })))
                        .then(ClientCommands.argument("query", StringArgumentType.greedyString())
                                .suggests((c, b) -> {
                                    NpcWatch.completions(b.getRemaining()).forEach(b::suggest);
                                    return b.buildFuture();
                                })
                                .executes(c -> {
                                    find(StringArgumentType.getString(c, "query"));
                                    return 1;
                                })))));
        WorldListener.onChange(this::worldChanged);
    }

    /** Who is marked, or null. */
    public NpcSpot target() {
        return target;
    }

    /** Whether the marked NPC itself is in sight, not just its known position. */
    public boolean targetInSight() {
        return inSight != null;
    }

    /** The walk in progress, or null. */
    public FarWalk walk() {
        return walk;
    }

    @Override
    protected void onDisable() {
        clear();
    }

    @Override
    public void onTick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        if (waiting != null) {
            arriveOnIsland(mc);
        }
        if (target == null) {
            return;
        }
        if (inSight != null || --nextLook <= 0) {
            look();
        }
        draw();
        double d = mc.player.position().distanceTo(target.pos());
        if (inSight != null && d <= ARRIVE) {
            arrived();
            return;
        }
        if (inSight != null || d > NpcMemory.LOOK) {
            absentSince = -1;
        } else if (absentSince < 0) {
            absentSince = Clock.now();
        } else if (Clock.now() - absentSince >= ABSENT_MS) {
            notThere();
            return;
        }
        if (walk != null && Actuation.othersInControl(this)) {
            endWalk();
            say("§cA macro has taken over, so you are not walked to " + target.name() + ". The marker stays.");
        }
        if (walk != null) {
            walk.tick();
        }
        if (walk != null && walk.idleMs() > GIVE_UP * 1000L) {
            noWay("no headway for " + GIVE_UP + " s");
        }
    }

    // --- searching --------------------------------------------------------------------------------

    /** {@code /kelpie findnpc <query>}. */
    public void find(String query) {
        NpcPlace here = NpcWatch.place();
        NpcSearch search = NpcSearch.of(query.trim(), here, NpcWatch.known(NpcWatch.loaded()));
        List<NpcDirectory.Entry> options = search.options();
        lookedAt.clear();
        switch (search.kind()) {
            case GO -> goTo(options.getFirst());
            case ELSEWHERE -> goElsewhere(options.getFirst());
            case UNKNOWN -> say(search.message());
            case CHOOSE -> {
                clear(); // nobody is searched for until the player picks
                say(search.message());
                lastMatches = options.subList(0, Math.min(MAX_LISTED, options.size()));
                for (int i = 0; i < lastMatches.size(); i++) {
                    NpcDirectory.Entry e = lastMatches.get(i);
                    clickable("§b" + (i + 1) + ". " + e.spot().name() + " §7" + (e.spot().island().equals(here.island())
                            ? position(e) : "on " + NpcPlace.label(e.spot().island())), "/kelpie findnpc pick " + (i + 1));
                }
                if (options.size() > lastMatches.size()) {
                    ChatUtil.send("§7... and " + (options.size() - lastMatches.size()) + " more. Type more of the name.");
                }
            }
        }
    }

    /** {@code /kelpie findnpc pick <n>}: go to the n-th match of the last list. */
    public void pick(int n) {
        if (n < 1 || n > lastMatches.size()) {
            say("§cThere is no number " + n + " in the last list.");
            return;
        }
        NpcDirectory.Entry npc = lastMatches.get(n - 1);
        lookedAt.clear();
        if (npc.spot().island().equals(NpcWatch.place().island())) {
            goTo(npc);
        } else {
            goElsewhere(npc);
        }
    }

    // --- going there ------------------------------------------------------------------------------

    private void goTo(NpcDirectory.Entry npc) {
        clear();
        if (!isEnabled()) {
            setEnabled(true);
        }
        known = npc;
        target = npc.spot();
        remembered = npc.source() == NpcDirectory.Source.REMEMBERED || NpcWatch.remembers(target);
        look();
        if (inSight != null && Minecraft.getInstance().player.position().distanceTo(target.pos()) <= ARRIVE) {
            arrived();
            return;
        }
        String where = inSight != null ? "at " + shortPos(target) : position(npc);
        if (Actuation.othersInControl(this)) {
            say("§b" + target.name() + "§r is marked " + where + ". §cStop the running macro first to be walked there.");
            return;
        }
        say("Walking to §b" + target.name() + "§r " + where + ".");
        walkTo = target.pos();
        walk = FarWalk.start(this, BlockPos.containing(walkTo), WALK_RADIUS, () -> {
            walk = null;
            if (inSight != null) {
                arrived(); // else wait to see whether anybody is here
            }
        }, this::noWay).travel(Travel.settings(allowTeleporting.isEnabled(), SharedSettings.MANA_RESERVE.getInt()));
    }

    /** Marks {@code npc} once the player is on its island, and offers the way there. The player clicks; this never warps. */
    private void goElsewhere(NpcDirectory.Entry entry) {
        NpcSpot npc = entry.spot();
        clear();
        if (!isEnabled()) {
            setEnabled(true);
        }
        waitFor(entry);
        say("§b" + npc.name() + "§r is on " + (NpcWatch.place().pending() ? "" : "another island: ") + "§b" + NpcPlace.label(npc.island()) + "§r.");
        SkyblockIsland island = SkyblockIsland.byId(npc.island());
        if (island != null && island.warp() != null) {
            clickable("§e[Click for /warp " + island.warp() + "]§7 You are walked to " + npc.name() + " from there.", "/warp " + island.warp());
        } else {
            ChatUtil.send("§7Go there and you are walked to " + npc.name() + ".");
        }
    }

    private void waitFor(NpcDirectory.Entry npc) {
        waiting = npc;
        waitingSince = Clock.now();
    }

    private void arriveOnIsland(Minecraft mc) {
        if (Clock.now() - waitingSince > WAIT_MS) {
            waiting = null;
        } else if (NpcWatch.place().island().equals(waiting.spot().island()) && mc.player.onGround()) {
            goTo(waiting);
        }
    }

    /** A new lobby of the same island (or the way through another) does not end the search. */
    private void worldChanged() {
        if (target == null) {
            return;
        }
        NpcDirectory.Entry npc = known;
        clear();
        String island = npc.spot().island();
        if (!island.isEmpty() && (!NpcPlace.lobbyOnly(island) || npc.source() == NpcDirectory.Source.SHIPPED)) {
            waitFor(npc);
        }
    }

    /** Swaps the known position for the NPC itself as soon as it is in sight, and back when it is not any more. */
    private void look() {
        if (inSight == null || !inSight.tag().isAlive() || !inSight.body().isAlive()) {
            nextLook = LOOK_TICKS;
            String name = NpcDirectory.plain(target.name());
            Optional<NpcWatch.Loaded> seen = NpcWatch.loaded().stream()
                    .filter(l -> NpcDirectory.plain(l.spot().name()).equals(name))
                    .filter(l -> l.spot().distanceTo(target) <= NpcDirectory.NEAR) // farther off it is another one of that name
                    .min(Comparator.comparingDouble(l -> l.spot().distanceTo(target)));
            inSight = seen.orElse(null);
            if (inSight != null) {
                target = inSight.spot();
            }
        } else if (inSight.body() != inSight.tag()) {
            target = new NpcSpot(target.name(), target.island(), inSight.body().position());
        }
        if (walk != null && walkTo.distanceTo(target.pos()) > MOVED) {
            walkTo = target.pos();
            walk.retarget(BlockPos.containing(walkTo));
        }
    }

    private void draw() {
        Vec3 at = target.pos();
        Render3D.waypoint(BlockPos.containing(at).below(), target.name(), COLOR);
        if (inSight != null) {
            Render3D.entityBox(inSight.body(), COLOR, true);
        } else {
            Render3D.box(new AABB(at.x - 0.3, at.y, at.z - 0.3, at.x + 0.3, at.y + 1.8, at.z + 0.3), COLOR, true);
        }
        if (tracer.isEnabled()) {
            if (inSight != null) {
                Render3D.tracerToEntity(inSight.body(), COLOR);
            } else {
                Render3D.tracerTo(at.add(0, 0.9, 0), COLOR);
            }
        }
    }

    private void arrived() {
        say("§aHere is " + target.name() + ".");
        clear();
    }

    /** The player stands at the spot and nobody of that name is around. */
    private void notThere() {
        NpcSpot gone = target;
        boolean forgotten = remembered;
        boolean listed = known.source() == NpcDirectory.Source.SHIPPED;
        NpcWatch.forget(gone);
        if (listed) {
            NpcWatch.markEmpty(gone);
        }
        lookedAt.add(gone);
        clear();
        say("§c" + gone.name() + (forgotten ? " isn't at " + shortPos(gone) + " any more, so I forgot that spot."
                : listed ? " isn't here any more. The place is from Kelpie's list, which can be out of date."
                : " isn't at " + shortPos(gone) + " right now."));
        // Another of that name: any known one for an NPC that has moved, else only one that is in sight.
        String name = NpcDirectory.plain(gone.name());
        NpcWatch.known(NpcWatch.loaded()).stream()
                .filter(e -> e.plain().equals(name) && e.spot().island().equals(gone.island()))
                .filter(e -> forgotten || e.source() == NpcDirectory.Source.LOADED)
                .filter(e -> lookedAt.stream().allMatch(l -> l.distanceTo(e.spot()) > NpcMemory.LOOK))
                .min(Comparator.comparingDouble(e -> e.spot().distanceTo(gone))).ifPresent(this::goTo);
    }

    private void noWay(String reason) {
        endWalk();
        say("§cCan't walk you to " + target.name() + ": " + reason + ". The marker stays until you get there or type /kelpie findnpc stop.");
    }

    /** {@code /kelpie findnpc stop}. */
    public void stop() {
        NpcSpot npc = target != null || waiting == null ? target : waiting.spot();
        clear();
        say(npc == null ? "No search is running." : "No longer looking for " + npc.name() + ".");
    }

    private void clear() {
        endWalk();
        target = null;
        known = null;
        inSight = null;
        waiting = null;
        absentSince = -1;
    }

    private void endWalk() {
        if (walk != null) {
            walk.cancel();
            walk = null;
        }
    }

    // --- messages ---------------------------------------------------------------------------------

    private void say(String msg) {
        lastMessage = msg;
        ChatUtil.sendPrefixed(msg);
    }

    /** A chat line that runs {@code command} when the player clicks it. */
    private static void clickable(String text, String command) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.sendSystemMessage(Component.literal(text).setStyle(Style.EMPTY.withClickEvent(new ClickEvent.RunCommand(command))));
        }
    }

    /** Where {@code e} stands, as sure as that is. */
    private static String position(NpcDirectory.Entry e) {
        return switch (e.source()) {
            case LOADED -> "at " + shortPos(e.spot()) + " (in sight)";
            case REMEMBERED -> "at " + shortPos(e.spot());
            case SHIPPED -> "at about " + shortPos(e.spot()) + " (from Kelpie's list, which can be out of date)";
        };
    }

    private static String shortPos(NpcSpot s) {
        return BlockPos.containing(s.pos()).toShortString();
    }
}
