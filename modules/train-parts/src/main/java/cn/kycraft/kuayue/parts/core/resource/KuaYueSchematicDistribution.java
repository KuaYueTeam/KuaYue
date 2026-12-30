package cn.kycraft.kuayue.parts.core.resource;

import cn.kycraft.kuayue.KuaYue;
import com.google.common.hash.Hashing;
import com.google.common.io.MoreFiles;
import com.mojang.logging.LogUtils;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import cn.kycraft.lattice.core.resource.Resources;
import cn.kycraft.lattice.inject.class_loader.BeanOnlyIn;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.Set;

/** Copies bundled Create schematics into the client's schematics directory. */
@Context
@BeanOnlyIn.Client
public final class KuaYueSchematicDistribution {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final ResourceLocation BUNDLED_SCHEMATICS =
            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "schematic");
    private static final Path OUTPUT_DIRECTORY = Path.of("schematics");

    // Only replace byte-for-byte copies of previously shipped schematics under their original names.
    private static final Map<String, Set<String>> LEGACY_SHA256 = Map.of(
            "df11.nbt", Set.of("836e7544c50c8ac50b40d8321e4ddeb9efe1a10c6c52b1931c5077bc29e9ccd2"),
            "df11g.nbt", Set.of(
                    "22ad83cb2ca974eec2b831b30c100bd18f0178cf216fcfa88afda7343658add9",
                    "96477d62f2421dd0427bfa6349182f3d32c26501ad8225092b183a72bb219573"),
            "df21_early.nbt", Set.of("53fa6d5fc1a775695cc41258e7c1ccd52755c60a1801fdd98a0f6dfa1cb2fbd6"),
            "df21_modern.nbt", Set.of("5946cb76bb13fe0c8ad8022a1cdd3e3fa892cc3a25d715b7383f01c9be3388ae"),
            "hxd3d.nbt", Set.of("a1a7f0772897a076a91941b34db41a823e539b9c0813a336a05abb6d5426125c"),
            "ss3.nbt", Set.of("a36270329ded497834d8e896b5d591c5e9516f63c946d6977fd01ba4f65e40d2"),
            "ss8.nbt", Set.of("a887cc35e9d347e7ffc03b0d5ccda4d70a94e0ca3e211a2ae0c73dbf6c4633dc")
    );

    @Inject
    @Named("modEventBus")
    IEventBus modEventBus;

    @PostConstruct
    void init() {
        modEventBus.addListener(this::onClientSetup);
    }

    private void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(KuaYueSchematicDistribution::distribute);
    }

    static void distribute() {
        int discovered = 0;
        int distributed = 0;
        int skipped = 0;
        int failed = 0;

        try {
            Map<String, Resource> resources = Resources.getResources(BUNDLED_SCHEMATICS, false);
            discovered = resources.size();
            Files.createDirectories(OUTPUT_DIRECTORY);

            for (Map.Entry<String, Resource> entry : resources.entrySet()) {
                Path target = OUTPUT_DIRECTORY.resolve(entry.getKey()).normalize();
                if (!target.startsWith(OUTPUT_DIRECTORY) || !target.getFileName().toString().endsWith(".nbt")) {
                    failed++;
                    LOGGER.warn("Ignoring invalid bundled schematic path '{}'", entry.getKey());
                    continue;
                }
                try {
                    if (Files.notExists(target, LinkOption.NOFOLLOW_LINKS)) {
                        try (InputStream input = entry.getValue().open()) {
                            Files.copy(input, target);
                        }
                    } else if (isLegacyOriginal(entry.getKey(), target)) {
                        replaceBundledSchematic(entry.getValue(), target);
                    } else {
                        skipped++;
                        continue;
                    }
                    distributed++;
                } catch (IOException failure) {
                    failed++;
                    LOGGER.warn("Unable to distribute bundled schematic '{}'", entry.getKey(), failure);
                }
            }
        } catch (IOException failure) {
            failed++;
            LOGGER.error("Unable to discover bundled KuaYue schematics", failure);
        }

        LOGGER.info(
                "Schematic distribution finished. discovered: {}, distributed: {}, skipped: {}, failed: {}",
                discovered,
                distributed,
                skipped,
                failed
        );
    }

    private static boolean isLegacyOriginal(String name, Path target) throws IOException {
        Set<String> originals = LEGACY_SHA256.get(name);
        if (originals == null || !Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) return false;
        String digest = MoreFiles.asByteSource(target).hash(Hashing.sha256()).toString();
        return originals.contains(digest);
    }

    private static void replaceBundledSchematic(Resource resource, Path target) throws IOException {
        Path replacement = Files.createTempFile(target.getParent(), "." + target.getFileName(), ".tmp");
        try (InputStream input = resource.open()) {
            Files.copy(input, replacement, StandardCopyOption.REPLACE_EXISTING);
            Files.move(replacement, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(replacement);
        }
    }
}
