package io.github.bogdanvelicu.kelpie.modules.slayer;

import io.github.bogdanvelicu.kelpie.util.hypixel.ManaTracker;
import io.github.bogdanvelicu.kelpie.util.input.InputManager;
import io.github.bogdanvelicu.kelpie.util.path.TeleportItem;
import io.github.bogdanvelicu.kelpie.util.rotation.Rotation;
import net.minecraft.world.phys.Vec3;

import java.util.EnumMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The hotbar: one item is used at a time, and the weapon comes back right after. A click goes out on the tick after it was
 * asked for, with the slot that is in hand then, so nothing changes the slot in between.
 */
final class Hands {
    /** Ticks a slot has to be in hand before its item is used, and stays there after. */
    private static final int DRAW = 1;
    /** Ticks between two teleports: the first has to arrive before the next can be aimed. */
    private static final int HOP_GAP = 6;
    private static final float HOP_AIM = 2;
    /** Clicked this lately (ms), "This ability is on cooldown" is about that item. */
    private static final long ANSWERS = 1_500;
    /** After "You do not have enough Vitality!" nothing that costs some is tried for this long (ms), unless a reading says otherwise. */
    private static final long DRAINED = 2_000;
    /** The orb leaves this much Vitality for a heal. */
    private static final int FOR_A_HEAL = 25;
    /** A reading this soon (ms) after a use may not have it yet. */
    private static final long NOT_YET = 400;
    /** From this share of all Vitality on it is about full. */
    private static final double FULL = 0.9;
    /** After "Not enough mana" nothing that costs some is tried for this long (ms). */
    private static final long EMPTY = 1_500;

    private final Object owner;
    private final Consumer<String> log;
    private final Map<Brain.Use, Recharge> recharge = new EnumMap<>(Brain.Use.class);

    private Loadout loadout;
    private Brain.Use busy = Brain.Use.NONE;
    private int wait;
    private int heldSlot = -1;
    private int heldFor;
    private int sinceHop = HOP_GAP;
    private int hopGap = HOP_GAP;
    private Brain.Use lastUse = Brain.Use.NONE;
    private long lastUseAt;

    private long drainedAt = Long.MIN_VALUE / 2;
    /** The last use that took Vitality, and how much. */
    private long paidAt;
    private int paid;

    private long wandUntil;
    private long orbUntil;
    private Vec3 orbAt;
    private boolean soulflowGone;

    Hands(Object owner, Consumer<String> log) {
        this.owner = owner;
        this.log = log;
        for (Brain.Use u : Brain.Use.values()) {
            recharge.put(u, new Recharge());
        }
    }

    void loadout(Loadout l) {
        loadout = l;
    }

    Loadout loadout() {
        return loadout;
    }

    private Loadout.Ability ability(Brain.Use use) {
        return switch (use) {
            case BURST -> loadout.burst();
            case WAND -> loadout.wand();
            case ORB -> loadout.orb();
            case SOULCRY -> loadout.soulcry();
            case NONE -> null;
        };
    }

    /** What could be used now, for a player at {@code pos}; {@code keep} mana is left for a teleport. */
    Fight.Kit kit(Vec3 pos, long now, int keep) {
        boolean orbNear = now < orbUntil && orbAt != null && orbAt.distanceTo(pos) <= loadout.orb().range();
        return new Fight.Kit(now >= wandUntil && ready(Brain.Use.WAND, now, 0), ready(Brain.Use.BURST, now, 0),
                !orbNear && ready(Brain.Use.ORB, now, 0), ready(Brain.Use.SOULCRY, now, keep), full(now),
                vitality(now) >= 3 * FOR_A_HEAL);
    }

    /** What is left of the Vitality, with the last use taken off when the reading is older; -1 when it is not known. */
    private int vitality(long now) {
        int v = ManaTracker.vitality();
        return v < 0 ? -1 : ManaTracker.vitalityAt() < paidAt + NOT_YET && now >= paidAt ? Math.max(0, v - paid) : v;
    }

    private boolean full(long now) {
        int v = vitality(now);
        return v >= 2 * FOR_A_HEAL && v >= FULL * ManaTracker.maxVitality();
    }

    private boolean affordsVitality(Brain.Use use, int cost, long now) {
        if (cost <= 0) {
            return true;
        }
        int v = vitality(now);
        boolean heals = loadout.wand() != null || loadout.burst() != null;
        int with = cost + (use == Brain.Use.ORB && heals ? FOR_A_HEAL : 0);
        return v < 0 ? now - drainedAt > DRAINED : v >= with && (now - drainedAt > DRAINED || ManaTracker.vitalityAt() > drainedAt + NOT_YET);
    }

