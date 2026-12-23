package cn.kycraft.kuayue.driving;

import net.minecraft.network.FriendlyByteBuf;
import java.util.Objects;

/** Per-menu synchronization. The sender decides initialization before serialization; codecs are
 * stateless. Minecraft's ordered connection carries init and its first runtime atomically.
 * A new CabMenu owns new sender/receiver instances, never a global configuration cache.
 */
public final class LkjCurveSync {
    private LkjCurveSync() {}

    public record Update(LkjCurve.Status status,
                         LkjCurveInput.Configuration initialization, LkjCurveInput.Runtime runtime) {
        public Update {
            Objects.requireNonNull(status);
            if (status == LkjCurve.Status.READY) {
                Objects.requireNonNull(runtime);
            } else if (initialization != null || runtime != null) {
                throw new IllegalArgumentException("unavailable update has parameters");
            }
        }
    }

    public static final class Sender {
        final LkjHistorySync.Sender history = new LkjHistorySync.Sender();
        private LkjCurveInput.Configuration configuration;

        /** Called only after the complete logical Cab View has changed and will be sent. */
        public Update update(LkjCurveInput input) {
            if (input.status() != LkjCurve.Status.READY) {
                configuration = null;
                return new Update(input.status(), null, null);
            }
            boolean initialize = !input.configuration().equals(configuration);
            if (initialize) {
                configuration = input.configuration();
            }
            return new Update(input.status(), initialize ? configuration : null, input.runtime());
        }
    }

    public static final class Receiver {
        final LkjHistorySync.Receiver history = new LkjHistorySync.Receiver();
        private LkjCurveInput.Configuration configuration;

        public LkjCurveInput accept(Update update) {
            if (update.status() != LkjCurve.Status.READY) {
                configuration = null;
                return LkjCurveInput.unavailable(update.status());
            }
            if (update.initialization() != null) configuration = update.initialization();
            if (configuration == null) return invalidate();
            try {
                return new LkjCurveInput(LkjCurve.Status.READY, configuration, update.runtime());
            } catch (IllegalArgumentException unsupported) {
                configuration = null;
                return LkjCurveInput.unavailable(LkjCurve.Status.DATA_UNSUPPORTED);
            }
        }

        private LkjCurveInput invalidate() {
            configuration = null;
            return LkjCurveInput.unavailable(LkjCurve.Status.CONFIGURATION_UNAVAILABLE);
        }
    }

    public static void write(FriendlyByteBuf b, Update update) {
        b.writeEnum(update.status());
        if (update.status() != LkjCurve.Status.READY) return;
        b.writeBoolean(update.initialization() != null);
        if (update.initialization() != null) LkjCurveInput.writeConfiguration(b, update.initialization());
        LkjCurveInput.writeRuntime(b, update.runtime());
    }

    public static Update read(FriendlyByteBuf b) {
        var status = b.readEnum(LkjCurve.Status.class);
        if (status != LkjCurve.Status.READY) return new Update(status, null, null);
        var initialization = b.readBoolean() ? LkjCurveInput.readConfiguration(b) : null;
        return new Update(status, initialization, LkjCurveInput.readRuntime(b));
    }
}
