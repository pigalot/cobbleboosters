package dev.pigalot.cobbleboosters.mixin;

import dev.pigalot.cobbleboosters.progress.CardDex;
import net.minecraft.advancements.critereon.InventoryChangeTrigger;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Vanilla calls this trigger whenever a slot of a player's inventory changes: the one place every way of getting a card
 * (boosters, drops, crafting, picking up, trading) passes through. The Card Dex records it. Java because mixins must be.
 */
@Mixin(InventoryChangeTrigger.class)
public class InventoryChangeTriggerMixin {
    private static boolean cobbleboosters$warned = false;

    @Inject(method = "trigger(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/entity/player/Inventory;Lnet/minecraft/world/item/ItemStack;)V", at = @At("HEAD"))
    private void cobbleboosters$cardDex(ServerPlayer player, Inventory inventory, ItemStack stack, CallbackInfo ci) {
        try {
            CardDex.see(player, stack);
        } catch (RuntimeException e) {
            // Never break inventory updates over the Card Dex; say so once.
            if (!cobbleboosters$warned) {
                cobbleboosters$warned = true;
                dev.pigalot.cobbleboosters.CobbleBoosters.INSTANCE.getLOGGER().warn("Card Dex update failed", e);
            }
        }
    }
}
