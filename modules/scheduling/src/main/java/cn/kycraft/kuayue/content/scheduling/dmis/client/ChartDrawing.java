package cn.kycraft.kuayue.content.scheduling.dmis.client;

import cn.kycraft.kuayue.content.scheduling.dmis.DispatchPlan;
import cn.kycraft.kuayue.content.scheduling.dmis.DispatchPlan.Train;
import cn.kycraft.kuayue.content.scheduling.dmis.PlanFile;
import net.minecraft.nbt.CompoundTag;

/** Share only pencil strokes. The existing service and its reports come from the local plan. */
record ChartDrawing(Train draft, Train editing, int prefix) {
    static Train service(DispatchPlan book, String run) {
        if (run.isBlank()) return null;
        for (var train : book.trains) if (train.runKey.equals(run)) return train;
        return null;
    }

    static int index(Train train, String call, int fallback) {
        if (train == null) return -1;
        if (call.isEmpty())
            return fallback >= 0 && fallback < train.calls.size() && train.calls.get(fallback).key.isEmpty()
                    ? fallback : -1;
        for (int i = 0; i < train.calls.size(); i++)
            if (call.equals(train.calls.get(i).key)) return i;
        return -1;
    }

    void write(CompoundTag v) {
        v.putString("ink.number", draft == null ? "" : draft.number);
        v.putBoolean("ink.origin", draft != null && draft.origin);
        v.putString("ink.run", editing == null ? "" : editing.runKey);
        v.putString("ink.anchor", editing == null ? "" : draft.calls.get(prefix - 1).key);
        v.putInt("ink.prefix", editing == null ? 0 : prefix);
        v.putInt("ink.depart", editing == null ? 0 : draft.calls.get(prefix - 1).dep);
        int first = editing == null ? 0 : prefix;
        int[] points = new int[draft == null ? 0 : (draft.calls.size() - first) * 3];
        for (int i = 0; i < points.length; i += 3) {
            var call = draft.calls.get(first + i / 3);
            points[i] = call.row;
            points[i + 1] = call.arr;
            points[i + 2] = call.dep;
        }
        v.putIntArray("ink.points", points);
    }

    static ChartDrawing read(CompoundTag v, DispatchPlan book) {
        String number = v.getString("ink.number");
        if (number.isEmpty()) return null;
        String run = v.getString("ink.run");
        int[] points = v.getIntArray("ink.points");
        if (points.length % 3 != 0) return null;
        Train editing = service(book, run);
        Train draft;
        int prefix = 0;
        try {
            if (run.isEmpty()) {
                if (v.getInt("ink.prefix") != 0) return null;
                draft = new Train(number);
                draft.origin = v.getBoolean("ink.origin");
            } else {
                prefix = index(editing, v.getString("ink.anchor"), v.getInt("ink.prefix") - 1) + 1;
                if (prefix == 0 || !number.equals(editing.number)) return null;
                draft = PlanFile.copy(editing);
                draft.calls.subList(prefix, draft.calls.size()).clear();
                int depart = v.getInt("ink.depart");
                if (depart != draft.end().dep) draft.add(draft.end().row, depart, true);
            }
            for (int i = 0; i < points.length; i += 3) {
                int row = points[i];
                if (row < 0 || row >= book.sites.size() || book.tracks(row).isEmpty()) return null;
                draft.add(row, points[i + 1], true);
                draft.add(row, points[i + 2], true);
                draft.end().track = book.tracks(row).getFirst();
            }
        } catch (IllegalArgumentException invalidPoint) {
            return null;
        }
        return new ChartDrawing(draft, editing, prefix);
    }
}
