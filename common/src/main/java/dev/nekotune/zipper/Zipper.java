package dev.nekotune.zipper;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import dev.nekotune.zipper.DownloadManager.Download;
import dev.nekotune.zipper.definition.ZipperPackInfo;
import dev.nekotune.zipper.definition.PackMode;
import dev.nekotune.zipper.definition.ZipperPack;
import dev.nekotune.zipper.definition.ZipperPack.ModpackResources;
import dev.nekotune.zipper.platform.Services;
import dev.nekotune.zipper.platform.services.IPlatformHelper;
import dev.nekotune.zipper.platform.services.IPlatformHelper.Dist;
import dev.nekotune.zipper.server.ServerZipper;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.validation.DirectoryValidator;

public final class Zipper {

    public static final String MOD_ID = "zipper";
    public static final String MOD_NAME = "Zipper";
    public static final Logger LOG = LoggerFactory.getLogger(MOD_NAME);

    /**
     * The versions of Minecraft that this mod can run on.
     */
    public static final String[] MC_VERSIONS = {
            "1.21.1"
    };

    public static final String[] GAME_RESOURCES = new String[] {
            "mod_resources", "mod_data", "vanilla"
    };

    public static void init() {
        final IPlatformHelper platform = Services.PLATFORM.get();
        if (platform.dist() == Dist.SERVER) {
            ServerZipper.init();
        }

        // Download dependencies
        (new DownloadTaskThread()).start();
    }

    /**
     * Utility to create a server data pack repository without a server.
     * 
     * @return Server data pack repository
     */
    public static PackRepository createServerDataRepository() {
        final Path gameDir = Services.PLATFORM.get().getGameDirectory();
        final DirectoryValidator validator = LevelStorageSource
                .parseValidator(gameDir.resolve(LevelStorageSource.ALLOWED_SYMLINKS_CONFIG_NAME));
        return ServerPacksSource.createPackRepository(gameDir.resolve("datapacks"), validator);
    }

    /**
     * Utility method to order a collection of packs as they would be when enabled.
     * 
     * @param packs The initial, unordered collection of packs to order.
     * @return The ordered list of packs.
     */
    public static LinkedList<Pack> sortPacks(final Collection<Pack> packs) {
        final LinkedList<Pack> orderedPacks = new LinkedList<>(packs);

        // Sort packs into ordered lists
        final LinkedList<Pack> gameResources = new LinkedList<>();
        final LinkedList<Pack> forcedDependencies = new LinkedList<>();
        final HashSet<Pack> removedPacks = new HashSet<>();
        for (final Pack pack : packs) {
            final String id = pack.getId();
            if (pack instanceof final ZipperPack dependency) {
                if (pack instanceof ModpackResources)
                    continue;
                switch (dependency.info.mode()) {
                    case FORCED:
                        forcedDependencies.add(pack);
                        break;
                    default:
                        break;
                }
            } else if (Set.of(GAME_RESOURCES).contains(id)) {
                gameResources.add(pack);
            } else if (Config.INSTANCE.packOverrides.get(id) == PackMode.FORCED) {
                forcedDependencies.add(pack);
            } else if (Config.INSTANCE.packOverrides.get(id) == PackMode.DISABLED) {
                removedPacks.add(pack);
            }
        }

        // Forcibly disable/remove packs marked for removal
        orderedPacks.removeAll(removedPacks);

        // Sort forced dependency packs as defined in the configuration
        forcedDependencies.sort(Comparator.<Pack>comparingInt(p -> {
            final int loadOrder = Config.INSTANCE.getLoadOrder(p);
            if (loadOrder == -1) {
                return Config.INSTANCE.orderedPackIDs.size();
            }
            return loadOrder;
        }).reversed());

        // Remove and re-insert forced dependency packs after modpack resources
        final LinkedList<Pack> afterModpackResources = new LinkedList<>();
        if (Config.INSTANCE.condenseGameResources)
            afterModpackResources.addAll(gameResources);
        afterModpackResources.addAll(forcedDependencies);
        orderedPacks.removeAll(afterModpackResources);
        int i = 0;
        while (i < orderedPacks.size()) {
            final Pack candidate = orderedPacks.get(i);
            Zipper.LOG.debug("[PackRepositoryMixin] Dependency pack insert index shifted after pack \""
                    + candidate.getId() + "\" to position " + i);
            if (candidate instanceof ModpackResources)
                break;
            i++;
        }
        orderedPacks.addAll(i, afterModpackResources);
        Zipper.LOG.debug("[PackRepositoryMixin] Inserted " + afterModpackResources.size()
                + " dependency packs at position " + i);

        return orderedPacks;
    }

