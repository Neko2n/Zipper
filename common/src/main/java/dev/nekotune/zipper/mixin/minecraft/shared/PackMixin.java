package dev.nekotune.zipper.mixin.minecraft.shared;

import java.util.Set;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dev.nekotune.zipper.Config;
import dev.nekotune.zipper.Zipper;
import dev.nekotune.zipper.definition.PackMode;
import net.minecraft.server.packs.repository.Pack;

/**
 * Force-apply the required flag to packs as determined by the configuration.
 */
@Mixin(value = Pack.class)
public class PackMixin {

    @Inject(method = "isRequired", at = @At("RETURN"), cancellable = true)
    private void zipper$isRequired(final CallbackInfoReturnable<Boolean> cir) {
        final Pack pack = (Pack) (Object) this;
        final String id = pack.getId();

        if (Config.INSTANCE.condenseGameResources && Set.of(Zipper.GAME_RESOURCES).contains(id)) {
            cir.setReturnValue(true);
            return;
        }
        
        final PackMode overrideMode = Config.INSTANCE.packOverrides.get(id);
        if (overrideMode == null)
            return;
        if (overrideMode == PackMode.INTEGRATED) {
            cir.setReturnValue(true);
        } else if (!pack.isFixedPosition()) {
            cir.setReturnValue(false);
        }
    }
}
