package io.github.bogdanvelicu.kelpie.util.hud;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.joml.Matrix3x2fStack;

/**
 * The drawing surface handed to a {@link HudComponent} each frame.
 *
 * <p>This is the Kelpie <b>HUD adapter</b>: it wraps Minecraft's per-frame HUD drawing
 * surface ({@link GuiGraphicsExtractor}, the 26.x "render-state" API) behind a small, stable set
 * of primitives, so feature modules never touch version-specific Mojang classes. All coordinates
 * are in GUI pixels (post-scale); the origin is the top-left of the screen.
 *
 * <p>Colors are packed <b>ARGB</b> ints (e.g. {@code 0xFFFFFFFF} = opaque white). As a
 * convenience, if a color is passed with a zero alpha byte it is treated as fully opaque — this
 * avoids the common "invisible text" mistake where {@code 0xRRGGBB} renders with alpha 0.
 */
public final class HudCanvas {
    private final GuiGraphicsExtractor g;
    private final Font font;

    public HudCanvas(GuiGraphicsExtractor g, Font font) {
        this.g = g;
        this.font = font;
    }

    /** Screen width in GUI pixels. */
    public int width() {
        return g.guiWidth();
    }

    /** Screen height in GUI pixels. */
    public int height() {
        return g.guiHeight();
    }

    /** Pixel width of {@code text} in the default font. */
    public int textWidth(String text) {
        return font.width(text);
    }

    /** Height of one line of text in the default font (vanilla: 9). */
    public int lineHeight() {
        return font.lineHeight;
    }

    /** Draws left-aligned text with a drop shadow. */
    public void text(String text, int x, int y, int argb) {
        g.text(font, text, x, y, opaque(argb), true);
    }

    /** Draws left-aligned text without a drop shadow. */
    public void textNoShadow(String text, int x, int y, int argb) {
        g.text(font, text, x, y, opaque(argb), false);
    }

    /** Draws text horizontally centered on {@code centerX}, with a drop shadow. */
    public void centeredText(String text, int centerX, int y, int argb) {
        g.centeredText(font, text, centerX, y, opaque(argb));
    }

    /**
     * Draws left-aligned text with a drop shadow, scaled about its top-left anchor {@code (x, y)}.
     * {@code scale == 1} is identical to {@link #text}; larger grows right/down from the anchor.
     * Use for configurable "title size" settings. Pixel sizes ({@link #textWidth}/{@link #lineHeight})
     * are unscaled — multiply by {@code scale} if you need the on-screen size.
     */
    public void scaledText(String text, int x, int y, int argb, float scale) {
        if (scale == 1.0f) {
            text(text, x, y, argb);
            return;
        }
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate((float) x, (float) y);
        pose.scale(scale, scale);
        g.text(font, text, 0, 0, opaque(argb), true);
        pose.popMatrix();
    }

    /** Draws text centered on {@code centerX}, with a drop shadow, scaled about {@code (centerX, y)}. */
    public void scaledCenteredText(String text, int centerX, int y, int argb, float scale) {
        if (scale == 1.0f) {
            centeredText(text, centerX, y, argb);
            return;
        }
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate((float) centerX, (float) y);
        pose.scale(scale, scale);
        g.centeredText(font, text, 0, 0, opaque(argb));
        pose.popMatrix();
    }

    /** Fills a rectangle (x, y, width, height) with a solid ARGB color. */
    public void rect(int x, int y, int width, int height, int argb) {
        g.fill(x, y, x + width, y + height, argb);
    }

    /** Draws an item stack's icon (16×16 GUI pixels) and its count/durability at {@code (x, y)}. */
    public void item(net.minecraft.world.item.ItemStack stack, int x, int y) {
        if (stack != null && !stack.isEmpty()) {
            g.item(stack, x, y);
            g.itemDecorations(font, stack, x, y); // stack count + durability bar, as in vanilla slots
        }
    }

    /**
     * Draws a living entity's model (as in the vanilla inventory screen) fitted in the box
     * {@code (x0, y0)–(x1, y1)}, {@code size} pixels per block, body turned to {@code bodyYaw} degrees
     * (180 = facing the viewer). Uses {@code GuiGraphicsExtractor.entity}, present on both versions.
     */
    public void entity(net.minecraft.world.entity.LivingEntity living, int x0, int y0, int x1, int y1,
                       int size, float bodyYaw) {
        if (living == null) {
            return;
        }
        var dispatcher = net.minecraft.client.Minecraft.getInstance().getEntityRenderDispatcher();
        net.minecraft.client.renderer.entity.EntityRenderer<? super net.minecraft.world.entity.LivingEntity, ?> renderer =
                dispatcher.getRenderer(living);
        net.minecraft.client.renderer.entity.state.EntityRenderState state = renderer.createRenderState(living, 1.0f);
        state.shadowPieces.clear();
        state.outlineColor = 0;
        if (state instanceof net.minecraft.client.renderer.entity.state.LivingEntityRenderState l) {
            l.bodyRot = bodyYaw;
            l.yRot = 0f;
            l.xRot = 0f;
            l.boundingBoxWidth /= l.scale;
            l.boundingBoxHeight /= l.scale;
            l.scale = 1.0f;
        }
        org.joml.Quaternionf rotation = new org.joml.Quaternionf().rotateZ((float) Math.PI);
        org.joml.Quaternionf cameraRotation = new org.joml.Quaternionf();
        org.joml.Vector3f translation = new org.joml.Vector3f(0f, state.boundingBoxHeight / 2.0f + 0.0625f, 0f);
        g.entity(state, size, translation, rotation, cameraRotation, x0, y0, x1, y1);
    }

