package cn.kycraft.kuayue.dispatch.document;

import java.util.Locale;

/** Conventional railway appendices 1–10, including the duplicate ticket, both shunting forms and the high-speed CTC log. */
public enum RailwayForm {
    ROUTE_TICKET(528, 450),
    ROUTE_TICKET_COPY(528, 450),
    GREEN_PERMIT(650, 450),
    RED_PERMIT(650, 450),
    DISPATCH_ORDER(800, 550),
    SHUNTING_AUTHORITY(650, 450),
    LIGHT_VEHICLE_PERMIT(750, 528),
    DISPATCH_ORDER_LOG(1060, 760),
    WRITTEN_NOTICE(650, 450),
    DEPARTURE_ROUTE_NOTICE(650, 450),
    SEPARATION_CHART(1200, 820),
    SHUNTING_NOTICE(792, 980),
    SHUNTING_NOTICE_B(805, 796),
    CTC_MODE_LOG(1060, 760);

    /** Logical paper dimensions used by the artwork and the client. */
    public final int width;
    public final int height;

    RailwayForm(int width, int height) {
        this.width = width;
        this.height = height;
    }

    /** Registry path, also used for the model and printed texture. */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }
}
