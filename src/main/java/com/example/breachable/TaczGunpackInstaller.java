package com.example.breachable;

import com.mojang.logging.LogUtils;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.AddPackFindersEvent;
import net.neoforged.neoforgespi.locating.IModFile;
import org.slf4j.Logger;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Automatically installs and updates Breachable's bundled TaCZ weapon addon as an
 * UNPACKED folder (<gameDir>/tacz/breachable_guns/) directly from mod resources (breachable_tacz_pack/).
 *
 * Ordering & first-launch safety:
 * - TaCZ is a hard dependency (ordering = "AFTER" in neoforge.mods.toml), so TaCZ's own constructor
 *   creates <gameDir>/tacz/ and tacz_default_gun FIRST on a clean start.
 * - Hooked on AddPackFindersEvent (EventPriority.HIGHEST) so the unpacked folder is already on disk
 *   BEFORE TaCZ registers gunpack resource/data packs (ensuring lang keys, slot/HUD icons, models,
 *   animations, and data all load cleanly on the very first launch!).
 * - Automatically removes any legacy breachable_tacz_addon.zip so no conflicting zip stays in tacz/.
 * - Uses a SHA-256 stamp (.breachable_sha256) so unchanged packs skip disk writes in <1 ms, while
 *   newly added guns or updated animations sync automatically on next launch.
 */
public final class TaczGunpackInstaller {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String RESOURCE_ROOT = "breachable_tacz_pack";
    private static final String TARGET_DIR_NAME = "breachable_guns";
    private static final String LEGACY_ZIP_NAME = "breachable_tacz_addon.zip";
    private static final String HASH_FILE_NAME = ".breachable_sha256";
    private static volatile boolean syncedThisLaunch = false;

    private TaczGunpackInstaller() {}

    /** Runs before TaCZ's AddPackFindersEvent so unpacked assets (lang & textures) load on launch #1! */
    public static void onAddPackFinders(AddPackFindersEvent event) {
        installOrUpdateBundledPack();
    }

