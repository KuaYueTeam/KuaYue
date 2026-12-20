package cn.kycraft.kuayue.driving;

/** Physical display subscriptions. No traction handles or radio are allocated here. */
public final class LkjDisplayState {
    public final LkjSession session = new LkjSession();
    public final LkjDisplayConnection display = new LkjDisplayConnection(this);
    public int observers;
    public java.util.UUID displayHostId;
}
