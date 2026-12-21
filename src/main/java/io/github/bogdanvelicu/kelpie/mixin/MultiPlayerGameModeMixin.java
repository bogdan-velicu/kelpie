package io.github.bogdanvelicu.kelpie.mixin;

import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Tells the recorders and the mana model what the player right-clicked. */
@Mixin(MultiPlayerGameMode.class)
public abstract class MultiPlayerGameModeMixin {
    /** A right click with an item (air or block): the waypoint recorder notes where and how it was clicked. */
    @Inject(method = "useItem", at = @At("HEAD"))
    private void kelpie$useItem(Player player, net.minecraft.world.InteractionHand hand,
                                CallbackInfoReturnable<net.minecraft.world.InteractionResult> cir) {
        io.github.bogdanvelicu.kelpie.util.client.WaypointRun.onUse(player);
        io.github.bogdanvelicu.kelpie.util.hypixel.ManaModel.onUse(player);
    }

    @Inject(method = "useItemOn", at = @At("HEAD"))
    private void kelpie$useItemOn(net.minecraft.client.player.LocalPlayer player, net.minecraft.world.InteractionHand hand,
                                  net.minecraft.world.phys.BlockHitResult hit,
                                  CallbackInfoReturnable<net.minecraft.world.InteractionResult> cir) {
        io.github.bogdanvelicu.kelpie.util.client.WaypointRun.onUse(player);
        io.github.bogdanvelicu.kelpie.util.hypixel.ManaModel.onUse(player);
        io.github.bogdanvelicu.kelpie.util.client.LastInteraction.onBlock(hit);
    }

    /** A right click on an entity: remembered so a menu it opened can be reopened the same way. */
    @Inject(method = "interact", at = @At("HEAD"))
    private void kelpie$interact(Player player, net.minecraft.world.entity.Entity entity,
                                 net.minecraft.world.phys.EntityHitResult hit, net.minecraft.world.InteractionHand hand,
                                 CallbackInfoReturnable<net.minecraft.world.InteractionResult> cir) {
        io.github.bogdanvelicu.kelpie.util.client.LastInteraction.onEntity(entity, hit);
    }
}
