package io.github.bogdanvelicu.kelpie.modules.qol;

import io.github.bogdanvelicu.kelpie.config.KeybindManager;
import io.github.bogdanvelicu.kelpie.module.Category;
import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.setting.ModeSetting;
import io.github.bogdanvelicu.kelpie.util.render.CameraHooks;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;

/**
 * Third-person view the mouse orbits around the player, whose own heading stays as it is; the scroll wheel zooms.
 * <ul>
 *   <li>Toggle: shown while the module is on; the module's key or the extra key turns it off.</li>
 *   <li>Hold: with the module on, shown while the extra key is held.</li>
 * </ul>
 * When it ends, the perspective and camera distance from before come back. Vanilla's perspective key also ends it, and
 * then the perspective it chose stays. Without a world there is no view; with the module left on in Toggle mode it
 * starts again in the next one. While Free Cam flies, its view goes first and this one waits behind it.
 */
public class Freelook extends Module implements CameraHooks.Override {
    private static final String KEY = "toggle_freelook";
    private static final CameraType PERSPECTIVE = CameraType.THIRD_PERSON_BACK;
    /** Longest time one frame may advance the zoom by, so it still glides after a hitch or behind Free Cam. */
    private static final double MAX_FRAME_SECONDS = 0.1;

    private final ModeSetting mode = mode("Keybind Mode", "Toggle: on until switched off. Hold: only while the Toggle FreeLook key is held.",
            new String[] {"Toggle", "Hold"}, 0);

    private FreelookTrigger trigger = new FreelookTrigger();
    /** The view being shown, or null while Free Look is not active. */
    private FreelookView view;
    private long lastFrameNanos;
    /** What to give back when the view ends. */
    private CameraType previousPerspective;
    private double previousDistance;
    /** The camera distance this module last set, to tell a new one from the server apart. */
    private double appliedDistance;

    public Freelook() {
        super("Free Look", Category.VISUALS, "Look around your player in third person without turning them. Scroll to zoom.");
        KeybindManager.register(KEY);
    }

    @Override
    protected void onEnable() {
        KeybindManager.consumeClick(KEY); // a press from while the module was off must not switch it off
        trigger = new FreelookTrigger();
        CameraHooks.install(this);
        update(false);
    }

    @Override
    protected void onDisable() {
        CameraHooks.uninstall(this);
        end();
    }

    @Override
    public void onTick() {
        // Taken in Hold mode too, so that no old press is waiting when the mode changes to Toggle.
        update(KeybindManager.consumeClick(KEY));
    }

    private void update(boolean keyPressed) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            end();
            return;
        }
        boolean perspectiveChosen = view != null && mc.options.getCameraType() != PERSPECTIVE;
        switch (trigger.tick(mode.is("Hold"), KeybindManager.isDown(KEY), keyPressed, perspectiveChosen)) {
            case VIEW -> begin(mc);
            case NO_VIEW -> end();
            case MODULE_OFF -> toggle(); // ends the view through onDisable
        }
    }

    private void begin(Minecraft mc) {
        // Until the world has loaded, the player may not have the position and heading the server gives it.
        if (view != null || !mc.player.connection.hasClientLoaded()) {
            return;
        }
        previousPerspective = mc.options.getCameraType();
        previousDistance = cameraDistance(mc.player).getBaseValue();
        appliedDistance = previousDistance;
        view = new FreelookView(mc.player.getYRot(), mc.player.getXRot(), previousDistance);
        lastFrameNanos = System.nanoTime();
        setPerspective(mc, PERSPECTIVE);
    }

    private void end() {
        if (view == null) {
            return;
        }
        view = null;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            AttributeInstance distance = cameraDistance(mc.player);
            noticeServerDistance(distance);
            distance.setBaseValue(previousDistance);
        }
        // Any other perspective was chosen by the player meanwhile and stays.
        CameraType current = mc.options.getCameraType();
        setPerspective(mc, current == PERSPECTIVE ? previousPerspective : current);
    }

    /** Sets the perspective and refreshes the screen effect of the viewed entity, as vanilla's perspective key does. */
    private static void setPerspective(Minecraft mc, CameraType perspective) {
        mc.options.setCameraType(perspective);
        mc.gameRenderer.checkEntityPostEffect(perspective.isFirstPerson() ? mc.getCameraEntity() : null);
    }

    private static AttributeInstance cameraDistance(LocalPlayer player) {
        return player.getAttribute(Attributes.CAMERA_DISTANCE);
    }

    /** A distance the server set during the view (or that of a new player entity) is the one to give back. */
    private void noticeServerDistance(AttributeInstance distance) {
        if (distance.getBaseValue() != appliedDistance) {
            previousDistance = distance.getBaseValue();
        }
    }

    // ------------------------------------------------------------------ CameraHooks.Override

    @Override
    public boolean active() {
        return view != null;
    }

    @Override
    public float yaw() {
        return view.yaw();
    }

    @Override
    public float pitch() {
        return view.pitch();
    }

    @Override
    public void turn(double dx, double dy) {
        view.turn(dx, dy);
    }

    @Override
    public boolean scroll(double amount) {
        view.zoom(amount);
        return true;
    }

    @Override
    public void beforeFrame() {
        long now = System.nanoTime();
        view.glide(Math.min((now - lastFrameNanos) / 1e9, MAX_FRAME_SECONDS));
        lastFrameNanos = now;
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null) {
            AttributeInstance distance = cameraDistance(player);
            noticeServerDistance(distance);
            appliedDistance = view.distance();
            distance.setBaseValue(appliedDistance);
        }
    }
}
