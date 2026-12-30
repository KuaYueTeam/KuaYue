package cn.kycraft.kuayue.driving.editor;

import java.util.function.LongSupplier;

/** Tracks the pending form action so its progress and result can be displayed. */
final class CompilerRecordRequest {
    private long key = -1;

    boolean pending() {
        return key >= 0;
    }

    boolean submit(LongSupplier request) {
        if (pending()) return false;
        long submitted = request.getAsLong();
        if (submitted < 0) return false;
        key = submitted;
        return true;
    }

    boolean accept(long completedKey) {
        if (!pending() || completedKey != key) return false;
        key = -1;
        return true;
    }
}
