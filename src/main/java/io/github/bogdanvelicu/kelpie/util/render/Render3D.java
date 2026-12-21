package io.github.bogdanvelicu.kelpie.util.render;

import io.github.bogdanvelicu.kelpie.Kelpie;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.SimpleGizmoCollector;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3fc;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.OptionalDouble;
import java.util.function.Consumer;

/**
 * World-space rendering (ESP boxes, tracers, lines, in-world text) — the adapter
 * every visual/ESP/waypoint module draws through.
 *
 * <p><b>Gizmos.</b> This Minecraft version replaced the old {@code VertexConsumer}/{@code RenderType.lines}
 * debug path and Fabric's {@code WorldRenderEvents} with a GPU backend ({@code com.mojang.renderpearl}), so
 * drawing uses Mojang's public gizmo system ({@code net.minecraft.gizmos.*}) and
 * {@code LevelRenderer.addMainThreadGizmos}: boxes/lines/text with no mixin and no shader code.
 *
 * <p><b>Tick vs. frame.</b> {@code addMainThreadGizmos} queues into Minecraft's
 * <i>temporary</i> gizmo list, which {@code finalizeGizmoCollection} drains and
 * clears <b>every frame</b> — so a submitted shape lives exactly one frame
 * ({@code persistForMillis} is ignored for this path).
 * Modules draw on the client <i>tick</i> (20/s), which is slower than the frame
 * rate, so submitting once per tick would strobe. Instead: modules queue shapes
 * each tick, {@link #snapshotTick()} captures that tick's set, and
 * {@link #submitFrame()} re-submits the captured set <b>every frame</b>, as the world
 * render collects its gizmos ({@code LevelRendererGizmoMixin}). Alpha is always 1.0 because we never call
 * {@code fadeOut()}.
 *
 * <p><b>Per-frame shapes.</b> Shapes that must follow the camera or a moving entity
 * between ticks register a small per-frame emitter instead of a captured gizmo; it is
 * re-evaluated in {@link #submitFrame()}. Tracers start at the crosshair (the camera
 * position pushed slightly along its forward vector, so they stay pinned to the screen
 * centre while turning) and {@link #entityBox} uses the entity's interpolated position
 * (no 20&nbsp;Hz stepping).
 *
 * <p><b>Usage.</b> Call the draw methods from a module's {@code onTick()} (or anything
 * else on the client thread during a tick). Colours are ARGB ints (e.g.
 * {@code 0xFF00FF00}). {@code throughWalls = true} uses the always-on-top pass so the
 * shape shows through terrain (the usual ESP look); {@code false} keeps the depth test
 * so terrain hides it.
 *
 * <p><b>ESP primitives</b> (all with a through-walls option unless noted):
 * {@link #box}, {@link #filledBox}, {@link #blockBox}, {@link #entityBox},
 * {@link #line(Vec3, Vec3, int, boolean)}, {@link #polyline}, {@link #tracer} /
 * {@link #tracerToEntity} (always through walls), {@link #text(String, Vec3, int, float, boolean)},
 * {@link #nametag(Entity, String, int, boolean)}.
 */
// "try": each draw opens a Gizmos.TemporaryCollection purely as a scope (it routes gizmos to our
// collector until closed), so the resource is intentionally not referenced in the try body.
@SuppressWarnings("try")
public final class Render3D {
    /** Modules queue into this during a tick; drained once per tick by {@link #snapshotTick()}. */
    private static final SimpleGizmoCollector COLLECTOR = new SimpleGizmoCollector();

    /** The most recent tick's gizmos, re-submitted every frame until the next tick replaces them. */
    private static volatile List<SimpleGizmoCollector.GizmoInstance> frame = List.of();

    /** Per-frame emitters (tracers, interpolated entity boxes) queued this tick; arg = partial tick. */
    private static final List<Consumer<Float>> DYNAMIC_PENDING = new ArrayList<>();
    private static volatile List<Consumer<Float>> dynamicFrame = List.of();
    private static final SimpleGizmoCollector FRAME_COLLECTOR = new SimpleGizmoCollector();

