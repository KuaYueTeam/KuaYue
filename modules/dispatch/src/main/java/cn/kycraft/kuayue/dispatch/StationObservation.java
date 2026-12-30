package cn.kycraft.kuayue.dispatch;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Live indications available to a station train describer. Both interlocking types expose
 * the same immutable observation without train identities, commands or authoring objects.
 */
public interface StationObservation {
    /** Missing proof is distinct from a proved negative indication. */
    enum State { UNKNOWN, OFF, ON }

    /** A signal's actual indications. Opening is unknown while offline or unproved. */
    interface Signal {
        String area();
        String signalId();
        String name();
        Set<String> aspects();
        State opening();
    }

    /** Only a proved detector may supply occupancy. Invalid or offline means UNKNOWN here. */
    interface Section {
        String area();
        String sectionId();
        State occupancy();
        State lock();
        State releasing();
    }

    /** The source resolves physical orientation and the normal-contact inversion. */
    interface Point {
        String area();
        String forkId();
        boolean proves(boolean reverse);
    }

    boolean online();
    Set<String> disconnectedAreas();
    List<? extends Signal> signals();
    List<? extends Section> sections();
    List<? extends Point> points();

    /** Require every specified turnout on the correct page to prove the requested physical path. */
    static boolean connected(Map<String, Boolean> path, String area, Map<String, ? extends Point> points) {
        for (var entry : path.entrySet()) {
            var point = points.get(entry.getKey());
            if (point == null || !area.equals(point.area()) || !point.proves(entry.getValue())) return false;
        }
        return true;
    }
}
