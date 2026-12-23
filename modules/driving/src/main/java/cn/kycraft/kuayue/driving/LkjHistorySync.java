package cn.kycraft.kuayue.driving;

import cn.kycraft.kuayue.driving.LkjSpeedHistory.Run;
import cn.kycraft.kuayue.driving.LkjSpeedHistory.View;

import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;

/** Each menu receives the current window once, then a cursor and any new runs in order. */
public final class LkjHistorySync {
    private LkjHistorySync() {}

    public record Update(double distance, boolean specialLimit, boolean replaceLast, int keep, List<Run> additions) {
        public Update {
            LkjCurve.nonnegative(distance);
            additions = List.copyOf(additions);
            checkSize(keep, additions.size());
        }

        void write(FriendlyByteBuf b) {
            b.writeDouble(distance);
            b.writeBoolean(specialLimit);
            b.writeBoolean(replaceLast);
            b.writeVarInt(keep);
            b.writeVarInt(additions.size());
            for (var r : additions) {
                b.writeDouble(r.start());
                b.writeVarInt(r.actual());
                b.writeVarInt(r.control() + 1);
                b.writeBoolean(r.platform());
            }
        }

        static Update read(FriendlyByteBuf b) {
            double distance = b.readDouble();
            boolean special = b.readBoolean();
            boolean replaceLast = b.readBoolean();
            int keep = b.readVarInt(), size = b.readVarInt();
            checkSize(keep, size);
            var runs = new ArrayList<Run>(size);
            for (int i = 0; i < size; i++)
                runs.add(new Run(b.readDouble(), b.readVarInt(), b.readVarInt() - 1, b.readBoolean()));
            return new Update(distance, special, replaceLast, keep, runs);
        }

        private static void checkSize(int keep, int size) {
            if (keep < 0 || size < 0 || keep > LkjSpeedHistory.MAX_RUNS - size)
                throw new IllegalArgumentException("history update size");
        }
    }

    static final class Sender {
        private View previous = LkjSpeedHistory.EMPTY;

        Update update(View view) {
            var runs = view.runs();
            int keep = 0;
            boolean replaceLast = false;
            // Immutable runs retain identity until they leave the window. A host swap or
            // fresh start cannot ever share those objects, even at identical distances.
            if (!previous.runs().isEmpty()) {
                var last = previous.runs().getLast();
                int i = runs.size();
                while (i > 0 && runs.get(i - 1).start() > last.start()) i--;
                if (i > 0 && runs.get(i - 1) == last) keep = i;
                else if (i > 1 && previous.runs().size() > 1
                        && runs.get(i - 2) == previous.runs().get(previous.runs().size() - 2)) {
                    keep = i - 1;
                    replaceLast = true;
                }
            }
            previous = view;
            return new Update(view.distance(), view.specialLimit(), replaceLast, keep, runs.subList(keep, runs.size()));
        }
    }

    static final class Receiver {
        private View previous = LkjSpeedHistory.EMPTY;

        View accept(Update update) {
            if (update.keep > 0 && update.distance == previous.distance()
                    && !update.additions.isEmpty()) return previous;
            var runs = previous.runs();
            int end = runs.size() - (update.replaceLast ? 1 : 0);
            if (update.keep > end) return previous = LkjSpeedHistory.EMPTY;
            if (update.keep == 0) runs = update.additions;
            else if (update.keep != runs.size() || !update.additions.isEmpty()) {
                var next = new ArrayList<>(runs.subList(end - update.keep, end));
                next.addAll(update.additions);
                runs = next;
            }
            return previous = new View(update.distance, runs, update.specialLimit);
        }
    }
}
