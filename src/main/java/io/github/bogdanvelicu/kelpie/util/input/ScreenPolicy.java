package io.github.bogdanvelicu.kelpie.util.input;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;

/**
 * Which open screens macros keep running behind.
 *
 * <p>Behind the chat and the mod's own screens (ClickGUI, editors) macros carry on: the server never learns those are
 * open, and to it the player is just playing. Behind anything else (the inventory, a chest or NPC menu, the pause
 * menu, options) they pause, the camera too: the server knows the inventory and menus are open (26.2 even reports opening the
 * player's own inventory), and walking or mining with one open is what an inventory-move check looks for. Menus a
 * macro opens itself are worked through container clicks, which need no keys.
 */
public final class ScreenPolicy {
    private ScreenPolicy() {
    }

    /** Whether macros keep running with {@code screen} open ({@code null}: no screen); never while {@link Actuation#held}. */
    public static boolean macrosRun(Screen screen) {
        if (Actuation.held()) {
            return false;
        }
        if (screen == null || screen instanceof ChatScreen) {
            return true;
        }
        return !(screen instanceof AbstractContainerScreen<?>) && screen.getClass().getName().startsWith("io.github.bogdanvelicu.kelpie.");
    }

    /** Whether macros keep running with the screen open now. */
    public static boolean macrosRun() {
        return macrosRun(Minecraft.getInstance().gui.screen());
    }

    /** Whether a screen is open that macros run behind (vanilla's own input handling is off, ours is on). */
    public static boolean behindScreen() {
        Screen s = Minecraft.getInstance().gui.screen();
        return s != null && macrosRun(s);
    }

    /** Whether macros are paused by the open screen. */
    public static boolean paused() {
        return !macrosRun();
    }
}
