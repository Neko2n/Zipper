package dev.nekotune.zipper.mixin.minecraft.client.TransferableSelectionList;

import java.io.IOException;
import java.util.LinkedList;
import java.util.List;
import java.util.function.Function;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dev.nekotune.zipper.Config;
import dev.nekotune.zipper.Resources;
import dev.nekotune.zipper.Zipper;
import dev.nekotune.zipper.client.gui.ModpackCreditsPopup;
import dev.nekotune.zipper.definition.ZipperPackInfo;
import dev.nekotune.zipper.definition.PackMode;
import dev.nekotune.zipper.definition.ZipperPack;
import dev.nekotune.zipper.definition.ZipperPack.ModpackResources;
import dev.nekotune.zipper.mixin.minecraft.client.PackSelectionModelEntryAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineLabel;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.gui.components.SpriteIconButton;
import net.minecraft.client.gui.screens.packs.PackSelectionModel;
import net.minecraft.client.gui.screens.packs.TransferableSelectionList;
import net.minecraft.client.gui.screens.packs.TransferableSelectionList.PackEntry;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.util.FormattedCharSequence;

/**
 * Adds a credits button to the ModpackResources pack widget, linking to
 * {@link ModpackCreditsPopup}
 */
@Mixin(value = TransferableSelectionList.PackEntry.class)
public abstract class PackEntryMixin extends ObjectSelectionList.Entry<PackEntry> {

    private static final int MODPACK_RESOURCES_MAX_CONTENT_WIDTH = 157 - Button.DEFAULT_HEIGHT - 4;

    @Shadow
    @Final
    private PackSelectionModel.Entry pack;

    @Shadow
    @Final
    private TransferableSelectionList parent;

    @Shadow
    @Final
    @Mutable
    private FormattedCharSequence nameDisplayCache;

    @Shadow
    @Final
    @Mutable
    private MultiLineLabel descriptionDisplayCache;

    @Unique
    private SpriteIconButton zipper$creditsButton;

    @Unique
    private SpriteIconButton zipper$cacheCreditsButton() throws IllegalStateException {
        final Pack entryPack = ((PackSelectionModelEntryAccessor) this.pack).zipper$getPack();
        if (!(entryPack instanceof final ModpackResources modpackResources))
            throw new IllegalStateException();
        final PackType packType = modpackResources.info.type();
        if (this.zipper$creditsButton == null) {
            final Resources.Sprite icon = Resources.Gui.Sprites.Icons.CREDITS;
            this.zipper$creditsButton = SpriteIconButton
                    .builder(Component.empty(), $ -> showCreditsScreen(packType), true)
                    .sprite(icon.location(), icon.width(), icon.height())
                    .size(Button.DEFAULT_HEIGHT, Button.DEFAULT_HEIGHT)
                    .build();
        }
        return this.zipper$creditsButton;
    }

    private static void showCreditsScreen(final PackType packType) {
        final Function<ZipperPackInfo, Pack> mapToPack = info -> {
            try {
                return ZipperPack.from(info);
            } catch (final IOException e) {
                return ZipperPack.from(info, ZipperPack.TEMPLATE_META);
            }
        };
        final List<Pack> dependencies = Config.INSTANCE.dependencies.stream()
                .filter(info -> info.mode() == PackMode.INTEGRATED
                        && info.type() == packType)
                .map(mapToPack)
                .toList();
        final LinkedList<Pack> ordered = Zipper.sortPacks(dependencies);
        final Minecraft minecraft = Minecraft.getInstance();
        minecraft.setScreen(new ModpackCreditsPopup(minecraft.screen, ordered));
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void zipper$render(final GuiGraphics graphics, final int index, final int top, final int left,
            final int width, final int height, final int mouseX, final int mouseY,
            final boolean hovering, final float partialTick, final CallbackInfo ci) {
        final Pack entryPack = ((PackSelectionModelEntryAccessor) this.pack).zipper$getPack();
        if (!(entryPack instanceof ModpackResources))
            return;
        final SpriteIconButton button = this.zipper$cacheCreditsButton();
        button.setPosition(left + width - button.getWidth() - 10, top + (height - button.getHeight()) / 2);
        button.render(graphics, mouseX, mouseY, partialTick);
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void zipper$mouseClicked(final double mouseX, final double mouseY, final int button,
            final CallbackInfoReturnable<Boolean> cir) {
        final Pack entryPack = ((PackSelectionModelEntryAccessor) this.pack).zipper$getPack();
        if (entryPack instanceof ModpackResources
                && this.zipper$cacheCreditsButton().mouseClicked(mouseX, mouseY, button)) {
            cir.setReturnValue(true);
        }
    }

    // Best method name ever
    @Inject(method = "<init>", at = @At("TAIL"))
    private void zipper$truncateModpackResourcesNameToFitCreditsButton(
            final Minecraft minecraft, final TransferableSelectionList parent,
            final PackSelectionModel.Entry pack, final CallbackInfo ci) {
        final Pack entryPack = ((PackSelectionModelEntryAccessor) this.pack).zipper$getPack();
        if (!(entryPack instanceof ModpackResources))
            return;
        this.nameDisplayCache = cacheModpackResourcesName(minecraft.font, pack.getTitle());
        this.descriptionDisplayCache = cacheModpackResourcesDescription(minecraft.font, pack.getDescription());
    }

    private static FormattedCharSequence cacheModpackResourcesName(final Font font,
            final Component text) {
        if (font.width(text) <= MODPACK_RESOURCES_MAX_CONTENT_WIDTH)
            return text.getVisualOrderText();
        final FormattedText cut = FormattedText.composite(
                font.substrByWidth(text, MODPACK_RESOURCES_MAX_CONTENT_WIDTH - font.width("...")),
                FormattedText.of("..."));
        return Language.getInstance().getVisualOrder(cut);
    }

    private static MultiLineLabel cacheModpackResourcesDescription(final Font font,
            final Component text) {
        return MultiLineLabel.create(font, MODPACK_RESOURCES_MAX_CONTENT_WIDTH, 2, new Component[] { text });
    }
}
