package io.github.bogdanvelicu.kelpie.util.client;


import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * Chat helpers. {@link #send}/{@link #sendPrefixed} are local (never sent to the server);
 * {@link #command} sends a slash command as the player, and is only used for commands the player
 * asked for (typed into a setting, or needed by a macro they switched on, such as a warp).
 */
public final class ChatUtil {
    public static final String PREFIX = "§b[Kelpie] §r";
    /** {@link #PREFIX} as it reads once colour codes are stripped. */
    public static final String PLAIN_PREFIX = "[Kelpie] ";

    private ChatUtil() {
    }

    /** Append a client-only chat message (visible to the player, not sent anywhere). */
    public static void send(String message) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        // 26.4: Player#displayClientMessage was removed; sendSystemMessage adds to client chat.
        mc.player.sendSystemMessage(Component.literal(message));
    }

    /** Send with the mod's prefix. */
    public static void sendPrefixed(String message) {
        send(PREFIX + message);
    }

    /** Sends {@code command} (without the leading slash) to the server as the player. */
    public static void command(String command) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() == null || command == null || command.isBlank()) {
            return;
        }
        mc.getConnection().sendCommand(command.startsWith("/") ? command.substring(1) : command);
    }
}
