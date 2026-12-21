package io.github.bogdanvelicu.kelpie.util.hypixel;


import com.mojang.authlib.GameProfile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.world.scores.PlayerTeam;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/** Reads the player (tab) list of the current server. */
public final class PlayerListUtil {
    private PlayerListUtil() {
    }

    /** All {@link PlayerInfo} entries in the tab list, or an empty list when not connected. */
    public static Collection<PlayerInfo> infos() {
        Minecraft mc = Minecraft.getInstance();
        ClientPacketListener conn = mc.getConnection();
        if (conn == null) {
            return List.of();
        }
        return conn.getOnlinePlayers();
    }

    /** The real account names (IGNs) of every tab-list entry. */
    public static List<String> igns() {
        List<String> names = new ArrayList<>();
        for (PlayerInfo info : infos()) {
            GameProfile profile = info.getProfile();
            if (profile != null && profile.name() != null) {
                names.add(profile.name());
            }
        }
        return names;
    }

    /** Vanilla tab-overlay ordering: tab-list order (desc), then team name, then account name. */
    private static final Comparator<PlayerInfo> TAB_ORDER = Comparator
            .comparingInt((PlayerInfo p) -> -p.getTabListOrder())
            .thenComparing(p -> {
                PlayerTeam team = p.getTeam();
                return team == null ? "" : team.getName();
            })
            .thenComparing(p -> p.getProfile() == null || p.getProfile().name() == null
                    ? "" : p.getProfile().name(), String::compareToIgnoreCase);

    /**
     * The tab list as the player sees it: each entry's display text (formatting stripped, trimmed of
     * trailing whitespace), in on-screen order. Skyblock uses these "fake player" entries for its
     * info widgets (dungeon secrets/crypts/deaths, area, profile, …). Entries without a custom
     * display name fall back to the account name.
     */
    public static List<String> tabLines() {
        List<String> sim = tabOverride;
        if (sim != null) {
            return new ArrayList<>(sim);
        }
        ClientPacketListener conn = Minecraft.getInstance().getConnection();
        List<String> cached = cache;
        if (cached == null || cacheConn != conn) {
            cached = build();
            cache = cached;
            cacheConn = conn;
            HypixelUtil.tabChanged(); // a new connection sends no packet for the lines that went away
        }
        return new ArrayList<>(cached);
    }

    /** The tab lines as last built; null after a tab-list packet ({@link #invalidate}). */
    private static volatile List<String> cache;
    private static volatile ClientPacketListener cacheConn;

    /**
     * The tab list changed (an entry added, removed or renamed, a team changed): {@link #tabLines} rebuilds on its next
     * read. Called from {@code ClientPacketListenerMixin}; also drops the cached {@link HypixelUtil#area}.
     */
    public static void invalidate() {
        cache = null;
        HypixelUtil.tabChanged();
    }

    private static List<String> build() {
        List<PlayerInfo> sorted = new ArrayList<>(infos());
        sorted.sort(TAB_ORDER);
        List<String> lines = new ArrayList<>(sorted.size());
        for (PlayerInfo info : sorted) {
            Component display = info.getTabListDisplayName();
            String text = display != null ? display.getString()
                    : (info.getProfile() == null ? "" : info.getProfile().name());
            text = HypixelUtil.strip(text).stripTrailing();
            if (!text.isBlank()) {
                lines.add(text);
            }
        }
        return List.copyOf(lines);
    }

    private static volatile List<String> tabOverride;

    /** Whether a gametest pretends a tab list ({@link #overrideTabLinesForTest}). */
    static boolean overridden() {
        return tabOverride != null;
    }

    /**
     * Gametest-only seam: {@link #tabLines()} returns {@code lines} until cleared with {@code null}. Never
     * called by the mod itself.
     */
    public static void overrideTabLinesForTest(List<String> lines) {
        tabOverride = lines == null ? null : List.copyOf(lines);
        invalidate();
    }
}
