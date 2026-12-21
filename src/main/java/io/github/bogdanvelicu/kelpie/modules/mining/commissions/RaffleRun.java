package io.github.bogdanvelicu.kelpie.modules.mining.commissions;

import io.github.bogdanvelicu.kelpie.util.client.DebugLog;
import io.github.bogdanvelicu.kelpie.util.game.ItemUtil;
import io.github.bogdanvelicu.kelpie.util.hypixel.MiningEvents;
import io.github.bogdanvelicu.kelpie.util.input.InputManager;
import io.github.bogdanvelicu.kelpie.util.path.Goal;
import io.github.bogdanvelicu.kelpie.util.path.PathExecutor;
import io.github.bogdanvelicu.kelpie.util.path.PathSettings;
import io.github.bogdanvelicu.kelpie.util.render.Render3D;
import io.github.bogdanvelicu.kelpie.util.rotation.Raycast;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationManager;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationRequest;
import io.github.bogdanvelicu.kelpie.util.world.EntityScanner;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * The Raffle (a Dwarven Mines event, 3 minutes): pick up the Raffle Tickets lying around the zone and bring them to the
 * Raffle Box before it closes. What the game does, from watching a full live Raffle:
 * tickets are dropped items named "Raffle Ticket", dozens of them at every height; the box is a few jukeboxes under
 * the armor stands "RAFFLE BOX" / "BRING YOUR TICKETS" / "TOTAL TICKETS: n", and a left click on one registers every
 * ticket carried ("You registered 64 tickets in the raffle event!"). Ten registered tickets earn the reward; more
 * tickets are more chances to win.
 *
 * <p>Each tick it either collects or deposits. Collecting walks to whichever of the nearest tickets the pathfinder
 * finds cheapest (picked up on arrival; one it could not get to is left alone for a while). It deposits when the
 * time left is only just enough to get back to the box, when a batch is carried, when it is close to the box anyway,
 * or when no ticket is in sight. Driven by the commission macro, which hands over while a Raffle runs.
 */
final class RaffleRun {
    /** What the run is doing. */
    enum Phase { COLLECT, DEPOSIT, WAIT, DONE }

    /** Raffle Box position per zone (the RAFFLE BOX armor stand), where seen; elsewhere it is looked for. */
    static final Map<String, Vec3> KNOWN_BOXES = Map.of("royal palace", new Vec3(129.5, 197.5, 167.5),
            // From where tickets were registered by hand (the jukeboxes are searched within 3
            // blocks of it, and the box's armor stand wins once it is seen).
            "far reserve", new Vec3(-127.5, 150.5, 72.5));
    /** Name of the box's armor stand. */
    static final String BOX_NAME = "RAFFLE BOX";
    /** Tickets carried that send the run to the box even with time left (a disconnect or death would lose them). */
    static final int BATCH = 64;
    /** Within this of the box (blocks), whatever is carried is handed in on the way past. */
    static final double NEAR_BOX = 8;
    /** Seconds kept in hand on top of the estimated trip back (aiming, the click, a missed teleport). */
    static final int MARGIN_S = 20;
    /** Blocks a second assumed for the trip back (walking with Speed; teleports only make it shorter). */
    static final double TRIP_SPEED = 6;
    /** Tickets offered to the pathfinder at once: it walks to whichever is cheapest to reach. */
    static final int CANDIDATES = 12;
    /** Tickets farther than this from the player are not considered (entities this far are not all known). */
    static final double SEEK = 64;
    /** A ticket the walk did not get to is skipped for this long (ticks). */
    static final int SKIP_TICKS = 30 * 20;
    /** Ticks to wait for "You registered …" after a click on the box before clicking again. */
    static final int DEPOSIT_WAIT = 30;

    private final Object owner;
    private final PathSettings travel;
    private Phase phase = Phase.COLLECT;
    private PathExecutor walker;
    private Set<Integer> walkingFor = Set.of();
    private boolean walkingToBox;
    private final Map<Integer, Integer> skipped = new HashMap<>();
    private RotationRequest aim;
    private int ticks;
    private int clickedAt = -1000;
    private int clicks;
    private int shortWalks;
    private int registered;
    private int lastCarried;
    private String lastWhy = "";