    /** Safety fallback during common setup (no-op if already synced during AddPackFindersEvent). */
    public static void onCommonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(TaczGunpackInstaller::installOrUpdateBundledPack);
    }

    public static synchronized void installOrUpdateBundledPack() {
        if (syncedThisLaunch) {
            return;
        }
        if (Wave8Config.SPEC.isLoaded() && !Wave8Config.TACZ_BUNDLED_PACK_AUTO_INSTALL.get()) {
            return;
        }

        try {
            Map<String, byte[]> packEntries = collectBundledResources();
            if (packEntries.isEmpty()) {
                LOGGER.warn("[Breachable] No bundled TaCZ addon files found under '{}'.", RESOURCE_ROOT);
                return;
            }

            Path taczDir = FMLPaths.GAMEDIR.get().resolve("tacz");
            Files.createDirectories(taczDir);

            // Clean up legacy zip from older builds so TaCZ loads strictly from the unpacked folder!
            Path legacyZip = taczDir.resolve(LEGACY_ZIP_NAME);
            if (Files.exists(legacyZip)) {
                try {
                    Files.deleteIfExists(legacyZip);
                    LOGGER.info("[Breachable] Removed legacy '{}', migrating to unpacked folder '{}'.",
                            LEGACY_ZIP_NAME, TARGET_DIR_NAME);
                } catch (IOException ignored) {}
            }

            Path targetDir = taczDir.resolve(TARGET_DIR_NAME);
            Path hashFile = targetDir.resolve(HASH_FILE_NAME);
            String expectedHash = computeSha256(packEntries);

            // Fast-path: skip disk writes if folder & hash already match and gunpack.meta.json is intact
            if (Files.isDirectory(targetDir)
                    && Files.isRegularFile(targetDir.resolve("gunpack.meta.json"))
                    && Files.isRegularFile(hashFile)) {
                String existingHash = Files.readString(hashFile, StandardCharsets.UTF_8).trim();
                if (expectedHash.equals(existingHash)) {
                    syncedThisLaunch = true;
                    return;
                }
            }

            // Replace unpacked folder cleanly so deleted/renamed files never linger as stale ghosts
            if (Files.exists(targetDir)) {
                deleteDirectoryRecursively(targetDir);
            }
            Files.createDirectories(targetDir);

            for (Map.Entry<String, byte[]> entry : packEntries.entrySet()) {
                Path outPath = targetDir.resolve(entry.getKey()).normalize();
                if (!outPath.startsWith(targetDir)) {
                    continue; // Zip-slip safety
                }
                Path parent = outPath.getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
                Files.write(outPath, entry.getValue());
            }
            Files.writeString(hashFile, expectedHash + "\n", StandardCharsets.UTF_8);

            syncedThisLaunch = true;
            LOGGER.info("[Breachable] Installed/updated unpacked TaCZ gunpack '{}' ({} files).",
                    targetDir.toAbsolutePath(), packEntries.size());
        } catch (Throwable t) {
            LOGGER.error("[Breachable] Failed to install unpacked TaCZ gunpack.", t);
        }
    }

    private static void deleteDirectoryRecursively(Path dir) throws IOException {
        try (Stream<Path> walk = Files.walk(dir)) {
            List<Path> paths = new ArrayList<>();
            walk.forEach(paths::add);
            paths.sort(Comparator.reverseOrder());
            for (Path p : paths) {
                Files.deleteIfExists(p);
            }
        }
    }

    /** Dynamically scans every file in resources/breachable_tacz_pack/ (falls back to _manifest.txt). */
    private static Map<String, byte[]> collectBundledResources() throws IOException {
        Map<String, byte[]> entries = new TreeMap<>();

        Optional<? extends ModContainer> opt = ModList.get().getModContainerById(Breachable.MOD_ID);
        if (opt.isPresent()) {
            IModFile modFile = opt.get().getModInfo().getOwningFile().getFile();
            Path root = modFile.findResource(RESOURCE_ROOT);
            if (root != null && Files.isDirectory(root)) {
                List<Path> found = new ArrayList<>();
                try (Stream<Path> walk = Files.walk(root)) {
                    walk.filter(Files::isRegularFile).forEach(found::add);
                }
                found.sort(Comparator.comparing(p -> root.relativize(p).toString().replace('\\', '/')));
                for (Path p : found) {
                    String rel = root.relativize(p).toString().replace('\\', '/');
                    if (rel.equals("_manifest.txt") || rel.startsWith(".") || rel.endsWith(".DS_Store")) {
                        continue;
                    }
                    entries.put(rel, Files.readAllBytes(p));
                }
            }
        }

        if (!entries.isEmpty()) {
            return entries;
        }

        ClassLoader cl = TaczGunpackInstaller.class.getClassLoader();
        try (InputStream mf = cl.getResourceAsStream(RESOURCE_ROOT + "/_manifest.txt")) {
            if (mf == null) return entries;
            try (BufferedReader br = new BufferedReader(new InputStreamReader(mf, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    String rel = line.trim().replace('\\', '/');
                    if (rel.isEmpty() || rel.startsWith("#")) continue;
                    try (InputStream in = cl.getResourceAsStream(RESOURCE_ROOT + "/" + rel)) {
                        if (in != null) {
                            entries.put(rel, in.readAllBytes());
                        }
                    }
                }
            }
        }
        return entries;
    }

    private static String computeSha256(Map<String, byte[]> entries) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        for (Map.Entry<String, byte[]> e : entries.entrySet()) {
            md.update(e.getKey().getBytes(StandardCharsets.UTF_8));
            md.update((byte) 0);
            md.update(e.getValue());
            md.update((byte) 0);
        }
        return HexFormat.of().formatHex(md.digest());
    }
}