    /** Draws a 1-pixel rectangle outline. */
    public void outline(int x, int y, int width, int height, int argb) {
        rect(x, y, width, 1, argb);
        rect(x, y + height - 1, width, 1, argb);
        rect(x, y + 1, 1, height - 2, argb);
        rect(x + width - 1, y + 1, 1, height - 2, argb);
    }

    // ── Additive helpers for the themed ClickGUI (gui/). Pure combinations of fill / gradient /
    // scissor / pose calls that exist identically on every targeted version. ──

    /**
     * Like {@link #scaledText}, with explicit control over the drop shadow (light themes look
     * better without it).
     */
    public void scaledText(String text, int x, int y, int argb, float scale, boolean shadow) {
        if (scale == 1.0f) {
            g.text(font, text, x, y, opaque(argb), shadow);
            return;
        }
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate((float) x, (float) y);
        pose.scale(scale, scale);
        g.text(font, text, 0, 0, opaque(argb), shadow);
        pose.popMatrix();
    }

    /** Fills a rectangle with a vertical gradient from {@code topArgb} to {@code bottomArgb}. */
    public void gradient(int x, int y, int width, int height, int topArgb, int bottomArgb) {
        if (width > 0 && height > 0) {
            g.fillGradient(x, y, x + width, y + height, topArgb, bottomArgb);
        }
    }

    /**
     * Fills a rounded rectangle. Corners are rasterised one scanline at a time (a quarter circle of
     * {@code radius} pixels), so the cost is {@code 2 * radius + 1} fills. {@code roundTop} /
     * {@code roundBottom} choose which pair of corners is rounded (e.g. a panel header only rounds
     * its top).
     */
    public void roundedRect(int x, int y, int width, int height, int radius, int argb,
                            boolean roundTop, boolean roundBottom) {
        if (width <= 0 || height <= 0) {
            return;
        }
        int r = Math.max(0, Math.min(radius, Math.min(width, height) / 2));
        if (r == 0 || (!roundTop && !roundBottom)) {
            rect(x, y, width, height, argb);
            return;
        }
        int top = roundTop ? r : 0;
        int bottom = roundBottom ? r : 0;
        for (int i = 0; i < top; i++) {
            int in = cornerInset(r, i);
            rect(x + in, y + i, width - 2 * in, 1, argb);
        }
        for (int i = 0; i < bottom; i++) {
            int in = cornerInset(r, i);
            rect(x + in, y + height - 1 - i, width - 2 * in, 1, argb);
        }
        rect(x, y + top, width, height - top - bottom, argb);
    }

    /** {@link #roundedRect(int, int, int, int, int, int, boolean, boolean)} with all four corners rounded. */
    public void roundedRect(int x, int y, int width, int height, int radius, int argb) {
        roundedRect(x, y, width, height, radius, argb, true, true);
    }

    /** Draws a 1-pixel outline that follows a {@link #roundedRect} of the same geometry. */
    public void roundedOutline(int x, int y, int width, int height, int radius, int argb) {
        int r = Math.max(0, Math.min(radius, Math.min(width, height) / 2));
        if (r <= 1) {
            outline(x, y, width, height, argb);
            return;
        }
        int o0 = cornerInset(r, 0);
        rect(x + o0, y, width - 2 * o0, 1, argb);
        rect(x + o0, y + height - 1, width - 2 * o0, 1, argb);
        for (int i = 1; i < r; i++) {
            int outer = cornerInset(r, i);
            int inner = 1 + cornerInset(r - 1, i - 1);
            int span = Math.max(1, inner - outer);
            rect(x + outer, y + i, span, 1, argb);
            rect(x + width - outer - span, y + i, span, 1, argb);
            rect(x + outer, y + height - 1 - i, span, 1, argb);
            rect(x + width - outer - span, y + height - 1 - i, span, 1, argb);
        }
        rect(x, y + r, 1, height - 2 * r, argb);
        rect(x + width - 1, y + r, 1, height - 2 * r, argb);
    }

    /** Horizontal inset of scanline {@code row} (0 = outermost) of a quarter circle of radius {@code r}. */
    private static int cornerInset(int r, int row) {
        if (r <= 0 || row >= r) {
            return 0;
        }
        double dy = r - row - 0.5;
        return (int) Math.round(r - Math.sqrt(Math.max(0.0, (double) r * r - dy * dy)));
    }

    /**
     * Restricts drawing to the rectangle until the matching {@link #popClip()}. Nested clips
     * intersect (the extractor keeps a scissor stack).
     */
    public void pushClip(int x, int y, int width, int height) {
        g.enableScissor(x, y, x + Math.max(0, width), y + Math.max(0, height));
    }

    /** Ends the innermost {@link #pushClip}. */
    public void popClip() {
        g.disableScissor();
    }

    /** Pushes a translate-then-scale transform (about the origin) for everything drawn until {@link #popTransform()}. */
    public void pushTransform(float translateX, float translateY, float scale) {
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(translateX, translateY);
        if (scale != 1.0f) {
            pose.scale(scale, scale);
        }
    }

    /** Ends the innermost {@link #pushTransform}. */
    public void popTransform() {
        g.pose().popMatrix();
    }

    /**
     * Asks the renderer to blur everything drawn in earlier strata (the world behind a screen),
     * using the player's vanilla "Menu Background Blur" strength. Call at most once per frame.
     */
    public void blurBehind() {
        g.blurBeforeThisStratum();
    }

    private static int opaque(int argb) {
        return (argb & 0xFF000000) == 0 ? argb | 0xFF000000 : argb;
    }
}