    /** Default line / tracer / box-fill stroke width in pixels. */
    public static final float LINE_WIDTH = 2.0f;

    private Render3D() {
    }

    // --- boxes -----------------------------------------------------------------------------------

    /** Outline box around an arbitrary world AABB. */
    public static void box(AABB box, int argb, boolean throughWalls) {
        if (box == null || noWorld()) {
            return;
        }
        try (Gizmos.TemporaryCollection t = Gizmos.withCollector(COLLECTOR)) {
            var p = Gizmos.cuboid(box, GizmoStyle.stroke(argb));
            if (throughWalls) {
                p.setAlwaysOnTop();
            }
        }
    }

    /** Outline + translucent fill box around a world AABB. */
    public static void filledBox(AABB box, int strokeArgb, int fillArgb, boolean throughWalls) {
        if (box == null || noWorld()) {
            return;
        }
        try (Gizmos.TemporaryCollection t = Gizmos.withCollector(COLLECTOR)) {
            var p = Gizmos.cuboid(box, GizmoStyle.strokeAndFill(strokeArgb, LINE_WIDTH, fillArgb));
            if (throughWalls) {
                p.setAlwaysOnTop();
            }
        }
    }

    /** Outline + optional fill around a whole block ({@code fillArgb} with alpha 0 = outline only). */
    public static void blockBox(BlockPos pos, int strokeArgb, int fillArgb, boolean throughWalls) {
        if (pos == null) {
            return;
        }
        AABB bb = new AABB(pos);
        if ((fillArgb >>> 24) != 0) {
            filledBox(bb, strokeArgb, fillArgb, throughWalls);
        } else {
            box(bb, strokeArgb, throughWalls);
        }
    }

    /** Outline box around an entity, following its interpolated (per-frame) position. */
    public static void entityBox(Entity e, int argb, boolean throughWalls) {
        entityBox(e, argb, 0, throughWalls);
    }

    /**
     * Outline (plus a translucent fill when {@code fillArgb}'s alpha is non-zero) box around an
     * entity, following its interpolated position every frame.
     */
    public static void entityBox(Entity e, int strokeArgb, int fillArgb, boolean throughWalls) {
        if (e == null || noWorld()) {
            return;
        }
        dynamic(partial -> {
            if (e.isRemoved()) {
                return;
            }
            Vec3 now = e.position();
            Vec3 lerped = e.getPosition(partial);
            AABB bb = e.getBoundingBox().move(lerped.x - now.x, lerped.y - now.y, lerped.z - now.z);
            GizmoStyle style = (fillArgb >>> 24) != 0
                    ? GizmoStyle.strokeAndFill(strokeArgb, LINE_WIDTH, fillArgb)
                    : GizmoStyle.stroke(strokeArgb);
            var p = Gizmos.cuboid(bb, style);
            if (throughWalls) {
                p.setAlwaysOnTop();
            }
        });
    }

    // --- lines -----------------------------------------------------------------------------------

    /** A line between two world points, drawn through walls. */
    public static void line(Vec3 from, Vec3 to, int argb) {
        line(from, to, argb, true);
    }

    /** A line between two world points; {@code throughWalls = false} lets terrain hide it. */
    public static void line(Vec3 from, Vec3 to, int argb, boolean throughWalls) {
        line(from, to, argb, LINE_WIDTH, throughWalls);
    }

    /** A line with an explicit width in pixels. */
    public static void line(Vec3 from, Vec3 to, int argb, float width, boolean throughWalls) {
        if (from == null || to == null || noWorld()) {
            return;
        }
        try (Gizmos.TemporaryCollection t = Gizmos.withCollector(COLLECTOR)) {
            var p = Gizmos.line(from, to, argb, width);
            if (throughWalls) {
                p.setAlwaysOnTop();
            }
        }
    }

    /** Connected line segments through {@code points} (e.g. a path). */
    public static void polyline(List<Vec3> points, int argb, boolean throughWalls) {
        if (points == null || points.size() < 2 || noWorld()) {
            return;
        }
        try (Gizmos.TemporaryCollection t = Gizmos.withCollector(COLLECTOR)) {
            for (int i = 1; i < points.size(); i++) {
                var p = Gizmos.line(points.get(i - 1), points.get(i), argb, LINE_WIDTH);
                if (throughWalls) {
                    p.setAlwaysOnTop();
                }
            }
        }
    }

