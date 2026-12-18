package dev.pigalot.cobbleboosters.mixin.client;

import com.cobblemon.mod.common.client.render.pokemon.PokemonRenderer;
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.pigalot.cobbleboosters.client.LuredIcon;
import net.minecraft.network.chat.MutableComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Adds a small card icon to the name tag of wild Pokémon that cards drew in (see LuredIcon). */
@Mixin(value = PokemonRenderer.class, remap = false)
public abstract class PokemonRendererMixin {
    @ModifyReturnValue(method = "resolveBaseLabel", at = @At("RETURN"), require = 0)
    private MutableComponent cobbleboosters$luredIcon(MutableComponent label, PokemonEntity entity) {
        return LuredIcon.decorate(label, entity);
    }
}
