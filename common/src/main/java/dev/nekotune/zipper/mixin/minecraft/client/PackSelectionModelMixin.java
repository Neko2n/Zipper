package dev.nekotune.zipper.mixin.minecraft.client;

import java.util.Collection;
import java.util.Set;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import dev.nekotune.zipper.Config;
import dev.nekotune.zipper.Zipper;
import dev.nekotune.zipper.definition.PackMode;
import dev.nekotune.zipper.definition.ZipperPack;
import net.minecraft.client.gui.screens.packs.PackSelectionModel;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackRepository;

@Mixin(PackSelectionModel.class)
public abstract class PackSelectionModelMixin {

    // Hide hidden packs
    @Redirect(method = "findNewPacks", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/packs/repository/PackRepository;getAvailablePacks()Ljava/util/Collection;"))
    private Collection<Pack> zipper$getVisiblePacks(final PackRepository repository) {
        return repository.getAvailablePacks().stream()
                .filter(p -> isVisible(repository, p))
                .toList();
    }

    private static boolean isVisible(final PackRepository repository, final Pack pack) {

        // Hide removed packs
        if ((Config.INSTANCE.packOverrides.get(pack.getId()) == PackMode.DISABLED))
            return false;

        // Hide condensed packs
        if (Config.INSTANCE.condenseGameResources
                && Set.of(Zipper.GAME_RESOURCES).contains(pack.getId()))
            return false;

        // Hide required dependency packs
        if (pack instanceof ZipperPack.ModpackResources) {
            return true;
        } else if (pack instanceof final ZipperPack zipperPack) {
            return !zipperPack.info.mode().isHidden;
        } else if (Config.INSTANCE.packOverrides.get(pack.getId()) == PackMode.INTEGRATED) {
            return false;
        }

        // Use vanilla logic on non-dependency packs
        return repository.isAvailable(pack.getId());
    }
}
