package cn.kycraft.kuayue.driving.editor;

import static cn.kycraft.kuayue.driving.data.LkjData.*;

import cn.kycraft.kuayue.driving.data.LkjBranchEdits;
import cn.kycraft.kuayue.driving.data.LkjBranches;
import cn.kycraft.kuayue.driving.data.LkjData;

import java.util.*;

import net.minecraft.network.chat.Component;

/**
 * Pure decisions of the 支 dialog and the per-stock branch list.
 *
 * <p>The layout calls these directly, so the behaviour tested here is the behaviour the user gets;
 * only widget construction stays in {@link CompilerLayout} because it needs a client.
 */
final class CompilerBranches {
    private CompilerBranches() {}

    /** Visible rows of the per-stock list; five fit without scrolling. */
    static final int VISIBLE = 5;

    /** One candidate as the dialog's reference control needs it. */
    record Candidate(String id, String label) {}

    /** Exit-signal candidates of the target journey and direction in the source stock's station. */
    static List<Candidate> candidates(
            LkjData.Project project, Track track, int journey, LineDirection direction) {
        if (track == null) return List.of();
        var result = new ArrayList<Candidate>();
        for (var signal : LkjBranches.matching(project, track, journey, direction, ""))
            result.add(new Candidate(signal.id().toString(), describe(signal)));
        return List.copyOf(result);
    }

    static String describe(Signal signal) {
        String kind = Component.translatable("screen.kuayue.compiler.signal_kind."
                + signal.kind().name().toLowerCase(Locale.ROOT)).getString();
        return signal.number() + " · " + kind + " · " + trim(signal.at()) + "m";
    }

    private static String trim(double value) {
        return java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }

    /**
     * The selection after a candidate change: a still-present identity is kept, otherwise the
     * unique same-named target is the only automatic default, otherwise nothing is selected.
     * A shared name (even at one coordinate) is never guessed.
     */
    static String nextSelection(
            String current, List<Candidate> candidates, Optional<Signal> implicit) {
        if (current != null && !current.isBlank()
                && candidates.stream().anyMatch(candidate -> candidate.id().equals(current)))
            return current;
        var fallback = implicit.map(signal -> signal.id().toString()).orElse("");
        boolean present = candidates.stream().anyMatch(candidate -> candidate.id().equals(fallback));
        return present ? fallback : "";
    }

    /**
     * Scrolled window of the stock's own list. The offset is clamped so a deleted row never leaves
     * the list showing an empty page.
     */
    static int windowStart(int size, int offset) {
        return windowStart(size, offset, VISIBLE);
    }

    /** Same clamp for a dock whose visible row count differs from the dialog's. */
    static int windowStart(int size, int offset, int visible) {
        return Math.clamp(offset, 0, Math.max(0, size - Math.max(1, visible)));
    }

    /** Row indices currently visible, in display order. */
    static List<Integer> visible(int size, int offset) {
        int start = windowStart(size, offset);
        var rows = new ArrayList<Integer>();
        for (int i = 0; i < VISIBLE && start + i < size; i++) rows.add(start + i);
        return List.copyOf(rows);
    }

    /** "支 X 转 Y 上行 信号 Z" for one row of this stock's own list. */
    static String rowText(LkjData.Project project, Track track, Choice choice) {
        var target = project.route(choice.routeId()).orElse(null);
        if (target == null) return Component.translatable(
                "screen.kuayue.compiler.branch_target_missing", choice.number()).getString();
        int journey = project.journeyFor(target.id()).map(Journey::number).orElse(target.number());
        var candidates = LkjBranches.at(target, track.stationId(), choice.entryAt());
        var signal = LkjBranches.named(candidates, choice.name()).or(() -> candidates.size() == 1
                ? Optional.of(candidates.getFirst()) : Optional.empty());
        Object number = signal.<Object>map(Signal::number).orElseGet(() -> choice.name().isBlank()
                ? trim(choice.entryAt()) + "m"
                : Component.translatable("screen.kuayue.compiler.ambiguous_signal"));
        return Component.translatable("screen.kuayue.compiler.branch_description", choice.number(), journey,
                Component.translatable(target.lineDirection() == LineDirection.UP
                        ? "screen.kuayue.compiler.up" : "screen.kuayue.compiler.down"), number).getString();
    }

    /**
     * The Shift-selection set after a click on one stock row. A plain click makes the clicked
     * stock the sole member; a Shift click toggles it while keeping every earlier member, so a
     * plain click followed by Shift clicks still yields the expected batch.
     */
    static List<UUID> clickSelection(List<UUID> current, UUID clicked, boolean shift) {
        var next = new ArrayList<UUID>();
        if (clicked == null) return shift ? List.copyOf(current) : List.of();
        if (!shift) return List.of(clicked);
        next.addAll(current);
        if (!next.remove(clicked)) next.add(clicked);
        return List.copyOf(next);
    }

    /** One stock's independent positive rows, never the hidden default. */
    static List<Choice> rows(LkjData.Project project, Track track) {
        if (track == null) return List.of();
        return LkjBranchEdits.positive(project, track.id());
    }

    /** Hint shown under the number field for a cross-stock repeat; empty when there is none. */
    static String numberHint(LkjData.Project project, Track track, String number) {
        int typed;
        try {
            typed = Integer.parseInt(number.strip());
        } catch (RuntimeException notANumber) {
            return Component.translatable("screen.kuayue.compiler.positive_branch_number_required").getString();
        }
        if (typed <= 0) return Component.translatable("screen.kuayue.compiler.positive_branch_number_required").getString();
        var others = LkjBranches.others(project, track, typed);
        if (others.isEmpty()) return "";
        return Component.translatable("screen.kuayue.compiler.branch_number_used_on_other_tracks",
                others.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(", ")),
                typed).getString();
    }
}
