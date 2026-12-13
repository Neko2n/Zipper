package dev.nekotune.zipper.mixin.minecraft.client;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dev.nekotune.zipper.Config;
import dev.nekotune.zipper.Resources;
import dev.nekotune.zipper.definition.ZipperPack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.layouts.LayoutElement;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.packs.PackSelectionScreen;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackRepository;

/**
 * Set a custom pack icon for the modpack resources packs, and prevent
 * adding custom packs in accordance with the configuration.
 */
@Mixin(PackSelectionScreen.class)
public class PackSelectionScreenMixin {

    @Unique
    private PackType zipper$packType;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void zipper$capturePackType(final PackRepository repository, final Consumer<PackRepository> output,
            final Path packDir, final Component title, final CallbackInfo ci) {
        this.zipper$packType = repository == Minecraft.getInstance().getResourcePackRepository()
                ? PackType.CLIENT_RESOURCES
                : PackType.SERVER_DATA;
    }

    @Unique
    private boolean zipper$customPacksDisabled() {
        return !Config.INSTANCE.customPacksEnabled(this.zipper$packType);
    }

    @Inject(method = "loadPackIcon", at = @At("HEAD"), cancellable = true)
    private void zipper$loadPackIcon(final TextureManager textureManager, final Pack pack,
            final CallbackInfoReturnable<ResourceLocation> cir) {
        if (pack instanceof ZipperPack.ModpackResources) {
            cir.setReturnValue(Resources.Gui.MODPACK_RESOURCES_ICON);
        }
    }

    @Redirect(method = "init", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/layouts/LinearLayout;addChild(Lnet/minecraft/client/gui/layouts/LayoutElement;)Lnet/minecraft/client/gui/layouts/LayoutElement;"))
    private LayoutElement zipper$skipCustomPackWidgets(final LinearLayout layout, final LayoutElement child) {
        if (this.zipper$customPacksDisabled() && child instanceof final AbstractWidget widget
                && widget.getMessage().getContents() instanceof final TranslatableContents contents
                && (contents.getKey().equals("pack.openFolder") || contents.getKey().equals("pack.dropInfo"))) {
            return child;
        }
        return layout.addChild(child);
    }

    @Inject(method = "onFilesDrop", at = @At("HEAD"), cancellable = true)
    private void zipper$blockFilesDrop(final List<Path> paths, final CallbackInfo ci) {
        if (this.zipper$customPacksDisabled()) {
            ci.cancel();
        }
    }
}
