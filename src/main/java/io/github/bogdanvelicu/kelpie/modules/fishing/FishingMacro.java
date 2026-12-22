package io.github.bogdanvelicu.kelpie.modules.fishing;

import io.github.bogdanvelicu.kelpie.module.Category;
import io.github.bogdanvelicu.kelpie.module.MacroModule;
import io.github.bogdanvelicu.kelpie.modules.common.Engage;
import io.github.bogdanvelicu.kelpie.modules.common.MacroHud;
import io.github.bogdanvelicu.kelpie.modules.common.MiningCommon;
import io.github.bogdanvelicu.kelpie.setting.BooleanSetting;
import io.github.bogdanvelicu.kelpie.setting.ModeSetting;
import io.github.bogdanvelicu.kelpie.setting.NumberSetting;
import io.github.bogdanvelicu.kelpie.setting.StringSetting;
import io.github.bogdanvelicu.kelpie.util.client.Clock;
import io.github.bogdanvelicu.kelpie.util.client.DebugLog;
import io.github.bogdanvelicu.kelpie.util.game.Bobber;
import io.github.bogdanvelicu.kelpie.util.game.EntityUtil;
import io.github.bogdanvelicu.kelpie.util.game.ItemUtil;
import io.github.bogdanvelicu.kelpie.util.hud.HudComponent;
import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;
import io.github.bogdanvelicu.kelpie.util.input.Actuation;
import io.github.bogdanvelicu.kelpie.util.input.InputKey;
import io.github.bogdanvelicu.kelpie.util.input.InputManager;
import io.github.bogdanvelicu.kelpie.util.input.ScreenPolicy;
import io.github.bogdanvelicu.kelpie.util.path.Goal;
import io.github.bogdanvelicu.kelpie.util.path.PathExecutor;
import io.github.bogdanvelicu.kelpie.util.path.PathSettings;
import io.github.bogdanvelicu.kelpie.util.render.Render3D;
import io.github.bogdanvelicu.kelpie.util.rotation.Raycast;
import io.github.bogdanvelicu.kelpie.util.rotation.Rotation;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationManager;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationRequest;
import io.github.bogdanvelicu.kelpie.util.world.EntityScanner;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Fishes from where it is started, looking where the player looked: casts, waits for the bite ({@link BiteWatch}),
 * reels in, kills the sea creatures that came up ({@link CatchClaims}) and goes back to the spot and the view. Works in
 * water and lava, and can stop after so many of one {@link TrophyFish}. It uses the rod only while no menu is open.
 */
public class FishingMacro extends MacroModule<FishingMacro.State> {
    enum State { IDLE, AIM, CAST, WAIT, REEL, FIGHT, RETURN }

    private static final String LOG = "fishing-macro";
    static final String KILL = "Kill", IGNORE = "Ignore";

    /** From the bobber being back (or the start) to the next cast (ticks): the server needs a moment between two uses. */
    static final int RECAST_TICKS = 10;
    /** How long the rod is in the hand before it is used (ticks), so that the server knows of the change. */
    static final int SWAP_TICKS = 4;
    /** A cast or a reel that shows nothing for this long (ticks) was lost: 2 s is far beyond any ping. */
    static final int ANSWER_TICKS = 40;
    /** Uses of the rod to get a bobber back before giving up. */
    static final int REEL_TRIES = 3;
    /** A bobber that is not at rest in a liquid by then (ticks) never will be. */
    static final int SETTLE_TICKS = 100;
    /** On a block or in an entity for this long (ticks) is stuck, not passing. */
    static final int STUCK_TICKS = 10;
    /** Turning back to the view takes well under this (ticks). */
    static final int AIM_LIMIT = 100;
    static final float AIM_SPEED = 14f;
    /** How exactly the view is restored before a cast (degrees). */
    static final float AIM_TOLERANCE = 0.5f;
    /** The player turned away on purpose: so many degrees off for so many ticks. */
    static final float TURNED_AWAY = 15f;
    static final int TURNED_TICKS = 5;
    /** Movement keys held this long (ticks) are the player taking over, not a slip. */
    static final int MOVE_TICKS = 8;
    /** Still at the spot within this (blocks); knocked further off, it walks back. */
    static final double AT_SPOT = 2;
    /** After a fight it walks back when further off than this (blocks), so that the cast lands as before. */
    static final double NEAR_SPOT = 0.6;
    /** Further from the spot than a fight can lead (blocks): a death or a warp. */
    static final double WARPED = 40;
    /** Walks back in a row without a cast between them: something keeps pushing the player off. */
    static final int WALKS_BACK = 5;
    /** The walk back takes at most this long (ticks). */
    static final int RETURN_LIMIT = 600;

