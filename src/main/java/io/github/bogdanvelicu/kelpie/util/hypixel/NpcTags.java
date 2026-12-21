package io.github.bogdanvelicu.kelpie.util.hypixel;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Tells the names of NPCs from everything else that floats in the air on SkyBlock (mobs, pets, minions, damage,
 * holograms, players). An NPC's name has a "CLICK" line right under it, or a villager or player-model NPC below it.
 */
public final class NpcTags {
    /** A line of floating text. */
    public record Line(String text, Vec3 pos) {
    }

    public enum BodyKind { NPC_PLAYER, VILLAGER, REAL_PLAYER, OTHER }

    /** Something alive that a name can belong to. */
    public record Body(BodyKind kind, Vec3 pos) {
    }

    /** An NPC and where its feet are ({@code body} false: no body found, the position is the name's). */
    public record Found(String name, Vec3 pos, boolean body) {
    }

    /** Most blocks sideways between the lines of one name, and between a name and its body. */
    static final double SIDEWAYS = 0.8;
    /** Most blocks between a name and the "CLICK" line under it. */
    static final double CLICK_BELOW = 0.7;
    /** A name's height over its body's feet; its armor stand may stand lower than the text it shows. */
    static final double NAME_MIN = -1.2;
    static final double NAME_MAX = 3.5;
    /** The longest NPC names have 32 letters. */
    static final int MAX_LENGTH = 40;
    /**
     * "[Lv25]", health and other icons (those of the resource pack are private-use characters), "12/20", "03:27",
     * "Coins 25", percentages, sentences.
     */
    private static final Pattern NOT_A_NAME = Pattern.compile(
            "[\\[\\]❤✧✯☠%:!?\\p{Co}]|\\d/\\d|\\d{3,}|(?:^|\\s)[+x-]?\\d[\\d.,]*[kKmM]?(?:\\s|$)");
    private static final Pattern NOT_A_WORD = Pattern.compile("[^A-Za-z0-9_]+");
    /** The tab list's line for a player: the SkyBlock level, perhaps a rank, the name. */
    private static final Pattern PLAYER_LINE = Pattern.compile(
            "^\\s*\\[\\d{1,4}\\]\\s+(?:\\[[^\\]]*\\]\\s+)?([A-Za-z0-9_]{2,16})(?![A-Za-z0-9_])");

    private NpcTags() {
    }

    /** Lines under NPC names that are no names ("CLICK", "RIGHT CLICK", quest markers). */
    public static boolean isHint(String text) {
        String u = text.toUpperCase(Locale.ROOT);
        return isClick(text) || u.equals("NEW") || u.equals("NEW UPDATE") || u.equals("!") || u.equals("?");
    }

    private static boolean isClick(String text) {
        return text.toUpperCase(Locale.ROOT).contains("CLICK");
    }

    /** Whether {@code text} could be an NPC's name; {@code players}: the names of the real players around, lowercase. */
    public static boolean isName(String text, Set<String> players) {
        if (text.length() > MAX_LENGTH || isHint(text) || NOT_A_NAME.matcher(text).find()
                || text.chars().filter(Character::isLetter).count() < 2) {
            return false;
        }
        for (String word : NOT_A_WORD.split(text)) {
            if (word.length() >= 3 && players.contains(word.toLowerCase(Locale.ROOT))) {
                return false; // a player's name, or something of theirs
            }
        }
        return true;
    }

    /** The player a line of the tab list is about ("[441] Name"), or "". */
    static String playerIn(String tabLine) {
        Matcher m = PLAYER_LINE.matcher(tabLine);
        return m.find() ? m.group(1) : "";
    }

    /** The NPCs among the floating {@code lines}, with the {@code bodies} around. */
    public static List<Found> npcs(List<Line> lines, List<Body> bodies, Collection<String> players) {
        Set<String> real = players.stream().map(p -> p.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        List<Line> names = lines.stream().filter(l -> isName(l.text(), real)).toList();
        List<Line> clicks = lines.stream().filter(l -> isClick(l.text())).toList();
        List<Found> out = new ArrayList<>();
        for (Line name : names) {
            Body body = bodyOf(name, bodies);
            boolean npc = clicks.stream().anyMatch(c -> firstAbove(c, names) == name)
                    || body != null && (body.kind() == BodyKind.NPC_PLAYER || body.kind() == BodyKind.VILLAGER)
                    && names.stream().noneMatch(l -> l != name && l.pos().y < name.pos().y && bodyOf(l, bodies) == body);
            if (npc) {
                out.add(new Found(name.text(), body == null ? name.pos() : body.pos(), body != null));
            }
        }
        return out;
    }

    /** The name right over a "CLICK" line, or null. */
    private static Line firstAbove(Line click, List<Line> names) {
        Line best = null;
        for (Line n : names) {
            double up = n.pos().y - click.pos().y;
            if (up > 0 && up <= CLICK_BELOW && sideways(n.pos(), click.pos()) <= SIDEWAYS
                    && (best == null || n.pos().y < best.pos().y)) {
                best = n;
            }
        }
        return best;
    }

    private static Body bodyOf(Line name, List<Body> bodies) {
        Body best = null;
        for (Body b : bodies) {
            double up = name.pos().y - b.pos().y;
            if (b.kind() != BodyKind.REAL_PLAYER && up >= NAME_MIN && up <= NAME_MAX && sideways(name.pos(), b.pos()) <= SIDEWAYS
                    && (best == null || b.pos().distanceToSqr(name.pos()) < best.pos().distanceToSqr(name.pos()))) {
                best = b;
            }
        }
        return best;
    }

    private static double sideways(Vec3 a, Vec3 b) {
        return Math.hypot(a.x - b.x, a.z - b.z);
    }
}
