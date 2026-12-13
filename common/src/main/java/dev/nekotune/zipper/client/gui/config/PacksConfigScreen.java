package dev.nekotune.zipper.client.gui.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import com.mojang.blaze3d.platform.InputConstants;

import dev.nekotune.zipper.Config;
import dev.nekotune.zipper.Resources;
import dev.nekotune.zipper.Zipper;
import dev.nekotune.zipper.client.PackDirectoryWatcher;
import dev.nekotune.zipper.client.gui.AbstractPopupScreen;
import dev.nekotune.zipper.client.gui.widgets.PackWidget;
import dev.nekotune.zipper.client.gui.widgets.container.SettingsList;
import dev.nekotune.zipper.definition.ZipperPackInfo;
import dev.nekotune.zipper.definition.PackMode;
import dev.nekotune.zipper.definition.ZipperPack;
import dev.nekotune.zipper.platform.Services;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractContainerWidget;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.SpriteIconButton;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.layouts.FrameLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.layouts.SpacerElement;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.packs.PackSelectionScreen;
import net.minecraft.client.gui.screens.packs.TransferableSelectionList;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackSelectionConfig;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.FolderRepositorySource;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.repository.ServerPacksSource;

/**
 * Screen which shows a list of active dependencies.
 * Dependencies in the list may be edited with a button, opening
 * {@link ZipperPackEditor}.
 * Dependencies in the list may be removed with a button.
 * New dependencies may be added to the list with a button.
 * Dependencies may be re-ordered with arrow buttons.
 */
public class PacksConfigScreen extends AbstractConfigScreen<AbstractConfigScreen<?>> {

    public static final String KEY = AbstractConfigScreen.KEY + ".dependencies";