    private boolean ready(Brain.Use use, long now, int keep) {
        Loadout.Ability a = ability(use);
        if (a == null || use == busy || a.soulflow() && soulflowGone || !recharge.get(use).ready(a, now)) {
            return false;
        }
        if (!affordsVitality(use, a.vitality(), now)) {
            return false;
        }
        return !ManaTracker.known() || !ManaTracker.recentlyEmpty(EMPTY)
                && ManaTracker.canAfford(a.manaOf(ManaTracker.max()), keep);
    }

    /**
     * One tick: finishes what was begun, else teleports, else begins {@code use}, else holds the weapon.
     *
     * @return whether the weapon is in hand and free to hit with
     */
    boolean tick(Vec3 pos, int weapon, Brain.Use use, Fight.Hop hop, TeleportItem teleport, long now) {
        int slot = InputManager.selectedHotbar();
        heldFor = slot == heldSlot ? heldFor + 1 : 0;
        heldSlot = slot;
        sinceHop++;
        if (wait > 0) { // a click is on its way: the slot stays
            wait--;
            return false;
        }
        if (busy == Brain.Use.NONE && hop != null && teleport != null) {
            if (sinceHop >= hopGap && draw(teleport.slot())
                    && Rotation.player().distanceTo(new Rotation(hop.yaw(), hop.pitch())) < HOP_AIM) {
                InputManager.useItemInAir(owner);
                sinceHop = 0;
                hopGap = Math.max(HOP_GAP, hop.ticks()); // until the answer to this one is there
                wait = DRAW;
                log.accept("teleports to the beacon");
            }
            return false;
        }
        if (busy == Brain.Use.NONE) {
            busy = use;
        }
        if (busy != Brain.Use.NONE) {
            Loadout.Ability a = ability(busy);
            if (a != null && draw(a.slot())) {
                InputManager.useItemInAir(owner);
                used(busy, a, pos, now);
                wait = DRAW;
                busy = Brain.Use.NONE;
            } else if (a == null) {
                busy = Brain.Use.NONE;
            }
            return false;
        }
        return draw(weapon);
    }

    /** Whether {@code slot} is in hand and has been for a tick; takes it otherwise. */
    private boolean draw(int slot) {
        if (heldSlot != slot) {
            InputManager.selectHotbar(slot);
            heldSlot = slot;
            heldFor = 0;
            return false;
        }
        return heldFor >= DRAW;
    }

    private void used(Brain.Use use, Loadout.Ability a, Vec3 pos, long now) {
        recharge.get(use).use(a, now);
        lastUse = use;
        lastUseAt = now;
        if (a.vitality() > 0) {
            paidAt = now;
            paid = a.vitality();
        }
        if (use == Brain.Use.WAND) {
            wandUntil = now + a.lasts();
        } else if (use == Brain.Use.ORB) {
            orbUntil = now + a.lasts();
            orbAt = pos;
        }
        if (use != Brain.Use.SOULCRY) {
            log.accept("uses " + (a.id().isEmpty() ? use.name() : a.id()) + " in slot " + (a.slot() + 1)
                    + (a.vitality() > 0 ? ", Vitality " + ManaTracker.vitality() + "/" + ManaTracker.maxVitality() : ""));
        }
    }

    /** What the server answers. Returns something to tell the player, or null. */
    String chat(String text, long now) {
        if (text.contains("Power Orb despawned") || text.contains("Power Orb was removed") && now - lastUseAt > ANSWERS) {
            orbUntil = 0;
        } else if (text.contains("do not have enough Vitality")) { // it did nothing: neither the wand nor the orb is working
            drainedAt = now;
            paid = 0;
            if (now - lastUseAt < ANSWERS && lastUse == Brain.Use.WAND) {
                wandUntil = 0;
            } else if (now - lastUseAt < ANSWERS && lastUse == Brain.Use.ORB) {
                orbUntil = 0;
            }
            log.accept("not enough Vitality for " + lastUse);
        } else if (text.contains("Not enough soulflow") && !soulflowGone) {
            soulflowGone = true;
            return "No Soulflow left: goes on without Soulcry.";
        } else if (text.contains("You internalized") && text.contains("Soulflow")) {
            soulflowGone = false;
        } else {
            var m = java.util.regex.Pattern.compile("This ability is on cooldown for ([\\d.]+)s").matcher(text);
            if (m.find() && lastUse != Brain.Use.NONE && now - lastUseAt < ANSWERS && ability(lastUse) != null) {
                recharge.get(lastUse).refused(ability(lastUse), now, Math.round(Double.parseDouble(m.group(1)) * 1000));
                if (lastUse == Brain.Use.WAND) {
                    wandUntil = 0;
                } else if (lastUse == Brain.Use.ORB) {
                    orbUntil = 0;
                }
            }
        }
        return null;
    }

    /** Another world: orbs stay behind. */
    void reset() {
        busy = Brain.Use.NONE;
        wait = 0;
        orbUntil = 0;
        wandUntil = 0;
        InputManager.dropItemUses(owner);
    }

    int held() {
        return heldSlot;
    }
}
