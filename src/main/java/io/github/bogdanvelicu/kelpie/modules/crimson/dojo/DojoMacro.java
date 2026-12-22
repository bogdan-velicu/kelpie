package io.github.bogdanvelicu.kelpie.modules.crimson.dojo;

import io.github.bogdanvelicu.kelpie.module.Category;
import io.github.bogdanvelicu.kelpie.module.MacroModule;
import io.github.bogdanvelicu.kelpie.modules.common.MacroHud;
import io.github.bogdanvelicu.kelpie.setting.BooleanSetting;
import io.github.bogdanvelicu.kelpie.setting.NumberSetting;
import io.github.bogdanvelicu.kelpie.util.client.DebugLog;
import io.github.bogdanvelicu.kelpie.util.client.NetworkStats;
import io.github.bogdanvelicu.kelpie.util.event.WorldListener;
import io.github.bogdanvelicu.kelpie.util.hud.HudComponent;
import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;
import io.github.bogdanvelicu.kelpie.util.input.InputManager;
import io.github.bogdanvelicu.kelpie.util.input.ScreenPolicy;
import io.github.bogdanvelicu.kelpie.util.path.PathExecutor;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationManager;
import io.github.bogdanvelicu.kelpie.util.world.BlockScanner;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Plays the tests of the Crimson Isle Dojo. The player starts one; from the sidebar the macro sees which it is, plays it
 * until the sidebar or the chat says it is over, and then lets go of everything and waits for the next.
 */
public class DojoMacro extends MacroModule<DojoMacro.State> {
    public enum State { IDLE, WAIT, SETTLE, PLAY }

    /** The player lands on the arena shortly after the sidebar shows the test: where they stand then is its middle. */
    private static final int SETTLE_TICKS = 10;
    /** Not standing still by then (ticks), wherever they are is taken. */
    private static final int SETTLE_LIMIT = 60;
    /** Moved this far (blocks) in one tick early in the test, the player was put somewhere else: look for the middle again. */
    private static final double MOVED = 6;
    private static final int MOVED_WITHIN = 100;
    /** The sidebar can miss a line for a moment; without the test for this long (ticks) it is over. */
    private static final int GONE = 40;
    /** The sidebar can go on showing a test that ended; after this long (ticks) it is taken for a new one. */
    private static final int STALE = 200;

    private static final Map<Challenge, Supplier<DojoRun>> RUNS = Map.of(
            Challenge.CONTROL, ControlRun::new,
            Challenge.DISCIPLINE, DisciplineRun::new,
            Challenge.FORCE, ForceRun::new,
            Challenge.MASTERY, MasteryRun::new,
            Challenge.SWIFTNESS, SwiftnessRun::new,
            Challenge.STAMINA, StaminaRun::new,
            Challenge.TENACITY, TenacityRun::new);

    private final Map<Challenge, BooleanSetting> play = new EnumMap<>(Challenge.class);
    private final NumberSetting ping;

    private Challenge challenge;
    private DojoRun run;
    private Arena arena;
    private int points;
    private int gone;
    private Vec3 lastPos;
    /** The test that ended and may still be on the sidebar, with its points and for how long. */
    private Challenge ended;
    private int endedPoints;
    private int endedTicks;

    public DojoMacro() {
        super("Dojo Macro", Category.SKILLS,
                "Plays the test you start in the Crimson Isle Dojo, and stops when it ends. It does not walk to the Dojo or "
                        + "start tests.", State.IDLE);
        play(Challenge.CONTROL, "keeps the crosshair on the wither skeleton");
        play(Challenge.DISCIPLINE, "hits each zombie with the sword that matches its helmet");
        play(Challenge.FORCE, "knocks the zombies off, but not those with a leather helmet");
        play(Challenge.MASTERY, "shoots each wool block as late as it can");
        play(Challenge.SWIFTNESS, "jumps to the lime blocks as they appear");
        play(Challenge.STAMINA, "goes through the holes in the walls");
        play(Challenge.TENACITY, "dodges the fireballs and stays on whole floor");
        ping = number("Ping", "Your ping in milliseconds, for aiming ahead in Control and Mastery. 0 works it out where the game "
                + "knows it, else takes " + Latency.GUESS_MS + ".", 0, 0, 500, 10);
        WorldListener.onChange(() -> {
            if (run != null || state == State.SETTLE) {
                finish("the world changed");
            }
        });
    }

    private void play(Challenge c, String how) {
        play.put(c, bool(c.label(), "Play " + c.label() + ": " + how + ".", true));
    }

    @Override
    protected void onStart() {
        ended = null;
        clear();
        set(State.WAIT, "Start a test in the Dojo.");
    }

    @Override
    protected void onStop() {
        clear();
    }

