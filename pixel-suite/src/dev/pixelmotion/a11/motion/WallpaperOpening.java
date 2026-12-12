package dev.pixelmotion.a11.motion;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.FloatProperty;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import java.lang.reflect.Field;
import java.util.WeakHashMap;

/** R's 450 ms opening depth animator, adapted to affect wallpaper only. */
final class WallpaperOpening {
    interface Surface {
        Object key();
        float stateDepth() throws ReflectiveOperationException;
        float zoom() throws ReflectiveOperationException;
        void submit(float value) throws ReflectiveOperationException;
    }
    interface Surfaces { Surface forLauncher(Object launcher) throws ReflectiveOperationException; }

    private static final WeakHashMap<Object, WallpaperOpening> ACTIVE = new WeakHashMap<>();
    // Ended animations retain only numbers, never an Activity or a frame callback.
    private static final WeakHashMap<Object, Hold> HELD = new WeakHashMap<>();
    private static boolean logged;
    private static final FloatProperty<WallpaperOpening> VALUE = new FloatProperty<WallpaperOpening>("wallpaperDepth") {
        @Override public Float get(WallpaperOpening target) { return target.value; }
        @Override public void setValue(WallpaperOpening target, float value) { target.update(value); }
    };
    private final Surface surface;
    private final ObjectAnimator animator;
    private float value, initialDepth;

