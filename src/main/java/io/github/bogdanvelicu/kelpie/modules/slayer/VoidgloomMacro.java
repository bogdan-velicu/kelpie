package io.github.bogdanvelicu.kelpie.modules.slayer;

import io.github.bogdanvelicu.kelpie.util.event.ParticleListener;
import io.github.bogdanvelicu.kelpie.util.event.SoundListener;
import net.minecraft.core.registries.BuiltInRegistries;
import io.github.bogdanvelicu.kelpie.module.Category;
import io.github.bogdanvelicu.kelpie.module.MacroModule;
import io.github.bogdanvelicu.kelpie.modules.common.MacroHud;
import io.github.bogdanvelicu.kelpie.modules.common.SharedSettings;
import io.github.bogdanvelicu.kelpie.modules.common.Weapon;
import io.github.bogdanvelicu.kelpie.modules.common.WeaponChoice;
import io.github.bogdanvelicu.kelpie.setting.BooleanSetting;
import io.github.bogdanvelicu.kelpie.setting.ModeSetting;
import io.github.bogdanvelicu.kelpie.util.client.ChatUtil;
import io.github.bogdanvelicu.kelpie.util.container.ContainerUtil;
import io.github.bogdanvelicu.kelpie.util.input.Actuation;
import io.github.bogdanvelicu.kelpie.util.client.Clock;
import io.github.bogdanvelicu.kelpie.util.client.DebugLog;
import io.github.bogdanvelicu.kelpie.util.client.PingMeter;
import io.github.bogdanvelicu.kelpie.util.event.WorldListener;
import io.github.bogdanvelicu.kelpie.util.feedback.Attempt;
import io.github.bogdanvelicu.kelpie.util.feedback.Attempts;
import io.github.bogdanvelicu.kelpie.util.feedback.Incidents;
import io.github.bogdanvelicu.kelpie.util.game.ItemUtil;
import io.github.bogdanvelicu.kelpie.util.hud.HudComponent;
import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;
import io.github.bogdanvelicu.kelpie.util.hypixel.ManaTracker;
import io.github.bogdanvelicu.kelpie.util.input.InputManager;
import io.github.bogdanvelicu.kelpie.util.input.ScreenPolicy;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationManager;
import io.github.bogdanvelicu.kelpie.util.world.BlockScanner;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

/**
 * Plays Voidgloom Seraph quests: kills Endermen around the place it was started until the player's own boss comes, fights
 * it, and goes on with the quest the game starts next. Without one it calls Maddox and starts it, if that is allowed. After
 * a death it stops.
 */
public class VoidgloomMacro extends MacroModule<VoidgloomMacro.State> {
    public enum State { IDLE, CALL, FARM, FIGHT, NEXT }

    private static final String AREA = "The End";
    private static final String ZONE = "Void Sepulture";
    /** The next quest starts in the same moment as the last one ends; waited for this long (ticks). */
    private static final int NEXT_LIMIT = 200;
    private static final int CALL_AFTER = 80;
    /** Away from the End this long (ticks), the player was moved. */
    private static final int AWAY = 100;
    /** The boss out of sight this long (ticks) without a word in chat: it is said, and the farming goes on. */
    private static final int LOST = 600;
    /** Another try to find the boss is worth a word after this long (ticks). */
    private static final int UNSEEN = 200;
    /** Further (blocks) from the start than this, the player was moved off. */
    private static final double LEFT = EndermanFarm.RADIUS + 40;
    /** For this long (ticks): a death moves the player before the chat tells of it. */
    private static final int MOVED = 60;
    /** With less health than this it does not walk to a better place first. */
    private static final double WALK_HEALTH = 0.5;

    private final BooleanSetting startQuests = bool("Start Quests",
            "Without a running quest, call Maddox and start one. Sends /call slayer for you and spends the coins the quest costs. "
                    + "Needs a phone in your inventory with Maddox as a contact.", true);
    private final ModeSetting tierToStart = mode("Quest Tier", "The tier of the quests it starts.", new String[]{"I", "II", "III", "IV"}, 3);
    private final BooleanSetting allowTeleporting = shared(SharedSettings.ALLOW_TELEPORTING);

