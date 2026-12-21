package io.github.bogdanvelicu.kelpie.modules.mining;

import io.github.bogdanvelicu.kelpie.Kelpie;
import io.github.bogdanvelicu.kelpie.module.Category;
import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.modules.common.MiningCommon;
import io.github.bogdanvelicu.kelpie.modules.common.TravelMode;
import io.github.bogdanvelicu.kelpie.setting.BooleanSetting;
import io.github.bogdanvelicu.kelpie.setting.ModeSetting;
import io.github.bogdanvelicu.kelpie.setting.NumberSetting;
import io.github.bogdanvelicu.kelpie.util.client.ChatUtil;
import io.github.bogdanvelicu.kelpie.util.client.DebugLog;
import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;
import io.github.bogdanvelicu.kelpie.util.input.Actuation;
import io.github.bogdanvelicu.kelpie.util.path.DigRule;
import io.github.bogdanvelicu.kelpie.util.path.FarWalk;
import io.github.bogdanvelicu.kelpie.util.path.Goal;
import io.github.bogdanvelicu.kelpie.util.path.TeleportItem;
import io.github.bogdanvelicu.kelpie.util.render.Render3D;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * Takes the player from anywhere in the Crystal Hollows to the Crystal Nucleus: on, or {@code /kelpie nucleus}, and it
 * is off again on arrival. The caves are different in every lobby but the Nucleus is always in the middle, so the way
 * is searched through what is loaded and extended as more comes into sight ({@link FarWalk}); where no cave leads on,
 * it digs through hard stone. Inside the Nucleus nothing is dug: its walls are protected.
 */
public class NucleusRoute extends Module {
    /** The Nucleus with its walls. */
    static final BlockPos MIN = new BlockPos(463, 0, 463);
    static final BlockPos MAX = new BlockPos(562, 255, 562);
    /** Its platforms, well inside the walls. */
    static final Goal PLATFORMS = Goal.inside(new BlockPos(479, 105, 479), new BlockPos(547, 112, 547));
    private static final int COLOR = 0xFFFF55FF;
    static final String PROTECTED = "A magical force surrounding this area prevents you from breaking blocks!";

    private final BooleanSetting dig = bool("Dig", "Dig through hard stone where that is shorter than the caves. Off: caves only.", true);
    private final ModeSetting travelMode = mode("Travel Mode",
            "Walk: on foot. AOTV: Direct: teleports straight toward the Nucleus where the way is open, and walks or digs "
                    + "the rest. AOTV: Ground Route: walks, and teleports along the way where that is shorter. Teleporting "
                    + "needs an Aspect of the End or Void on your hotbar.",
            new String[]{TravelMode.WALK, TravelMode.DIRECT, TravelMode.GROUND}, 1);
    private final NumberSetting manaReserve = number("Mana Reserve", "Mana a teleport must leave behind; below it you walk.",
            0, 0, 2000, 10).visibleWhen(() -> TravelMode.teleports(travelMode.getSelected()));
    private final NumberSetting timeout = number("Give Up After", "Stop after this many seconds without getting anywhere.", 15, 10, 60, 1);

    private FarWalk walk;
    private DigRule rule;
    /** The last message printed (gametest view). */
    public String lastMessage = "";

    public NucleusRoute() {
        super("Nucleus Route", Category.MINING,
                "Takes you to the Crystal Nucleus from anywhere in the Crystal Hollows: /kelpie nucleus.");
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(
                ClientCommands.literal(Kelpie.COMMAND).then(ClientCommands.literal("nucleus").executes(c -> {
                    toggle();
                    return 1;
                }))));
    }

    @Override
    public boolean hasControl() {
        return isEnabled();
    }

    @Override
    public boolean restoresOnLaunch() {
        return false;
    }

    @Override
    protected void onEnable() {
        if (!HypixelUtil.inArea("Crystal Hollows")) {
            end("§cYou are not in the Crystal Hollows.");
            return;
        }
        if (Actuation.othersInControl(this)) {
            end("§cStop the running macro first.");
            return;
        }
        rule = null;
        if (dig.isEnabled()) {
            if (MiningCommon.toolSlot() < 0) {
                say("§eNo drill or pickaxe on your hotbar, so this only looks for a way through the caves.");
            } else {
                rule = new DigRule(DigRule.HARD_STONE, MiningCommon::toolSlot).except(MIN, MAX);
            }
        }
        boolean teleport = TravelMode.teleports(travelMode.getSelected());
        if (teleport && TeleportItem.find() == null) {
            say("§eNo Aspect of the End or Void on your hotbar, so this walks.");
        }
        say("On the way to the Crystal Nucleus.");
        walk = FarWalk.start(this, PLATFORMS, rule, () -> end("§aHere is the Crystal Nucleus."),
                why -> end("§cCan't get you to the Nucleus: " + why + "."))
                .travel(TravelMode.settings(travelMode.getSelected(), manaReserve.getInt()));
    }

    @Override
    protected void onDisable() {
        if (walk != null) {
            walk.cancel();
            walk = null;
        }
    }

    @Override
    public void onTick() {
        if (walk == null) {
            return;
        }
        if (!HypixelUtil.inArea("Crystal Hollows")) {
            end("§cStopped: you left the Crystal Hollows.");
            return;
        }
        Render3D.waypoint(PLATFORMS.hint(), "Crystal Nucleus", COLOR);
        walk.tick();
        if (walk != null && walk.idleMs() > timeout.getDouble() * 1000) {
            end("§cCan't get you to the Nucleus: no headway for " + timeout.getInt() + " s.");
        }
    }

    @Override
    protected void onChat(String text, Component raw, boolean overlay) {
        if (!overlay && rule != null && text.contains(PROTECTED)) {
            DebugLog.log("nucleus", "protected here, going around");
            rule.refuseHere(3);
        }
    }

    private void end(String msg) {
        say(msg);
        setEnabled(false);
    }

    private void say(String msg) {
        lastMessage = msg;
        ChatUtil.sendPrefixed(msg);
    }
}
