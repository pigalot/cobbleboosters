package dev.pigalot.cobbleboosters.mixin;

import com.cobblemon.mod.common.api.riding.RidingStyle;
import com.cobblemon.mod.common.api.riding.behaviour.RidingBehaviourSettings;
import com.cobblemon.mod.common.api.riding.stats.RidingStat;
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.pigalot.cobbleboosters.effect.RideBonuses;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Item card ride bonuses (see RideBonuses): boost points go in before Cobblemon caps the stat at the species' maximum;
 * the multiplier applies to the finished stat. Runs on the server and the rider's client alike.
 */
@Mixin(value = PokemonEntity.class, remap = false)
public abstract class PokemonEntityRideMixin {
    private static final String GET_RIDE_STAT =
        "getRideStat(Lcom/cobblemon/mod/common/api/riding/stats/RidingStat;Lcom/cobblemon/mod/common/api/riding/RidingStyle;DD)D";

    @WrapOperation(
        method = GET_RIDE_STAT,
        at = @At(
            value = "INVOKE",
            target = "Lcom/cobblemon/mod/common/api/riding/behaviour/RidingBehaviourSettings;calculate(Lcom/cobblemon/mod/common/api/riding/stats/RidingStat;F)F"
        )
    )
    private float cobbleboosters$boost(RidingBehaviourSettings settings, RidingStat stat, float boost, Operation<Float> original) {
        return original.call(settings, stat, boost + RideBonuses.boost((PokemonEntity) (Object) this, stat));
    }

    @ModifyReturnValue(method = GET_RIDE_STAT, at = @At("RETURN"))
    private double cobbleboosters$multiply(double value, RidingStat stat, RidingStyle style, double baseMin, double baseMax) {
        return value * RideBonuses.multiplier((PokemonEntity) (Object) this, stat);
    }
}
