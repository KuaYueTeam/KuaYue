package cn.kycraft.kuayue.coupling.conductor;

import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

public final class ConductorCandidateRegistry {

    private static final List<ConductorCandidateMatcher> MATCHERS = new CopyOnWriteArrayList<>();

    private ConductorCandidateRegistry() {}

    public static void register(ConductorCandidateMatcher matcher) {
        MATCHERS.add(Objects.requireNonNull(matcher, "matcher"));
    }

    public static @Nullable ConductorProvider getProvider(BlockState state) {
        if (state.getBlock() instanceof ConductorProvider provider) {
            return provider;
        }
        for (ConductorCandidateMatcher matcher : MATCHERS) {
            ConductorProvider provider = matcher.match(state);
            if (provider != null) {
                return provider;
            }
        }
        return null;
    }

    public static void registerTag(TagKey<Block> tag, ConductorProvider provider) {
        Objects.requireNonNull(tag, "tag");
        Objects.requireNonNull(provider, "provider");
        register(state -> state.is(tag) ? provider : null);
    }

    public static void registerBlock(Block block, ConductorProvider provider) {
        Objects.requireNonNull(block, "block");
        Objects.requireNonNull(provider, "provider");
        register(state -> state.is(block) ? provider : null);
    }

    public static void registerBlock(Class<? extends Block> blockClass, ConductorProvider provider) {
        Objects.requireNonNull(blockClass, "blockClass");
        Objects.requireNonNull(provider, "provider");
        register(state -> blockClass.isInstance(state.getBlock()) ? provider : null);
    }

    public static void registerInterface(Class<?> interfaceClass, ConductorProvider provider) {
        Objects.requireNonNull(interfaceClass, "interfaceClass");
        Objects.requireNonNull(provider, "provider");
        register(state -> interfaceClass.isInstance(state.getBlock()) ? provider : null);
    }

    public static void registerBlockState(Predicate<BlockState> predicate, ConductorProvider provider) {
        Objects.requireNonNull(predicate, "predicate");
        Objects.requireNonNull(provider, "provider");
        register(state -> predicate.test(state) ? provider : null);
    }
}
