package dev.pixelsuite;

/**
 * Desktop-only build: there is no settings UI, so all three supported
 * launcher animation groups remain enabled.
 */
public final class FeatureConfig {
    public static final String MOTION_ICON = "motion_icon_transition";
    public static final String MOTION_CONTENT_SCALE = "motion_open_content_scale";
    public static final String MOTION_WALLPAPER = "motion_wallpaper_zoom";
    public static final String MOTION_WORKSPACE = "motion_workspace_dip";
    public static final String MOTION_WORKSPACE_MIN_DP = "motion_workspace_min_dp";
    public static final int WORKSPACE_MIN_DEFAULT_DP = 22;
    public static final String MOTION_PAGE = "motion_page_recoil";
    public static final String CLASSIC_CLOCK = "system_classic_lockscreen_clock";

    private FeatureConfig() { }

    public static int workspaceMinDp() {
        return WORKSPACE_MIN_DEFAULT_DP;
    }

    public static boolean enabled(String key, boolean fallback) {
        if (CLASSIC_CLOCK.equals(key)) return true;
        if (MOTION_ICON.equals(key)
                || MOTION_CONTENT_SCALE.equals(key)
                || MOTION_WALLPAPER.equals(key)
                || MOTION_WORKSPACE.equals(key)
                || MOTION_PAGE.equals(key)) {
            return true;
        }
        return fallback;
    }
}
