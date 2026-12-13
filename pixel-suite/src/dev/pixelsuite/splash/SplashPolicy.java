package dev.pixelsuite.splash;

import android.os.IBinder;
import android.util.Log;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

final class SplashPolicy {
    static final String LAUNCHER = "com.google.android.apps.nexuslauncher";
    static final String SHELL = "com.android.systemui";
    static final String ACTION = "dev.pixelmotion.a10.recents.SPLASH_LAYERS_V1";
    static final String COOKIE = ACTION + ".WINDOW";
    static final String STAMP = ACTION + ".TIME";
    static final int SIZE = 256;
    static final int LIFETIME = 1200;
    private static final int DESKTOP = -100, HOTSEAT = -101, DRAWER_PREDICTION = -102, ALL_APPS = -104;

    /**
     * ActivityOptions.getLaunchCookie() and ActivityRecord.mLaunchCookie
     * are not guaranteed to expose the raw IBinder on Android 17 QPR builds.
     * Resolve the wrapped token without relying on a public-field-only lookup.
     */
    static IBinder unwrapLaunchCookie(Object value) {
        if (value instanceof IBinder) return (IBinder) value;
        if (value == null) return null;
        Class<?> type = value.getClass();
        for (String name : new String[] {"binder", "mBinder"}) {
            for (Class<?> current = type; current != null; current = current.getSuperclass()) {
                try {
                    Field field = current.getDeclaredField(name);
                    field.setAccessible(true);
                    Object candidate = field.get(value);
                    if (candidate instanceof IBinder) return (IBinder) candidate;
                } catch (NoSuchFieldException ignored) {
                } catch (Throwable failure) {
                    Log.w("PixelSuiteSplash", "Cannot read launch-cookie field " + name, failure);
                }
            }
        }
        // Some platform builds change the wrapper's field name. If the named
        // fields are absent, accept the unique IBinder-typed field.
        IBinder discovered = null;
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                if (!IBinder.class.isAssignableFrom(field.getType())) continue;
                try {
                    field.setAccessible(true);
                    Object candidate = field.get(value);
                    if (candidate instanceof IBinder) {
                        if (discovered != null && discovered != candidate) {
                            discovered = null;
                            break;
                        }
                        discovered = (IBinder) candidate;
                    }
                } catch (Throwable failure) {
                    Log.w("PixelSuiteSplash", "Cannot inspect launch-cookie token field " + field.getName(), failure);
                }
            }
            if (discovered == null) continue;
        }
        if (discovered != null) return discovered;

        for (String name : new String[] {"getBinder", "getToken"}) {
            for (Class<?> current = type; current != null; current = current.getSuperclass()) {
                try {
                    Method method = current.getDeclaredMethod(name);
                    method.setAccessible(true);
                    Object candidate = method.invoke(value);
                    if (candidate instanceof IBinder) return (IBinder) candidate;
                } catch (NoSuchMethodException ignored) {
                } catch (Throwable failure) {
                    Log.w("PixelSuiteSplash", "Cannot invoke launch-cookie accessor " + name, failure);
                }
            }
        }
        StringBuilder shape = new StringBuilder();
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                if (shape.length() > 0) shape.append(", ");
                shape.append(field.getName()).append(':').append(field.getType().getName());
            }
            for (Method method : current.getDeclaredMethods()) {
                String methodName = method.getName().toLowerCase(java.util.Locale.ROOT);
                if (method.getParameterTypes().length == 0
                        && (methodName.contains("binder") || methodName.contains("token")
                        || methodName.contains("object"))) {
                    if (shape.length() > 0) shape.append(", ");
                    shape.append(method.getName()).append("()");
                }
            }
        }
        Log.w("PixelSuiteSplash", "Unsupported launch-cookie type: " + type.getName()
                + "; members=" + shape);
        return null;
    }

    static boolean fresh(long stamp, long now) { return stamp > 0 && now >= stamp && now - stamp < LIFETIME; }
    static boolean launcherApp(int container, int itemType) {
        return itemType == 0 && (container == DESKTOP || container == HOTSEAT || container == ALL_APPS || container == DRAWER_PREDICTION);
    }
    static boolean freshWindow(int type, int flags) { return type == 1 && (flags & (0x10 | 0x40)) == 0; }

    static int background(int[] pixels) {
        int[] weight = new int[512], reds = new int[512], greens = new int[512], blues = new int[512];
        int best = 0;
        for (int color : pixels) {
            int alpha = color >>> 24;
            if (alpha < 128) continue;
            int red = color >> 16 & 255, green = color >> 8 & 255, blue = color & 255;
            int slot = (red >> 5) * 64 + (green >> 5) * 8 + (blue >> 5);
            weight[slot] += alpha;
            reds[slot] += red * alpha;
            greens[slot] += green * alpha;
            blues[slot] += blue * alpha;
            if (weight[slot] > weight[best]) best = slot;
        }
        int total = weight[best];
        return total == 0 ? 0 : 0xff000000 | (reds[best] / total << 16) | (greens[best] / total << 8) | blues[best] / total;
    }

    static boolean visibleForeground(int[] pixels) {
        int visible = 0, clear = 0;
        for (int pixel : pixels) {
            if ((pixel >>> 24) > 32) visible++;
            if ((pixel >>> 24) < 224) clear++;
        }
        return visible > pixels.length / 1000 && clear > pixels.length / 100;
    }
}
