package cn.kycraft.kuayue.driving.editor;

import java.util.function.LongSupplier;

/** An index-based edit must finish before another edit can use the displayed record indices. */
final class CompilerRecordRequest {
    private long sequence = -1;

    boolean pending() {
        return sequence >= 0;
    }

    boolean submit(LongSupplier request) {
        if (pending()) return false;
        long submitted = request.getAsLong();
        if (submitted < 0) return false;
        sequence = submitted;
        return true;
    }

    boolean accept(long completedSequence) {
        if (!pending() || completedSequence < sequence) return false;
        sequence = -1;
        return true;
    }
}
