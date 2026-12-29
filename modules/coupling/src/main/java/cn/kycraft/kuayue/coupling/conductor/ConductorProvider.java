package cn.kycraft.kuayue.coupling.conductor;

import cn.kycraft.kuayue.coupling.attachment.TrainLine;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Supplies a mechanical coupler {@link ConductorType}, optional {@link Conductable} customization,
 * and the mechanical {@link TrainLine} mounted on {@code CarriagePorts} during scanning.
 */
public interface ConductorProvider {

    @NotNull
    ConductorType getType();

    @NotNull
    Conductable modifyConductor(@NotNull Conductable rawConductor);

    /**
     * Returns the mechanical {@link TrainLine} exposed on {@code CarriagePorts} for blocks matched
     * by this provider, or {@code null} when no physical mechanical port should be mounted.
     *
     * <p>By default, all non-{@link AllConductorTypes#DUMMY} providers expose
     * {@link TrainLine#COUPLER} so every mechanical coupler type participates consistently in
     * line-connectivity queries and vehicle diagnostics.
     */
    default @Nullable TrainLine mechanicalLine() {
        return getType().equals(AllConductorTypes.DUMMY) ? null : TrainLine.COUPLER;
    }
}