    private final SlayerQuest quest = new SlayerQuest();
    private final SpawnWatch spawn = new SpawnWatch();
    /** From this far (blocks) off the fight still moves there, as the boss comes along. */
    private static final double STILL_NEAR = 16;
    /** The walk to the place for the fight, or null; {@link #place} stays. */
    private Approach approach;
    private Vec3 place;
    /** The quest's progress as last written to the log. */
    private String shown = "";
    private Hands hands;
    private Attacker attacker;
    private EndermanFarm farm;
    private BossFight fight;
    private MaddoxCall call;
    private Attempt attempt;
    /** Slot held when it was started: the weapon when there is no katana. */
    private int held;
    private List<String> hotbar = List.of();
    private Set<Integer> bossesBefore = Set.of();
    private Set<Integer> bossesSeen = Set.of();
    private int away;
    private int moved;
    private boolean unseenSaid;

    private int done;
    private int deaths;
    private int xp;
    private long bossAt;
    private long bossTime;

    /** What is heard and seen where a mob died, for the debug log: whether anything tells of the boss before chat does. */
    private final SpawnSigns signs = new SpawnSigns();
    /** Looks at ordinary kills for comparison, this often a quest. */
    private static final int COMPARED = 3;
    private int compared;

    public VoidgloomMacro() {
        super("Voidgloom Macro", Category.SKILLS,
                "Untested on Hypixel. Plays Voidgloom Seraph quests in the Void Sepulture: farms Endermen until your boss "
                        + "spawns, kills it, and goes on with the next quest. Stand where you want to fight. Without a quest it calls Maddox and starts one.",
                State.IDLE);
        SoundListener.register((id, x, y, z, volume, pitch) -> sign(() -> String.format(java.util.Locale.ROOT, "sound %s %.1f", id, pitch), x, y, z));
        ParticleListener.register((type, x, y, z, count) -> sign(() -> "particle " + BuiltInRegistries.PARTICLE_TYPE.getKey(type).getPath(), x, y, z));
        WorldListener.onChange(() -> {
            if (isEnabled() && state != State.IDLE) {
                stop("§cVoidgloom Macro: the world changed, so it stopped.");
            }
        });
    }

