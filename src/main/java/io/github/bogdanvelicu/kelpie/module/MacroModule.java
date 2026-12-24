package io.github.bogdanvelicu.kelpie.module;

import io.github.bogdanvelicu.kelpie.util.client.Clock;
import io.github.bogdanvelicu.kelpie.util.client.ChatUtil;
import io.github.bogdanvelicu.kelpie.util.client.DebugLog;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Base for state-machine macros. It holds the state, how long the macro has been in it, when the run started and
 * the last status line (shown on the macro's HUD), and it owns the enable/disable lifecycle: implement
 * {@link #onStart()} and {@link #onStop()} instead of {@code onEnable}/{@code onDisable}.
 *
 * <p>{@link #stateTicks} is reset by {@link #set} but not advanced automatically: increment it in {@code onTick}
 * where the macro's tick actually runs (usually after its early-return guards).
 *
 * @param <S> the macro's state enum
 */
public abstract class MacroModule<S extends Enum<S>> extends Module {
    private final S idle;
    private final String logSource;

    protected S state;
    /** Ticks spent in the current state; reset by {@link #set}. */
    protected int stateTicks;
    /** When the current run started ({@code Clock.now()}). */
    protected long startMs;
    /** Status line for the HUD; set by {@link #say}, {@link #set} and {@link #status}. */
    protected String lastMessage = "";

    protected MacroModule(String name, Category category, String description, S idle) {
        super(name, category, description);
        this.idle = idle;
        this.state = idle;
        this.logSource = name.toLowerCase(Locale.ROOT).replace(' ', '-');
    }

    public S state() {
        return state;
    }

    public String lastMessage() {
        return lastMessage;
    }

    /** Switch to {@code s}, resetting {@link #stateTicks}. */
    protected void set(S s) {
        state = s;
        stateTicks = 0;
    }

    /** Switch to {@code s} and show {@code msg} as the status (null keeps the current one). */
    protected void set(S s, String msg) {
        set(s);
        status(msg);
    }

    /** Show {@code msg} as the status without sending it to chat (null is ignored). */
    protected void status(String msg) {
        if (msg != null) {
            lastMessage = msg;
        }
    }

    /** Show {@code msg} as the status, send it to chat and to the debug log. */
    protected void say(String msg) {
        lastMessage = msg;
        ChatUtil.sendPrefixed(msg);
        DebugLog.log(logSource, msg);
    }

    /** {@link #say} {@code msg} and disable the macro. */
    protected void stop(String msg) {
        say(msg);
        setEnabled(false);
    }

    @Override
    public boolean hasControl() {
        return isEnabled();
    }

    /** Called when the macro is enabled, after the run state is reset. May disable the macro. */
    protected void onStart() {
    }

    /** Called when the macro is disabled; the state returns to idle afterwards. */
    protected void onStop() {
    }

    private static final List<Runnable> STARTED = new CopyOnWriteArrayList<>();

    /** Runs {@code r} whenever a macro has started (and not stopped again right away). */
    public static void onAnyStart(Runnable r) {
        STARTED.add(r);
    }

    @Override
    protected final void onEnable() {
        startMs = Clock.now();
        lastMessage = "";
        set(idle);
        onStart();
        if (isEnabled()) {
            STARTED.forEach(Runnable::run);
        }
    }

    @Override
    protected final void onDisable() {
        onStop();
        set(idle);
    }
}
