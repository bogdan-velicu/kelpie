package io.github.bogdanvelicu.kelpie.util.input;

import io.github.bogdanvelicu.kelpie.util.container.ContainerUtil;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * A queued, tick-driven script of input actions — container clicks, key holds, clicks, hotbar swaps and
 * waits — owned by a module. Build it fluently, then {@link #start()}:
 *
 * <pre>{@code
 * InputSequence.of(this)
 *         .waitForContainer(t -> t.contains("Forge"), 40)
 *         .clickSlot(13, 0, ContainerInput.PICKUP)
 *         .waitTicks(4)
 *         .shiftClickSlotWhere(s -> ItemUtil.name(s).contains("Refined"))
 *         .closeContainer()
 *         .onDone(() -> state = State.IDLE)
 *         .onFail(reason -> ChatUtil.sendPrefixed("Forge: " + reason))
 *         .start();
 * }</pre>
 *
 * <h2>Timing</h2>
 * Steps run at the start of each client tick ({@link InputManager#preTick()}). After every <i>action</i>
 * step (click, hold, hotbar, close) the sequence pauses {@link #actionGap(int)} ticks (default 1, i.e. at
 * most one action per tick, so a GUI never receives a burst). {@code run}/{@code wait*} steps add no gap.
 * All delays are fixed and configurable; nothing is randomised.
 *
 * <h2>Safety</h2>
 * The sequence is cancelled when its owner module is disabled, on world change, or via {@link #cancel}.
 * Container clicks are bound to one container: the first slot click (or a {@link #waitForContainer}
 * step) locks the container id, and a click that finds a <i>different</i> container fails the sequence
 * ("container changed") instead of clicking into the wrong GUI.
 */
public final class InputSequence {
    /** Life-cycle state. */
    public enum Status { PENDING, RUNNING, DONE, FAILED, CANCELLED }

    private enum StepResult { NEXT, NEXT_NO_GAP, STAY }

    @FunctionalInterface
    private interface Step {
        StepResult run(InputSequence seq);
    }

    private final Object owner;
    private final List<Step> steps = new ArrayList<>();
    private int index;
    private int gap = 1;
    private int sleep;
    private int stepTicks;
    private int lockedContainer = -1;
    private Status status = Status.PENDING;
    private String failure;
    private Runnable onDone;
    private Consumer<String> onFail;

    private InputSequence(Object owner) {
        this.owner = owner;
    }

    /** A new, empty sequence owned by {@code owner} (normally {@code this} module). */
    public static InputSequence of(Object owner) {
        return new InputSequence(owner);
    }

    public Object owner() {
        return owner;
    }

    public Status status() {
        return status;
    }

    /** Why the sequence failed or was cancelled, else {@code null}. */
    public String failure() {
        return failure;
    }

    public boolean isRunning() {
        return status == Status.PENDING || status == Status.RUNNING;
    }

    public boolean isFinished() {
        return !isRunning();
    }

    // --- configuration -------------------------------------------------------------------------

    /** Ticks to pause after each action step (default 1; 0 lets several actions share a tick). */
    public InputSequence actionGap(int ticks) {
        this.gap = Math.max(0, ticks);
        return this;
    }

    public InputSequence onDone(Runnable r) {
        this.onDone = r;
        return this;
    }

    /** Called once if the sequence fails or is cancelled, with the reason. */
    public InputSequence onFail(Consumer<String> c) {
        this.onFail = c;
        return this;
    }

    // --- steps ---------------------------------------------------------------------------------

    /** Run arbitrary client-thread code (no gap). */
    public InputSequence run(Runnable r) {
        steps.add(s -> {
            r.run();
            return StepResult.NEXT_NO_GAP;
        });
        return this;
    }

    /** Pause for {@code ticks} client ticks. */
    public InputSequence waitTicks(int ticks) {
        int n = Math.max(0, ticks);
        steps.add(s -> s.stepTicks >= n ? StepResult.NEXT_NO_GAP : StepResult.STAY);
        return this;
    }

    /** Wait until {@code condition} is true; fail after {@code timeoutTicks} ({@code <= 0} = never). */
    public InputSequence waitUntil(BooleanSupplier condition, int timeoutTicks) {
        steps.add(s -> {
            if (condition.getAsBoolean()) {
                return StepResult.NEXT_NO_GAP;
            }
            if (timeoutTicks > 0 && s.stepTicks >= timeoutTicks) {
                s.fail("timed out waiting for a condition");
            }
            return StepResult.STAY;
        });
        return this;
    }

    /**
     * Wait for a container whose §-stripped title matches; locks the click target to it. Fails after
     * {@code timeoutTicks} ({@code <= 0} = never).
     */
    public InputSequence waitForContainer(Predicate<String> title, int timeoutTicks) {
        steps.add(s -> {
            if (ContainerUtil.isOpen() && title.test(ContainerUtil.title())) {
                s.lockedContainer = ContainerUtil.containerId();
                return StepResult.NEXT_NO_GAP;
            }
            if (timeoutTicks > 0 && s.stepTicks >= timeoutTicks) {
                s.fail("container did not open");
            }
            return StepResult.STAY;
        });
        return this;
    }

    /** Hold a key for {@code ticks} ticks (the sequence does not wait for it; add {@link #waitTicks}). */
    public InputSequence hold(InputKey key, int ticks) {
        steps.add(s -> {
            InputManager.hold(s.owner, key, ticks);
            return StepResult.NEXT;
        });
        return this;
    }

    public InputSequence release(InputKey key) {
        steps.add(s -> {
            InputManager.release(s.owner, key);
            return StepResult.NEXT_NO_GAP;
        });
        return this;
    }

    public InputSequence leftClick() {
        steps.add(s -> {
            InputManager.leftClick(s.owner);
            return StepResult.NEXT;
        });
        return this;
    }

    public InputSequence rightClick() {
        steps.add(s -> {
            InputManager.rightClick(s.owner);
            return StepResult.NEXT;
        });
        return this;
    }

    public InputSequence selectHotbar(int slot) {
        steps.add(s -> {
            InputManager.selectHotbar(slot);
            return StepResult.NEXT;
        });
        return this;
    }

    /** Raw container click ({@code button}: 0 left, 1 right, 2 middle, or the hotbar index for SWAP). */
    public InputSequence clickSlot(int slot, int button, ContainerInput input) {
        steps.add(s -> s.doClick(slot, button, input));
        return this;
    }

    public InputSequence leftClickSlot(int slot) {
        return clickSlot(slot, 0, ContainerInput.PICKUP);
    }

    public InputSequence rightClickSlot(int slot) {
        return clickSlot(slot, 1, ContainerInput.PICKUP);
    }

    public InputSequence shiftClickSlot(int slot) {
        return clickSlot(slot, 0, ContainerInput.QUICK_MOVE);
    }

    public InputSequence middleClickSlot(int slot) {
        return clickSlot(slot, 2, ContainerInput.CLONE);
    }

    /** Swap container slot {@code slot} with hotbar index {@code hotbar} (0-8). */
    public InputSequence swapSlot(int slot, int hotbar) {
        return clickSlot(slot, hotbar, ContainerInput.SWAP);
    }

    /**
     * Click the first slot (GUI grid first, then the player inventory) whose item matches, resolved when
     * the step runs. Fails if nothing matches.
     */
    public InputSequence clickSlotWhere(Predicate<ItemStack> item, int button, ContainerInput input) {
        steps.add(s -> {
            int slot = ContainerUtil.find(item);
            if (slot < 0) {
                slot = ContainerUtil.findAll(item);
            }
            if (slot < 0) {
                s.fail("no slot matched");
                return StepResult.STAY;
            }
            return s.doClick(slot, button, input);
        });
        return this;
    }

    public InputSequence leftClickSlotWhere(Predicate<ItemStack> item) {
        return clickSlotWhere(item, 0, ContainerInput.PICKUP);
    }

    public InputSequence shiftClickSlotWhere(Predicate<ItemStack> item) {
        return clickSlotWhere(item, 0, ContainerInput.QUICK_MOVE);
    }

    /** Close the open container (sends the close packet). No-op if none is open. */
    public InputSequence closeContainer() {
        steps.add(s -> {
            ContainerUtil.close();
            s.lockedContainer = -1;
            return StepResult.NEXT;
        });
        return this;
    }

    // --- control -------------------------------------------------------------------------------

    /** Queue the sequence; its first step runs at the start of the next client tick. */
    public InputSequence start() {
        if (status == Status.PENDING) {
            status = Status.RUNNING;
            InputManager.start(this);
        }
        return this;
    }

    /**
     * Stop the sequence; {@link #onFail} is called with the reason. Keys it holds stay owned by the
     * sequence's owner (release them with {@link InputManager#releaseAll(Object)} if needed).
     */
    public void cancel(String reason) {
        if (isRunning()) {
            status = Status.CANCELLED;
            failure = reason;
            if (onFail != null) {
                onFail.accept(reason);
            }
        }
    }

    public void cancel() {
        cancel("cancelled");
    }

    // --- engine --------------------------------------------------------------------------------

    void tick() {
        if (status != Status.RUNNING) {
            return;
        }
        if (sleep > 0) {
            sleep--;
            return;
        }
        // Run as many steps as allowed this tick; stop at a STAY or an action gap.
        int guard = 0;
        while (status == Status.RUNNING && index < steps.size() && guard++ < 256) {
            StepResult r = steps.get(index).run(this);
            if (status != Status.RUNNING) {
                return;
            }
            if (r == StepResult.STAY) {
                stepTicks++;
                return;
            }
            index++;
            stepTicks = 0;
            if (r == StepResult.NEXT && gap > 0) {
                sleep = gap - 1;
                if (index >= steps.size()) {
                    break;
                }
                return;
            }
        }
        if (status == Status.RUNNING && index >= steps.size()) {
            status = Status.DONE;
            if (onDone != null) {
                onDone.run();
            }
        }
    }

    private StepResult doClick(int slot, int button, ContainerInput input) {
        int id = ContainerUtil.containerId();
        if (id < 0) {
            fail("no container open");
            return StepResult.STAY;
        }
        if (lockedContainer >= 0 && id != lockedContainer) {
            fail("container changed");
            return StepResult.STAY;
        }
        if (slot < 0 || slot >= ContainerUtil.size()) {
            fail("slot " + slot + " out of range");
            return StepResult.STAY;
        }
        lockedContainer = id;
        ContainerUtil.click(slot, button, input);
        return StepResult.NEXT;
    }

    private void fail(String reason) {
        if (isRunning()) {
            status = Status.FAILED;
            failure = reason;
            if (onFail != null) {
                onFail.accept(reason);
            }
        }
    }
}