    /**
     * A tracer from the crosshair (screen centre) to a world point, re-anchored to the camera every
     * frame. Always drawn through walls — that is what a tracer is for.
     */
    public static void tracer(Vec3 target, int argb) {
        if (target == null || noWorld()) {
            return;
        }
        dynamic(partial -> {
            Vec3 start = crosshairOrigin();
            if (start != null) {
                Gizmos.line(start, target, argb, LINE_WIDTH).setAlwaysOnTop();
            }
        });
    }

    /** Same as {@link #tracer} (kept for existing callers). */
    public static void tracerTo(Vec3 target, int argb) {
        tracer(target, argb);
    }

    /** A crosshair tracer to an entity's interpolated bounding-box centre. */
    public static void tracerToEntity(Entity e, int argb) {
        if (e == null || noWorld()) {
            return;
        }
        dynamic(partial -> {
            Vec3 start = crosshairOrigin();
            if (start == null || e.isRemoved()) {
                return;
            }
            Vec3 now = e.position();
            Vec3 lerped = e.getPosition(partial);
            Vec3 centre = e.getBoundingBox().getCenter()
                    .add(lerped.x - now.x, lerped.y - now.y, lerped.z - now.z);
            Gizmos.line(start, centre, argb, LINE_WIDTH).setAlwaysOnTop();
        });
    }

    // --- text ------------------------------------------------------------------------------------

    /** Billboard text floating at a world position (through walls). */
    public static void text(String text, Vec3 at, int argb) {
        text(text, at, argb, TextGizmo.Style.DEFAULT_SCALE);
    }

    /**
     * Billboard text with an explicit gizmo scale ({@code TextGizmo.Style.DEFAULT_SCALE} is 0.32,
     * which is only readable within a few blocks). Drawn through walls.
     */
    public static void text(String text, Vec3 at, int argb, float scale) {
        text(text, at, argb, scale, true);
    }

    /** Billboard text; {@code throughWalls = false} lets terrain hide it. */
    public static void text(String text, Vec3 at, int argb, float scale, boolean throughWalls) {
        if (text == null || at == null || noWorld()) {
            return;
        }
        try (Gizmos.TemporaryCollection t = Gizmos.withCollector(COLLECTOR)) {
            var p = Gizmos.billboardText(text, at, new TextGizmo.Style(argb, scale, OptionalDouble.empty()));
            if (throughWalls) {
                p.setAlwaysOnTop();
            }
        }
    }

    /** Billboard label hovering over a mob (depth-tested, like a vanilla nametag). */
    public static void nametag(Entity e, String label, int textArgb) {
        nametag(e, label, textArgb, false);
    }

    /** Billboard label hovering over a mob; {@code throughWalls} keeps it visible behind terrain. */
    public static void nametag(Entity e, String label, int textArgb, boolean throughWalls) {
        if (e == null || label == null || noWorld()) {
            return;
        }
        try (Gizmos.TemporaryCollection t = Gizmos.withCollector(COLLECTOR)) {
            var p = Gizmos.billboardTextOverMob(e, 0x80000000, label, textArgb, TextGizmo.Style.DEFAULT_SCALE);
            if (throughWalls) {
                p.setAlwaysOnTop();
            }
        }
    }

    // --- driver ----------------------------------------------------------------------------------

    /**
     * Capture this tick's queued shapes as the current frame set. Called once per client tick by
     * Kelpie, after modules have ticked. Not for modules.
     */
    public static void snapshotTick() {
        // drainGizmos() returns this tick's gizmos and clears the collector for the next tick.
        frame = COLLECTOR.drainGizmos();
        synchronized (DYNAMIC_PENDING) {
            dynamicFrame = DYNAMIC_PENDING.isEmpty() ? List.of() : List.copyOf(DYNAMIC_PENDING);
            DYNAMIC_PENDING.clear();
        }
        synchronized (GLOW_PENDING) {
            glowFrame = GLOW_PENDING.isEmpty() ? Map.of() : Map.copyOf(GLOW_PENDING);
            GLOW_PENDING.clear();
        }
    }