    RaffleRun(Object owner, PathSettings travel) {
        this.owner = owner;
        this.travel = travel;
        MiningEvents.Event ev = MiningEvents.current();
        this.attempt = io.github.bogdanvelicu.kelpie.util.feedback.Attempts.begin(
                owner instanceof io.github.bogdanvelicu.kelpie.module.Module m ? m.getName() : String.valueOf(owner), "raffle",
                ev == null ? "" : String.valueOf(ev.zone()));
    }

    /** This run's outcome record (tickets registered as a count). */
    private final io.github.bogdanvelicu.kelpie.util.feedback.Attempt attempt;

    Phase phase() {
        return phase;
    }

    /** Total tickets registered by this run. */
    int registered() {
        return registered;
    }

    /** Chat, forwarded by the macro: a deposit went through. */
    void onChat(String text) {
        if (text.startsWith("You registered ") && text.endsWith(" tickets in the raffle event!")) {
            String n = text.substring("You registered ".length(), text.indexOf(" tickets"));
            try {
                registered += Integer.parseInt(n.replace(",", ""));
            } catch (NumberFormatException ignored) {
                // counted from the sidebar anyway
            }
            DebugLog.log("raffle", "registered " + n + " tickets (" + registered + " this run)");
            clicks = 0;
            stopWalking();
            releaseAim();
            phase = Phase.COLLECT;
        }
    }

    /** One tick. Client thread. */
    Phase tick(LocalPlayer p) {
        ticks++;
        MiningEvents.Event ev = MiningEvents.current();
        if (ev == null || ev.kind() != MiningEvents.Kind.RAFFLE) {
            DebugLog.log("raffle", "the raffle is over; " + registered + " tickets registered");
            attempt.count("tickets", registered);
            attempt.end(io.github.bogdanvelicu.kelpie.util.feedback.Attempt.Outcome.OK, registered == 0 ? "no tickets" : "");
            cancel();
            phase = Phase.DONE;
            return phase;
        }
        skipped.values().removeIf(until -> until < ticks);
        Vec3 box = boxPosition(p, ev.zone());
        int carried = carried(p);
        if (carried != lastCarried) {
            lastCarried = carried;
            if (walker != null && !walkingToBox) {
                stopWalking(); // picked one up: choose again from here
            }
        }
        List<ItemEntity> tickets = tickets(p);
        Phase want = decide(carried, ev.secondsLeft(), box == null ? -1 : p.position().distanceTo(box), !tickets.isEmpty());
        if (want != phase) {
            String why = String.format(Locale.ROOT, "%s: carrying %d, %s left, box %s, %d tickets in sight", want, carried,
                    ev.secondsLeft() < 0 ? "?" : ev.secondsLeft() + " s",
                    box == null ? "not found" : String.format(Locale.ROOT, "%.0f blocks off", p.position().distanceTo(box)),
                    tickets.size());
            if (!why.equals(lastWhy)) {
                DebugLog.log("raffle", why);
                lastWhy = why;
            }
            stopWalking();
            releaseAim();
            phase = want;
        }
        switch (phase) {
            case COLLECT -> collect(p, tickets);
            case DEPOSIT -> deposit(p, box);
            case WAIT -> waitNear(p, box);
            default -> {
            }
        }
        return phase;
    }

    /**
     * What to do now: hand in when the time left is only just enough to get back (plus {@value #MARGIN_S} s), when a
     * batch of {@value #BATCH} is carried, when within {@value #NEAR_BOX} blocks of the box, or when no ticket is in
     * sight; otherwise collect. With nothing carried and nothing in sight, wait by the box.
     */
    static Phase decide(int carried, int secondsLeft, double boxDist, boolean ticketsInSight) {
        if (carried > 0) {
            boolean lateEnough = secondsLeft >= 0 && boxDist >= 0 && secondsLeft <= boxDist / TRIP_SPEED + MARGIN_S;
            if (lateEnough || carried >= BATCH || boxDist >= 0 && boxDist <= NEAR_BOX || !ticketsInSight) {
                return Phase.DEPOSIT;
            }
        }
        return ticketsInSight ? Phase.COLLECT : Phase.WAIT;
    }