    private static final Map<PackType, Component> TITLES = new EnumMap<>(Map.of(
            PackType.CLIENT_RESOURCES, Component
                    .translatableWithFallback(KEY + "client-resources", "Resource Packs")
                    .withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD),
            PackType.SERVER_DATA, Component
                    .translatableWithFallback(KEY + "server-data", "Data Packs")
                    .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)));

    /** Copied from {@link PackSelectionScreen} */
    private static final int RELOAD_DELAY_TICKS = 20;

    private final PackRepository packRepository;
    private final Path vanillaPackFolder;
    private final HashSet<ZipperPack> packs$original;
    private final HashSet<ZipperPack> zipperPacks;
    private final LinkedList<String> orderedPackIDs;
    private final LinkedList<String> orderedPackIDs$original;
    private final HashMap<Pack, PackMode> packOverrides = new HashMap<>();
    private final HashMap<Pack, Path> vanillaPacks = new HashMap<>();
    private final PackType packType;
    private int ticksToReload = 0;
    private Optional<PackDirectoryWatcher> vanillaPackWatcher = Optional.empty();
    protected final Button createPackButton;

    public PacksConfigScreen(final AbstractConfigScreen<?> lastScreen, final PackType packType) {
        super(TITLES.get(packType), lastScreen);
        this.packType = packType;

        this.packRepository = switch (packType) {
            case CLIENT_RESOURCES -> Minecraft.getInstance().getResourcePackRepository();
            case SERVER_DATA -> {
                final PackRepository r = ServerPacksSource.createVanillaTrustedRepository();
                r.reload();
                yield r;
            }
        };

        // Vanilla pack reader
        final Path gamePath = Services.PLATFORM.get().getGameDirectory();
        this.vanillaPackFolder = switch (packType) {
            case CLIENT_RESOURCES -> gamePath.resolve("resourcepacks");
            case SERVER_DATA -> gamePath.resolve("datapacks");
        };
        this.reloadVanillaPacks();

        // Store built-in / feature packs
        final Set<String> gameResourceIds = Set.of(Zipper.GAME_RESOURCES);
        for (final Pack pack : this.packRepository.getAvailablePacks()) {
            if (pack instanceof ZipperPack
                    || gameResourceIds.contains(pack.getId()))
                continue;
            final PackSource source = pack.getPackSource();
            if (source != PackSource.BUILT_IN
                    && source != PackSource.FEATURE)
                continue;
            final PackMode mode = Config.INSTANCE.packOverrides
                    .getOrDefault(pack.getId(), PackMode.OPTIONAL_DISABLED);
            if (pack.location().knownPackInfo().isPresent())
                this.packOverrides.put(pack, mode);
        }

        // Set up original + modified pack lists
        this.packs$original = new LinkedHashSet<>(Config.INSTANCE.dependencies.stream()
                .filter(d -> d.type() == packType)
                .map(d -> {
                    try {
                        return ZipperPack.from(d);
                    } catch (final IOException e) {
                        return ZipperPack.from(d, ZipperPack.TEMPLATE_META);
                    }
                })
                .toList());
        this.zipperPacks = new LinkedHashSet<>(this.packs$original);

        // Set up initial pack order
        this.orderedPackIDs$original = new LinkedList<>();
        Zipper.sortPacks(this.packRepository.getAvailablePacks().stream()
                .filter(p -> !(p instanceof ZipperPack.ModpackResources)
                        && (Config.INSTANCE.orderedPackIDs.contains(p.getId())
                                || (p instanceof final ZipperPack dp
                                        && dp.info.mode().isOrdered)))
                .toList())
                .stream()
                .map(Pack::getId)
                .forEach(id -> this.orderedPackIDs$original.addFirst(id));
        this.orderedPackIDs = new LinkedList<>(this.orderedPackIDs$original);

        // Button to create a new zipper pack from scratch
        this.createPackButton = Button.builder(
                Component.literal("+").withStyle(ChatFormatting.BOLD),
                (final Button button) -> openPackEditor(
                        ZipperPack.from(ZipperPackInfo.createDefault(this.packType),
                                ZipperPack.TEMPLATE_META)))
                .size(Button.DEFAULT_HEIGHT, Button.DEFAULT_HEIGHT)
                .build();
        final Tooltip createPackTooltip = Tooltip.create(Component.translatable(KEY + ".button.create-new.tooltip"));
        this.createPackButton.setTooltip(createPackTooltip);
    }

    // Reload for changes in the vanilla packs directory
    private void reloadVanillaPacks() {
        this.vanillaPacks.clear();
        try {
            Files.createDirectories(this.vanillaPackFolder);
        } catch (final IOException e) {
            Zipper.LOG.warn("Could not create pack directory \"" + this.vanillaPackFolder + "\"", e);
            return;
        }
        final PackSource source = switch (this.packType) {
            case PackType.CLIENT_RESOURCES -> PackSource.DEFAULT;
            case PackType.SERVER_DATA -> PackSource.WORLD;
        };
        try {
            FolderRepositorySource.discoverPacks(this.vanillaPackFolder,
                    Minecraft.getInstance().directoryValidator(),
                    (final Path path, final Pack.ResourcesSupplier resources) -> {
                        final String name = path.getFileName().toString();
                        final PackLocationInfo location = new PackLocationInfo(name, Component.literal(name), source,
                                Optional.empty());
                        final Pack pack = Pack.readMetaAndCreate(location, resources, this.packType,
                                new PackSelectionConfig(false, Pack.Position.TOP, false));
                        if (pack != null) { // I hate null
                            this.vanillaPacks.put(pack, path);
                        }
                    });
        } catch (final IOException e) {
            Zipper.LOG.warn("Failed to list packs in \"" + this.vanillaPackFolder + "\"", e);
        }
    }

    /**
     * Injects all modified dependencies into the configuration.
     */
    protected void apply() {
        Config.INSTANCE.dependencies.removeAll(this.packs$original.stream().map(p -> p.info).toList());
        Config.INSTANCE.dependencies.addAll(this.zipperPacks.stream().map(p -> p.info).toList());
        Config.INSTANCE.orderedPackIDs.removeAll(this.orderedPackIDs$original);
        Config.INSTANCE.orderedPackIDs.addAll(this.orderedPackIDs);
        Config.INSTANCE.packOverrides.clear();
        for (final Pack pack : this.packOverrides.keySet()) {
            final PackMode mode = this.packOverrides.get(pack);
            Config.INSTANCE.packOverrides.put(pack.getId(), mode);
        }
    }

    // Opens the editor GUI for the given pack.
    private final void openPackEditor(final Pack pack) {
        if (pack instanceof final ZipperPack dp) {
            final ZipperPackEditor.OnApply injectModified = (final ZipperPack original,
                    final ZipperPack modified) -> {
                this.zipperPacks.remove(original);
                this.zipperPacks.add(modified);
                this.refresh();
            };
            final HashSet<String> takenFileNames = new HashSet<>(this.zipperPacks.stream()
                    .map(p -> p.info.fileName())
                    .filter(s -> s != dp.info.fileName())
                    .toList());
            takenFileNames.add(ZipperPackInfo.createDefault(packType).fileName());
            this.minecraft.setScreen(new ZipperPackEditor(this, dp, injectModified, takenFileNames));
        } else {
            this.minecraft.setScreen(new PackOverrideEditor(this, this.font, pack,
                    this.packOverrides.getOrDefault(pack, PackMode.OPTIONAL_DISABLED),
                    this.packOverrides::put));
        }
    }

    @Override
    protected void init() {
        super.init();
        final int x = this.getInnerMargin() + this.getInnerWidth() + SettingsList.SCROLL_BAR_WIDTH + 4;
        final int y = this.height - this.getBarHeight() - this.createPackButton.getHeight() - 4;
        this.createPackButton.setPosition(x, y);
        this.addWidget(this.createPackButton);
        if (this.vanillaPackWatcher.isEmpty()) {
            this.vanillaPackWatcher = PackDirectoryWatcher.create(this.vanillaPackFolder);
        }
    }

    @Override
    public void tick() {
        super.tick();
        this.vanillaPackWatcher.ifPresent(watcher -> {
            try {
                if (watcher.pollForChanges()) {
                    this.ticksToReload = RELOAD_DELAY_TICKS;
                }
            } catch (final IOException e) {
                Zipper.LOG.warn("DependenciesScreen failed to poll for changes in directory \"" + this.vanillaPackFolder
                        + "\", stopping");
                this.closeWatcher();
            }
        });
        this.ticksToReload--;
        if (this.ticksToReload == 0) {
            this.reloadVanillaPacks();
            this.refresh();
        }
    }

    @Override
    public void removed() {
        super.removed();
        this.closeWatcher();
    }

    private void closeWatcher() {
        this.vanillaPackWatcher.ifPresent(watcher -> {
            try {
                watcher.close();
            } catch (final IOException e) {
                Zipper.LOG.warn("Failed to close file watcher for DependenciesScreen", e);
            }
            this.vanillaPackWatcher = Optional.empty();
        });
    }

    @Override
    public void renderBottomButton(final GuiGraphics guiGraphics, final int mouseX, final int mouseY,
            final float partialTick) {
        super.renderBottomButton(guiGraphics, mouseX, mouseY, partialTick);
        this.createPackButton.render(guiGraphics, mouseX, mouseY, partialTick);
    }

    @Override
    protected void populateSettings(final SettingsList.SettingsContent.Builder builder) {

        // Modpack resources listing with help & "open folder" buttons
        try {
            final ZipperPack.ModpackResources pack = ZipperPack.ModpackResources.get(this.packType);
            builder.addElement(new Entry.ModpackResourcesEntry(this, pack));

            // Button which opens the pack folder for the modpack resources pack
            final Button folderButton = Button.builder(
                    /** Component copied from {@link PackSelectionScreen} */
                    Component.translatable("pack.openFolder"),
                    (final Button button) -> Util.getPlatform().openPath(pack.getPath()))
                    .size(Button.SMALL_WIDTH, Button.DEFAULT_HEIGHT)
                    .build();
            /** Component copied from {@link PackSelectionScreen} */
            folderButton.setTooltip(Tooltip.create(Component.translatable("pack.folderInfo")));
            builder.addElement(folderButton);
        } catch (final IOException e) {
            Zipper.LOG.error("Modpack resources could not be read. This should never happen.");
        }

        // List packs in order, separated into sections by mode
        final EnumMap<PackMode, LinkedList<Pack>> sortedPacks = new EnumMap<>(
                PackMode.class);
        this.zipperPacks.forEach((final ZipperPack pack) -> {
            sortedPacks.computeIfAbsent(pack.info.mode(), $ -> new LinkedList<>()).add(pack);
        });
        this.packOverrides.forEach((pack, mode) -> {
            sortedPacks.computeIfAbsent(mode, $ -> new LinkedList<>()).add(pack);
        });
        for (final PackMode mode : PackMode.values()) {
            final LinkedList<Pack> unordered = sortedPacks.getOrDefault(mode, new LinkedList<>());
            sortedPacks.put(mode, new LinkedList<>(unordered.stream()
                    .sorted(Comparator.comparingInt(p -> this.orderedPackIDs.indexOf(p.getId())))
                    .toList()));
        }
        populateSection(builder, sortedPacks.get(PackMode.FORCED),
                true, Component.translatable(KEY + ".section.forced.title"));
        populateSection(builder, sortedPacks.get(PackMode.OPTIONAL_ENABLED),
                true, Component.translatable(KEY + ".section.optional-enabled.title"));
        populateSection(builder, sortedPacks.get(PackMode.OPTIONAL_DISABLED),
                false, Component.translatable(KEY + ".section.optional-disabled.title"));
        populateSection(builder, sortedPacks.get(PackMode.DISABLED),
                false, Component.translatable(KEY + ".section.disabled.title"));

        // List vanilla packs that can be converted into zipper packs
        final Component sectionTitle = Component.translatable(KEY + ".section.vanilla.title")
                .withStyle(ChatFormatting.GREEN);
        builder.addElement(new StringWidget(sectionTitle, this.font));
        final List<Pack> convertible = this.vanillaPacks.keySet().stream()
                .filter(p -> !this.isConverted(p))
                .sorted(Comparator.comparing(Pack::getId))
                .toList();
        if (!convertible.isEmpty()) {
            for (final Pack pack : convertible) {
                builder.addElement(new Entry.VanillaEntry(this, pack));
            }
        } else {
            builder.addElement(new StringWidget(Component.literal("Nothing here :(")
                    .withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC), this.font));
        }
    }

    private void populateSection(final SettingsList.SettingsContent.Builder builder,
            final LinkedList<Pack> packs, final boolean canMove, final Component title) {
        if (packs.size() == 0)
            return;
        final Function<Pack, Entry<? extends Pack>> constructEntry = p -> {
            if (p instanceof final ZipperPack dp) {
                return new Entry.ZipperPackEntry(this, dp);
            }
            if (this.packOverrides.containsKey(p)) {
                return new Entry.EditableEntry<>(this, p);
            }
            return new Entry<Pack>(this, p);
        };
        builder.addElement(new StringWidget(title, this.font));
        if (canMove) {
            Optional<Entry<? extends Pack>> above = Optional.empty();
            Optional<Entry<? extends Pack>> below = Optional.empty();
            this.orderedPackIDs.removeAll(packs.stream().map(Pack::getId).toList());
            for (int i = 0; i < packs.size(); i++) {
                final Pack pack = packs.get(i);
                this.orderedPackIDs.add(pack.getId());
                final Entry<? extends Pack> entry = below.orElse(constructEntry.apply(pack));
                if (i + 1 < packs.size()) {
                    final Pack nextPack = packs.get(i + 1);
                    below = Optional.of(constructEntry.apply(nextPack));
                    entry.below = below;
                }
                entry.above = above;
                above = Optional.of(entry);
                builder.addElement(entry);
            }
        } else {
            for (final Pack pack : packs) {
                builder.addElement(constructEntry.apply(pack));
            }
        }
    }

    private boolean isConverted(final Pack pack) {
        final Path filePath = this.vanillaPacks.get(pack);
        final String fileName = filePath.getFileName().toString()
                .replace(".zip", "");
        final boolean fileExists = Files.exists(ZipperPackInfo.folder(packType)
                .resolve(fileName + ".zip"));
        final boolean isRegistered = this.zipperPacks.stream()
                .anyMatch(p -> fileName.equals(p.info.fileName()));
        return fileExists && isRegistered;
    }

    @Override
    public void onClose() {
        this.apply();
        super.onClose();
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return true;
    }

    @Override
    public Component getBackButtonMessage() {
        return Component.translatableWithFallback(KEY + ".button.back", "Apply");
    }

    protected static sealed class Entry<T extends Pack> extends AbstractContainerWidget {

        /** Copied from {@link TransferableSelectionList} */
        private static final int HOVER_OVERLAY = 0xA0909090;

        public static interface Sprites {
            public static final Resources.Sprite INCREASE_PRIORITY = Resources.Gui.Sprites.Widgets.TransferableSelection.MOVE_UP;
            public static final Resources.Sprite INCREASE_PRIORITY_HIGHLIGHTED = Resources.Gui.Sprites.Widgets.TransferableSelection.MOVE_UP_HIGHLIGHTED;
            public static final Resources.Sprite DECREASE_PRIORITY = Resources.Gui.Sprites.Widgets.TransferableSelection.MOVE_DOWN;
            public static final Resources.Sprite DECREASE_PRIORITY_HIGHLIGHTED = Resources.Gui.Sprites.Widgets.TransferableSelection.MOVE_DOWN_HIGHLIGHTED;
        }

        protected final ZipperPackWidget packWidget;
        protected final PriorityButtons priorityButtons;
        protected final LinkedList<Button> interactionButtons;
        public final PacksConfigScreen screen;
        public final T pack;
        public Optional<Entry<? extends Pack>> above = Optional.empty();
        public Optional<Entry<? extends Pack>> below = Optional.empty();

        public Entry(final PacksConfigScreen screen, final T pack) {
            super(0, 0, screen.getInnerWidth() - 4, PackWidget.HEIGHT, pack.getTitle());
            this.screen = screen;
            this.pack = pack;

            // Display information about the pack (icon, title, description)
            this.packWidget = new ZipperPackWidget(this);

            final var upButton = new TransferButton(
                    Component.translatableWithFallback(KEY + ".move-up.narration", "Increase priority"),
                    Sprites.INCREASE_PRIORITY, Sprites.INCREASE_PRIORITY_HIGHLIGHTED,
                    0, $ -> this.above.ifPresent(this::swapWith));
            final var downButton = new TransferButton(
                    Component.translatableWithFallback(KEY + ".move-down.narration", "Decrease priority"),
                    Sprites.DECREASE_PRIORITY, Sprites.DECREASE_PRIORITY_HIGHLIGHTED,
                    Sprites.DECREASE_PRIORITY.height() / 2, $ -> this.below.ifPresent(this::swapWith));
            this.priorityButtons = new PriorityButtons(upButton, downButton);

            this.interactionButtons = this.constructInteractionButtons();

            this.arrangeElements();
        }

        public LinkedList<Button> constructInteractionButtons() {
            return new LinkedList<>();
        }

        public boolean alwaysShowButtons() {
            return false;
        }

        public void arrangeElements() {
            final FrameLayout layout = new FrameLayout();
            layout.setMinWidth(this.getWidth());
            layout.setPosition(this.getX(), this.getY());
            layout.addChild(this.packWidget, settings -> settings.alignHorizontallyLeft().alignVerticallyMiddle());
            final LinearLayout rightGroup = LinearLayout.horizontal();
            rightGroup.addChild(SpacerElement.width(4));
            for (final Button button : this.interactionButtons) {
                rightGroup.addChild(button, settings -> settings.alignVerticallyMiddle());
                rightGroup.addChild(SpacerElement.width(4));
            }
            rightGroup.arrangeElements();
            layout.addChild(rightGroup, settings -> settings.alignHorizontallyRight().alignVerticallyMiddle());
            this.packWidget.setWidth(this.getWidth() - rightGroup.getWidth());
            layout.arrangeElements();
            final int iconX = this.packWidget.getX();
            final int iconY = this.packWidget.getY();
            this.priorityButtons.up().setPosition(
                    iconX + this.priorityButtons.up().sprite.width() / 2,
                    iconY);
            this.priorityButtons.down().setPosition(
                    iconX + this.priorityButtons.down().sprite.width() / 2,
                    iconY + this.priorityButtons.down().sprite.height() / 2);
        }

        /**
         * Swaps this entry with another entry, swapping their position and
         * refreshing the screen.
         * 
         * @param swapWith The entry to swap position with.
         */
        public void swapWith(final Entry<? extends Pack> swapWith) {
            final int thisIndex = this.screen.orderedPackIDs.indexOf(this.pack.getId());
            final int swapIndex = this.screen.orderedPackIDs.indexOf(swapWith.pack.getId());
            if (thisIndex == -1 || swapIndex == -1)
                return;
            this.screen.orderedPackIDs.remove(thisIndex);
            this.screen.orderedPackIDs.add(thisIndex, swapWith.pack.getId());
            this.screen.orderedPackIDs.remove(swapIndex);
            this.screen.orderedPackIDs.add(swapIndex, this.pack.getId());
            this.screen.refresh();
        }

        @Override
        public void setX(int x) {
            super.setX(x);
            this.arrangeElements();
        }

        @Override
        public void setY(int y) {
            super.setY(y);
            this.arrangeElements();
        }

        @Override
        public void setWidth(final int width) {
            super.setWidth(width);
            this.arrangeElements();
        }

        @Override
        public List<? extends GuiEventListener> children() {
            final LinkedList<AbstractWidget> widgets = new LinkedList<>();
            widgets.addAll(this.interactionButtons);
            widgets.add(this.packWidget);
            if (this.above.isPresent()) {
                widgets.addFirst(this.priorityButtons.up());
            }
            if (this.below.isPresent()) {
                widgets.addFirst(this.priorityButtons.down());
            }
            return widgets;
        }

        @Override
        protected final void renderWidget(final GuiGraphics guiGraphics, final int mouseX, final int mouseY,
                final float partialTick) {
            this.packWidget.render(guiGraphics, mouseX, mouseY, partialTick);
            if (this.isHovered() || this.alwaysShowButtons()) {
                for (final Button button : this.interactionButtons) {
                    button.render(guiGraphics, mouseX, mouseY, partialTick);
                }
            }
            if (this.isHovered()) {

                // Render priority shifting arrows over the packWidget icon
                final boolean hasAbove = this.above.isPresent();
                final boolean hasBelow = this.below.isPresent();
                if (hasAbove || hasBelow) {
                    final int iconX = this.packWidget.getX();
                    final int iconY = this.packWidget.getY();
                    final int iconSize = this.packWidget.getIconSize();
                    guiGraphics.fill(iconX, iconY,
                            iconX + iconSize, iconY + iconSize,
                            HOVER_OVERLAY);
                    if (hasAbove) {
                        this.priorityButtons.up().render(guiGraphics, mouseX, mouseY, partialTick);
                    }
                    if (hasBelow) {
                        this.priorityButtons.down().render(guiGraphics, mouseX, mouseY, partialTick);
                    }
                }
            }
        }

        @Override
        protected void updateWidgetNarration(final NarrationElementOutput narrationElementOutput) {
            narrationElementOutput.add(NarratedElementType.TITLE, this.pack.getTitle());
        }

        @Override
        public boolean keyPressed(final int keyCode, final int scanCode, final int modifiers) {
            final boolean consumed = super.keyPressed(keyCode, scanCode, modifiers);
            if (this.isFocused()) {
                final Optional<Entry<?>> target;
                switch (keyCode) {
                    case InputConstants.KEY_DOWN:
                        target = this.below;
                        break;
                    case InputConstants.KEY_UP:
                        target = this.above;
                        break;
                    default:
                        target = Optional.empty();
                        break;
                }
                target.ifPresent(targetEntry -> {
                    if (Screen.hasShiftDown()) {
                        this.swapWith(targetEntry);
                    } else {
                        this.setFocused(false);
                        targetEntry.setFocused(true);
                    }
                });
                return true;
            }
            return consumed;
        }

        @Override
        public void onClick(final double mouseX, final double mouseY) {
            super.onClick(mouseX, mouseY);
            this.setFocused(true);
        }

        @Override
        public void onRelease(final double mouseX, final double mouseY) {
            super.onRelease(mouseX, mouseY);
            if (!this.clicked(mouseX, mouseY)) {
                this.setFocused(false);
            }
        }

        protected static record PriorityButtons(TransferButton up, TransferButton down) {
        }

        /**
         * Up/down position shifting buttons, copied from
         * {@link TransferableSelectionList}
         */
        protected static class TransferButton extends Button {
            private final Resources.Sprite sprite;
            private final Resources.Sprite highlightedSprite;
            private final int spriteOffsetY;

            protected TransferButton(final Component message, final Resources.Sprite sprite,
                    final Resources.Sprite highlightedSprite, final int spriteOffsetY,
                    final Button.OnPress onPress) {
                super(0, 0, sprite.width() / 2, sprite.height() / 2, message, onPress, Button.DEFAULT_NARRATION);
                this.sprite = sprite;
                this.highlightedSprite = highlightedSprite;
                this.spriteOffsetY = spriteOffsetY;
            }

            @Override
            protected void renderWidget(final GuiGraphics guiGraphics, final int mouseX, final int mouseY,
                    final float partialTick) {
                final Resources.Sprite activeSprite = this.isHovered() ? this.highlightedSprite : this.sprite;
                guiGraphics.blitSprite(activeSprite.location(),
                        this.getX() - sprite.width() / 2, this.getY() - this.spriteOffsetY,
                        sprite.width(), sprite.height());
            }
        }

        /**
         * Custom PackWidget with a simplified description and a custom pack icon for
         * the modpack resources pack.
         */
        public static class ZipperPackWidget extends PackWidget<Pack> {

            public ZipperPackWidget(final Entry<? extends Pack> entry) {
                super(entry.screen.minecraft, 0, 0, 0, entry.pack);
            }

            public ResourceLocation getPackIcon() {
                if (this.pack instanceof ZipperPack.ModpackResources) {
                    return Resources.Gui.MODPACK_RESOURCES_ICON;
                }
                if (this.pack instanceof final ZipperPack dependencyPack
                        && !dependencyPack.info.fileExists()) {
                    return Resources.Gui.DEFAULT_PACK_ICON;
                }
                return super.getPackIcon();
            }

            @Override
            protected Component computeDescription() {
                final Component description = this.pack.getDescription();
                if (this.pack.getPackSource() == PackSource.BUILT_IN) {
                    return this.pack.getPackSource().decorate(description);
                }
                return description;
            }
        }

        public static sealed class EditableEntry<T extends Pack> extends Entry<T> {

            public EditableEntry(final PacksConfigScreen screen, final T pack) {
                super(screen, pack);
            }

            @Override
            public LinkedList<Button> constructInteractionButtons() {
                final LinkedList<Button> buttons = new LinkedList<>();

                // Button which modifies the dependency's information
                final Resources.Sprite editIcon = Resources.Gui.Sprites.Icons.EDIT;
                final Button editButton = SpriteIconButton.builder(Component.empty(),
                        (final Button button) -> this.screen.openPackEditor(pack),
                        true)
                        .size(Button.DEFAULT_HEIGHT, Button.DEFAULT_HEIGHT)
                        .sprite(editIcon.location(), editIcon.width(), editIcon.height())
                        .build();
                editButton.setTooltip(Tooltip.create(
                        Component.translatableWithFallback(KEY + ".edit.tooltip",
                                "Edit dependency")));

                buttons.add(editButton);
                return buttons;
            }
        }

        public static final class ZipperPackEntry extends EditableEntry<ZipperPack> {

            public ZipperPackEntry(final PacksConfigScreen screen, final ZipperPack pack) {
                super(screen, pack);
            }

            @Override
            public LinkedList<Button> constructInteractionButtons() {
                final LinkedList<Button> buttons = super.constructInteractionButtons();

                // Button which deletes the dependency from the list
                final Resources.Sprite deleteIcon = Resources.Gui.Sprites.Icons.DELETE;
                final Button deleteButton = SpriteIconButton.builder(
                        Component.empty(),
                        (final Button button) -> {
                            this.screen.minecraft.setScreen(new DeleteConfirmationScreen(this.screen, this));
                        },
                        true)
                        .size(Button.DEFAULT_HEIGHT, Button.DEFAULT_HEIGHT)
                        .sprite(deleteIcon.location(), deleteIcon.width(), deleteIcon.height())
                        .build();
                deleteButton.setTooltip(Tooltip.create(
                        Component.translatableWithFallback(KEY + ".delete.tooltip",
                                "Delete dependency").withStyle(ChatFormatting.RED)));

                buttons.add(deleteButton);
                return buttons;
            }

            public static final class DeleteConfirmationScreen extends AbstractPopupScreen<PacksConfigScreen> {
                private static final int CONFIRM_CD_TICKS = 30;

                private boolean confirmed = false;
                private final Entry.ZipperPackEntry entry;
                private int elapsed = 0;
                private final StringWidget questionText;
                private final StringWidget warningText;
                private final Button confirmButton;
                private final Button backButton;
                private final Button.OnPress pressConfirm = $ -> {
                    this.confirmed = true;
                    this.onClose();
                };

                protected DeleteConfirmationScreen(final PacksConfigScreen covering,
                        final Entry.ZipperPackEntry entry) {
                    super(covering, 340, 100 + Button.DEFAULT_HEIGHT, Component.empty());
                    this.entry = entry;
                    this.font = covering.minecraft.font;
                    this.questionText = new StringWidget(Component.translatable(KEY + ".delete.popup.question"),
                            this.font);
                    this.warningText = new StringWidget(Component.translatable(KEY + ".delete.popup.warning"),
                            this.font);
                    this.confirmButton = Button
                            .builder(Component.translatable(KEY + ".delete.popup.button.confirm"), pressConfirm)
                            .size(Button.SMALL_WIDTH, Button.DEFAULT_HEIGHT)
                            .build();
                    this.backButton = Button
                            .builder(Component.translatable(KEY + ".delete.popup.button.back"), $ -> this.onClose())
                            .size(Button.SMALL_WIDTH, Button.DEFAULT_HEIGHT)
                            .build();
                }

                @Override
                public void tick() {
                    this.elapsed++;
                    this.confirmButton.active = this.elapsed >= CONFIRM_CD_TICKS;
                }

                @Override
                public void init() {
                    super.init();
                    final FrameLayout layout = new FrameLayout();
                    final LinearLayout column = LinearLayout.vertical();
                    column.addChild(this.questionText, settings -> settings.alignHorizontallyCenter());
                    column.addChild(SpacerElement.height(8));
                    column.addChild(this.warningText, settings -> settings.alignHorizontallyCenter());
                    column.addChild(SpacerElement.height(Button.DEFAULT_HEIGHT));
                    final LinearLayout buttons = LinearLayout.horizontal();
                    buttons.addChild(this.backButton);
                    buttons.addChild(SpacerElement.width(4));
                    buttons.addChild(this.confirmButton);
                    column.addChild(buttons, settings -> settings.alignHorizontallyCenter());
                    layout.addChild(column, settings -> settings.alignHorizontallyCenter().alignVerticallyMiddle());
                    layout.setPosition(this.marginX(), this.marginY());
                    layout.setMinDimensions(this.getPopupWidth(), this.getPopupHeight());
                    layout.arrangeElements();

                    this.confirmButton.active = false;
                    this.addWidget(this.questionText);
                    this.addWidget(this.warningText);
                    this.addWidget(this.backButton);
                    this.addWidget(this.confirmButton);
                }

                @Override
                public void onClose() {
                    super.onClose();
                    if (this.confirmed) {
                        this.entry.screen.zipperPacks.remove(this.entry.pack);
                        final boolean isEnabled = this.entry.pack.info.type() == PackType.CLIENT_RESOURCES
                                && this.entry.screen.minecraft.getResourcePackRepository()
                                        .getSelectedIds().contains(this.entry.pack.getId());
                        if (isEnabled) {
                            this.entry.screen.apply();
                            this.entry.screen.minecraft.reloadResourcePacks();
                        }
                        this.entry.screen.refresh();
                    }
                }

                @Override
                public void renderContent(final GuiGraphics guiGraphics, final int mouseX, final int mouseY,
                        final float partialTick) {
                    this.questionText.render(guiGraphics, mouseX, mouseY, partialTick);
                    this.warningText.render(guiGraphics, mouseX, mouseY, partialTick);
                    this.confirmButton.render(guiGraphics, mouseX, mouseY, partialTick);
                    this.backButton.render(guiGraphics, mouseX, mouseY, partialTick);

                    // Confirm button cooldown overlay
                    final float alpha = ((float) this.elapsed) / ((float) CONFIRM_CD_TICKS);
                    if (alpha < 1f) {
                        final int fillWidth = this.confirmButton.getX() + (int) (this.confirmButton.getWidth() * alpha);
                        guiGraphics.fill(this.confirmButton.getX(), this.confirmButton.getY(),
                                fillWidth, this.confirmButton.getY() + this.confirmButton.getHeight(),
                                0x55FFFFFF);
                    }
                }
            }
        }

        public static final class ModpackResourcesEntry extends Entry<ZipperPack.ModpackResources> {

            public ModpackResourcesEntry(final PacksConfigScreen screen, final ZipperPack.ModpackResources pack) {
                super(screen, pack);
            }

            @Override
            public LinkedList<Button> constructInteractionButtons() {

                final LinkedList<Button> buttons = new LinkedList<>();

                // Button which displays a help message on hover
                final Button helpButton = Button.builder(Component.literal("?"), $ -> {
                })
                        .size(Button.DEFAULT_HEIGHT, Button.DEFAULT_HEIGHT)
                        .build();
                final Tooltip helpTooltip = Tooltip.create(Component.translatable(KEY + ".modpack-resources.help"));
                helpButton.setTooltip(helpTooltip);

                buttons.add(helpButton);
                return buttons;
            }
        }

        /**
         * Entry for vanilla packs that can be converted into zipper packs
         */
        public static final class VanillaEntry extends Entry<Pack> {

            public VanillaEntry(final PacksConfigScreen screen, final Pack pack) {
                super(screen, pack);
            }

            @Override
            public LinkedList<Button> constructInteractionButtons() {

                final LinkedList<Button> buttons = new LinkedList<>();

                // Button which converts the pack into a zipper pack
                final Button.OnPress convert = $ -> this.convertToZipperPack();
                final Button convertButton = Button.builder(Component.literal("%"), convert)
                        .size(Button.DEFAULT_HEIGHT, Button.DEFAULT_HEIGHT)
                        .build();
                final Tooltip convertTooltip = Tooltip.create(Component.translatable(KEY + ".convert.tooltip"));
                convertButton.setTooltip(convertTooltip);

                buttons.add(convertButton);
                return buttons;
            }

            @Override
            public boolean alwaysShowButtons() {
                return true;
            }

            private void convertToZipperPack() {
                final Path src = this.screen.vanillaPacks.get(this.pack);
                String destFileName = src.getFileName().toString();
                if (!destFileName.endsWith(".zip")) {
                    destFileName += ".zip";
                }
                final Path dest = ZipperPackInfo.folder(this.screen.packType)
                        .resolve(destFileName);
                try {
                    Files.createDirectories(dest.getParent());
                    if (Files.isDirectory(src)) {
                        zipDirectory(src, dest);
                    } else {
                        Files.copy(src, dest, StandardCopyOption.REPLACE_EXISTING);
                    }
                } catch (final IOException e) {
                    Zipper.LOG.error("Pack conversion failed; Failed to copy file \""
                            + src + "\" to \"" + dest + "\"", e);
                    return;
                }
                final ZipperPackInfo info = new ZipperPackInfo(this.screen.packType,
                        src.getFileName().toString().replace(".zip", ""),
                        PackMode.OPTIONAL_DISABLED,
                        new EnumMap<>(ZipperPackInfo.Host.class));
                ZipperPack pack;
                try {
                    pack = ZipperPack.from(info);
                } catch (final IOException e) {
                    pack = ZipperPack.from(info, ZipperPack.TEMPLATE_META);
                }
                this.screen.zipperPacks.add(pack);
                this.screen.openPackEditor(pack);
            }

            private static void zipDirectory(final Path src, final Path dest)
                    throws IOException {
                final Path tmpFile = Files.createTempFile(dest.getParent(),
                        dest.getFileName().toString(), ".tmp");
                try {
                    try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(tmpFile));
                            Stream<Path> paths = Files.walk(src)) {
                        for (final Path path : (Iterable<Path>) paths::iterator) {
                            if (Files.isDirectory(path))
                                continue;
                            final String entryName = src.relativize(path).toString()
                                    .replace(path.getFileSystem().getSeparator(), "/");
                            zip.putNextEntry(new ZipEntry(entryName));
                            Files.copy(path, zip);
                            zip.closeEntry();
                        }
                    }
                    Files.move(tmpFile, dest, StandardCopyOption.REPLACE_EXISTING);
                } finally {
                    Files.deleteIfExists(tmpFile);
                }
            }
        }
    }
}
