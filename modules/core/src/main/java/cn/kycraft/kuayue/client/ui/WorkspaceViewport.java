package cn.kycraft.kuayue.client.ui;

/** Shared layout units for full-screen, dockable workspaces. The HUD's scale stays unchanged. */
public record WorkspaceViewport(float scale) {
    /** Aim for 800 by 450 logical units, keeping whole physical font pixels and finer manual scales. */
    public static WorkspaceViewport fit(int width, int height, double guiScale) {
        int pixels = Math.max(1, Math.round((float) (Math.min(width / 800d, height / 450d) * guiScale)));
        return new WorkspaceViewport((float) Math.min(1, pixels / guiScale));
    }

    /** Round outwards so the last screen pixel belongs to the workspace. */
    public int extent(int size) {
        return (int) Math.ceil(size / scale);
    }
}
