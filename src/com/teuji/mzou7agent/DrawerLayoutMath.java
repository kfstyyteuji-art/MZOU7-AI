package com.teuji.mzou7agent;

/**
 * v25: side-drawer vertical budget in dp. The drawer is a
 * vertical LinearLayout: compact header, a flexible (weight=1)
 * scrolling chat list, then pinned bottom buttons. The fixed
 * parts must leave room for the list on short screens (Galaxy
 * A05 usable height is roughly 700dp; small phones ~600dp),
 * otherwise LinearLayout clips the bottom buttons off-screen —
 * exactly the v24 bug the user reported.
 */
public final class DrawerLayoutMath {
    private DrawerLayoutMath() {}

    public static final int PAD_TOP = 10;
    public static final int PAD_BOTTOM = 12;
    public static final int FOX_H = 32;
    public static final int TITLE_H = 22;
    /** v26 close (X) row at the top of the drawer. */
    public static final int CLOSE_ROW_H = 36;
    public static final int NEW_CHAT_H = 40;
    public static final int NEW_CHAT_MARGIN = 6;
    public static final int SEARCH_H = 36;
    public static final int SEARCH_MARGIN = 6;
    public static final int LINKED_HEAD_H = 16;
    public static final int LINKED_HEAD_MARGIN = 6;
    public static final int LINKED_SUMMARY_H = 15;
    public static final int LINKED_SUMMARY_MARGIN = 2;
    public static final int BOTTOM_BUTTONS = 10;
    public static final int BOTTOM_BUTTON_H = 34;
    public static final int BOTTOM_BUTTON_MARGIN = 1;
    /** Minimum visible chat-list height we insist on. */
    public static final int LIST_MIN_H = 88;

    /** Height of everything except the flexible chat list. */
    public static int fixedHeightDp() {
        return PAD_TOP + PAD_BOTTOM + FOX_H + CLOSE_ROW_H
                + NEW_CHAT_H + NEW_CHAT_MARGIN
                + SEARCH_H + SEARCH_MARGIN
                + LINKED_HEAD_H + LINKED_HEAD_MARGIN
                + LINKED_SUMMARY_H + LINKED_SUMMARY_MARGIN
                + BOTTOM_BUTTONS * (BOTTOM_BUTTON_H
                        + BOTTOM_BUTTON_MARGIN);
    }

    /** Chat-list height left over on a screen of heightDp. */
    public static int listHeightDp(int screenHeightDp,
                                   int navInsetDp) {
        return screenHeightDp - navInsetDp - fixedHeightDp();
    }

    /**
     * True when every pinned bottom button is fully on screen
     * and the chat list still gets its minimum height.
     */
    public static boolean fits(int screenHeightDp,
                               int navInsetDp) {
        return listHeightDp(screenHeightDp, navInsetDp)
                >= LIST_MIN_H;
    }

    /** Below this usable height the drawer goes compact:
     *  fox and linked summary are hidden so the pinned
     *  buttons and chat list still fit. */
    public static final int COMPACT_BELOW_DP = 680;

    public static boolean compact(int screenHeightDp,
                                  int navInsetDp) {
        return screenHeightDp - navInsetDp < COMPACT_BELOW_DP;
    }

    public static int fixedHeightCompactDp() {
        // Compact keeps the X row (close must always work).
        return fixedHeightDp() - FOX_H
                - LINKED_HEAD_H - LINKED_HEAD_MARGIN
                - LINKED_SUMMARY_H - LINKED_SUMMARY_MARGIN;
    }

    public static boolean fitsCompact(int screenHeightDp,
                                      int navInsetDp) {
        // Compact screens: a shorter scrolling list is fine;
        // the pinned buttons must still be fully visible.
        return screenHeightDp - navInsetDp
                - fixedHeightCompactDp()  >= 48;
    }
}