    private WallpaperOpening(Surface surface) throws ReflectiveOperationException {
        this.surface = surface;
        WallpaperOpening previous = ACTIVE.get(surface.key());
        value = Math.max(surface.zoom(), previous == null ? 0f : previous.value);
        // Original R code: ObjectAnimator.ofFloat(DEPTH, backgroundDepth), 450 ms,
        // with ObjectAnimator's default accelerate/decelerate interpolation.
        animator = ObjectAnimator.ofFloat(this, VALUE, 1f);
        animator.setDuration(450L);
        animator.setInterpolator(new AccelerateDecelerateInterpolator());
        animator.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationStart(Animator animation) {
                try {
                    initialDepth = surface.stateDepth();
                    HELD.remove(surface.key());
                    WallpaperOpening previous = ACTIVE.put(surface.key(), WallpaperOpening.this);
                    if (previous != null) previous.animator.cancel();
                } catch (ReflectiveOperationException | RuntimeException failure) { release(false); }
            }
            @Override public void onAnimationCancel(Animator animation) { release(true); }
            @Override public void onAnimationEnd(Animator animation) {
                if (ACTIVE.get(surface.key()) == WallpaperOpening.this) {
                    HELD.put(surface.key(), new Hold(initialDepth, value));
                    release(false);
                }
            }
        });
    }

    private void update(float next) {
        value = next;
        if (ACTIVE.get(surface.key()) != this) return;
        try {
            // Folder/widget zoom still wins; this never writes blur/state depth.
            surface.submit(Math.max(surface.zoom(), (int) (next * 256f) / 256f));
        } catch (ReflectiveOperationException | RuntimeException failure) {
            release(false);
            animator.cancel();
            Motion.log("Opening wallpaper stopped: " + failure);
        }
    }

    private void release(boolean restore) {
        if (ACTIVE.get(surface.key()) != this) return;
        ACTIVE.remove(surface.key());
        if (restore) try { surface.submit(surface.zoom()); }
        catch (ReflectiveOperationException | RuntimeException ignored) { }
        // On normal completion, leave the last zoom behind the opaque app.
        // The next native gesture/state update owns the wallpaper again.
    }

    static float include(Object controller, float stateDepth, float nativeZoom) {
        WallpaperOpening opening = ACTIVE.get(controller);
        if (opening == null) {
            Hold hold = HELD.get(controller);
            if (hold == null) return nativeZoom;
            if (Float.compare(stateDepth, hold.depth) != 0) {
                HELD.remove(controller);
                return nativeZoom;
            }
            return Math.max(nativeZoom, hold.zoom);
        }
        if (Float.compare(stateDepth, opening.initialDepth) != 0) {
            // A native return/overview transition took over before launch ended.
            // Remove ownership before cancelling so its listener cannot reset it.
            ACTIVE.remove(controller);
            HELD.remove(controller);
            opening.animator.cancel();
            return nativeZoom;
        }
        return Math.max(nativeZoom, (int) (opening.value * 256f) / 256f);
    }

    static void destroy(Object controller) {
        HELD.remove(controller);
        WallpaperOpening opening = ACTIVE.remove(controller);
        if (opening != null) opening.animator.cancel();
    }

    private static final class Hold {
        final float depth, zoom;
        Hold(float depth, float zoom) { this.depth = depth; this.zoom = zoom; }
    }

    static void attach(AnimatorSet group, Surface surface) throws ReflectiveOperationException {
        if (group.isStarted()) return;
        group.play(new WallpaperOpening(surface).animator);
        if (!logged) { logged = true; Motion.log("A11 opening wallpaper attached: 450 ms"); }
    }

    private static boolean attach(AnimatorSet group, WeakHashMap<Animator, Surface> pending)
            throws ReflectiveOperationException {
        for (Animator child : group.getChildAnimations()) {
            Surface surface = pending.remove(child);
            if (surface != null) { attach(group, surface); return true; }
            if (child instanceof AnimatorSet && attach((AnimatorSet) child, pending)) return true;
        }
        return false;
    }

    static void install(ClassLoader loader, Surfaces surfaces) throws ReflectiveOperationException {
        Class<?> runner = Motion.load("com.android.launcher3.QuickstepTransitionManager$7", loader);
        Class<?> transition = Motion.load("com.android.launcher3.QuickstepTransitionManager", loader);
        Class<?> result = Motion.load("com.android.launcher3.LauncherAnimationRunner$AnimationResult", loader);
        Class<?> launcher = Motion.load("com.android.launcher3.Launcher", loader);
        Field owner = Motion.field(runner, "this$0");
        Field activity = Motion.field(transition, "mLauncher");
        Field icon = Motion.field(runner, "val$v");
        Field target = Motion.field(runner, "val$windowTargetBounds");
        Field bounds = Motion.field(runner, "val$launcherIconBounds");
        Field initialized = Motion.field(result, "mInitialized");
        Field finished = Motion.field(result, "mFinished");
        OpeningIconSource source = OpeningIconSource.load(loader);
        if (source == null) return;
        java.lang.reflect.Method add = Motion.method(ValueAnimator.class, "addUpdateListener", ValueAnimator.AnimatorUpdateListener.class);
        java.lang.reflect.Method set = Motion.method(result, "setAnimation", AnimatorSet.class, Context.class, Runnable.class, boolean.class);
        java.lang.reflect.Method destroy = Motion.method(launcher, "onDestroy");
        java.lang.reflect.Method resume = Motion.method(launcher, "onResume");
        WeakHashMap<Animator, Surface> pending = new WeakHashMap<>();
        XposedBridge.hookMethod(add, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) throws ReflectiveOperationException {
                if (p.hasThrowable() || !Motion.onUiThread() || !runner.isInstance(p.args[0])) return;
                Object listener = p.args[0];
                if (!source.matches((View) icon.get(listener), (Rect) target.get(listener), (RectF) bounds.get(listener))) return;
                pending.put((Animator) p.thisObject, surfaces.forLauncher(activity.get(owner.get(listener))));
            }
        });
        XposedBridge.hookMethod(set, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) throws ReflectiveOperationException {
                if (!Motion.onUiThread() || p.args[0] == null || initialized.getBoolean(p.thisObject)
                        || finished.getBoolean(p.thisObject)) return;
                attach((AnimatorSet) p.args[0], pending);
            }
        });
        XposedBridge.hookMethod(destroy, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) throws ReflectiveOperationException {
                destroy(surfaces.forLauncher(p.thisObject).key());
            }
        });
        XposedBridge.hookMethod(resume, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) throws ReflectiveOperationException {
                destroy(surfaces.forLauncher(p.thisObject).key());
            }
        });
    }

}
