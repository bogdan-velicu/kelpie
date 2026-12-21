package io.github.bogdanvelicu.kelpie.util.game;


import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Client world/block access for mining, waypoints and block-reading solvers.
 * All methods are null-safe against a missing world/player.
 */
public final class WorldUtil {
    private WorldUtil() {
    }

    /** The block state at {@code pos}, or null when no world is loaded. */
    public static BlockState blockAt(BlockPos pos) {
        ClientLevel level = Minecraft.getInstance().level;
        return level == null ? null : level.getBlockState(pos);
    }

    /**
     * The registry path of the block at {@code pos} (e.g. {@code "diamond_ore"}),
     * or {@code ""} when no world is loaded. Use {@link #blockId(BlockPos)} for the
     * namespaced id ({@code "minecraft:diamond_ore"}).
     */
    public static String blockName(BlockPos pos) {
        BlockState s = blockAt(pos);
        return s == null ? "" : BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath();
    }

    /** The namespaced block id at {@code pos} (e.g. {@code "minecraft:stone"}), or {@code ""}. */
    public static String blockId(BlockPos pos) {
        BlockState s = blockAt(pos);
        return s == null ? "" : BuiltInRegistries.BLOCK.getKey(s.getBlock()).toString();
    }

    /** True when the block at {@code pos} is air (or no world is loaded). */
    public static boolean isAir(BlockPos pos) {
        BlockState s = blockAt(pos);
        return s == null || s.isAir();
    }

    /** The local player's feet block position, or null. */
    public static BlockPos playerPos() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player == null ? null : mc.player.blockPosition();
    }

    /** The local player's precise position, or null. */
    public static Vec3 playerVec() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player == null ? null : mc.player.position();
    }

    /** The local player's eye position, or null. */
    public static Vec3 playerEye() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player == null ? null : mc.player.getEyePosition();
    }

    /** The local player's yaw in degrees (unwrapped, as the client stores it), or NaN when no player. */
    public static float playerYaw() {
        var p = net.minecraft.client.Minecraft.getInstance().player;
        return p == null ? Float.NaN : p.getYRot();
    }

    /** The local player's pitch in degrees (−90 up … 90 down), or NaN when no player. */
    public static float playerPitch() {
        var p = net.minecraft.client.Minecraft.getInstance().player;
        return p == null ? Float.NaN : p.getXRot();
    }
}
