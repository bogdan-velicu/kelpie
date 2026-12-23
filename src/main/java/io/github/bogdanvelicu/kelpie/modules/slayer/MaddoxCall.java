package io.github.bogdanvelicu.kelpie.modules.slayer;

import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * Starts a Voidgloom Seraph quest over the phone, as a player does: calls Maddox, waits for the answer, and clicks through
 * the menus "Slayer", "Voidgloom Seraph" and "Confirm". Goes by the names and the last lines of the items, never by where they are.
 */
final class MaddoxCall {
    /** Needs a phone in the inventory with Maddox among its contacts. */
    static final String COMMAND = "call slayer";
    /** It rang for three seconds in a recorded call; after this long (ticks) without a menu it is tried again. */
    static final int NO_ANSWER = 240;
    static final int CALLS = 3;
    /** Ticks a menu may take to show its items, and until a click that changed nothing is made again. */
    private static final int LOADS = 60;
    private static final int AGAIN = 40;
    /** Ticks from seeing a menu to the click. */
    private static final int LEAST = 6;
    private static final int MOST = 14;
    private static final int CLICKS = 8;

    /** @param last the last line of its description that is not empty, without colours */
    record Item(int slot, String name, String last) {
    }

    record Menu(int id, String title, List<Item> items) {
    }

    /** What to do in a menu: a slot to click, or why it goes no further; -1 and null while there is nothing to do. */
    record Step(int slot, String problem) {
        private static final Step NONE = new Step(-1, null);
    }

    private final int tier;
    private final Random random;
    private int calls;
    private int clicks;
    private int quiet = NO_ANSWER;
    private String seen = "";
    private int open;
    private int wait;
    /** The quest was clicked: only then is "Confirm" about it. */
    private boolean chosen;

    MaddoxCall(int tier, Random random) {
        this.tier = tier;
        this.random = random;
    }

    String status() {
        return seen.isEmpty() ? "Calling Maddox." : "Starting a tier " + SlayerText.roman(tier) + " quest.";
    }

    /** Whether {@code title} is one of the menus of the call. */
    static boolean ours(String title) {
        return title.equals("Slayer") || title.equals(SlayerText.BOSS) || title.equals("Confirm");
    }

    /**
     * One tick.
     *
     * @param menu the open menu, or null
     * @return why it cannot be done, or null
     */
    String tick(Menu menu, Consumer<String> command, IntConsumer click) {
        quiet++;
        if (menu == null) {
            seen = "";
            if (quiet < NO_ANSWER) {
                return null;
            }
            if (calls >= CALLS) {
                return "Maddox did not start a quest. It takes a phone in your inventory with Maddox as a contact.";
            }
            calls++;
            quiet = 0;
            chosen = false;
            command.accept(COMMAND);
            return null;
        }
        if (!ours(menu.title)) {
            return null; // the player's own
        }
        String key = menu.id + menu.title;
        if (!key.equals(seen)) {
            seen = key;
            open = 0;
            wait = LEAST + random.nextInt(MOST - LEAST + 1);
        }
        open++;
        if (--wait > 0) {
            return null;
        }
        Step step = step(menu, tier, chosen);
        if (step.problem != null) {
            return step.problem;
        }
        if (step.slot < 0) {
            return open > LOADS ? "The menu \"" + menu.title + "\" has nothing to start the quest with." : null;
        }
        if (++clicks > CLICKS) {
            return "The menu \"" + menu.title + "\" does not answer.";
        }
        chosen |= menu.title.equals(SlayerText.BOSS);
        quiet = 0;
        wait = AGAIN;
        click.accept(step.slot);
        return null;
    }

    static Step step(Menu menu, int tier, boolean chosen) {
        return switch (menu.title) {
            case "Slayer" -> {
                Item boss = named(menu, SlayerText.BOSS, false);
                if (boss != null) {
                    yield boss.last.equals("Click to view boss!") ? new Step(boss.slot, null) : no(boss);
                }
                // After a boss without the next quest starting by itself, its experience is claimed first.
                yield menu.items.stream().filter(i -> (i.name + " " + i.last).toLowerCase(Locale.ROOT).contains("claim")).findFirst()
                        .map(i -> new Step(i.slot, null)).orElse(Step.NONE);
            }
            case SlayerText.BOSS -> {
                Item quest = named(menu, SlayerText.BOSS + " " + SlayerText.roman(tier), true);
                yield quest == null ? Step.NONE : quest.last.equals("Click to slay!") ? new Step(quest.slot, null) : no(quest);
            }
            case "Confirm" -> {
                Item yes = named(menu, "Confirm", true);
                yield yes == null || !chosen ? Step.NONE : new Step(yes.slot, null);
            }
            default -> Step.NONE;
        };
    }

    private static Step no(Item i) {
        return i.last.isEmpty() ? Step.NONE : new Step(-1, "Maddox says about " + i.name + ": " + i.last);
    }

    /** By the end of the name, as a sign may be in front of it, or the whole. */
    private static Item named(Menu menu, String name, boolean whole) {
        return menu.items.stream().filter(i -> whole ? i.name.equals(name) : i.name.endsWith(name)).findFirst().orElse(null);
    }
}