    /** Sea creatures are followed this far (blocks) from the spot. */
    static final double CHASE = 16;
    /** A creature not hit for this long (ticks) is left: it swims out of reach, or cannot be got to. */
    static final int NO_HIT_TICKS = 300;
    /** The longest fight with one creature (ticks). */
    static final int FIGHT_TICKS = 2400;
    /** Sea creatures despawn after about 5 minutes: with one this old (ms), the fight starts whatever Fight At says. */
    static final long FIGHT_BEFORE_MS = 240_000;
    /** Looking for places to hit from is slow, so only now and then (ticks). */
    static final int REACH_EVERY = 10;
    /** Taken off the reach when looking for those places (blocks): the walk there ends a little short. */
    static final double REACH_MARGIN = 0.7;
    static final float FIGHT_SPEED = 20f;
    static final int CLICK_GAP = 4;
    /** Closer than this (blocks) a creature that is gone was killed; further off it may have left the view. */
    static final double GONE_NEAR = 24;
    /** Tags this near the bobber (blocks) are read. */
    private static final double TAG_RANGE = 8;
    /** Different wordings written to the log in one run at most. */
    private static final int LOGGED_WORDINGS = 20;

    private final ModeSetting creatureMode = mode("Sea Creatures",
            "Kill: fights what you fish up, then goes back to the spot. Ignore: goes on fishing.",
            new String[]{KILL, IGNORE}, 0);
    private final NumberSetting weapon = number("Weapon Slot",
            "The hotbar slot (1 to 9) of what to hit sea creatures with, by left click. 0: none, so they are left alone.",
            0, 0, 9, 1).visibleWhen(() -> creatureMode.is(KILL));
    private final NumberSetting fightAt = number("Fight At",
            "Fight once this many sea creatures are there. They despawn after about 5 minutes, so it does not wait longer "
                    + "than 4.", 1, 1, 20, 1).visibleWhen(() -> creatureMode.is(KILL));
    private final NumberSetting biteLimit = number("Bite Limit",
            "Reel in and cast again after this many seconds without a bite.", 30, 10, 120, 5);
    private final StringSetting stopFish = text("Stop After Fish",
            "Stop once you caught this trophy fish, for example \"Skeleton Fish\". Empty: never.", "", 40);
    private final NumberSetting stopCount = number("Stop After Count", "How many of that trophy fish to catch in this run.",
            1, 1, 50, 1).visibleWhen(() -> !stopFish.get().isBlank());
    private final BooleanSetting sneak = bool("Sneak", "Hold sneak while fishing.", false);
    private final BooleanSetting showStats = bool("Show Stats", "Show a box with the catches of this run.", true);

    /** A sea creature of ours. */
    private record Creature(Entity entity, String name, long since) {
    }

    private ClientLevel level;
    private Vec3 spot;
    private BlockPos home;
    private Rotation view;
    private int rodSlot;

    private BiteWatch watch;
    private FailStreak fails = new FailStreak();
    private int settledTicks;
    private int stuckTicks;
    private int reelTries;
    private int swapTicks;
    private int turnedTicks;
    private int moveTicks;
    private int walksBack;
    private boolean inLava;
    private boolean timerEverSeen;
    /** Set when the macro has to end but the bobber is still out, or from chat: ends with this message. */
    private String ending;
    private RotationRequest aim;
    private PathExecutor walker;