    private void collect(LocalPlayer p, List<ItemEntity> tickets) {
        if (walker != null) {
            if (!walker.isDone()) {
                return;
            }
            if (!walker.hasArrived()) {
                for (int id : walkingFor) {
                    skipped.put(id, ticks + SKIP_TICKS);
                }
                DebugLog.log("raffle", "could not get to " + walkingFor.size() + " tickets; leaving them for now");
            }
            walker = null;
        }
        List<ItemEntity> near = nearest(p.position(), tickets, CANDIDATES);
        if (near.isEmpty()) {
            return;
        }
        Set<BlockPos> cells = new HashSet<>();
        Set<Integer> ids = new HashSet<>();
        for (ItemEntity t : near) {
            cells.add(t.blockPosition());
            ids.add(t.getId());
            Render3D.entityBox(t, 0xFFFFD700, true);
        }
        walkingFor = ids;
        walkingToBox = false;
        walker = PathExecutor.walkTo(owner, Goal.oneOf(cells), travel).arriveTolerance(0.8);
    }

    private void deposit(LocalPlayer p, Vec3 box) {
        if (box == null) {
            waitNear(p, null);
            return;
        }
        BlockPos jukebox = jukebox(p, box);
        if (jukebox == null) {
            if (walker == null || walker.isDone()) {
                walkingToBox = true;
                walker = PathExecutor.walkTo(owner, Goal.near(BlockPos.containing(box), 3), travel).arriveTolerance(1.5);
            }
            return;
        }
        Render3D.blockBox(jukebox, 0xFF55FF55, 0x3055FF55, true);
        double reach = Raycast.blockReach() - 0.3;
        // Measured to the nearest point of the block, as the walk's goal measures it (to the centre the two disagree
        // and the walk "arrives" at once, again and again); that point is also what is aimed at.
        Vec3 point = nearestPoint(p.getEyePosition(), jukebox);
        boolean inReach = p.getEyePosition().distanceTo(point) <= reach;
        if (!inReach) {
            if (walker == null || walker.isDone()) {
                if (walker != null && walker.hasArrived() && ++shortWalks >= 2) {
                    // "Arrived" yet out of reach (the goal measures from the middle of the feet block): right up to it.
                    walker = PathExecutor.walkTo(owner, Goal.near(jukebox, 2), travel).arriveTolerance(0.5);
                } else {
                    walker = PathExecutor.walkTo(owner, Goal.inReachOf(jukebox.getX(), jukebox.getY(), jukebox.getZ(),
                            jukebox.getX() + 1, jukebox.getY() + 1, jukebox.getZ() + 1, reach - 0.8), travel).arriveTolerance(0.5);
                }
                walkingToBox = true;
            }
            return;
        }
        shortWalks = 0;
        if (walker != null && !walker.isDone() && p.onGround()) {
            stopWalking(); // in reach on the way: hand in from here
        }
        if (aim == null || !aim.isActive()) {
            aim = RotationManager.lookAt(owner, point, RotationManager.PRIORITY_AIM, 20f);
        }
        if (Raycast.isLookingAt(jukebox) && ticks - clickedAt >= DEPOSIT_WAIT) {
            if (++clicks > 4) {
                DebugLog.log("raffle", "the box took no tickets after 4 clicks; collecting on");
                clicks = 0;
                clickedAt = ticks + 100; // not again for a while
                return;
            }
            InputManager.leftClick(owner);
            clickedAt = ticks;
            DebugLog.log("raffle", "clicked the box at " + jukebox.toShortString() + " with " + carried(p) + " tickets");
        }
    }

