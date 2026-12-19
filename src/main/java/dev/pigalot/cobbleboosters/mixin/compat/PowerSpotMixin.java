package dev.pigalot.cobbleboosters.mixin.compat;

import dev.pigalot.cobbleboosters.effect.PowerSpot;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Mega Showdown (optional): its "is a Power Spot near the player" check also says yes while the player's cards have
 * the power_spot effect. Pseudo and require = 0: without Mega Showdown there is nothing to apply to, and nothing
 * happens. In its own optional mixin config, so a changed Mega Showdown method is skipped (logged), not a crash.
 * Java because mixins must be.
 */
@Pseudo
@Mixin(targets = "com.github.yajatkaul.mega_showdown.utils.PlayerUtils", remap = false)
public class PowerSpotMixin {
    @Inject(method = "isBlockNearby", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private static void cobbleboosters$powerSpotCard(ServerPlayer player, TagKey<Block> tag, int radius, CallbackInfoReturnable<Boolean> cir) {
        if (tag.location().toString().equals(PowerSpot.TAG) && PowerSpot.nearPowerSpot(player)) cir.setReturnValue(true);
    }
}
