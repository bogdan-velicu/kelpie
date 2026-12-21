package io.github.bogdanvelicu.kelpie.util.hud;

import io.github.bogdanvelicu.kelpie.module.Module;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

import java.util.function.BooleanSupplier;

/**
 * Registers {@link HudComponent}s with Minecraft's HUD. This is the one place in the mod that
 * touches Fabric's {@code HudElementRegistry} / {@code HudElement} and Mojang's drawing surface,
 * so the version differences between Minecraft releases are isolated here.
 *
 * <p><b>Multi-version note:</b> the {@code HudElement} interface differs across the targeted
 * versions — on 26.4 its method is {@code extractRenderState(GuiGraphicsExtractor)} (and it extends
 * {@code Updatable}), while on 26.2 it is {@code extractRenderState(GuiGraphicsExtractor,
 * DeltaTracker)}. The anonymous element below declares <em>all</em> of those methods; on each
 * version the one the interface requires is the real override and the others are harmless, unused
 * overloads. This keeps the adapter a single shared source file with no per-version branching.
 *
 * <p>Register during client init (elements are added to the HUD layer stack once, at startup).
 */
public final class HudManager {
    private HudManager() {
    }

    /** Registers every enabled-gated HUD component declared by the given modules. */
    public static void registerAll(Iterable<Module> modules) {
        for (Module module : modules) {
            HudComponent component = module.hudComponent();
            if (component != null) {
                register(Module.slug(module.getName()), module::isEnabled, component);
            }
        }
    }

    /**
     * Registers one HUD component under {@code kelpie:<id>}. It renders each frame only while
     * {@code enabled} returns true and {@link HudComponent#visible()} is true, and only in-world.
     */
    public static void register(String id, BooleanSupplier enabled, HudComponent component) {
        Identifier identifier = Identifier.fromNamespaceAndPath("kelpie", id);

        HudElement element = new HudElement() {
            // Minecraft 26.4: HudElement#extractRenderState(GuiGraphicsExtractor).
            public void extractRenderState(GuiGraphicsExtractor extractor) {
                draw(extractor, enabled, component);
            }

            // Minecraft 26.2: HudElement#extractRenderState(GuiGraphicsExtractor, DeltaTracker).
            public void extractRenderState(GuiGraphicsExtractor extractor, DeltaTracker deltaTracker) {
                draw(extractor, enabled, component);
            }

            // 26.4 HudElement extends Updatable; no-op is fine (and unused on 26.2).
            public void update(DeltaTracker deltaTracker) {
            }
        };

        HudElementRegistry.addLast(identifier, element);
    }

    /**
     * Registers a bare per-frame callback on the HUD layer. Unlike {@link #register}, this draws
     * nothing itself — it just gives world-space renderers (see {@code util.render.Render3D}) a
     * reliable "every frame" tick to re-submit their shapes, since this MC era has no
     * {@code WorldRenderEvents}. Note: the HUD layer is skipped while the HUD is hidden (F1), so the
     * callback pauses then too.
     */
    public static void registerFrameCallback(String id, Runnable perFrame) {
        Identifier identifier = Identifier.fromNamespaceAndPath("kelpie", id);

        HudElement element = new HudElement() {
            // Minecraft 26.4: single-arg extractRenderState.
            public void extractRenderState(GuiGraphicsExtractor extractor) {
                perFrame.run();
            }

            // Minecraft 26.2: two-arg extractRenderState.
            public void extractRenderState(GuiGraphicsExtractor extractor, DeltaTracker deltaTracker) {
                perFrame.run();
            }

            public void update(DeltaTracker deltaTracker) {
            }
        };

        HudElementRegistry.addLast(identifier, element);
    }

    private static void draw(GuiGraphicsExtractor extractor, BooleanSupplier enabled, HudComponent component) {
        if (!enabled.getAsBoolean() || !component.visible()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return;
        }
        component.render(new HudCanvas(extractor, mc.font));
    }
}
