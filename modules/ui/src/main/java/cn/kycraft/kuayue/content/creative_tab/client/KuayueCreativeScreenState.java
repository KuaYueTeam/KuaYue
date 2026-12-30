package cn.kycraft.kuayue.content.creative_tab.client;

/**
 * Live view of the creative inventory state needed by the LDLib2 widgets of a
 * {@link cn.kycraft.kuayue.content.creative_tab.KuayueCreativeTab}.
 *
 * <p>Implemented by the creative inventory screen mixin so the scrollbar reflects the live
 * item scroll position, and the selected section/page survives screen resizes without keeping
 * a second copy in sync inside the UI.</p>
 */
public interface KuayueCreativeScreenState {

    /** Returns the current item scroll offset in {@code [0, 1]}. */
    float kuayueos$scrollOffset();

    /** Returns whether the current creative item list has more rows than fit on one page. */
    boolean kuayueos$scrollable();

    /** Returns the selected section index within the active KuaYue tab. */
    int kuayueos$sectionIndex();

    /** Updates the selected section index within the active KuaYue tab. */
    void kuayueos$setSectionIndex(int index);

    /** Returns the selected page index within the current section. */
    int kuayueos$pageIndex();

    /** Updates the selected page index within the current section. */
    void kuayueos$setPageIndex(int index);

    /**
     * Returns whether the blueprint preview view is active. When {@code false}, the creative
     * item grid view is active and the page's item stacks are shown in the vanilla slots.
     */
    boolean kuayueos$blueprintView();

    /**
     * Switches between the blueprint preview view ({@code true}) and the item grid view
     * ({@code false}), repositioning the vanilla creative grid slots accordingly.
     */
    void kuayueos$setBlueprintView(boolean blueprintView);

    /**
     * Returns whether the catalog view is active. The catalog is the default view when a
     * KuaYue tab is opened and hides both the blueprint preview and the creative grid slots.
     */
    boolean kuayueos$catalogView();

    /**
     * Switches the catalog view on or off, hiding or repositioning the vanilla creative grid
     * slots accordingly.
     */
    void kuayueos$setCatalogView(boolean catalogView);

    /** Resets the creative item list scroll offset and menu scroll position to the top. */
    void kuayueos$resetScroll();
}
