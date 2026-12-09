package cn.kycraft.kuayue.coupling.conductor;

import org.jetbrains.annotations.NotNull;

import java.util.Objects;

public final class DefaultConductorProvider implements ConductorProvider {

    public static final DefaultConductorProvider SIMPLE = new DefaultConductorProvider(AllConductorTypes.SIMPLE, 0.0f);
    public static final DefaultConductorProvider JAN = new DefaultConductorProvider(AllConductorTypes.JAN, 0.0f);
    public static final DefaultConductorProvider LINK = new DefaultConductorProvider(AllConductorTypes.LINK, 0.0f);
    public static final DefaultConductorProvider SCREW_LINK = new DefaultConductorProvider(AllConductorTypes.SCREW_LINK, 0.0f);
    public static final DefaultConductorProvider LINKLESS = new DefaultConductorProvider(AllConductorTypes.LINKLESS, 0.0f);

    private final ConductorType type;
    private final float defaultOffset;

    public DefaultConductorProvider(ConductorType type, float defaultOffset) {
        this.type = Objects.requireNonNull(type, "type");
        this.defaultOffset = defaultOffset;
    }

    @Override
    public @NotNull ConductorType getType() {
        return type;
    }

    @Override
    public @NotNull Conductable modifyConductor(@NotNull Conductable rawConductor) {
        if (defaultOffset != 0.0f) {
            rawConductor.setOffset(defaultOffset);
        }
        return rawConductor;
    }

    public static void registerBuiltinTags() {
        ConductorCandidateRegistry.registerTag(CouplingBlockTags.SIMPLE, SIMPLE);
        ConductorCandidateRegistry.registerTag(CouplingBlockTags.JAN, JAN);
        ConductorCandidateRegistry.registerTag(CouplingBlockTags.LINK, LINK);
        ConductorCandidateRegistry.registerTag(CouplingBlockTags.SCREW_LINK, SCREW_LINK);
        ConductorCandidateRegistry.registerTag(CouplingBlockTags.LINKLESS, LINKLESS);
    }
}
