package cn.kycraft.kuayue.interlocking.signal.turnout;

import com.simibubi.create.content.trains.track.BezierConnection;

public interface TurnoutCurve {
    void kuayue$setVisibleRails(BezierConnection.SegmentAngles segments);
}
