package cn.kycraft.kuayue.signal.mixins;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link SignalBoundaryMixin} 的接线与隔离检查：
 * 确保它在 {@code kuayue-signal.mixins.json} 的独立包中注册、不与 core 重复声明，
 * 且不依赖 {@code Blocks.AIR} 避免拆除竞态。
 */
class SignalBoundaryMixinConfigTest {

    private static final Path MIXIN_CONFIG = Path.of("src/main/resources/kuayue-signal.mixins.json");
    private static final Path CORE_MIXIN_CONFIG = Path.of("../core/src/main/resources/kuayue.mixins.json");
    private static final Path MIXIN_CLASS = Path.of(
            "build/classes/java/main/cn/kycraft/kuayue/signal/mixins/SignalBoundaryMixin.class");

    @Test
    void mixinConfigRegistersSignalBoundaryMixinWithoutCoreDuplicate() throws IOException {
        String config = Files.readString(MIXIN_CONFIG);
        String coreConfig = Files.readString(CORE_MIXIN_CONFIG);

        assertTrue(config.contains("\"package\": \"cn.kycraft.kuayue.signal.mixins\""));
        assertTrue(config.contains("\"required\": true"));
        assertTrue(config.contains("\"SignalBoundaryMixin\""),
                "mixin 不在 kuayue-signal.mixins.json 的 mixins 里就不会被加载: " + config);
        assertFalse(coreConfig.contains("\"SignalBoundaryMixin\""),
                "core kuayue.mixins.json 不得重复声明 SignalBoundaryMixin");
    }

    @Test
    void compiledMixinTargetsSignalBoundaryAndAvoidsAirRace() throws IOException {
        assertTrue(Files.isRegularFile(MIXIN_CLASS), "mixin 类没有编译进产物: " + MIXIN_CLASS);
        String bytecode = new String(Files.readAllBytes(MIXIN_CLASS), StandardCharsets.ISO_8859_1);

        assertTrue(bytecode.contains("com/simibubi/create/content/trains/signal/SignalBoundary"),
                "@Mixin(SignalBoundary.class) 没编进 mixin 类");
        assertTrue(bytecode.contains("blockEntityAdded"),
                "@WrapMethod 的目标方法名没编进 mixin 类");
        assertFalse(bytecode.contains("net/minecraft/world/level/block/Blocks"),
                "SignalBoundaryMixin 不得用 Blocks.AIR 作为判定条件");
    }
}
