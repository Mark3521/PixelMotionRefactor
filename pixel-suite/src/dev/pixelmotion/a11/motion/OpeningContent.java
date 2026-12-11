package dev.pixelmotion.a11.motion;

import android.content.res.Resources;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.View;
import dev.pixelsuite.FeatureConfig;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;

/** Restore the pre-2.3.16 source crop only for launcher icon opening runners. */
final class OpeningContent {
    static void install(ClassLoader loader) throws ReflectiveOperationException {
        if (!FeatureConfig.enabled(FeatureConfig.MOTION_CONTENT_SCALE, true)) return;
        final OpeningIconSource source = OpeningIconSource.load(loader);
        if (source == null) return;
        Class<?> properties = Motion.load("com.android.launcher3.remoteanimations.AnimOpenProperties", loader);
        final Field width = Motion.field(properties, "cropWidthStart");
        final Field height = Motion.field(properties, "cropHeightStart");
        final Field centerX = Motion.field(properties, "cropCenterXStart");
        final Field centerY = Motion.field(properties, "cropCenterYStart");
        Constructor<?> init = properties.getDeclaredConstructor(Resources.class, Rect.class, RectF.class,
                View.class, int.class, int.class, boolean.class, boolean.class);
        XposedBridge.hookMethod(init, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam call) throws IllegalAccessException {
                if (call.hasThrowable() || !Motion.onUiThread() || Boolean.TRUE.equals(call.args[6])) return;
                Rect target = (Rect) call.args[1];
                if (!source.matches((View) call.args[3], target, (RectF) call.args[2])) return;
                int side = Math.min(target.width(), target.height());
                // Keep the old square source crop: unlike the system's small
                // launch-icon crop it makes the content start scaled down.
                // Launcher still owns scale, translation, radius and final crop.
                width.setInt(call.thisObject, side);
                height.setInt(call.thisObject, side);
                centerX.setInt(call.thisObject, side / 2);
                centerY.setInt(call.thisObject, side / 2);
                if (Motion.TRACE) Motion.log("A10 content scale: source=" + side + " target="
                        + target.width() + "x" + target.height());
            }
        });
    }
}
