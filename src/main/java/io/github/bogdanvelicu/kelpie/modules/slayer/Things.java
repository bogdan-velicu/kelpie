package io.github.bogdanvelicu.kelpie.modules.slayer;

import io.github.bogdanvelicu.kelpie.util.game.EntityUtil;
import io.github.bogdanvelicu.kelpie.util.game.ItemUtil;
import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Reads the entities of the world into {@link Thing}s. */
final class Things {
    private Things() {
    }

    /** Everything but players within {@code radius} blocks of {@code around}. */
    static List<Thing> near(Vec3 around, double radius) {
        List<Thing> out = new ArrayList<>();
        for (Entity e : EntityUtil.all()) {
            if (!(e instanceof Player) && e.position().closerThan(around, radius)) {
                out.add(of(e));
            }
        }
        return out;
    }

    static Thing of(Entity e) {
        String name = e.getCustomName() == null ? "" : HypixelUtil.strip(e.getCustomName().getString()).strip();
        Vec3 aim = null;
        if (e instanceof net.minecraft.world.entity.monster.Guardian g && g.getActiveAttackTarget() != null) {
            aim = g.getActiveAttackTarget().position();
        }
        return new Thing(e.getId(), BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath(), name, e.position(),
                eyes(e), item(e), e.isPassenger(), aim, EntityUtil.angryEnderman(e), Vec3.directionFromRotation(0, e.getYHeadRot()));
    }

    /** A look this far (blocks) over the feet of a stand meets the head it wears: recorded looks that worked were 1.0 to 1.4 over them. */
    static final double HEAD = 1.1;

    /** A marker stand has its eyes at its feet, as far as the game goes, but its head is drawn where it always is. */
    private static Vec3 eyes(Entity e) {
        return e instanceof ArmorStand a && a.isMarker() ? e.position().add(0, HEAD, 0) : e.getEyePosition();
    }

    private static String item(Entity e) {
        if (e instanceof FallingBlockEntity f) {
            return BuiltInRegistries.BLOCK.getKey(f.getBlockState().getBlock()).getPath();
        }
        if (e instanceof ItemEntity i) {
            return ItemUtil.vanillaId(i.getItem());
        }
        String carried = EntityUtil.carriedBlock(e);
        if (!carried.isEmpty()) {
            return carried;
        }
        if (e instanceof ArmorStand a) {
            // A power orb is a stand with a head on too, but with an id of its own: not one of the boss's heads.
            String named = ItemUtil.skyblockId(a.getItemBySlot(EquipmentSlot.HEAD));
            String head = named.isEmpty() ? ItemUtil.vanillaId(a.getItemBySlot(EquipmentSlot.HEAD)) : named;
            return head.isEmpty() || head.equals("air") ? ItemUtil.vanillaId(((LivingEntity) e).getMainHandItem()) : head;
        }
        return "";
    }
}