    @Override
    protected void onStart() {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) {
            setEnabled(false);
            return;
        }
        quest.begin(HypixelUtil.sidebarLines());
        if (!HypixelUtil.inArea(AREA) || !HypixelUtil.inZone(ZONE)) {
            stop("§cVoidgloom Macro: start it in the Void Sepulture, where you want to fight.");
            return;
        }
        if (!quest.running() && (!startQuests.isEnabled() || SlayerQuest.another(HypixelUtil.sidebarLines()))) {
            stop(startQuests.isEnabled() ? "§cVoidgloom Macro: finish or cancel your other slayer quest first."
                    : "§cVoidgloom Macro: start a Voidgloom Seraph quest first.");
            return;
        }
        done = 0;
        deaths = 0;
        xp = 0;
        bossTime = 0;
        away = 0;
        moved = 0;
        held = p.getInventory().getSelectedSlot();
        hotbar = List.of();
        hands = new Hands(this, VoidgloomMacro::log);
        attacker = new BowAndBlade(this, hands::loadout, VoidgloomMacro::log);
        loadout(p);
        int melee = hands.loadout().melee();
        if (Weapon.of(melee, p.getInventory().getItem(melee)) == null) {
            stop(WeaponChoice.NONE);
            return;
        }
        farm = new EndermanFarm(this, name(p), p.blockPosition(), spawn);
        spawn.reset();
        signs.clear();
        compared = 0;
        leavePlace();
        log("starts with tier " + quest.tier() + ", " + attacker.describe());
        if (!quest.running()) {
            call();
        } else if (quest.bossUp()) {
            begin(p);
        } else {
            set(State.FARM, "Killing Endermen.");
        }
    }

    @Override
    protected void onStop() {
        endFight(Attempt.Outcome.ABANDONED, "switched off");
        leavePlace();
        if (farm != null) {
            farm.pause();
            farm = null;
        }
        InputManager.releaseAll(this);
        RotationManager.cancelAll(this);
        BlockScanner.closeAll(this);
    }

    /** For finding the player's own boss only: it is compared, never written anywhere. */
    private static String name(LocalPlayer p) {
        return p.getGameProfile().name();
    }

    private void loadout(LocalPlayer p) {
        List<Loadout.Item> items = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            ItemStack s = p.getInventory().getItem(i);
            String id = s.isEmpty() ? "" : ItemUtil.skyblockId(s);
            ids.add(s.isEmpty() ? "" : id + "/" + ItemUtil.name(s));
            if (!s.isEmpty()) {
                items.add(new Loadout.Item(i, id == null ? "" : id, HypixelUtil.strip(ItemUtil.name(s)),
                        ItemUtil.lore(s).stream().map(HypixelUtil::strip).toList()));
            }
        }
        if (ids.equals(hotbar)) {
            return;
        }
        hotbar = ids;
        Loadout l = Loadout.read(items, held);
        hands.loadout(l);
        log("hotbar: bow " + (l.bow() + 1) + ", melee " + (l.melee() + 1) + (l.katana() ? " (katana)" : "") + ", soulcry "
                + l.soulcry() + ", wand " + l.wand() + ", instant heal " + l.burst() + ", orb " + l.orb());
    }

    @Override
    public void onChat(String text, Component raw, boolean overlay) {
        if (overlay || !isEnabled() || state == State.IDLE) {
            return;
        }
        if (hands != null) {
            String word = hands.chat(text, Clock.now());
            if (word != null) {
                say("Voidgloom Macro: " + word);
            }
        }
        LocalPlayer p = Minecraft.getInstance().player;
        SlayerQuest.Event e = quest.chat(text);
        if (e != SlayerQuest.Event.NONE) {
            log("quest: " + e);
            if (e != SlayerQuest.Event.MINIBOSS && e != SlayerQuest.Event.BOSS) {
                spawn.reset();
            }
        }
        switch (e) {
            case MINIBOSS -> farm.miniboss(Clock.now());
            case BOSS -> {
                if (p != null && fight == null) {
                    begin(p);
                }
            }
            case COMPLETE -> {
                done++;
                xp += SlayerText.xp(quest.tier());
                bossTime += fight == null ? 0 : Clock.now() - bossAt;
                endFight(Attempt.Outcome.OK, "");
                set(State.NEXT, "Boss killed; waiting for the next quest.");
            }
            case FAILED -> failed();
            case CANCELLED -> stop("§eVoidgloom Macro: the quest was cancelled, so it stopped.");
            default -> {
            }
        }
    }

    private void failed() {
        String cause = fight == null ? "no fight was going on" : fight.dangers();
        deaths++;
        if (attempt != null) {
            Incidents.report("voidgloom-failed", cause, attempt);
        }
        log("quest failed: " + cause);
        endFight(Attempt.Outcome.FAILED, cause);
        stop("§cVoidgloom Macro: the quest failed (" + cause + "). Start a new one to go on. Quests done: " + done + ".");
    }

    private void begin(LocalPlayer p) {
        List<Vec3> kills = farm.spawnPlaces(Clock.now());
        farm.pause();
        if (approach == null) {
            RotationManager.cancelAll(this);
            goToPlace(p);
        }
        log("before the boss: " + signs.near(kills, Clock.now()));
        log("the boss was " + (spawn.due(Clock.now()) ? "expected" : "not expected: " + quest.progress()));
        attempt = Attempts.begin(getName(), "boss", "tier " + SlayerText.roman(quest.tier()));
        compared = 0;
        fight = new BossFight(this, name(p), quest.tier(), bossesBefore, hands, attacker, attempt, farm, kills, place);
        bossAt = Clock.now();
        unseenSaid = false;
        set(State.FIGHT, "The boss spawned.");
    }

    private void sign(java.util.function.Supplier<String> what, double x, double y, double z) {
        if (state == State.FARM) {
            signs.add(what.get(), new Vec3(x, y, z), Clock.now());
        }
    }

    private void goToPlace(LocalPlayer p) {
        place = farm.arena(p);
        approach = new Approach(this, p, place);
    }

    private void leavePlace() {
        if (approach != null) {
            approach.end();
            approach = null;
        }
        place = null;
    }

    private void endFight(Attempt.Outcome outcome, String cause) {
        if (fight != null) {
            leavePlace();
            fight.end();
            fight = null;
        }
        if (attempt != null) {
            if (!attempt.ended()) {
                attempt.end(outcome, cause);
            }
            attempt = null;
        }
    }

    @Override
    public void onTick() {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || state == State.IDLE) {
            return;
        }
        stateTicks++;
        PingMeter.tick();
        quest.sidebar(HypixelUtil.sidebarLines());
        if (!quest.progress().equals(shown)) {
            shown = quest.progress();
            log("quest: " + shown);
        }
        spawn.sidebar(quest.done(), quest.goal(), quest.tier(), Clock.now());
        away = HypixelUtil.inArea(AREA) ? 0 : away + 1;
        moved = p.blockPosition().distSqr(farm.home()) > LEFT * LEFT ? moved + 1 : 0;
        if (moved > 0 && moved <= MOVED && away <= AWAY) { // after a death chat says so a moment later
            stopWalking(p);
            if (fight != null) {
                fight.rest();
            } else {
                farm.pause();
            }
            return;
        }
        if (away > AWAY || moved > MOVED) {
            stop("§cVoidgloom Macro: you are far from where it started, so it stopped.");
            return;
        }
        if (state == State.CALL) { // its menus are worked through while they are open
            calling();
            return;
        }
        if (ScreenPolicy.paused() || Actuation.othersInControl(this)) {
            stopWalking(p);
            if (fight != null) {
                fight.see(p);
                fight.rest();
            } else {
                farm.pause();
                RotationManager.cancelAll(this);
            }
            status(ScreenPolicy.paused() ? "Paused while a menu is open." : "Waiting for another module.");
            return;
        }
        if (stateTicks % 20 == 0) {
            loadout(p);
        }
        switch (state) {
            case FARM -> farm(p);
            case FIGHT -> fight(p);
            case NEXT -> next();
            default -> {
            }
        }
    }

    private void farm(LocalPlayer p) {
        if (stateTicks % 40 == 0) { // one look behind: the player's own may be there a moment before the chat says so
            bossesBefore = bossesSeen;
            bossesSeen = new HashSet<>(BossFight.bosses(p));
        }
        long now = Clock.now();
        if (compared < COMPARED && stateTicks % 100 == 0 && !farm.spawnPlaces(now).isEmpty()) { // to tell what only the boss brings
            compared++;
            log("without a boss: " + signs.near(farm.spawnPlaces(now), now));
        }
        double health = p.getHealth() / Math.max(1, p.getMaxHealth());
        Fight.Kit kit = hands.kit(p.position(), now, 0);
        Brain.Use use = health < Brain.MEND && kit.wand() ? Brain.Use.WAND : health < Brain.BURST && kit.burst() ? Brain.Use.BURST
                : Brain.Use.NONE;
        boolean armed = hands.tick(p.position(), attacker.slot(Brain.Weapon.DAMAGE), use, null, null, now);
        if (signs.coming(farm.spawnPlaces(now), now) && spawn.told(now)) {
            log("the game tells of a boss coming; quest " + quest.progress());
        }
        if (spawn.due(now)) { // it comes any moment, wherever the last mob died, and then to the player
            if (approach == null) {
                farm.pause();
                goToPlace(p);
            }
            approach.tick(p);
            status("The boss is about to come: at an open place.");
            return;
        }
        if (approach != null) {
            log("no boss came: goes on farming");
            leavePlace();
        }
        String problem = farm.tick(p, armed);
        if (problem != null) {
            stop("§cVoidgloom Macro stopped. " + problem);
            return;
        }
        status(farm.status());
    }

    /** The walk to the place ends here; the fight goes on toward it unless that is far. */
    private void stopWalking(LocalPlayer p) {
        if (approach == null) {
            return;
        }
        boolean near = approach.off(p) <= STILL_NEAR;
        approach.end();
        approach = null;
        if (fight != null && !near) {
            place = Arena.choose(p.level(), p.blockPosition(), List.of(), at -> at.distanceTo(p.position()), List.of(), List.of());
            fight.home(place);
        }
    }

    private void fight(LocalPlayer p) {
        if (approach != null) {
            boolean hurt = p.getHealth() < WALK_HEALTH * p.getMaxHealth();
            // With the boss there it is shot at on the way: it follows, and the fight moves to the place by itself.
            boolean there = fight.reader().found() && approach.off(p) <= STILL_NEAR;
            if (!hurt && !there && approach.tick(p)) {
                fight.see(p);
                status("To an open place for the fight.");
                return;
            }
            stopWalking(p);
        }
        fight.tick(p, Clock.now());
        FightReader r = fight.reader();
        if (r.found() || stateTicks < UNSEEN) {
            status(fight.status());
        } else if (!unseenSaid) {
            unseenSaid = true;
            say("§eVoidgloom Macro: your boss spawned, but it can't tell which one is yours. It hits none until it can.");
        }
        if (stateTicks % 100 == 0) {
            log(String.format(Locale.ROOT, "%d s: health %.0f%%, mana %d, Vitality %d/%d; %s", stateTicks / 20,
                    100 * p.getHealth() / Math.max(1, p.getMaxHealth()), ManaTracker.mana(), ManaTracker.vitality(), ManaTracker.maxVitality(), fight.dangers()));
        }
        if (stateTicks > LOST && r.gone(Math.max(stateTicks, 1)) > LOST) {
            log("the boss is gone without a word");
            endFight(Attempt.Outcome.TIMEOUT, "boss out of sight");
            set(State.FARM, "Your boss is gone; killing Endermen.");
        }
    }

    /** What comes next in the fight, and when. */
    private static String next(int tier, double health) {
        Phases.Next n = Phases.next(tier, health);
        return n == null ? "" : ", " + (n.kind() == Phases.Kind.LASER ? "lasers" : "hit phase") + " at " + SlayerText.health(tier, n.at());
    }

    private void next() {
        if (quest.running()) {
            set(State.FARM, "Next quest.");
        } else if (startQuests.isEnabled() && stateTicks > CALL_AFTER) {
            call();
        } else if (stateTicks > NEXT_LIMIT) {
            stop("§eVoidgloom Macro: the boss is dead and no new quest started, so it stopped. Quests done: " + done + ".");
        }
    }

    /** Calls Maddox for a quest of the tier that was done last, or the one chosen. */
    private void call() {
        int tier = quest.tier() > 0 ? quest.tier() : tierToStart.getIndex() + 1;
        call = new MaddoxCall(tier, new Random());
        log("calls Maddox for a tier " + tier + " quest");
        set(State.CALL, call.status());
    }

    private void calling() {
        if (quest.running()) {
            if (ContainerUtil.titleMatches(MaddoxCall::ours)) {
                ContainerUtil.close();
            }
            set(State.FARM, "Quest started.");
            return;
        }
        if (Actuation.othersInControl(this)) {
            status("Waiting for another module.");
            return;
        }
        MaddoxCall.Menu menu = !ContainerUtil.isOpen() ? null : new MaddoxCall.Menu(ContainerUtil.containerId(), ContainerUtil.title(),
                ContainerUtil.gridSlots().stream().filter(v -> !v.isEmpty()).map(v -> new MaddoxCall.Item(v.index(), HypixelUtil.strip(v.name()).trim(),
                        v.lore().stream().map(l -> HypixelUtil.strip(l).trim()).filter(l -> !l.isEmpty()).reduce("", (a, b) -> b))).toList());
        String problem = call.tick(menu, ChatUtil::command, slot -> {
            log("in \"" + menu.title() + "\" clicks " + ContainerUtil.name(slot));
            ContainerUtil.leftClick(slot);
        });
        if (problem != null) {
            if (menu != null) {
                log("menu \"" + menu.title() + "\": " + menu.items());
            }
            stop("§eVoidgloom Macro: no quest started, so it stopped. " + problem + " Quests done: " + done + ".");
            return;
        }
        status(call.status());
    }

    private static void log(String line) {
        DebugLog.log("voidgloom", line);
    }

    /** Quests done since the start (gametest view). */
    public int done() {
        return done;
    }

    @Override
    public HudComponent hudComponent() {
        return MacroHud.of(null, "Voidgloom Macro", () -> {
            List<MacroHud.Row> rows = new ArrayList<>();
            String tier = "Tier " + SlayerText.roman(quest.tier());
            if (state == State.IDLE) {
                return List.of(new MacroHud.Row("Status", lastMessage));
            }
            rows.add(new MacroHud.Row("Quest", quest.progress().isEmpty() ? tier : tier + ", " + quest.progress()));
            int left = fight != null ? -1 : spawn.killsLeft();
            if (left >= 0) {
                rows.add(new MacroHud.Row("Boss in", left == 0 ? "a moment" : "about " + left + (left == 1 ? " kill" : " kills")));
            }
            if (fight != null) {
                FightReader r = fight.reader();
                rows.add(new MacroHud.Row("Boss", switch (r.phase()) {
                    case NONE -> "looking for it";
                    case SHIELD -> "hit phase, " + r.hits() + " hits left";
                    case DAMAGE -> SlayerText.health(quest.tier(), r.health()) + " health" + next(quest.tier(), r.health());
                    case LASER -> String.format(Locale.ROOT, "lasers, %.0f%% health", r.health() * 100);
                }));
            }
            if (ManaTracker.vitality() >= 0) {
                rows.add(new MacroHud.Row("Vitality", ManaTracker.vitality() + " of " + ManaTracker.maxVitality()));
            }
            rows.add(new MacroHud.Row("Bosses", done + " killed" + (done == 0 ? "" : ", " + bossTime / done / 1000 + " s each")));
            rows.add(new MacroHud.Row("Endermen", String.valueOf(farm == null ? 0 : farm.kills())));
            rows.add(new MacroHud.Row("Deaths", String.valueOf(deaths)));
            rows.add(new MacroHud.Row("Slayer XP", String.format(Locale.ROOT, "%,d (%s/h)", xp, MacroHud.perHour(xp, startMs))));
            rows.add(new MacroHud.Row("Time", MacroHud.time(startMs)));
            rows.add(new MacroHud.Row("Status", lastMessage));
            return rows;
        });
    }
}