    /** The point of block {@code b} nearest {@code eye}, kept 0.15 inside its faces (so the crosshair meets the block). */
    static Vec3 nearestPoint(Vec3 eye, BlockPos b) {
        return new Vec3(Math.clamp(eye.x, b.getX() + 0.15, b.getX() + 0.85), Math.clamp(eye.y, b.getY() + 0.15, b.getY() + 0.85),
                Math.clamp(eye.z, b.getZ() + 0.15, b.getZ() + 0.85));
    }

    /** Nothing to pick up: wait by the box (tickets may turn up; the end comes there). */
    private void waitNear(LocalPlayer p, Vec3 box) {
        if (box == null || p.position().distanceTo(box) < 6) {
            return;
        }
        if (walker == null || walker.isDone()) {
            walkingToBox = true;
            walker = PathExecutor.walkTo(owner, Goal.near(BlockPos.containing(box), 3), travel).arriveTolerance(1.5);
        }
    }

    /** The Raffle Box: its armor stand when loaded, else the zone's known position; null when neither. */
    static Vec3 boxPosition(LocalPlayer p, String zone) {
        Optional<Entity> stand = EntityScanner.query().type(ArmorStand.class).nameContains(BOX_NAME).nearest();
        if (stand.isPresent()) {
            return stand.get().position();
        }
        return KNOWN_BOXES.get(zone == null ? "" : zone.trim().toLowerCase(Locale.ROOT));
    }

    /** The jukebox under the box nearest the player, or null when none is loaded there. */
    static BlockPos jukebox(LocalPlayer p, Vec3 box) {
        BlockPos best = null;
        BlockPos c = BlockPos.containing(box);
        for (BlockPos q : BlockPos.betweenClosed(c.offset(-3, -3, -3), c.offset(3, 1, 3))) {
            if (p.level().getBlockState(q).is(Blocks.JUKEBOX)
                    && (best == null || p.getEyePosition().distanceToSqr(Vec3.atCenterOf(q))
                    < p.getEyePosition().distanceToSqr(Vec3.atCenterOf(best)))) {
                best = q.immutable();
            }
        }
        return best;
    }

    /** Raffle Tickets lying around within {@value #SEEK} blocks, not skipped. */
    private List<ItemEntity> tickets(LocalPlayer p) {
        List<ItemEntity> out = new ArrayList<>();
        for (Entity e : EntityScanner.query().type(ItemEntity.class).within(SEEK).list()) {
            if (e instanceof ItemEntity item && isTicket(item.getItem()) && !skipped.containsKey(item.getId())) {
                out.add(item);
            }
        }
        return out;
    }

    /** The {@code n} tickets cheapest to get to from {@code from}: distance, climbing counted double. */
    static <T extends Entity> List<T> nearest(Vec3 from, List<T> tickets, int n) {
        return tickets.stream().sorted(Comparator.comparingDouble(t -> cost(from, t.position()))).limit(n).toList();
    }

    /** Rough cost of getting from {@code a} to {@code b}: flat distance plus height, going up counted double. */
    static double cost(Vec3 a, Vec3 b) {
        double dy = b.y - a.y;
        return Math.hypot(b.x - a.x, b.z - a.z) + (dy > 0 ? 2 * dy : -dy);
    }

    static boolean isTicket(ItemStack stack) {
        return !stack.isEmpty() && ("MINING_RAFFLE_TICKET".equals(ItemUtil.skyblockId(stack))
                || stack.getHoverName().getString().contains("Raffle Ticket"));
    }

    /** Tickets in the inventory. */
    static int carried(LocalPlayer p) {
        int n = 0;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (isTicket(s)) {
                n += s.getCount();
            }
        }
        return n;
    }

    private void stopWalking() {
        if (walker != null) {
            walker.cancel();
            walker = null;
        }
        walkingFor = Set.of();
        walkingToBox = false;
    }

    private void releaseAim() {
        if (aim != null) {
            aim.cancel();
            aim = null;
        }
    }

    /** Stops walking and aiming. */
    void cancel() {
        attempt.count("tickets", registered);
        attempt.end(io.github.bogdanvelicu.kelpie.util.feedback.Attempt.Outcome.ABANDONED, "cancelled");
        stopWalking();
        releaseAim();
    }
}
