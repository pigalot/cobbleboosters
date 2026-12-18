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
 * the multiplier applies to the finished stat. Runs on the server and the rider's client alike. Not required: if a
 * Cobblemon update changes these methods, ride bonuses stop working rather than the game failing to start.
 */
@Mixin(value = PokemonEntity.class, remap = false)
public abstract class PokemonEntityRideMixin {
    @WrapOperation(
        require = 0,
        method = "getRideStat(Lcom/cobblemon/mod/common/api/riding/stats/RidingStat;Lcom/cobblemon/mod/common/api/riding/RidingStyle;DD)D",
        at = @At(
            value = "INVOKE",
            target = "Lcom/cobblemon/mod/common/api/riding/behaviour/RidingBehaviourSettings;calculate(Lcom/cobblemon/mod/common/api/riding/stats/RidingStat;F)F"
        )
    )
    private float cobbleboosters$boost(RidingBehaviourSettings settings, RidingStat stat, float boost, Operation<Float> original) {
        return original.call(settings, stat, boost + RideBonuses.boost((PokemonEntity) (Object) this, stat));
    }

    @ModifyReturnValue(require = 0, method = "getRideStat(Lcom/cobblemon/mod/common/api/riding/stats/RidingStat;Lcom/cobblemon/mod/common/api/riding/RidingStyle;DD)D", at = @At("RETURN"))
    private double cobbleboosters$multiply(double value, RidingStat stat, RidingStyle style, double baseMin, double baseMax) {
        double m = RideBonuses.multiplier((PokemonEntity) (Object) this, stat);
        if (m == 1.0) return value;
        // Some ride styles give a stat as a time (max below min: lower is better, such as horse acceleration), so a
        // better stat there means a smaller value.
        double result = baseMax >= baseMin ? value * m : value / m;
        return Math.max(result, 1e-6);
    }
}
