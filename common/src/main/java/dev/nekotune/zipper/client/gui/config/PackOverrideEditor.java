package dev.nekotune.zipper.client.gui.config;

import java.util.LinkedHashSet;
import java.util.function.BiConsumer;

import dev.nekotune.zipper.client.gui.AbstractPopupScreen;
import dev.nekotune.zipper.client.gui.widgets.input.SelectionInput;
import dev.nekotune.zipper.definition.PackMode;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.navigation.ScreenAxis;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.repository.Pack;

/**
 * Popup window to edit the loading mode of a built-in pack override.
 */
public class PackOverrideEditor extends AbstractPopupScreen<PacksConfigScreen> {

    public static final int WIDTH = 200;
    public static final int HEIGHT = 160;
    private static final int PADDING = 10;
    private static final int LINE_GAP = 4;
    public static final Component TITLE = Component
            .translatable(PacksConfigScreen.KEY + ".popup.edit-override");
    public static final Component MODE = Component
            .translatable(PacksConfigScreen.KEY + ".popup.edit-override.mode", "Loading Mode");
    public static final Component APPLY = Component
            .translatable(PacksConfigScreen.KEY + ".popup.edit-override.apply", "Apply");

    private final Pack pack;
    private final OnApply onApply;
    private final Button applyButton;

    private final StringWidget titleWidget;
    private final StringWidget subtitleWidget;
    private final StringWidget modeSelectionTitle;
    private final SelectionInput<PackMode> modeSelection;

    protected PackOverrideEditor(final PacksConfigScreen covering, final Font font,
            final Pack pack, final PackMode currentMode,
            final OnApply onApply) {
        super(covering, WIDTH, HEIGHT, TITLE);
        this.pack = pack;
        this.onApply = onApply;
        this.applyButton = Button.builder(APPLY, $ -> this.onPressApply())
                .size(Button.SMALL_WIDTH, Button.DEFAULT_HEIGHT)
                .build();

        this.titleWidget = new StringWidget(title, font);
        this.subtitleWidget = new StringWidget(Component.literal(pack.getId())
                .withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC), font);
        this.modeSelectionTitle = new StringWidget(MODE, font);
        final LinkedHashSet<PackMode> orderedModes = new LinkedHashSet<>();
        for (final PackMode mode : PackMode.values()) {
            orderedModes.add(mode);
        }
        this.modeSelection = new SelectionInput<PackMode>(
                0, 0, Button.SMALL_WIDTH, Button.DEFAULT_HEIGHT,
                orderedModes, currentMode, $ -> {
                });
    }

    @Override
    public void init() {
        super.init();
        final ScreenRectangle rect = this.getPopupRectangle();
        final int centerX = rect.getCenterInAxis(ScreenAxis.HORIZONTAL);
        final int centerY = rect.getCenterInAxis(ScreenAxis.VERTICAL);

        // Title & pack name at the top
        final int textWidth = rect.width() - (PADDING + this.closeButton.getWidth()) * 2;
        this.titleWidget.setWidth(textWidth);
        this.titleWidget.alignCenter();
        this.titleWidget.setPosition(centerX - textWidth / 2, rect.top() + PADDING);
        this.subtitleWidget.setWidth(textWidth);
        this.subtitleWidget.alignCenter();
        this.subtitleWidget.setPosition(centerX - textWidth / 2, this.titleWidget.getBottom() + LINE_GAP);

        // Mode selection at the center
        this.modeSelection.setPosition(centerX - this.modeSelection.getWidth() / 2,
                centerY - this.modeSelection.getHeight() / 2);
        this.modeSelectionTitle.setWidth(this.modeSelection.getWidth());
        this.modeSelectionTitle.alignCenter();
        this.modeSelectionTitle.setPosition(this.modeSelection.getX(),
                this.modeSelection.getY() - this.modeSelectionTitle.getHeight() - LINE_GAP);

        // Apply button at the bottom center
        this.applyButton.setPosition(centerX - this.applyButton.getWidth() / 2,
                rect.bottom() - PADDING - this.applyButton.getHeight());

        this.addRenderableWidget(this.titleWidget);
        this.addRenderableWidget(this.subtitleWidget);
        this.addRenderableWidget(this.modeSelectionTitle);
        this.addRenderableWidget(this.modeSelection);
        this.addRenderableWidget(this.applyButton);
    }

    @Override
    public void renderContent(final GuiGraphics guiGraphics, final int mouseX, final int mouseY,
            final float partialTick) {
    }

    // What happens when the user presses the "Apply" button
    protected void onPressApply() {
        this.applyButton.active = false;
        this.onApply.accept(this.pack, this.modeSelection.getValue());
        this.screenBelow.refresh();
    }

    @FunctionalInterface
    public static interface OnApply extends BiConsumer<Pack, PackMode> {
    }
}
