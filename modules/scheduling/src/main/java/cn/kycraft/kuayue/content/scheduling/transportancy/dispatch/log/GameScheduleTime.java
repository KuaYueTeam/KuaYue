package cn.kycraft.kuayue.content.scheduling.transportancy.dispatch.log;

import lombok.Data;

/**
 * Keep both timestamps intact across an administrator's clock calibration. For an overdue
 * event, compare the calibrated railway time with the original scheduled time until an actual
 * report arrives. Never add the adjustment twice or change the service day.
 */
@Data()
public class GameScheduleTime {
    private GameTime scheduled;
    private GameTime actual;
}