    /**
     * Re-submit the current frame set to the renderer and evaluate the per-frame emitters. Called
     * in every frame as the world render collects its gizmos ({@code LevelRendererGizmoMixin}); must
     * run each frame because submitted gizmos are one-frame only. Not for modules.
     */
    public static void submitFrame() {
        worldFrames++;
        List<SimpleGizmoCollector.GizmoInstance> current = frame;
        List<Consumer<Float>> emitters = dynamicFrame;
        if (current.isEmpty() && emitters.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        submittedFrames++;
        try {
            if (!current.isEmpty()) {
                mc.levelRenderer.addMainThreadGizmos(current);
            }
            if (!emitters.isEmpty()) {
                float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
                try (Gizmos.TemporaryCollection t = Gizmos.withCollector(FRAME_COLLECTOR)) {
                    for (Consumer<Float> e : emitters) {
                        e.accept(partial);
                    }
                }
                mc.levelRenderer.addMainThreadGizmos(FRAME_COLLECTOR.drainGizmos());
            }
        } catch (Throwable t) {
            Kelpie.LOGGER.error("Render3D submitFrame failed", t);
        }
    }

    private static void dynamic(Consumer<Float> emitter) {
        synchronized (DYNAMIC_PENDING) {
            DYNAMIC_PENDING.add(emitter);
        }
    }

    /** Camera position nudged along its forward vector, which projects onto the crosshair. */
    private static Vec3 crosshairOrigin() {
        Camera cam = Minecraft.getInstance().gameRenderer.mainCamera();
        if (cam == null || !cam.isInitialized()) {
            return null;
        }
        Vector3fc f = cam.forwardVector();
        return cam.position().add(f.x() * 0.5, f.y() * 0.5, f.z() * 0.5);
    }

    private static long submittedFrames;
    private static long worldFrames;

    /** Frames that had shapes to draw so far (test aid). */
    public static long submittedFrames() {
        return submittedFrames;
    }

    /** Frames of the world rendered so far (test aid). */
    public static long worldFrames() {
        return worldFrames;
    }

    // --- ESP helpers -------------------------------------------------------------------------------

    /** Glow colours requested this tick (entity id -> ARGB) and the set applied to rendering. */
    private static final Map<Integer, Integer> GLOW_PENDING = new HashMap<>();
    private static volatile Map<Integer, Integer> glowFrame = Map.of();

    /**
     * Vanilla glowing outline (the "Outline"/"Glow" ESP render type) around an entity in the given
     * colour, for this tick. Drawn by vanilla's entity-outline pass (always through walls); applied
     * by {@code EntityRendererMixin}. Call every tick while it should glow.
     */
    public static void glow(Entity e, int argb) {
        if (e == null) {
            return;
        }
        synchronized (GLOW_PENDING) {
            GLOW_PENDING.put(e.getId(), argb);
        }
    }

    /** The glow colour for an entity this frame, or {@code null}. Called from the render-state mixin. */
    public static Integer glowColor(Entity e) {
        Map<Integer, Integer> m = glowFrame;
        return m.isEmpty() ? null : m.get(e.getId());
    }

    /** The number of glowing entities applied this frame (test/diagnostic aid). */
    public static int glowFrameCount() {
        return glowFrame.size();
    }

    /**
     * A box computed per frame from the partial tick (e.g. a head-sized cube that follows an entity's
     * interpolated position). The function may return {@code null} to skip a frame.
     */
    public static void dynamicBox(Function<Float, AABB> box, int strokeArgb, int fillArgb, boolean throughWalls) {
        if (box == null || noWorld()) {
            return;
        }
        dynamic(partial -> {
            AABB bb = box.apply(partial);
            if (bb == null) {
                return;
            }
            GizmoStyle style = (fillArgb >>> 24) != 0
                    ? GizmoStyle.strokeAndFill(strokeArgb, LINE_WIDTH, fillArgb)
                    : GizmoStyle.stroke(strokeArgb);
            var p = Gizmos.cuboid(bb, style);
            if (throughWalls) {
                p.setAlwaysOnTop();
            }
        });
    }

    /** How far from the camera a waypoint label is drawn at most; beyond, it sits on the line to the waypoint. */
    static final double WAYPOINT_LABEL_DISTANCE = 8.0;

    /**
     * A waypoint as waypoint mods draw them: the block highlighted, a beam up from it, and its name with the distance
     * floating above it, kept the same size on screen however far away it is (through walls). Call every tick.
     */
    public static void waypoint(BlockPos pos, String name, int argb) {
        if (pos == null || noWorld()) {
            return;
        }
        int fill = withAlpha(argb, 70);
        blockBox(pos, argb, fill, true);
        Vec3 base = Vec3.atBottomCenterOf(pos).add(0, 1, 0);
        dynamic(partial -> {
            Camera cam = Minecraft.getInstance().gameRenderer.mainCamera();
            if (cam == null || !cam.isInitialized()) {
                return;
            }
            Vec3 eye = cam.position();
            // The beam: a line is as thick on screen at any distance, unlike a column of blocks.
            Gizmos.line(base, base.add(0, 120, 0), withAlpha(argb, 170), 7f).setAlwaysOnTop();
            // Nearer than the cap: on the spot; farther: on the way to it, so the size on screen stays the same.
            double d = eye.distanceTo(base);
            double at = Math.min(d, WAYPOINT_LABEL_DISTANCE);
            double k = d < 1e-3 ? 1 : at / d;
            Vec3 mark = eye.add(base.subtract(eye).scale(k));
            double half = Math.max(0.05, at * 0.028);
            Gizmos.cuboid(new AABB(mark.x - half, mark.y - half, mark.z - half, mark.x + half, mark.y + half, mark.z + half),
                    GizmoStyle.strokeAndFill(0xFFFFFFFF, LINE_WIDTH, 0xFF000000 | argb)).setAlwaysOnTop();
            float scale = (float) Math.max(0.3, at * 0.17);
            Vec3 label = mark.add(0, half + scale * 0.7, 0); // just above the square, at any distance
            String text = name + "  " + (int) Math.round(d) + "m";
            Gizmos.billboardText(text, label, new TextGizmo.Style(0xFF000000 | argb, scale, OptionalDouble.empty()))
                    .setAlwaysOnTop();
        });
    }

    /** {@link #tracer(Vec3, int)} with an explicit line width. */
    public static void tracer(Vec3 target, int argb, float width) {
        if (target == null) {
            return;
        }
        dynamicTracer(partial -> target, argb, width);
    }

    /** A crosshair tracer to a point computed per frame (e.g. an interpolated head position). */
    public static void dynamicTracer(Function<Float, Vec3> target, int argb, float width) {
        if (target == null || noWorld()) {
            return;
        }
        dynamic(partial -> {
            Vec3 start = crosshairOrigin();
            Vec3 to = target.apply(partial);
            if (start != null && to != null) {
                Gizmos.line(start, to, argb, width).setAlwaysOnTop();
            }
        });
    }

    /** {@link #tracerToEntity(Entity, int)} with an explicit line width. */
    public static void tracerToEntity(Entity e, int argb, float width) {
        if (e == null) {
            return;
        }
        dynamicTracer(partial -> e.isRemoved() ? null : interpolatedBox(e, partial).getCenter(), argb, width);
    }

    /** The entity's bounding box moved to its interpolated position for {@code partial}. */
    public static AABB interpolatedBox(Entity e, float partial) {
        Vec3 now = e.position();
        Vec3 lerped = e.getPosition(partial);
        return e.getBoundingBox().move(lerped.x - now.x, lerped.y - now.y, lerped.z - now.z);
    }

    /** Replace the alpha byte of an ARGB colour. */
    public static int withAlpha(int argb, int alpha) {
        return (Math.max(0, Math.min(255, alpha)) << 24) | (argb & 0x00FFFFFF);
    }

    private static boolean noWorld() {
        return Minecraft.getInstance().level == null;
    }
}
