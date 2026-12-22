package io.github.bogdanvelicu.kelpie.modules.crimson;

import io.github.bogdanvelicu.kelpie.module.Category;
import io.github.bogdanvelicu.kelpie.module.MacroModule;
import io.github.bogdanvelicu.kelpie.modules.common.Engage;
import io.github.bogdanvelicu.kelpie.modules.common.MacroHud;
import io.github.bogdanvelicu.kelpie.modules.common.MiningCommon;
import io.github.bogdanvelicu.kelpie.modules.common.TravelMode;
import io.github.bogdanvelicu.kelpie.setting.BooleanSetting;
import io.github.bogdanvelicu.kelpie.setting.ModeSetting;
import io.github.bogdanvelicu.kelpie.setting.NumberSetting;
import io.github.bogdanvelicu.kelpie.util.client.Clock;
import io.github.bogdanvelicu.kelpie.util.client.DebugLog;
import io.github.bogdanvelicu.kelpie.util.container.ContainerUtil;
import io.github.bogdanvelicu.kelpie.util.game.EntityUtil;
import io.github.bogdanvelicu.kelpie.util.hud.HudComponent;
import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;
import io.github.bogdanvelicu.kelpie.util.hypixel.PlayerListUtil;
import io.github.bogdanvelicu.kelpie.util.input.Actuation;
import io.github.bogdanvelicu.kelpie.util.input.InputManager;
import io.github.bogdanvelicu.kelpie.util.path.FarWalk;
import io.github.bogdanvelicu.kelpie.util.path.Goal;
import io.github.bogdanvelicu.kelpie.util.path.PathExecutor;
import io.github.bogdanvelicu.kelpie.util.path.TeleportItem;
import io.github.bogdanvelicu.kelpie.util.render.Render3D;
import io.github.bogdanvelicu.kelpie.util.rotation.Raycast;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationManager;
import io.github.bogdanvelicu.kelpie.util.world.EntityScanner;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Does the Crimson Isle's daily faction quests it can: walks to each miniboss a quest asks for, waits for it, kills it,
 * and claims what is done at the faction's Town Board. The tab list says which quests there are and when one is done;
 * the others are listed at the end and left to the player. It never hands in items and never warps.
 */
public class FactionDailies extends MacroModule<FactionDailies.State> {
    enum State { IDLE, CHOOSE, TRAVEL, WAIT, FIGHT, SETTLE, TO_BOARD, BOARD }

    static final String AREA = "Crimson Isle";
    /** A boss is fought this far (blocks) from its spot, not further. */
    static final double BOSS_RANGE = 45;
    /** On the way there, a boss this near (blocks) is fought at once. */
    static final double SIGHT = 20;
    /** Ticks the chat and the tab list get to show a kill. */
    static final int SETTLE_TICKS = 60;
    /** Ticks the tab list gets to show any quest at all. */
    static final int TAB_TICKS = 100;
    /** Ticks a menu gets to open after a click on an icon, and then to fill. */
    static final int OPEN_TICKS = 40, FILL_TICKS = 10;
    /** Ticks a claim gets to change the menu. */
    static final int CLAIM_TICKS = 12;
    static final int MAX_CLICKS = 3;
    /** A walk may stop short of the middle of its block: spots to click from are this much inside the reach (blocks). */
    static final double ARRIVE_SLACK = 0.6;
    /** Deaths at one boss before it is left to the player. */
    static final int MAX_DEATHS = 2;
    /** Ticks a boss may stay out of reach before it is left to the player: some dive or fly for a while. */
    static final int OUT_OF_REACH_TICKS = 20 * 20;
    /** Ticks between two tries to get to a boss that was out of reach. */
    static final int RETRY_TICKS = 20;
    static final float AIM_SPEED = 20f;
    static final int CLICK_GAP = 4;
    /** The Magma Boss' platform, which only teleports lead to and from. */
    private static final AABB PLATFORM = new AABB(-412, 58, -848, -322, 80, -759);

