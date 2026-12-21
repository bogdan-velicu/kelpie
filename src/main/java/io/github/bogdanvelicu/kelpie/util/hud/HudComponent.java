package io.github.bogdanvelicu.kelpie.util.hud;

/**
 * A piece of on-screen HUD drawn by a feature module.
 *
 * <p>A module that wants to draw on the HUD returns one of these from
 * {@link io.github.bogdanvelicu.kelpie.module.Module#hudComponent()}. The {@link HudManager} registers it with
 * Minecraft's HUD and calls {@link #render} every frame <em>while the owning module is enabled</em>
 * (modules never have to check their own enabled state here) and {@link #visible()} is true.
 */
@FunctionalInterface
public interface HudComponent {
    /** Draw this frame. Called only while the owning module is enabled and {@link #visible()}. */
    void render(HudCanvas canvas);

    /** Extra per-frame gate on top of the module's enabled state (e.g. "only in a dungeon"). */
    default boolean visible() {
        return true;
    }
}