    private void clear() {
        challenge = null;
        run = null;
        arena = null;
        points = 0;
        gone = 0;
        lastPos = null;
        InputManager.releaseAll(this);
        RotationManager.cancelAll(this);
        BlockScanner.closeAll(this);
    }

    /** Between tests another module may walk the player. */
    @Override
    public boolean hasControl() {
        return isEnabled() && (state == State.PLAY || state == State.SETTLE);
    }

    @Override
    public void onChat(String text, Component raw, boolean overlay) {
        if (!overlay && challenge != null && DojoBoard.ends(text)) {
            finish(DojoBoard.clean(text));
        }
    }

    @Override
    public void onTick() {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) {
            return;
        }
        stateTicks++;
        List<String> sidebar = HypixelUtil.sidebarLines();
        DojoBoard board = DojoBoard.parse(sidebar);
        if (challenge == null) {
            await(board, sidebar);
            return;
        }
        if (board.challenge() != challenge) {
            if (board.challenge() != null || ++gone > GONE) {
                finish("the sidebar no longer shows it");
                return;
            }
        } else {
            gone = 0;
            points = board.points() > 0 ? board.points() : points; // the line can be missing for a moment
        }
        if (ScreenPolicy.paused()) {
            RotationManager.cancelAll(this);
            status("Paused while a menu is open.");
            return;
        }
        Vec3 pos = p.position();
        boolean moved = lastPos != null && pos.distanceTo(lastPos) > MOVED;
        lastPos = pos;
        if (state == State.SETTLE) {
            settle(p);
            return;
        }
        if (moved && arena.ticks < MOVED_WITHIN) {
            DebugLog.log("dojo", "moved to " + p.blockPosition().toShortString() + " early in the test: looks for the middle again");
            InputManager.releaseAll(this);
            RotationManager.cancelAll(this);
            BlockScanner.closeAll(this);
            set(State.SETTLE);
            return;
        }
        arena.player = p;
        arena.ticks++;
        run.tick(arena);
        status(arena.status);
        if (arena.ticks % 100 == 0) {
            DebugLog.log("dojo", challenge.label() + ": " + points + " points after " + arena.ticks / 20 + " s");
        }
    }

    private void await(DojoBoard board, List<String> sidebar) {
        if (ended != null) {
            boolean fresh = board.challenge() != ended || board.points() < endedPoints || ++endedTicks > STALE;
            if (!fresh) {
                return;
            }
            ended = null;
        }
        Challenge c = board.challenge();
        if (c == null) {
            return;
        }
        if (!play.get(c).isEnabled()) {
            status(c.label() + " is switched off in the settings.");
            return;
        }
        challenge = c;
        points = board.points();
        DebugLog.log("dojo", "test begins; sidebar: " + sidebar.stream().map(DojoBoard::clean)
                .filter(l -> l.matches("(?i).*(dojo|challenge|points|time|difficulty).*")).toList());
        set(State.SETTLE, "Getting ready.");
    }

    private void settle(LocalPlayer p) {
        Vec3 v = p.getDeltaMovement();
        boolean stands = p.onGround() && Math.hypot(v.x, v.z) < 0.05;
        if (stateTicks < SETTLE_TICKS || !stands && stateTicks < SETTLE_LIMIT) {
            return;
        }
        int ms = Minecraft.getInstance().hasSingleplayerServer() ? 0
                : Latency.roundTripMs(ping.getInt(), NetworkStats.tabListPing(), NetworkStats.serverListPing());
        arena = new Arena(this, p.position(), ms);
        run = RUNS.get(challenge).get();
        DebugLog.log("dojo", String.format(Locale.ROOT, "plays %s from %.1f %.1f %.1f, ping %d (tab list %d, server list %d), speed %.3f",
                challenge.label(), p.getX(), p.getY(), p.getZ(), ms, NetworkStats.tabListPing(), NetworkStats.serverListPing(),
                PathExecutor.stats(p).speed()));
        set(State.PLAY);
    }

    private void finish(String why) {
        Challenge c = challenge;
        int got = points;
        DebugLog.log("dojo", c.label() + " over (" + why + ") with " + got + " points");
        clear();
        ended = c;
        endedPoints = got;
        endedTicks = 0;
        set(State.WAIT);
        say("Dojo: " + c.label() + " is over: " + score(got) + ".");
    }

    private static String score(int points) {
        return String.format(Locale.ROOT, "%,d points (rank %s)", points, DojoBoard.rank(points));
    }

    @Override
    public HudComponent hudComponent() {
        return MacroHud.of(null, "Dojo Macro", () -> challenge == null ? List.of(new MacroHud.Row("Status", lastMessage))
                : List.of(new MacroHud.Row("Test", challenge.label()), new MacroHud.Row("Points", score(points)),
                new MacroHud.Row("Status", lastMessage)));
    }
}