    /**
     * Utility method to automatically assign overrides to built-in packs.
     * 
     * @param repo The pack repository to set up
     * @param type The type of packs in the repository
     */
    public static void assignOverrides(final PackRepository repo, final PackType type) {
        final Set<String> gameResourceIds = Set.of(Zipper.GAME_RESOURCES);
        for (final Pack pack : repo.getAvailablePacks()) {
            if (pack instanceof ZipperPack
                    || gameResourceIds.contains(pack.getId()))
                continue;
            final PackSource source = pack.getPackSource();
            if (source != PackSource.BUILT_IN
                    && source != PackSource.FEATURE)
                continue;
            final PackMode defaultMode;
            if (pack.isRequired()) {
                defaultMode = PackMode.OPTIONAL_ENABLED;
                Config.INSTANCE.orderedPackIDs.add(pack.getId());
            } else {
                defaultMode = PackMode.OPTIONAL_DISABLED;
            }
            Config.INSTANCE.packOverrides.computeIfAbsent(pack.getId(), $ -> defaultMode);
        }
        Config.INSTANCE.save();
    }

    /**
     * Utility method to automatically enable zipper packs marked as
     * OPTIONAL_ENABLED.
     * 
     * @param repo The pack repository to set up
     * @param type The type of packs in the repository
     */
    public static void enableOptionals(final PackRepository repo, final PackType type) {
        repo.reload();
        final List<ZipperPackInfo> optionalEnabled = DownloadManager.getDownloaded().stream()
                .filter(dependency -> dependency.mode() == PackMode.OPTIONAL_ENABLED
                        && dependency.type() == type)
                .toList();
        final Set<String> selectedPacks = new LinkedHashSet<>(repo.getSelectedIds());
        selectedPacks.addAll(optionalEnabled.stream()
                .sorted(Comparator.comparingInt(v -> Config.INSTANCE.getLoadOrder(v)))
                .map(ZipperPackInfo::packId)
                .toList());
        repo.setSelected(selectedPacks);
    }

    /**
     * Task thread to handle downloading dependencies separately from the main
     * thread.
     * 
     * @see DownloadManager
     */
    public static final class DownloadTaskThread extends Thread {

        private final List<ZipperPackInfo> targets;

        private DownloadTaskThread() {

            // Build a list of download targets, excluding those already downloaded
            this.targets = new ArrayList<>(Config.INSTANCE.dependencies.stream()
                    .filter(target -> {
                        final boolean isWebDependency = !target.downloadSlugs().values().stream()
                                .allMatch(String::isBlank);
                        return isWebDependency && !target.fileExists();
                    }).toList());
        }

        @Override
        public void run() {
            Zipper.LOG.debug("[Zipper] [Download Thread] Thread started");
            final Download threads = DownloadManager.dispatch(targets);
            final long startTime = System.currentTimeMillis();
            Zipper.LOG.debug("[Zipper] [Download Thread] Downloading dependencies...");
            try {
                threads.await();
            } catch (final InterruptedException e) {
                Zipper.LOG.error("[Zipper] [Download Thread] Dependencies download FAILURE; ", e);
                Thread.currentThread().interrupt();
                return;
            }
            final long downloadTime = System.currentTimeMillis() - startTime;

            // Report successful download
            String report = "[Zipper] [Download Thread] Dependencies download SUCCESS; Took " + downloadTime
                    + " ms; Downloaded: [ ";
            for (final ZipperPackInfo target : DownloadManager.getDownloaded()) {
                report += target.fileName() + ", ";
            }
            report = (report + "]").replace(", ]", " ]");
            Zipper.LOG.debug(report);
        }
    }
}
