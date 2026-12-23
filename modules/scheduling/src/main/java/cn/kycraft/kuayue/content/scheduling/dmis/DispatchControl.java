package cn.kycraft.kuayue.content.scheduling.dmis;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Reserved DMIS requests. No network payload, workstation action or interlocking permission is
 * registered. IDs are installation/survey identities, never display names or drawing positions.
 */
public final class DispatchControl {
    private DispatchControl() {}

    /** Future requests must be correlated with both the intended host and the local sheet. */
    public sealed interface Command permits SetRoute, CancelRoute {
        UUID requestId();

        UUID hostId();

        UUID sheetId();
    }

    /** A route request names its start, any intermediate buttons and its terminus in order. */
    public record SetRoute(UUID requestId, UUID hostId, UUID sheetId, List<String> buttonIds)
            implements Command {
        public SetRoute {
            Objects.requireNonNull(requestId);
            Objects.requireNonNull(hostId);
            Objects.requireNonNull(sheetId);
            buttonIds = List.copyOf(buttonIds);
            if (buttonIds.size() < 2 || buttonIds.stream().anyMatch(String::isBlank))
                throw new IllegalArgumentException("进路按钮不完整");
        }
    }

    /** Normal cancellation only. Emergency releases are never dispatch commands. */
    public record CancelRoute(UUID requestId, UUID hostId, UUID sheetId, String startButtonId)
            implements Command {
        public CancelRoute {
            Objects.requireNonNull(requestId);
            Objects.requireNonNull(hostId);
            Objects.requireNonNull(sheetId);
            if (startButtonId == null || startButtonId.isBlank())
                throw new IllegalArgumentException("缺少始端按钮");
        }
    }
}
