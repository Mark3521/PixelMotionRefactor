package dev.pixelsuite.splash;

import android.app.ActivityManager;
import android.content.Intent;
import android.os.Bundle;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import java.lang.reflect.Field;

public final class LaunchOrigin {
    public static void install(ClassLoader loader) {
        Log.i("PixelSuiteSplash", "LaunchOrigin.install entered; loader=" + loader);
        try {
            Class<?> task=loader.loadClass("com.android.server.wm.Task"), record=loader.loadClass("com.android.server.wm.ActivityRecord"), window=loader.loadClass("android.window.StartingWindowInfo");
            Log.i("PixelSuiteSplash", "LaunchOrigin classes resolved: Task=" + task.getName()
                    + " ActivityRecord=" + record.getName() + " StartingWindowInfo=" + window.getName());
            // launchedFromPackage was removed/hidden in the Android 17 DEV
            // ActivityRecord implementation. The launcher-only intent stamp,
            // launcher category/action and matching task component identify
            // launches prepared by HomeSplash without depending on that field.
            Field intent=record.getField("intent"), cookie=record.getDeclaredField("mLaunchCookie"); cookie.setAccessible(true);
            Field flags=window.getField("startingWindowTypeParameter"), info=window.getField("taskInfo");
            XposedBridge.hookMethod(task.getDeclaredMethod("getStartingWindowInfo",record),new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam call) throws Exception {
                    Object result=call.getResult(), activity=call.args[0]; if (result==null || activity==null) return;
                    ActivityManager.RunningTaskInfo running=(ActivityManager.RunningTaskInfo)info.get(result);
                    if (running==null || running.baseIntent==null) return;
                    Intent base=running.baseIntent, from=(Intent)intent.get(activity);
                    if (!SplashPolicy.freshWindow(1,flags.getInt(result)) || from==null || from.getComponent()==null
                            || base.getComponent()==null || !base.getComponent().equals(from.getComponent())
                            || !Intent.ACTION_MAIN.equals(from.getAction()) || !from.hasCategory(Intent.CATEGORY_LAUNCHER)
                            || !SplashPolicy.fresh(from.getLongExtra(SplashPolicy.STAMP,0L),SystemClock.uptimeMillis())) return;

                    Object rawCookie=cookie.get(activity);
                    Log.i("PixelSuiteSplash", "LaunchOrigin candidate: record=" + activity.getClass().getName()
                            + " cookie=" + (rawCookie==null ? "null" : rawCookie.getClass().getName())
                            + " target=" + from.getComponent().flattenToString());
                    IBinder key=SplashPolicy.unwrapLaunchCookie(rawCookie);
                    if (key==null) {
                        Log.w("PixelSuiteSplash", "LaunchOrigin could not unwrap ActivityRecord launch cookie");
                        return;
                    }
                    Intent copy=new Intent(base); copy.removeExtra(SplashPolicy.COOKIE);
                    Bundle extra=new Bundle(); extra.putBinder(SplashPolicy.COOKIE,key); copy.putExtras(extra);
                    running.baseIntent=copy;
                    Log.i("PixelSuiteSplash", "system_server forwarded launcher cookie to StartingWindowInfo for "
                            + from.getComponent().flattenToString());
                }
            });
            Log.i("PixelSuiteSplash", "system_server launch-origin hook installed on " + task.getName() + ".getStartingWindowInfo");
        } catch (Throwable failure) {
            Log.w("PixelSuiteSplash","Window origin unavailable",failure);
            XposedBridge.log(failure);
        }
    }
}
