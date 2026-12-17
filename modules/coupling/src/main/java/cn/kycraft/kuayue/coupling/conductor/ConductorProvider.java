package cn.kycraft.kuayue.coupling.conductor;

import org.jetbrains.annotations.NotNull;

public interface ConductorProvider {

    @NotNull
    ConductorType getType();

    @NotNull
    Conductable modifyConductor(@NotNull Conductable rawConductor);
}
