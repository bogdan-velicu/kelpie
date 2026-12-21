package io.github.bogdanvelicu.kelpie.modules.hud;

import io.github.bogdanvelicu.kelpie.module.Category;
import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.setting.BooleanSetting;
import io.github.bogdanvelicu.kelpie.setting.NumberSetting;
import io.github.bogdanvelicu.kelpie.util.game.WorldUtil;
import io.github.bogdanvelicu.kelpie.util.hud.HudCanvas;
import io.github.bogdanvelicu.kelpie.util.hud.HudComponent;
import io.github.bogdanvelicu.kelpie.util.render.CameraHooks;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationManager;

/**
 * What the mod's aiming is doing, as text on screen.
 *
 * <p>Rows: yaw and pitch (current / target), delta to target, and state. Current values and turn speed come from
 * the local player; the target comes from {@link RotationManager} when a request steers the player, else from the
 * {@link CameraHooks} view override (Free Look), which also has its own "Camera" row. With neither active the
 * target reads {@code "--"}.
 */
public class RotationDebugHud extends Module {
    private static final int PANEL_X = 4;
    private static final int PANEL_Y = 40;
    private static final int PAD = 3;
    private static final int ROW_GAP = 1;
    private static final int PANEL_BG = 0x90000000;
    private static final int LABEL_COLOR = 0xFFAAAAAA;
    private static final int VALUE_COLOR = 0xFF55FF55;
    private static final String NA = "--";

    private final BooleanSetting showPanel = bool("Show Panel", "Draw the panel.", true);

    private final NumberSetting textSize = number("Text Size", "How big the panel is drawn.", 1.0, 0.5, 5.0, 0.1)
            .visibleWhen(showPanel::isEnabled);

    /** Rotation telemetry, refreshed every tick. */
    private final RotationState rotation = new RotationState();

    public RotationDebugHud() {
        super("Rotation Debug HUD", Category.MISC,
                "Shows where you look, where a macro is turning you and how fast. For finding aiming bugs.");
    }

    @Override
    protected void onEnable() {
        rotation.reset();
    }

    @Override
    protected void onDisable() {
        rotation.reset();
    }

    @Override
    public void onTick() {
        float yaw = WorldUtil.playerYaw();
        float pitch = WorldUtil.playerPitch();
        if (Float.isNaN(yaw)) {
            rotation.reset();
            return;
        }
        if (rotation.currentYaw != null) {
            rotation.speed = Math.abs(wrap(yaw - rotation.currentYaw)) + Math.abs(pitch - rotation.currentPitch);
        }
        rotation.currentYaw = yaw;
        rotation.currentPitch = pitch;
        // Two rotation controllers exist: the rotation manager (aims the player's heading for macros)
        // and the view override (Free Look, turns only the camera). The manager's target wins the
        // "target" columns; the camera override is shown on its own row.
        CameraHooks.Override view = CameraHooks.active();
        rotation.cameraYaw = view == null ? null : view.yaw();
        rotation.cameraPitch = view == null ? null : view.pitch();
        RotationManager.DebugState aim = RotationManager.debugState();
        rotation.aim = aim;
        if (aim != null && aim.target() != null) {
            rotation.targetYaw = aim.target().yaw();
            rotation.targetPitch = aim.target().pitch();
        } else {
            rotation.targetYaw = rotation.cameraYaw;
            rotation.targetPitch = rotation.cameraPitch;
        }
        rotation.active = view != null;
    }

    private String stateLabel() {
        RotationManager.DebugState aim = rotation.aim;
        if (aim != null) {
            return (aim.remaining() <= 0.5f ? "on target" : "aiming") + " (" + aim.owner() + ")";
        }
        if (rotation.active) {
            return "view override";
        }
        return rotation.speed != null && rotation.speed > 0.05f ? "turning" : "idle";
    }

    private static float wrap(float degrees) {
        float d = degrees % 360f;
        if (d >= 180f) d -= 360f;
        if (d < -180f) d += 360f;
        return d;
    }

    private static String deg(Float v) {
        return v == null ? NA : String.format(java.util.Locale.ROOT, "%.1f", v);
    }

    @Override
    public HudComponent hudComponent() {
        return new HudComponent() {
            @Override
            public boolean visible() {
                return showPanel.isEnabled();
            }

            @Override
            public void render(HudCanvas c) {
                float scale = (float) textSize.getDouble();
                int lh = c.lineHeight();
                int rowH = (int) (lh * scale) + ROW_GAP;

                String[][] rows = {
                        {"Yaw", deg(rotation.currentYaw) + " / " + deg(rotation.targetYaw)},
                        {"Pitch", deg(rotation.currentPitch) + " / " + deg(rotation.targetPitch)},
                        {"Delta", deg(rotation.remainingDelta())},
                        {"Speed", deg(rotation.speed) + " °/tick"},
                        {"State", stateLabel()},
                        {"Aim", rotation.aim == null ? NA
                                : rotation.aim.description() + " p" + rotation.aim.priority()
                                + " step " + deg(rotation.aim.lastStep())
                                + (rotation.aim.requests() > 1 ? " +" + (rotation.aim.requests() - 1) + " queued" : "")},
                        {"Camera", rotation.cameraYaw == null ? NA
                                : deg(rotation.cameraYaw) + " / " + deg(rotation.cameraPitch) + " (view override)"},
                };

                int labelW = 0;
                int valueW = 0;
                for (String[] row : rows) {
                    labelW = Math.max(labelW, c.textWidth(row[0]));
                    valueW = Math.max(valueW, c.textWidth(row[1]));
                }
                int valueGap = 8;
                int valueX = PANEL_X + PAD + (int) (labelW * scale) + valueGap;
                int panelW = (valueX - PANEL_X) + (int) (valueW * scale) + PAD;
                int panelH = PAD * 2 + rows.length * rowH - ROW_GAP;

                c.rect(PANEL_X, PANEL_Y, panelW, panelH, PANEL_BG);
                int y = PANEL_Y + PAD;
                for (String[] row : rows) {
                    c.scaledText(row[0], PANEL_X + PAD, y, LABEL_COLOR, scale);
                    c.scaledText(row[1], valueX, y, VALUE_COLOR, scale);
                    y += rowH;
                }
            }
        };
    }

    /** Rotation-engine telemetry; the HUD renders {@code "--"} for any {@code null} field. */
    static final class RotationState {
        Float currentYaw;
        Float targetYaw;
        Float currentPitch;
        Float targetPitch;
        Float speed;
        Float cameraYaw;
        Float cameraPitch;
        RotationManager.DebugState aim;
        boolean active;

        /** Degrees remaining to the target yaw, or {@code null} when either value is unknown. */
        Float remainingDelta() {
            if (currentYaw == null || targetYaw == null) {
                return null;
            }
            return Math.abs(wrap(targetYaw - currentYaw));
        }

        void reset() {
            currentYaw = null;
            targetYaw = null;
            currentPitch = null;
            targetPitch = null;
            speed = null;
            cameraYaw = null;
            cameraPitch = null;
            aim = null;
            active = false;
        }
    }
}
