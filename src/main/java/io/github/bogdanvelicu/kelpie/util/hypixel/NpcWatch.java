package io.github.bogdanvelicu.kelpie.util.hypixel;

import io.github.bogdanvelicu.kelpie.Kelpie;
import io.github.bogdanvelicu.kelpie.util.client.Clock;
import io.github.bogdanvelicu.kelpie.util.client.Scheduler;
import io.github.bogdanvelicu.kelpie.util.event.WorldListener;
import io.github.bogdanvelicu.kelpie.util.game.EntityUtil;
import io.github.bogdanvelicu.kelpie.util.game.WorldUtil;
import io.github.bogdanvelicu.kelpie.util.path.BlockClass;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Looks around once a second for NPCs and remembers where they stand ({@link NpcMemory}, saved in
 * {@code Kelpie/npcs.json}), whether or not anything uses it yet. {@link #known} adds the list that comes with the mod.
 */
public final class NpcWatch {
    private static final Path FILE = Kelpie.DIR.resolve("npcs.json");
    private static final int SCAN_TICKS = 20;
    /** Saved this many scans after the first unsaved change, so that a new island is one write. */
    private static final int SAVE_SCANS = 5;
    /** An NPC is remembered once two scans in a row see it within this many blocks. */
    private static final double STILL = 1.5;
    /** For completing names, whoever is in sight is looked up again after this long (ms). */
    private static final long RECENT_MS = 1_000;
    /** How far (blocks) under a name without a body the floor is looked for. */
    private static final int FLOOR_BELOW = 4;

    /** An NPC in sight: its spot, nametag and body (the nametag when it has none). */
    public record Loaded(NpcSpot spot, ArmorStand tag, Entity body) {
    }

    private static NpcMemory memory = new NpcMemory();
    private static List<NpcSpot> lastSeen = List.of();
    private static NpcPlace lastPlace = NpcPlace.NOWHERE;
    private static List<NpcSpot> recent = List.of();
    private static long recentAt = Long.MIN_VALUE / 2;
    private static int unsavedScans = -1;
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Kelpie NPC memory");
        t.setDaemon(true);
        return t;
    });

    /** Made and used once at start-up on the writer thread: the first time takes a moment. */
    private static Future<NpcDirectory.Cache> directory;

    private NpcWatch() {
    }

    public static void init() {
        memory = NpcMemory.load(FILE);
        directory = WRITER.submit(() -> {
            NpcDirectory.Cache c = new NpcDirectory.Cache(NpcDirectory.shipped());
            NpcDirectory.completions("a", "hub", c.get(List.of(), "", List::of, Set::of));
            return c;
        });
        WorldListener.onChange(() -> {
            memory.leftLobby();
            lastSeen = List.of();
            recentAt = Long.MIN_VALUE / 2;
        });
        Scheduler.every(SCAN_TICKS, NpcWatch::scan);
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            if (unsavedScans >= 0) {
                save();
            }
            WRITER.shutdown();
            try {
                WRITER.awaitTermination(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
    }

    /** Where the player is; {@link NpcPlace#NOWHERE} until the server has said so since the world changed. */
    public static NpcPlace place() {
        return NpcPlace.of(HypixelUtil.areaSinceChange(), HypixelUtil.inDungeon(), HypixelUtil.subArea(),
                HypixelUtil.sidebarTitle(), HypixelUtil.profile());
    }

    /** Everybody known, on this island and the others; {@code loaded} as from {@link #loaded}. */
    public static List<NpcDirectory.Entry> known(List<Loaded> loaded) {
        return knownWith(loaded.stream().map(Loaded::spot).toList());
    }

    /** Names to complete {@code typed} with. Asked for with every letter: whoever is in sight can be a second old. */
    public static List<String> completions(String typed) {
        if (Clock.now() - recentAt >= RECENT_MS) {
            recent = loaded().stream().map(Loaded::spot).toList();
            recentAt = Clock.now();
        }
        return NpcDirectory.completions(typed, place().island(), knownWith(recent));
    }

    private static List<NpcDirectory.Entry> knownWith(List<NpcSpot> loaded) {
        String profile = HypixelUtil.profile();
        return directory().get(loaded, List.of(memory.version(), profile),
                () -> memory.all().stream().filter(s -> NpcPlace.isCurrent(s.island(), profile)).toList(), memory::empty);
    }

    private static NpcDirectory.Cache directory() {
        try {
            return directory.get();
        } catch (InterruptedException | ExecutionException e) {
            throw new IllegalStateException("the list of NPCs is unavailable", e);
        }
    }

    public static boolean remembers(NpcSpot spot) {
        return memory.all().contains(spot);
    }

    /** Forgets a remembered NPC that is not there any more. */
    public static void forget(NpcSpot spot) {
        if (memory.forget(spot)) {
            changed();
        }
    }

    /** Notes that nobody is at this spot of the shipped list. */
    public static void markEmpty(NpcSpot listed) {
        if (memory.markEmpty(listed)) {
            changed();
        }
    }

    /**
     * Whoever is in sight with a name an NPC could have. More than the ones worth remembering: a name without a "CLICK"
     * line or a body that gives it away is offered while it is there, the nearest of each such name.
     */
    public static List<Loaded> loaded() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return List.of();
        }
        String island = place().island();
        List<ArmorStand> tags = tags();
        List<Loaded> out = new ArrayList<>();
        Set<String> sure = new HashSet<>();
        for (NpcTags.Found f : npcs(tags, players())) {
            ArmorStand tag = tags.stream().filter(t -> text(t).equals(f.name()))
                    .min(Comparator.comparingDouble(t -> t.position().distanceToSqr(f.pos()))).orElseThrow();
            out.add(loaded(f.name(), island, tag, f.pos()));
            sure.add(NpcDirectory.plain(f.name()));
        }
        Map<String, ArmorStand> others = new LinkedHashMap<>();
        for (ArmorStand tag : tags) {
            String key = NpcDirectory.plain(text(tag));
            if (!sure.contains(key) && NpcTags.isName(text(tag), Set.of())) { // offered, never saved
                others.merge(key, tag, (a, b) -> mc.player.distanceToSqr(a) <= mc.player.distanceToSqr(b) ? a : b);
            }
        }
        others.values().forEach(tag -> out.add(loaded(text(tag), island, tag, null)));
        return out;
    }

    private static Loaded loaded(String name, String island, ArmorStand tag, Vec3 at) {
        Entity body = EntityUtil.bodyUnder(tag);
        if (body instanceof Player && !EntityUtil.isNpcPlayer(body)) {
            body = tag; // somebody standing in the NPC
        }
        Vec3 pos = at != null ? at : body == tag ? floorUnder(tag.position()) : body.position();
        return new Loaded(new NpcSpot(name, island, pos), tag, body);
    }

    // --- looking around -----------------------------------------------------------------------------

    private static void scan() {
        NpcPlace place = place();
        if (!place.equals(lastPlace)) {
            lastPlace = place;
            lastSeen = List.of();
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null && mc.player != null && place.keep() != NpcPlace.Keep.NOTHING) {
            List<ArmorStand> tags = tags();
            List<NpcSpot> seen = npcs(tags, players()).stream().map(f -> new NpcSpot(f.name(), place.island(), f.pos())).toList();
            List<NpcSpot> before = lastSeen;
            lastSeen = seen;
            List<NpcSpot> still = seen.stream().filter(s -> before.stream()
                    .anyMatch(b -> b.name().equals(s.name()) && b.distanceTo(s) <= STILL)).toList();
            List<NpcSpot> present = tags.stream().map(t -> new NpcSpot(text(t), place.island(), t.position())).toList();
            boolean changed = memory.see(still);
            changed |= !memory.missing(place.island(), mc.player.getX(), mc.player.getY(), mc.player.getZ(), present).isEmpty();
            changed |= memory.lookAtListed(NpcDirectory.shipped(), place.island(), mc.player.getX(), mc.player.getY(), mc.player.getZ(), present);
            if (changed) {
                changed();
            }
        }
        if (unsavedScans >= 0 && ++unsavedScans > SAVE_SCANS) {
            save();
        }
    }

    private static void changed() {
        if (unsavedScans < 0) {
            unsavedScans = 0;
        }
    }

    private static void save() {
        unsavedScans = -1;
        String json = memory.json();
        WRITER.execute(() -> {
            try {
                NpcMemory.write(FILE, json);
            } catch (IOException | RuntimeException e) {
                Kelpie.LOGGER.warn("NPC memory could not be saved: {}", e.toString());
            }
        });
    }

    private static List<ArmorStand> tags() {
        return EntityUtil.allArmorStands().stream().filter(a -> a.hasCustomName() && !text(a).isEmpty()).toList();
    }

    private static String text(ArmorStand tag) {
        return EntityUtil.displayName(tag).trim();
    }

    /** The NPCs among {@code tags}, with their feet on the floor. */
    private static List<NpcTags.Found> npcs(List<ArmorStand> tags, Set<String> players) {
        List<NpcTags.Line> lines = tags.stream().map(t -> new NpcTags.Line(text(t), t.position())).toList();
        List<NpcTags.Body> bodies = new ArrayList<>();
        for (Entity e : EntityUtil.all()) {
            if (e instanceof LivingEntity && !(e instanceof ArmorStand)) {
                NpcTags.BodyKind kind = EntityUtil.isNpcPlayer(e) ? NpcTags.BodyKind.NPC_PLAYER
                        : e instanceof Player ? NpcTags.BodyKind.REAL_PLAYER
                        : e instanceof AbstractVillager ? NpcTags.BodyKind.VILLAGER : NpcTags.BodyKind.OTHER;
                bodies.add(new NpcTags.Body(kind, e.position()));
            }
        }
        return NpcTags.npcs(lines, bodies, players).stream()
                .map(f -> f.body() ? f : new NpcTags.Found(f.name(), floorUnder(f.pos()), false)).toList();
    }

    /** The floor a few blocks under a floating name at most, else where it floats. */
    private static Vec3 floorUnder(Vec3 pos) {
        BlockPos at = BlockPos.containing(pos);
        for (int i = 1; i <= FLOOR_BELOW; i++) {
            if (BlockClass.has(BlockClass.of(WorldUtil.blockAt(at.below(i))), BlockClass.STANDABLE)) {
                return new Vec3(pos.x, at.getY() - i + 1, pos.z);
            }
        }
        return pos;
    }

    /**
     * The real players of this lobby: those in sight and the tab list's, which has them as entries of their own or, on
     * SkyBlock, as lines ("[441] Name"). NPCs and list lines have no version 4 id.
     */
    private static Set<String> players() {
        Set<String> out = new HashSet<>();
        for (PlayerInfo i : PlayerListUtil.infos()) {
            if (i.getProfile().id().version() == 4) {
                out.add(i.getProfile().name());
            }
        }
        for (String line : PlayerListUtil.tabLines()) {
            out.add(NpcTags.playerIn(line));
        }
        for (Player p : EntityUtil.players()) {
            if (p.getUUID().version() == 4) {
                out.add(EntityUtil.name(p));
            }
        }
        out.add(Minecraft.getInstance().getUser().getName());
        return out;
    }
}
