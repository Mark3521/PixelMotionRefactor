package dev.pixelmotion.a11.motion;

import android.app.WallpaperManager;
import android.app.Activity;
import android.os.IBinder;
import android.view.View;
import dev.pixelsuite.FeatureConfig;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import java.lang.reflect.Field;

/** Restore R's wallpaper range while leaving the native depth/blur animator in charge. */
final class WallpaperZoom {
    // Launcher 907 uses .7 for BACKGROUND_APP/OVERVIEW; R used 1 for both.
    private static final float APP_DEPTH = .7f;
    private static final String PREVIOUS = WallpaperZoom.class.getName() + ".previous";

    static float zoom(float requested, float stateDepth) {
        if (!Float.isFinite(requested) || !Float.isFinite(stateDepth)) return requested;
        float legacy = Math.max(0f, Math.min(1f, stateDepth / APP_DEPTH));
        // R's DepthController submitted depth at 1/256 increments.
        legacy = (int) (legacy * 256f) / 256f;
        // Preserve larger native folder/widget requests instead of weakening them.
        return Math.max(requested, legacy);
    }

    static void install(ClassLoader loader) throws ReflectiveOperationException {
        if (!FeatureConfig.enabled(FeatureConfig.MOTION_WALLPAPER, true)) return;
        Class<?> depth = Motion.load("com.android.quickstep.util.BaseDepthControllerImpl", loader);
        Class<?> launcher = Motion.load("com.android.launcher3.Launcher", loader);
        Class<?> transaction = Motion.load("com.android.quickstep.util.SurfaceTransaction", loader);
        Field container = Motion.field(depth, "mContainer");
        Field manager = Motion.field(depth, "mWallpaperManager");
        Field state = Motion.field(depth, "stateDepth");
        Field value = Motion.field(state.getType(), "mValue");
        // All lookups precede installation: unsupported ABIs leave the system alone.
        java.lang.reflect.Method apply = Motion.method(depth, "applyDepthAndBlur",
                transaction, boolean.class, boolean.class);
        java.lang.reflect.Method submit = Motion.method(WallpaperManager.class,
                "setWallpaperZoomOut", IBinder.class, float.class);
        apply.setAccessible(true);
        final ThreadLocal<Object> applying = new ThreadLocal<>();
        XposedBridge.hookMethod(submit, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) throws IllegalAccessException {
                Object owner = applying.get();
                if (owner == null || p.thisObject != manager.get(owner)) return;
                float stateDepth = value.getFloat(state.get(owner));
                p.args[1] = WallpaperOpening.include(owner, stateDepth, zoom((Float) p.args[1], stateDepth));
            }
        });
        XposedBridge.hookMethod(apply, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) throws IllegalAccessException {
                p.setObjectExtra(PREVIOUS, applying.get());
                // The same base class also serves the standalone widget picker.
                applying.set(launcher.isInstance(container.get(p.thisObject)) ? p.thisObject : null);
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                Object previous = p.getObjectExtra(PREVIOUS);
                if (previous == null) applying.remove();
                else applying.set(previous);
            }
        });
        try {
            Field controller = Motion.field(Motion.load("com.android.launcher3.uioverrides.QuickstepLauncher", loader), "mDepthController");
            Field currentDepth = Motion.field(depth, "mDepth");
            Field wallpaperOnly = Motion.field(depth, "mWallpaperZoomOnly");
            Field wallpaperValue = Motion.field(wallpaperOnly.getType(), "value");
            WallpaperOpening.install(loader, activity -> {
                Object owner = controller.get(activity);
                return new WallpaperOpening.Surface() {
                    @Override public Object key() { return owner; }
                    @Override public float stateDepth() throws IllegalAccessException { return value.getFloat(state.get(owner)); }
                    @Override public float zoom() throws IllegalAccessException {
                        return WallpaperZoom.zoom(Math.max(currentDepth.getFloat(owner),
                                wallpaperValue.getFloat(wallpaperOnly.get(owner))), stateDepth());
                    }
                    @Override public void submit(float amount) throws ReflectiveOperationException {
                        View root = ((Activity) activity).getWindow().getDecorView();
                        IBinder token = root.getWindowToken();
                        if (token != null) submit.invoke(manager.get(owner), token, amount);
                    }
                };
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            Motion.log("A11 opening wallpaper unavailable: " + error);
        }
        Motion.log("A11 wallpaper zoom range active (launcher depth .7 -> wallpaper 1)");
    }

    private WallpaperZoom() { }
}