    private final Map<String, BooleanSetting> bosses = Map.of(
            "Bladesoul", boss("Bladesoul", "", true),
            "Mage Outlaw", boss("Mage Outlaw", "", true),
            "Barbarian Duke X", boss("Barbarian Duke X", "", true),
            "Ashfang", boss("Ashfang", " Off by default: it plainly hits him and does not deal with his followers.", false),
            "Magma Boss", boss("Magma Boss", " Off by default: it has a lot of health, and getting to it takes an Aspect "
                    + "of the End or Void.", false));
    private final BooleanSetting claim = bool("Claim At Town Board",
            "Go to your faction's Town Board and claim the quests that are done. It never hands in items.", true);
    private final NumberSetting weapon = number("Weapon Slot",
            "The hotbar slot (1 to 9) of what to fight with; 0 takes what you hold when you start.", 0, 0, 9, 1);
    private final NumberSetting bossWait = number("Longest Boss Wait",
            "Seconds to wait at a boss' spot for it to come back before leaving that quest.", 180, 30, 600, 10);
    private final ModeSetting travelMode = mode("Travel Mode",
            "How it gets from place to place. The AOTV modes need an Aspect of the End or Void on your hotbar.",
            new String[]{TravelMode.WALK, TravelMode.DIRECT, TravelMode.GROUND, TravelMode.AERIAL}, 2);
    private final NumberSetting manaReserve = number("Mana Reserve", "Mana a teleport must leave behind; below it you walk.",
            0, 0, 2000, 10).visibleWhen(() -> TravelMode.teleports(travelMode.getSelected()));
    private final NumberSetting giveUp = number("Give Up After",
            "Stop trying to get somewhere after this many seconds without getting any nearer.", 20, 10, 60, 1);
    private final BooleanSetting showStats = bool("Show Stats", "Show what it is doing in a box on screen.", true);

    private List<FactionQuest> quests = List.of();
    private FactionQuest.Side side;
    private int ticks;
    private int weaponSlot;
    private int kills;
    private int claimed;
    private int deaths;
    /** The tick since which the boss was not hit, and the next one to try to get to it; -1 for none. */
    private int outOfReachSince;
    private int retryAt;
    /** The boss was seen dying; false when it only went away. */
    private boolean sawDying;
    private final BossTally tally = new BossTally();
    private final Map<String, Long> backAt = new HashMap<>();
    private final Set<String> skipped = new HashSet<>();
    /** Quests that were done when the board was last visited: seen to, claimed or not. */
    private final Set<String> seenTo = new HashSet<>();

    private FactionQuest boss;
    private Entity target;
    private Engage engage;
    private FarWalk walk;

    private List<AABB> icons = List.of();
    private int icon;
    private PathExecutor step;
    private boolean aiming;
    private int clicks;
    /** Ticks the camera was on the icon but the crosshair was not. */
    private int offIcon;
    private int clickedAt;
    private int openedAt;
    private int claimSlot;
    private int claimClicks;
    private int claimedAt;
    private int claimedHere;
    private int lastClaimAt;

    public FactionDailies() {
        super("Faction Dailies", Category.SKILLS,
                "Does your Crimson Isle daily faction quests that ask for a miniboss: walks there, waits for it, kills it, "
                        + "and claims finished quests at your faction's Town Board. The other quests are left to you.",
                State.IDLE);
    }

    private BooleanSetting boss(String name, String note, boolean on) {
        return bool("Fight " + name, "Do quests that ask for " + name + "." + note, on);
    }

    @Override
    public boolean restoresOnLaunch() {
        return false;
    }

