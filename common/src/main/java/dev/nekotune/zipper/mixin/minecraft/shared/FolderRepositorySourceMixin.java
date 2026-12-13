package dev.nekotune.zipper.mixin.minecraft.shared;

import java.util.function.Consumer;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dev.nekotune.zipper.Config;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.FolderRepositorySource;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;

@Mixin(FolderRepositorySource.class)
public class FolderRepositorySourceMixin {

    @Shadow
    @Final
    private PackType packType;

    @Shadow
    @Final
    private PackSource packSource;

    @Inject(method = "loadPacks", at = @At("HEAD"), cancellable = true)
    private void zipper$blockCustomPacks(final Consumer<Pack> consumer, final CallbackInfo ci) {
        final PackSource playerSource = switch (this.packType) {
            case CLIENT_RESOURCES -> PackSource.DEFAULT;
            case SERVER_DATA -> PackSource.WORLD;
        };
        if (this.packSource == playerSource && !Config.INSTANCE.customPacksEnabled(this.packType)) {
            ci.cancel();
        }
    }
}