    private CatchClaims claims = new CatchClaims();
    private final Map<Integer, Creature> creatures = new LinkedHashMap<>();
    private Engage engage;
    private boolean targetHit;
    private int noHitTicks;
    private int targetTicks;

    private int casts;
    private int catches;
    private int creaturesSeen;
    private int creaturesKilled;
    private final Map<String, Integer> trophies = new TreeMap<>();
    private final Set<String> loggedWordings = new HashSet<>();

    public FishingMacro() {
        super("Fishing Macro", Category.SKILLS,
                "Fishes from where you stand, where you look: casts, reels in at the bite, kills the sea creatures and "
                        + "casts again. Works in water and lava, and can stop after a number of one trophy fish.",
                State.IDLE);
    }

    // ------------------------------------------------------------------ start and stop

    @Override
    protected void onStart() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) {
            setEnabled(false);
            return;
        }
        if (Actuation.othersInControl(this)) {
            stop("§cStop the running macro first.");
            return;
        }
        rodSlot = findRod(p);
        if (rodSlot < 0) {
            stop("§cNo fishing rod on your hotbar.");
            return;
        }
        level = mc.level;
        spot = p.position();
        home = homeBlock(p);
        view = Rotation.player();
        watch = null;
        fails = new FailStreak();
        claims = new CatchClaims();
        creatures.clear();
        ending = null;
        inLava = false;
        timerEverSeen = false;
        turnedTicks = 0;
        moveTicks = 0;
        swapTicks = 0;
        walksBack = 0;
        casts = 0;
        catches = 0;
        creaturesSeen = 0;
        creaturesKilled = 0;
        trophies.clear();
        loggedWordings.clear();
        ItemStack rod = p.getInventory().getItem(rodSlot);
        DebugLog.log(LOG, "start at " + home.toShortString() + " in '" + HypixelUtil.subArea() + "', rod "
                + ItemUtil.name(rod) + " in slot " + (rodSlot + 1));
        String noFight = whyNoFight(p);
        if (creatureMode.is(KILL) && noFight != null) {
            say("§e" + noFight + ", so sea creatures are left alone.");
        }
        checkFish(rod);
        toAim();
    }

    /** Says what keeps the wanted fish from biting here. */
    private void checkFish(ItemStack rod) {
        if (stopFish.get().isBlank()) {
            return;
        }
        TrophyFish fish = TrophyFish.find(stopFish.get());
        if (fish == null) {
            say("§e\"" + stopFish.get().strip() + "\" is not one trophy fish Kelpie knows; it stops when chat names it.");
            return;
        }
        for (String problem : fish.problems(HypixelUtil.subArea(), ItemUtil.name(rod), ItemUtil.hasSkyblockEnchantments(rod))) {
            say("§e" + problem);
        }
        if (fish.holdMs() > 0) {
            say("The " + fish.label + " needs the bobber out for " + fish.holdMs() / 1000 + " s, so earlier bites are let go.");
        }
    }

    @Override
    protected void onStop() {
        dropEngage();
        cancelWalk();
        aim = null;
    }

    /** The slot of the rod: the one in hand, else the first on the hotbar; -1 without any. */
    private static int findRod(LocalPlayer p) {
        int held = p.getInventory().getSelectedSlot();
        if (isRod(p.getInventory().getItem(held))) {
            return held;
        }
        for (int i = 0; i < 9; i++) {
            if (isRod(p.getInventory().getItem(i))) {
                return i;
            }
        }
        return -1;
    }

    /** SkyBlock also makes grappling hooks and whips from the vanilla rod; those do not call themselves one. */
    private static boolean isRod(ItemStack stack) {
        return ItemUtil.vanillaId(stack).equals("fishing_rod") && (!ItemUtil.isSkyblockItem(stack)
                || ItemUtil.name(stack).toLowerCase(Locale.ROOT).contains("rod")
                || ItemUtil.lore(stack).stream().anyMatch(l -> l.toUpperCase(Locale.ROOT).contains("FISHING ROD")));
    }

    /**
     * The block to walk back to: the one the player is in, or, when they lean over an edge, the nearest one beside it
     * that has a floor.
     */
    private static BlockPos homeBlock(LocalPlayer p) {
        BlockPos at = p.blockPosition();
        if (Engage.standable(p.level(), at)) {
            return at;
        }
        List<BlockPos> around = new ArrayList<>();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                BlockPos c = at.offset(dx, 0, dz);
                if (Engage.standable(p.level(), c)) {
                    around.add(c);
                }
            }
        }
        return around.stream().min(Comparator.comparingDouble(c -> Vec3.atBottomCenterOf(c).distanceToSqr(p.position())))
                .orElse(at);
    }

    /** Why sea creatures cannot be fought, or null. */
    private String whyNoFight(LocalPlayer p) {
        int slot = weapon.getInt() - 1;
        return slot < 0 ? "No Weapon Slot is set"
                : slot == rodSlot ? "Weapon Slot is the rod"
                : p.getInventory().getItem(slot).isEmpty() ? "Weapon Slot " + (slot + 1) + " is empty" : null;
    }

    private boolean fights(LocalPlayer p) {
        return creatureMode.is(KILL) && whyNoFight(p) == null;
    }

    // ------------------------------------------------------------------ chat

    @Override
    protected void onChat(String text, Component raw, boolean overlay) {
        if (overlay) {
            return;
        }
        if (MiningCommon.isDeath(text)) {
            ending = "§cYou died, so fishing stopped.";
            return;
        }
        if (!TrophyFish.isLine(text)) {
            return;
        }
        if (loggedWordings.size() < LOGGED_WORDINGS && loggedWordings.add(TrophyFish.wording(text))) {
            DebugLog.log(LOG, "trophy line: " + text);
        }
        TrophyFish.Caught caught = TrophyFish.parse(text);
        if (caught == null) {
            return;
        }
        trophies.merge(caught.fish(), 1, Integer::sum);
        if (TrophyFish.matches(stopFish.get(), caught.fish()) && wanted() >= stopCount.getInt()) {
            ending = "§aDone: " + wanted() + " x " + caught.fish() + " caught.";
        }
    }

    /** How many of the fish to stop after were caught. */
    private int wanted() {
        return trophies.entrySet().stream().filter(e -> TrophyFish.matches(stopFish.get(), e.getKey()))
                .mapToInt(Map.Entry::getValue).sum();
    }

    // ------------------------------------------------------------------ tick

    @Override
    public void onTick() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || spot == null) {
            return;
        }
        if (mc.level != level || p.position().distanceTo(spot) > WARPED) {
            stop("§cYou were moved away from the fishing spot, so fishing stopped.");
            return;
        }
        if (p.isDeadOrDying()) {
            stop("§cYou died, so fishing stopped.");
            return;
        }
        followCreatures(p);
        if (ending != null && state != State.REEL) {
            stop(ending);
            return;
        }
        if (ScreenPolicy.paused()) {
            return; // all times below count ticks from here on, so nothing runs out behind a menu
        }
        stateTicks++;
        if (tookOver(p)) {
            return;
        }
        InputManager.set(this, InputKey.SNEAK, sneak.isEnabled() && state != State.FIGHT && state != State.RETURN);
        switch (state) {
            case AIM -> aim(p);
            case CAST -> cast();
            case WAIT -> waitForBite(p);
            case REEL -> reel();
            case FIGHT -> fight(p);
            case RETURN -> walkBack(p);
            default -> { }
        }
    }

    /** Stops when the player walks, turns away or puts the rod away themselves. */
    private boolean tookOver(LocalPlayer p) {
        boolean walking = false;
        for (InputKey k : InputKey.MOVEMENT) {
            walking |= InputManager.userDown(k.mapping());
        }
        moveTicks = walking ? moveTicks + 1 : 0;
        if (moveTicks >= MOVE_TICKS) {
            stop("§eYou walked, so fishing stopped.");
            return true;
        }
        if (state != State.CAST && state != State.WAIT && state != State.REEL) {
            turnedTicks = 0;
            return false; // the macro turns and changes slots itself
        }
        turnedTicks = Rotation.player().distanceTo(view) > TURNED_AWAY ? turnedTicks + 1 : 0;
        if (turnedTicks >= TURNED_TICKS) {
            stop("§eYou looked away, so fishing stopped.");
            return true;
        }
        if (p.getInventory().getSelectedSlot() != rodSlot) {
            stop("§eYou put the rod away, so fishing stopped.");
            return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ fishing

    private void toAim() {
        swapTicks = 0;
        set(State.AIM, "Getting ready to cast.");
    }

    private void aim(LocalPlayer p) {
        if (Bobber.own() != null) {
            startReel("Reeling in the bobber that is still out.");
            return;
        }
        if (fightDue(p)) {
            startFight();
            return;
        }
        if (away(p) > AT_SPOT) {
            if (++walksBack > WALKS_BACK) {
                stop("§cSomething keeps pushing you off the fishing spot, so fishing stopped.");
                return;
            }
            startWalkBack();
            return;
        }
        if (!isRod(p.getInventory().getItem(rodSlot))) {
            rodSlot = findRod(p);
            swapTicks = 0;
            if (rodSlot < 0) {
                stop("§cNo fishing rod on your hotbar any more.");
                return;
            }
        }
        if (p.getInventory().getSelectedSlot() != rodSlot) {
            InputManager.selectHotbar(rodSlot);
            swapTicks = 0;
        }
        swapTicks++;
        if (aim == null || !aim.isActive()) {
            aim = RotationManager.lookAt(this, view.yaw(), view.pitch(), RotationManager.PRIORITY_NORMAL, AIM_SPEED);
        }
        boolean facing = Rotation.player().distanceTo(view) <= AIM_TOLERANCE;
        if (!facing && stateTicks > AIM_LIMIT) {
            stop("§cCan't turn back to where you were looking, so fishing stopped.");
            return;
        }
        if (facing && stateTicks >= RECAST_TICKS && swapTicks >= SWAP_TICKS && useRod()) {
            aim.cancel();
            aim = null;
            watch = new BiteWatch(tags(p.position().add(0, p.getEyeHeight(), 0), Double.MAX_VALUE));
            settledTicks = 0;
            stuckTicks = 0;
            casts++;
            walksBack = 0;
            set(State.CAST, "Casting.");
        }
    }

    /** Uses the rod without touching what is under the crosshair: a click on an NPC or a chest would open it. */
    private boolean useRod() {
        return InputManager.useItemInAir(this);
    }

    private void cast() {
        if (Bobber.own() != null) {
            set(State.WAIT, "Waiting for a bite.");
        } else if (stateTicks > ANSWER_TICKS) {
            castFailed("no bobber came out");
        }
    }

    private void waitForBite(LocalPlayer p) {
        Bobber b = Bobber.own();
        if (b == null) {
            castFailed("the bobber was gone");
            return;
        }
        inLava = b.lava();
        List<double[]> others = Bobber.others().stream().map(o -> new double[]{o.x, o.y, o.z}).toList();
        boolean wasSettled = watch.settled();
        boolean sawTimer = watch.sawTimer();
        boolean bite = watch.update(b.pos().x, b.pos().y, b.pos().z,
                b.water() ? BiteWatch.Liquid.WATER : b.lava() ? BiteWatch.Liquid.LAVA : BiteWatch.Liquid.NONE,
                tags(b.pos(), TAG_RANGE), others);
        timerEverSeen |= watch.sawTimer();
        if (watch.settled() && !wasSettled) {
            DebugLog.log(LOG, "bobber at rest after " + stateTicks + " ticks in " + (b.lava() ? "lava" : b.water()
                    ? "water" : "no liquid"));
        }
        if (watch.sawTimer() && !sawTimer) {
            DebugLog.log(LOG, "countdown seen after " + stateTicks + " ticks");
        }
        settledTicks = watch.settled() ? settledTicks + 1 : 0;
        int hold = holdTicks();
        if (bite) {
            fails.bite();
            if (settledTicks >= hold) {
                caught(b);
            }
            return;
        }
        if (fightDue(p)) {
            startFight();
            return;
        }
        if (away(p) > AT_SPOT) {
            castFailed("you were pushed off the spot");
            return;
        }
        // A bobber the server counts down for is fishing, whatever it looks like here.
        boolean stuck = !watch.sawTimer() && (b.hooked() != null || b.onGround() && !b.water() && !b.lava());
        stuckTicks = stuck ? stuckTicks + 1 : 0;
        if (stuckTicks >= STUCK_TICKS) {
            castFailed(b.hooked() != null ? "the bobber hooked " + b.hooked() : "the bobber landed on a block");
        } else if (!watch.settled() && stateTicks > SETTLE_TICKS) {
            castFailed("the bobber did not come to rest in water or lava");
        } else if (stateTicks > biteLimit.getInt() * 20 + hold) {
            if (!watch.sawTimer()) {
                logSymbolTags(b);
            }
            castFailed("no bite within " + (biteLimit.getInt() + hold / 20) + " s"
                    + (inLava && !timerEverSeen ? " and no countdown over the bobber, which bites in lava are read from" : ""));
        }
    }

    /** Logs the tags by the bobber that have no letters, so names stay out: one could be a countdown in a new form. */
    private static void logSymbolTags(Bobber b) {
        for (BiteWatch.Tag t : tags(b.pos(), TAG_RANGE)) {
            if (!t.text().isBlank() && t.text().chars().noneMatch(Character::isLetter)) {
                DebugLog.log(LOG, String.format(Locale.ROOT, "not read: tag '%s' at %+.2f %+.2f %+.2f from the bobber",
                        t.text(), t.x() - b.pos().x, t.y() - b.pos().y, t.z() - b.pos().z));
            }
        }
    }

    /** How long the bobber has to be out for the fish to stop after (ticks). */
    private int holdTicks() {
        TrophyFish fish = stopFish.get().isBlank() ? null : TrophyFish.find(stopFish.get());
        return fish == null ? 0 : (int) (fish.holdMs() / 50);
    }

    private void caught(Bobber b) {
        catches++;
        DebugLog.log(LOG, "bite after " + stateTicks + " ticks: " + watch.why());
        claims.reeled(Clock.now(), b.pos().x, b.pos().y, b.pos().z);
        startReel("Reeling in. Catches: " + catches + ".");
    }

    private void castFailed(String why) {
        DebugLog.log(LOG, "cast failed after " + stateTicks + " ticks: " + why + (watch == null ? ""
                : ", at rest " + watch.settled() + ", countdown " + watch.sawTimer()));
        if (fails.failed()) {
            ending = "§c" + FailStreak.LIMIT + " casts in a row failed, so fishing stopped. The last one: " + why + ".";
        }
        startReel("Casting again: " + why + ".");
    }

    private void startReel(String status) {
        reelTries = 0;
        set(State.REEL, status);
        if (Bobber.own() != null) {
            reelTries = 1;
            useRod();
        }
    }

    /** Waits for the bobber to be back; the rod is used again only when the first time went unanswered. */
    private void reel() {
        if (Bobber.own() == null) {
            if (ending != null) {
                stop(ending);
                return;
            }
            toAim();
        } else if (stateTicks > ANSWER_TICKS) {
            if (reelTries >= REEL_TRIES) {
                stop(ending != null ? ending : "§cThe bobber does not come back, so fishing stopped.");
                return;
            }
            reelTries++;
            useRod();
            set(State.REEL);
        }
    }

    /** The named armor stands within {@code range} of {@code at}. */
    private static List<BiteWatch.Tag> tags(Vec3 at, double range) {
        List<BiteWatch.Tag> out = new ArrayList<>();
        for (ArmorStand a : EntityUtil.allArmorStands()) {
            if (a.hasCustomName() && a.position().distanceTo(at) <= range) {
                out.add(new BiteWatch.Tag(a.getId(), a.getX(), a.getY(), a.getZ(), EntityUtil.name(a)));
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ sea creatures

    /** Notes the creatures that came up with a catch, and which of ours are dead or gone. */
    private void followCreatures(LocalPlayer p) {
        long now = Clock.now();
        Map<Integer, Entity> mobs = new LinkedHashMap<>();
        for (Entity e : EntityUtil.all()) {
            if (EntityUtil.isMob(e)) {
                mobs.put(e.getId(), e);
            }
        }
        for (int id : claims.tick(now, mobs.values().stream()
                .map(e -> new CatchClaims.Mob(e.getId(), e.getX(), e.getY(), e.getZ())).toList())) {
            Entity e = mobs.get(id);
            String name = EntityScanner.nametagOf(e).map(EntityUtil::name).orElse(EntityUtil.name(e));
            if (!e.isPassenger()) { // some ride another mob: one creature, two bodies to kill
                creaturesSeen++;
            }
            creatures.put(id, new Creature(e, name, now));
            DebugLog.log(LOG, "sea creature: " + e.getType().toShortString() + " '" + name + "' at "
                    + e.blockPosition().toShortString());
        }
        creatures.values().removeIf(c -> {
            boolean dead = c.entity instanceof LivingEntity l && l.isDeadOrDying();
            if (!dead && !c.entity.isRemoved()) {
                return false;
            }
            boolean ours = engage != null && engage.target() == c.entity;
            boolean near = c.entity.position().distanceTo(p.position()) <= GONE_NEAR;
            if (ours && targetHit && (dead || near)) {
                creaturesKilled++;
            }
            DebugLog.log(LOG, c.name + (dead ? " died" : " is gone"));
            if (ours) {
                dropEngage();
            }
            return true;
        });
        if (!fights(p) && state != State.FIGHT) {
            creatures.clear();
        }
    }

    private boolean fightDue(LocalPlayer p) {
        return !creatures.isEmpty() && fights(p) && (creatures.size() >= fightAt.getInt()
                || creatures.values().stream().anyMatch(c -> Clock.now() - c.since >= FIGHT_BEFORE_MS));
    }

    private void startFight() {
        if (aim != null) {
            aim.cancel();
            aim = null;
        }
        noHitTicks = 0;
        set(State.FIGHT, "Fighting " + creatures.size() + " sea creature(s).");
    }

    private void fight(LocalPlayer p) {
        if (creatures.isEmpty() || !fights(p)) {
            creatures.clear();
            dropEngage();
            if (away(p) > NEAR_SPOT) {
                startWalkBack();
            } else {
                toAim();
            }
            return;
        }
        // The bobber goes as soon as the rod leaves the hand.
        if (p.getInventory().getSelectedSlot() != weapon.getInt() - 1) {
            InputManager.selectHotbar(weapon.getInt() - 1);
        }
        noHitTicks++;
        if (engage == null) {
            if (noHitTicks % REACH_EVERY == 1) {
                creatures.values().stream().filter(c -> canGetTo(p, c.entity))
                        .min(Comparator.comparingDouble(c -> c.entity.distanceToSqr(p))).ifPresent(c -> engage(c.entity));
            }
            if (engage == null) {
                status("Waiting for a sea creature to come into reach.");
                if (noHitTicks > NO_HIT_TICKS) {
                    say("§eLeft " + creatures.size() + " sea creature(s) that stayed out of reach.");
                    creatures.clear();
                }
                return;
            }
        }
        targetTicks++;
        Creature c = creatures.get(engage.target().getId());
        Render3D.entityBox(engage.target(), 0xFFFF5555, true);
        Engage.Status s = engage.tick(p);
        if (engage.clicked()) {
            targetHit = true;
            noHitTicks = 0;
        }
        String leave = s == Engage.Status.UNREACHABLE ? "it can't be reached"
                : c == null ? "it is not one of ours"
                : away(p) > CHASE || engage.target().position().distanceTo(spot) > 2 * CHASE ? "it went too far away"
                : noHitTicks > NO_HIT_TICKS ? "it can't be hit"
                : targetTicks > FIGHT_TICKS ? "it takes too long to kill" : null;
        if (leave != null) {
            say("§eLeft " + (c == null ? "a sea creature" : c.name) + " alone: " + leave + ".");
            creatures.remove(engage.target().getId());
            dropEngage();
            noHitTicks = 0;
        }
    }

    private void engage(Entity e) {
        targetHit = false;
        targetTicks = 0;
        status("Fighting " + creatures.get(e.getId()).name + ".");
        engage = new Engage(this, e, Engage.Kind.ATTACK, FIGHT_SPEED, CLICK_GAP).walkWith(dryWalk());
    }

    /** Whether the creature can be hit from here, or from a place near enough to the spot to go to. */
    private boolean canGetTo(LocalPlayer p, Entity e) {
        double reach = Raycast.entityReach() - REACH_MARGIN;
        return Engage.visiblePoint(p.level(), p.getEyePosition(), e.getBoundingBox(), reach) != null
                || Engage.standSpots(p.level(), e.getBoundingBox(), reach, Set.of(), p.blockPosition()).stream()
                        .anyMatch(c -> Vec3.atBottomCenterOf(c).distanceTo(spot) <= CHASE);
    }

    /** Walks around a pool, never through lava nor over it in a jump. */
    private static PathSettings dryWalk() {
        return new PathSettings().allowLava(false).allowGapJumps(false);
    }

    private void dropEngage() {
        if (engage != null) {
            engage.cancel();
            engage = null;
        }
    }

    // ------------------------------------------------------------------ the way back

    /** How far from the spot the player is (blocks). */
    private double away(LocalPlayer p) {
        return p.position().distanceTo(spot);
    }

    private void startWalkBack() {
        if (aim != null) {
            aim.cancel();
            aim = null;
        }
        set(State.RETURN, "Going back to the spot.");
    }

    private void walkBack(LocalPlayer p) {
        if (walker == null) {
            // Somebody who was knocked into lava has to be let out of it.
            walker = PathExecutor.walkTo(this, Goal.block(home), dryWalk().allowLava(p.isInLava())).arriveTolerance(0.3);
        }
        if (walker.hasArrived()) {
            cancelWalk();
            toAim();
        } else if (walker.isDone() || stateTicks > RETURN_LIMIT) {
            stop("§cCan't get back to the fishing spot" + (walker.isDone() ? ": " + walker.failure() : " in time") + ".");
        }
    }

    private void cancelWalk() {
        if (walker != null) {
            walker.cancel();
            walker = null;
        }
    }

    // ------------------------------------------------------------------ stats

    /** Casts so far (gametest view). */
    public int casts() {
        return casts;
    }

    /** Bites reeled in so far (gametest view). */
    public int catches() {
        return catches;
    }

    /** Sea creatures killed so far (gametest view). */
    public int kills() {
        return creaturesKilled;
    }

    @Override
    public HudComponent hudComponent() {
        return MacroHud.of(showStats, "Fishing Macro", () -> {
            List<MacroHud.Row> rows = new ArrayList<>();
            rows.add(new MacroHud.Row("State", lastMessage));
            rows.add(new MacroHud.Row("Catches", String.valueOf(catches)));
            rows.add(new MacroHud.Row("Sea Creatures", creaturesSeen + ", killed " + creaturesKilled));
            rows.add(new MacroHud.Row("Trophy Fish", String.valueOf(trophies.values().stream().mapToInt(n -> n).sum())));
            trophies.forEach((fish, n) -> rows.add(new MacroHud.Row("  " + fish, n
                    + (TrophyFish.matches(stopFish.get(), fish) ? " of " + stopCount.getInt() : ""))));
            rows.add(new MacroHud.Row("Time", MacroHud.time(startMs)));
            return rows;
        });
    }
}
