package dev.pixelsuite;

import android.os.Build;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam;
import dev.pixelmotion.a11.motion.Motion;
import dev.pixelsuite.splash.HomeSplash;
import dev.pixelsuite.splash.LaunchOrigin;
import dev.pixelsuite.splash.ShellSplash;
import dev.pixelsuite.clock.ClassicClock;

/**
 * Minimal Xposed entry point for Pixel Launcher desktop animations.
 * Multi-task/overview and AOD hooks are deliberately not loaded.
 */
public final class DesktopMotionModule implements IXposedHookLoadPackage {
    private static final String LAUNCHER = "com.google.android.apps.nexuslauncher";

    @Override
    public void handleLoadPackage(LoadPackageParam pkg) throws Throwable {
        if (Build.VERSION.SDK_INT != 37) return;

        if (LAUNCHER.equals(pkg.packageName) && LAUNCHER.equals(pkg.processName)) {
            HomeSplash.install(pkg.classLoader);
            new Motion().handleLoadPackage(pkg);
            return;
        }

        if ("com.android.systemui".equals(pkg.packageName)
                && "com.android.systemui".equals(pkg.processName)) {
            XposedBridge.log("PixelMotion: SystemUI load-package entry reached (SDK " + Build.VERSION.SDK_INT + ")");
            ShellSplash.install(pkg.classLoader);
            if (FeatureConfig.enabled(FeatureConfig.CLASSIC_CLOCK, true)) {
                ClassicClock.install(pkg.classLoader);
            }
            return;
        }

        if ("android".equals(pkg.packageName)) {
            LaunchOrigin.install(pkg.classLoader);
        }
    }
}
