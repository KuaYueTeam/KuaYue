package cn.kycraft.kuayue.parts.core.resource;

import cn.kycraft.kuayue.KuaYue;
import com.google.common.hash.HashCode;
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
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;

/** Copies bundled Create schematics into the client's schematics directory. */
@Context
@BeanOnlyIn.Client
public final class KuaYueSchematicDistribution {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final ResourceLocation BUNDLED_SCHEMATICS =
            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "schematic");
    private static final Path OUTPUT_DIRECTORY = Path.of("schematics");
    private static final Path DF11G_SCHEMATIC = OUTPUT_DIRECTORY.resolve("df11g.nbt");
    private static final HashCode LEGACY_DF11G = HashCode.fromString(
            "22ad83cb2ca974eec2b831b30c100bd18f0178cf216fcfa88afda7343658add9");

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
                    if (Files.exists(target)) {
                        if (target.equals(DF11G_SCHEMATIC) && Files.isRegularFile(target)
                                && MoreFiles.asByteSource(target).hash(Hashing.sha256()).equals(LEGACY_DF11G)) {
                            replaceBundledSchematic(entry.getValue(), target);
                            distributed++;
                        } else {
                            skipped++;
                        }
                        continue;
                    }
                    try (InputStream input = entry.getValue().open()) {
                        Files.copy(input, target);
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

    private static void replaceBundledSchematic(Resource resource, Path target) throws IOException {
        Path replacement = Files.createTempFile(target.getParent(), ".df11g-", ".nbt.tmp");
        try (InputStream input = resource.open()) {
            Files.copy(input, replacement, StandardCopyOption.REPLACE_EXISTING);
            Files.move(replacement, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(replacement);
        }
    }
}
