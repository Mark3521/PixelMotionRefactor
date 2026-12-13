package dev.pixelsuite;

import android.os.Build;
import android.util.Log;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam;
import dev.pixelambient.aod.AmbientAodModule;
import dev.pixelmotion.a10.recents.RecentsMotion;
import dev.pixelmotion.a11.motion.Motion;
import dev.pixelsuite.splash.HomeSplash;
import dev.pixelsuite.splash.LaunchOrigin;
import dev.pixelsuite.splash.ShellSplash;

public final class PixelSuiteModule implements IXposedHookLoadPackage {
    private static final String LAUNCHER = "com.google.android.apps.nexuslauncher";

    @Override public void handleLoadPackage(LoadPackageParam pkg) throws Throwable {
        Log.i("PixelSuiteSplash", "handleLoadPackage package=" + pkg.packageName
                + " process=" + pkg.processName + " sdk=" + Build.VERSION.SDK_INT);
        if (Build.VERSION.SDK_INT != 37) {
            Log.i("PixelSuiteSplash", "Skipped: SDK is not 37");
            return;
        }

        if (LAUNCHER.equals(pkg.packageName) && LAUNCHER.equals(pkg.processName)) {
            Log.i("PixelSuiteSplash", "Entering Launcher branch");
            if (FeatureConfig.enabled(FeatureConfig.SPLASH_LAYERS, true)) HomeSplash.install(pkg.classLoader);
            else Log.w("PixelSuiteSplash", "Launcher splash feature is disabled in FeatureConfig");
            if (FeatureConfig.enabled(FeatureConfig.MOTION_ICON, true)
                    || FeatureConfig.enabled(FeatureConfig.MOTION_WORKSPACE, true)
                    || FeatureConfig.enabled(FeatureConfig.MOTION_PAGE, true)) {
                new Motion().handleLoadPackage(pkg);
            }
            if (FeatureConfig.enabled(FeatureConfig.RECENTS_DOCK, true)) {
                new RecentsMotion().handleLoadPackage(pkg);
            }
            return;
        }

        if ("com.android.systemui".equals(pkg.packageName)
                && "com.android.systemui".equals(pkg.processName)) {
            Log.i("PixelSuiteSplash", "Entering SystemUI branch");
            ShellSplash.install(pkg.classLoader);
            if (FeatureConfig.enabled(FeatureConfig.RECENTS_DOCK, true)
                    && FeatureConfig.enabled(FeatureConfig.RECENTS_FLOAT, true)) {
                new RecentsMotion().handleLoadPackage(pkg);
            }
            new AmbientAodModule().handleLoadPackage(pkg);
            return;
        }

        if ("android".equals(pkg.packageName)) {
            Log.i("PixelSuiteSplash", "Entering system_server branch; process=" + pkg.processName);
            LaunchOrigin.install(pkg.classLoader);
            new AmbientAodModule().handleLoadPackage(pkg);
        }
    }
}