    @Override
    protected void onStart() {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || !HypixelUtil.inArea(AREA)) {
            stop("§cYou are not on the Crimson Isle.");
            return;
        }
        if (Actuation.othersInControl(this)) {
            stop("§cStop the running macro first.");
            return;
        }
        weaponSlot = weapon.getInt() > 0 ? weapon.getInt() - 1 : p.getInventory().getSelectedSlot();
        quests = List.of();
        side = null;
        kills = claimed = deaths = ticks = 0;
        tally.clear();
        backAt.clear();
        skipped.clear();
        seenTo.clear();
        boss = null;
        set(State.CHOOSE, "Reading your quests.");
    }

    @Override
    protected void onStop() {
        halt();
        if (state == State.BOARD && ContainerUtil.isOpen()) {
            ContainerUtil.close();
        }
    }

    /** Ends every walk, fight and turn. */
    private void halt() {
        dropTarget();
        if (walk != null) {
            walk.cancel();
            walk = null;
        }
        if (step != null) {
            step.cancel();
            step = null;
        }
        aiming = false;
        RotationManager.cancelAll(this);
    }

    @Override
    public void onTick() {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) {
            return;
        }
        if (!HypixelUtil.inArea(AREA)) {
            stop("§cStopped: you left the Crimson Isle.");
            return;
        }
        stateTicks++;
        if (ticks++ % 20 == 0) {
            readTab();
        }
        switch (state) {
            case CHOOSE -> choose(p);
            case TRAVEL -> travel(p);
            case WAIT -> waitForBoss(p);
            case FIGHT -> fight(p);
            case SETTLE -> {
                if (stateTicks > SETTLE_TICKS || bossDone()) {
                    if (sawDying || bossDone()) {
                        countKill();
                    }
                    set(State.CHOOSE);
                }
            }
            case TO_BOARD -> toBoard();
            case BOARD -> board(p);
            default -> {
            }
        }
    }

    private void readTab() {
        List<String> tab = PlayerListUtil.tabLines();
        List<FactionQuest> now = FactionQuest.parse(tab);
        if (now.isEmpty()) {
            return; // the tab list is rebuilt now and then: what was there still counts
        }
        if (!now.equals(quests)) {
            DebugLog.log("faction-dailies", "quests " + now);
        }
        quests = now;
        FactionQuest.Side s = FactionQuest.Side.of(tab);
        side = s == null ? side : s;
    }

    private boolean bossDone() {
        return boss != null && quests.stream().anyMatch(q -> q.done() && q.name().equals(boss.name()));
    }

    // ------------------------------------------------------------------ what next

    private void choose(LocalPlayer p) {
        if (quests.isEmpty()) {
            if (stateTicks > TAB_TICKS) {
                stop("§cThe tab list shows no faction quests. Turn on its Faction Quests widget.");
            }
            return;
        }
        FactionQuest next = BossPlan.next(quests, this::fights, backAt, p.blockPosition(), Clock.now());
        if (next != null) {
            if (boss == null || !boss.name().equals(next.name())) {
                deaths = 0;
                outOfReachSince = -1;
            }
            boss = next;
            boolean platform = next.stand().equals(FactionQuest.MAGMA_PLATFORM);
            if (platform && TeleportItem.find() == null) {
                skip("getting to it takes an Aspect of the End or Void on your hotbar");
                return;
            }
            set(State.TRAVEL);
            say("On the way to " + next.name() + ".");
            go(p, next.stand(), () -> set(State.WAIT, "Waiting for " + boss.name() + "."),
                    why -> skip("can't get there: " + why));
            return;
        }
        boss = null;
        if (claim.isEnabled() && claimsDue() > 0) {
            if (side == null) {
                finish("§eThe tab list doesn't show which faction you are in (its reputation widget is off), so claim at the "
                        + "Town Board yourself.");
                return;
            }
            set(State.TO_BOARD);
            say("On the way to the " + side.label + " Town Board.");
            go(p, side.board, this::atBoard, why -> finish("§cCan't get to the Town Board: " + why + "."));
            return;
        }
        finish("§aDone.");
    }

    private boolean fights(FactionQuest q) {
        return isOn(q) && !skipped.contains(q.name()) && tally.needsKill(q);
    }

    private boolean isOn(FactionQuest q) {
        BooleanSetting on = bosses.get(q.name());
        return on != null && on.isEnabled();
    }

    /** Quests there may be a reward for at the Town Board. Handing in items there is the claim, so those have none. */
    private long claimsDue() {
        return quests.stream().filter(q -> q.done() ? q.kind() != FactionQuest.Kind.FETCH_OR_FISH && !seenTo.contains(q.name())
                : tally.toClaim(q) && !skipped.contains(q.name())).count();
    }

    private void go(LocalPlayer p, BlockPos to, Runnable there, java.util.function.Consumer<String> fail) {
        boolean gap = PLATFORM.contains(p.position()) || PLATFORM.contains(Vec3.atCenterOf(to));
        walk = FarWalk.start(this, to, 3, () -> {
            walk = null;
            there.run();
        }, why -> {
            walk = null;
            fail.accept(why);
        }).travel(TravelMode.settings(gap ? TravelMode.AERIAL : travelMode.getSelected(), manaReserve.getInt()));
    }

    /** Leaves the current boss to the player for the rest of the run. */
    private void skip(String why) {
        String name = boss.name();
        halt();
        skipped.add(name);
        say("§eLeaving " + name + " to you: " + why + ".");
        set(State.CHOOSE);
    }

    /** What the run did and what is left for the player. */
    private void finish(String msg) {
        StringBuilder out = new StringBuilder(msg).append(" §fMinibosses killed: ").append(kills).append(", quests claimed: ")
                .append(claimed).append('.');
        String left = left(quests.stream().filter(q -> !tally.finished(q)).toList());
        if (!left.isEmpty()) {
            out.append(" §7Left to you: ").append(left).append('.');
        }
        List<String> off = quests.stream().filter(q -> !tally.finished(q) && q.kind() == FactionQuest.Kind.MINIBOSS && !isOn(q))
                .map(FactionQuest::name).toList();
        if (!off.isEmpty()) {
            out.append(" §eSwitched off in the settings: Fight ").append(String.join(", Fight ", off)).append('.');
        }
        List<String> unclaimed = quests.stream().filter(tally::toClaim).map(FactionQuest::name).toList();
        if (!unclaimed.isEmpty()) {
            out.append(" §eKilled, but not claimed: ").append(String.join(", ", unclaimed)).append(". Have a look at the Town Board.");
        }
        stop(out.toString());
    }

    /** The quests still open, with their amounts. */
    static String left(List<FactionQuest> quests) {
        return String.join(", ", quests.stream().filter(q -> !q.done())
                .map(q -> q.name() + (q.amount() > 1 ? " x" + q.amount() : "")).toList());
    }

    /** Ticks the walk; true once it has got nowhere for too long. */
    private boolean walkStuck() {
        if (walk != null) {
            walk.tick();
        }
        return walk != null && walk.idleMs() > giveUp.getDouble() * 1000;
    }

    // ------------------------------------------------------------------ minibosses

    private void travel(LocalPlayer p) {
        Entity near = find(boss);
        if (near != null && p.distanceTo(near) <= SIGHT && p.onGround()) {
            startFight(near);
            return;
        }
        Render3D.waypoint(boss.stand(), boss.name(), 0xFFFF7A00);
        if (walkStuck()) {
            skip("no headway for " + giveUp.getInt() + " s on the way there");
        }
    }

    private void waitForBoss(LocalPlayer p) {
        if (bossDone()) {
            set(State.CHOOSE);
            return;
        }
        Entity found = find(boss);
        if (found != null) {
            startFight(found);
            return;
        }
        if (outOfReachSince >= 0) {
            outOfReachSince++; // only time with the boss in sight counts
        }
        if (p.position().distanceTo(Vec3.atCenterOf(boss.stand())) > BOSS_RANGE) {
            set(State.CHOOSE); // moved off: a death, a push
            return;
        }
        int left = bossWait.getInt() - stateTicks / 20;
        status("Waiting for " + boss.name() + ", " + Math.max(0, left) + " s more.");
        if (left <= 0) {
            skip("it did not come in " + bossWait.getInt() + " s");
        }
    }

    private void startFight(Entity e) {
        halt();
        target = e;
        retryAt = 0;
        set(State.FIGHT, "Fighting " + boss.name() + ".");
        DebugLog.log("faction-dailies", "fighting " + boss.name() + ": " + e.getType().toShortString() + " at "
                + e.blockPosition().toShortString());
    }

    private void fight(LocalPlayer p) {
        if (target.isRemoved() || target instanceof LivingEntity l && l.isDeadOrDying()) {
            // Gone is not dead: the Magma Boss goes under and comes back up. The chat says when one is down.
            sawDying = !target.isRemoved() || target instanceof LivingEntity b && b.isDeadOrDying();
            dropTarget();
            set(sawDying ? State.SETTLE : State.WAIT);
            return;
        }
        if (target.position().distanceTo(Vec3.atCenterOf(boss.stand())) > BOSS_RANGE) {
            dropTarget();
            set(State.CHOOSE);
            return;
        }
        if (p.getInventory().getSelectedSlot() != weaponSlot) {
            InputManager.selectHotbar(weaponSlot);
        }
        Render3D.entityBox(target, 0xFFFF5555, true);
        if (engage == null) {
            if (ticks < retryAt) {
                return;
            }
            engage = new Engage(this, target, Engage.Kind.ATTACK, AIM_SPEED, CLICK_GAP);
        }
        Engage.Status reached = engage.tick(p);
        if (engage.clicked()) {
            outOfReachSince = -1;
        } else if (reached == Engage.Status.UNREACHABLE) {
            engage.cancel();
            engage = null;
            retryAt = ticks + RETRY_TICKS;
            if (outOfReachSince < 0) {
                outOfReachSince = ticks;
            } else if (ticks - outOfReachSince > OUT_OF_REACH_TICKS) {
                skip("it stayed out of reach for " + OUT_OF_REACH_TICKS / 20 + " s");
            }
        }
    }

    private void countKill() {
        kills++;
        tally.killed(boss.name());
        backAt.put(boss.name(), Clock.now() + BossPlan.RESPAWN_MS);
        DebugLog.log("faction-dailies", boss.name() + " is down, kills " + kills);
    }

    /** Whether a chat line says that this boss was killed: "MAGMA BOSS DOWN!". */
    static boolean saysDown(String text, String boss) {
        return text.strip().equalsIgnoreCase(boss + " DOWN!");
    }

    private void dropTarget() {
        target = null;
        if (engage != null) {
            engage.cancel();
            engage = null;
        }
    }

    /**
     * The body of a miniboss near its spot: a mob with its name over it, or as its own name. Name tags hang higher over
     * big mobs, so the body is looked for down to its own height below; of several the biggest. A tag without a digit
     * has no health in it: a sign or an NPC.
     */
    static Entity find(FactionQuest boss) {
        Vec3 at = Vec3.atCenterOf(boss.stand());
        Entity best = null;
        for (ArmorStand tag : EntityScanner.nametags(boss.name())) {
            if (tag.position().distanceTo(at) > BOSS_RANGE + 10 || EntityUtil.displayName(tag).chars().noneMatch(Character::isDigit)) {
                continue;
            }
            for (Entity e : EntityUtil.all()) {
                if (EntityUtil.isMob(e) && under(tag.position(), e.getBoundingBox()) && e.position().distanceTo(at) <= BOSS_RANGE
                        && (best == null || e.getBoundingBox().getSize() > best.getBoundingBox().getSize())) {
                    best = e;
                }
            }
        }
        return best;
    }

    /** Whether a name tag at {@code tag} hangs over (or in) {@code body}. */
    static boolean under(Vec3 tag, AABB body) {
        double side = Math.max(EntityScanner.TAG_HORIZONTAL, body.getXsize() / 2);
        Vec3 c = body.getCenter();
        return Math.abs(tag.x - c.x) <= side && Math.abs(tag.z - c.z) <= side && tag.y >= body.minY
                && tag.y <= body.maxY + EntityScanner.TAG_MAX_ABOVE;
    }

    @Override
    protected void onChat(String text, Component raw, boolean overlay) {
        if (overlay || boss == null) {
            return;
        }
        LocalPlayer p = Minecraft.getInstance().player;
        if (saysDown(text, boss.name()) && p != null && Set.of(State.TRAVEL, State.WAIT, State.FIGHT, State.SETTLE).contains(state)
                && p.position().distanceTo(Vec3.atCenterOf(boss.stand())) <= BOSS_RANGE) {
            halt();
            countKill();
            say(boss.name() + " is down.");
            set(State.CHOOSE);
            return;
        }
        if (!text.strip().startsWith("☠ You ")) {
            return;
        }
        DebugLog.log("faction-dailies", "died at " + boss.name());
        if (++deaths >= MAX_DEATHS) {
            skip("you died " + deaths + " times");
        } else {
            halt();
            set(State.CHOOSE);
        }
    }

    // ------------------------------------------------------------------ the Town Board

    private void toBoard() {
        if (walkStuck()) {
            finish("§cCan't get to the Town Board: no headway for " + giveUp.getInt() + " s.");
        }
    }

    private void atBoard() {
        icons = TownBoard.icons(Minecraft.getInstance().level, side.board, 12);
        if (icons.isEmpty()) {
            finish("§eI can't make out the quest icons on this Town Board, so claim there yourself.");
            return;
        }
        claimedHere = 0;
        nextIcon(0);
        set(State.BOARD, "Claiming at the Town Board.");
    }

    private void nextIcon(int i) {
        icon = i;
        clicks = offIcon = claimClicks = 0;
        clickedAt = openedAt = claimSlot = -1;
        claimedAt = 0;
        aiming = false;
        RotationManager.cancelAll(this);
        if (step != null) {
            step.cancel();
            step = null;
        }
    }

    private void board(LocalPlayer p) {
        long done = claimsDue();
        if (icon >= icons.size() || claimedHere >= done && !ContainerUtil.isOpen()) {
            if (claimedHere > 0 && claimedHere < done && stateTicks - lastClaimAt < SETTLE_TICKS) {
                return; // the tab list is about to say which ones those were
            }
            leaveBoard(claimedHere < done);
            return;
        }
        if (ContainerUtil.isOpen()) {
            if (clickedAt >= 0) { // otherwise not a menu this opened
                menu();
            }
            return;
        }
        if (openedAt >= 0) { // the menu closed: by the claim, or by the player
            if (claimSlot >= 0) {
                countClaim();
            }
            nextIcon(icon + 1);
            return;
        }
        if (clickedAt >= 0) {
            if (stateTicks - clickedAt > OPEN_TICKS) {
                clickedAt = -1;
                if (++clicks >= MAX_CLICKS) {
                    DebugLog.log("faction-dailies", "icon " + icon + " opens nothing");
                    nextIcon(icon + 1);
                }
            }
            return;
        }
        openIcon(p);
    }

    /** Steps in front of the current icon, turns to it and right clicks it. */
    private void openIcon(LocalPlayer p) {
        AABB box = icons.get(icon);
        double reach = Raycast.entityReach() - 0.3;
        Render3D.box(box, 0xFFFF7A00, true);
        Vec3 point = Engage.visiblePoint(p.level(), p.getEyePosition(), box, reach);
        if (step != null && !step.isDone()) {
            return;
        }
        if (point == null) {
            boolean tried = step != null;
            List<BlockPos> spots = Engage.standSpots(p.level(), box, reach - ARRIVE_SLACK, Set.of(), p.blockPosition());
            if (tried || spots.isEmpty()) {
                DebugLog.log("faction-dailies", "icon " + icon + " is out of reach");
                nextIcon(icon + 1);
                return;
            }
            step = PathExecutor.walkTo(this, Goal.oneOf(spots)).arriveTolerance(ARRIVE_SLACK / 2);
            return;
        }
        int hand = MiningCommon.plainHandSlot();
        if (hand >= 0 && p.getInventory().getSelectedSlot() != hand) {
            InputManager.selectHotbar(hand); // a right click must not set off an item's ability
            return;
        }
        if (!aiming) {
            aiming = true;
            RotationManager.lookAt(this, box.getCenter(), RotationManager.PRIORITY_AIM, AIM_SPEED);
        }
        HitResult hit = Raycast.current();
        if (onIcon(hit, box)) {
            InputManager.rightClick(this);
            clickedAt = stateTicks;
        } else if (RotationManager.isOnTarget(1.5f) && ++offIcon > OPEN_TICKS) {
            DebugLog.log("faction-dailies", "icon " + icon + ": the crosshair is on " + Engage.describe(hit));
            nextIcon(icon + 1);
        }
    }

    /** Whether the crosshair is on what hangs at {@code box}, or on the wall right behind it. */
    static boolean onIcon(HitResult hit, AABB box) {
        if (hit == null || hit.getType() == HitResult.Type.MISS) {
            return false;
        }
        AABB around = box.inflate(0.35);
        return hit instanceof EntityHitResult eh ? around.intersects(eh.getEntity().getBoundingBox())
                : around.contains(hit.getLocation());
    }

    /** In a quest's menu: claims its reward when it offers one. */
    private void menu() {
        if (openedAt < 0) {
            openedAt = stateTicks;
            return;
        }
        if (stateTicks - openedAt == FILL_TICKS) {
            logMenu();
        }
        if (stateTicks - openedAt < FILL_TICKS || stateTicks - claimedAt < CLAIM_TICKS) {
            return;
        }
        int slot = ContainerUtil.findSlot(v -> !v.playerInventory() && !v.isEmpty() && TownBoard.claimable(v.name(), v.lore()));
        if (slot >= 0 && claimClicks < MAX_CLICKS) {
            claimSlot = slot;
            claimClicks++;
            claimedAt = stateTicks;
            ContainerUtil.leftClick(slot);
            return;
        }
        if (claimSlot >= 0 && slot < 0) {
            countClaim();
        }
        claimSlot = -1;
        ContainerUtil.close();
    }

    private void countClaim() {
        claimed++;
        claimedHere++;
        lastClaimAt = stateTicks;
        claimSlot = -1;
        DebugLog.log("faction-dailies", "claimed at icon " + icon);
    }

    /** What the board's menus hold is not written down anywhere, so it goes into the log for the next report. */
    private static void logMenu() {
        DebugLog.log("faction-dailies", "menu \"" + ContainerUtil.title() + "\"");
        for (ContainerUtil.SlotView v : ContainerUtil.gridSlots()) {
            if (!v.isEmpty() && !v.name().isBlank()) {
                DebugLog.log("faction-dailies", "  slot " + v.index() + " " + v.name() + " | " + String.join(" / ", v.lore()));
            }
        }
    }

    private void leaveBoard(boolean missing) {
        quests.stream().filter(FactionQuest::done).forEach(q -> seenTo.add(q.name()));
        nextIcon(0);
        if (missing) {
            say("§eThere are more finished quests than the Town Board let me claim. They may be claimed already.");
            skipped.addAll(tally.boardVisited(quests));
        } else {
            tally.allClaimed(quests);
        }
        set(State.CHOOSE);
    }

    /** Minibosses killed and quests claimed on this run (gametest view). */
    public int kills() {
        return kills;
    }

    public int claimed() {
        return claimed;
    }

    @Override
    public HudComponent hudComponent() {
        return MacroHud.of(showStats, "Faction Dailies", () -> List.of(
                new MacroHud.Row("Now", lastMessage),
                new MacroHud.Row("Quests done", quests.stream().filter(FactionQuest::done).count() + "/" + quests.size()),
                new MacroHud.Row("Minibosses", String.valueOf(kills)),
                new MacroHud.Row("Claimed", String.valueOf(claimed)),
                new MacroHud.Row("Time", MacroHud.time(startMs))));
    }
}
