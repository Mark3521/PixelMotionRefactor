package dev.pixelsuite.clock;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.regex.Pattern;

/**
 * Android 17 Smartspace bridge.
 *
 * The old BcSmartspaceView/SmartspaceSection view hooks are no longer part of
 * the current lockscreen path. Android 17 delivers SmartspaceTarget lists via
 * SmartspaceSession.OnTargetsAvailableListener and renders DWA in Compose.
 * We observe only the lockscreen controller's listener and render a compact
 * forecast in the clock face we own; native Smartspace cards remain untouched.
 */
final class InlineSmartspace {
    private static final String TAG = "PixelClassicClock";
    private static final int DAILY_FORECAST = 54;
    private static final int TOMORROW_FORECAST = 61;
    private static final Pattern HEADING = Pattern.compile(
            "(?i)^(?:weather|forecast|天气|今日天气|明日天气|今天|明天|tomorrow|today)[：: ]*$");
    private static final Pattern PREFIX = Pattern.compile(
            "(?i)^(?:(?:today|tomorrow|weather|forecast)[：: ]+|(?:今天|今日|明天|明日)[：: ]*)");
    private static final Pattern TOMORROW = Pattern.compile(
            "(?i)(?:tomorrow|明天|明日)");
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Map<LegacyClockFace, Boolean> FACES =
            Collections.synchronizedMap(new WeakHashMap<LegacyClockFace, Boolean>());
    private static volatile String currentSummary = "";
    private static volatile boolean installed;
    private static final Map<Class<?>, Boolean> HOOKED =
            Collections.synchronizedMap(new WeakHashMap<Class<?>, Boolean>());

    private InlineSmartspace() { }

    // Compatibility helpers used by the optional legacy ConstraintSet placement code.
    static android.widget.TextView label(android.view.View view) { return null; }
    static int dp(android.view.View view, int value) {
        return Math.round(value * view.getResources().getDisplayMetrics().density);
    }

    static void attach(LegacyClockFace face) {
        if (face == null) return;
        FACES.put(face, Boolean.TRUE);
        face.summary(currentSummary);
    }

    static synchronized void install(ClassLoader loader) {
        if (installed) return;
        boolean targetsHooked = false;
        boolean weatherDataHooked = false;
        try {
            Class<?> session = Class.forName("android.app.smartspace.SmartspaceSession", false, loader);
            int registrations = 0;
            for (Method method : session.getDeclaredMethods()) {
                if (!"addOnTargetsAvailableListener".equals(method.getName())) continue;
                method.setAccessible(true);
                XposedBridge.hookMethod(method, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        try {
                            if (p.args == null || p.args.length < 2) return;
                            Object listener = p.args[p.args.length - 1];
                            hookLockscreenListener(listener, loader);
                        } catch (Throwable error) {
                            log("listener registration inspection failed: " + error);
                        }
                    }
                });
                registrations++;
            }
            targetsHooked = registrations > 0;
            log("SmartspaceSession target-list bridge " + (targetsHooked
                    ? "installed (" + registrations + " registration method(s))"
                    : "unavailable: registration method not found"));
        } catch (Throwable error) {
            log("SmartspaceSession target-list bridge unavailable: " + error);
        }
        try {
            Class<?> monitor = Class.forName("com.android.keyguard.KeyguardUpdateMonitor", false, loader);
            int count = 0;
            for (Method method : monitor.getDeclaredMethods()) {
                if (!"sendWeatherData".equals(method.getName()) || method.getParameterTypes().length != 1) continue;
                method.setAccessible(true);
                XposedBridge.hookMethod(method, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        try {
                            Object data = p.args == null || p.args.length == 0 ? null : p.args[0];
                            if (data == null) {
                                publish("");
                                return;
                            }
                            String description = String.valueOf(data.getClass()
                                    .getMethod("getDescription").invoke(data));
                            int temperature = ((Number) data.getClass()
                                    .getMethod("getTemperature").invoke(data)).intValue();
                            boolean celsius = (Boolean) data.getClass()
                                    .getMethod("getUseCelsius").invoke(data);
                            publish(description + " · " + temperature + "°" + (celsius ? "C" : "F"));
                        } catch (Throwable error) {
                            log("WeatherData callback extraction failed: " + error);
                        }
                    }
                });
                count++;
            }
            weatherDataHooked = count > 0;
            log("Keyguard WeatherData bridge " + (weatherDataHooked
                    ? "installed (" + count + " method(s))"
                    : "unavailable: sendWeatherData not found"));
        } catch (Throwable error) {
            log("Keyguard WeatherData bridge unavailable: " + error);
        }
        installed = targetsHooked || weatherDataHooked;
        if (!installed) log("no Android 17 weather data entrypoint could be hooked");
    }

    private static void hookLockscreenListener(Object listener, ClassLoader loader) {
        if (listener == null) return;
        Class<?> type = listener.getClass();
        String name = type.getName();
        if (!name.contains("LockscreenSmartspaceController")) return;
        synchronized (HOOKED) {
            if (HOOKED.containsKey(type)) return;
            HOOKED.put(type, Boolean.TRUE);
        }
        int count = 0;
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            for (Method method : current.getDeclaredMethods()) {
                if (!"onTargetsAvailable".equals(method.getName())
                        || method.getParameterTypes().length != 1
                        || !List.class.isAssignableFrom(method.getParameterTypes()[0])) continue;
                try {
                    method.setAccessible(true);
                    XposedBridge.hookMethod(method, new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            if (p.hasThrowable() || p.args == null || !(p.args[0] instanceof List)) return;
                            try {
                                String summary = extract((List<?>) p.args[0], loader);
                                publish(summary);
                            } catch (Throwable error) {
                                log("weather target extraction failed: " + error);
                            }
                        }
                    });
                    count++;
                } catch (Throwable error) {
                    log("cannot hook lockscreen Smartspace callback: " + error);
                }
            }
        }
        log("lockscreen Smartspace target callback hooked: " + name + " methods=" + count);
    }

    private static String extract(List<?> targets, ClassLoader loader) throws Exception {
        Class<?> targetClass = Class.forName("android.app.smartspace.SmartspaceTarget", false, loader);
        Method feature = targetClass.getMethod("getFeatureType");
        Method targetId = targetClass.getMethod("getSmartspaceTargetId");
        Method template = null;
        Method[] itemGetters = null;
        Method itemText = null;
        Method textValue = null;
        try {
            template = targetClass.getMethod("getTemplateData");
            Class<?> dataType = template.getReturnType();
            itemGetters = new Method[] {
                    dataType.getMethod("getPrimaryItem"),
                    dataType.getMethod("getSubtitleItem"),
                    dataType.getMethod("getSubtitleSupplementalItem"),
                    dataType.getMethod("getSupplementalLineItem")
            };
            itemText = itemGetters[0].getReturnType().getMethod("getText");
            textValue = itemText.getReturnType().getMethod("getText");
        } catch (ReflectiveOperationException unavailableTemplateApi) {
            log("Smartspace template text API unavailable; using WeatherData extras");
        }
        Method created = targetClass.getMethod("getCreationTimeMillis");
        int weatherFeature = 1;
        try {
            Field field = targetClass.getField("FEATURE_WEATHER");
            weatherFeature = field.getInt(null);
        } catch (ReflectiveOperationException ignored) { }

        LocalDate today = LocalDate.now(ZoneId.systemDefault());
        String todayText = "";
        String tomorrowText = "";
        long todayTime = Long.MIN_VALUE;
        long tomorrowTime = Long.MIN_VALUE;

        for (Object target : targets) {
            if (target == null || !targetClass.isInstance(target)) continue;
            int kind = ((Number) feature.invoke(target)).intValue();
            String id = (String) targetId.invoke(target);
            boolean nextDay = kind == TOMORROW_FORECAST
                    || (id != null && id.startsWith("WEATHER_TOMORROW_FORECAST"));
            boolean weather = kind == weatherFeature || kind == DAILY_FORECAST
                    || kind == TOMORROW_FORECAST;
            if (!weather) continue;

            ArrayList<String> parts = new ArrayList<>();
            Object data = template == null ? null : template.invoke(target);
            if (data != null && itemGetters != null) {
                for (Method getter : itemGetters) {
                    Object item = getter.invoke(data);
                    Object text = item == null ? null : itemText.invoke(item);
                    if (text != null) add(parts, clean(textValue.invoke(text)));
                }
            }
            String compact = forecast(parts, nextDay);
            if (compact.isEmpty() && kind == weatherFeature) {
                compact = fromWeatherExtras(target, targetClass);
            }
            if (compact.isEmpty()) continue;

            long timestamp = ((Number) created.invoke(target)).longValue();
            LocalDate date = timestamp <= 0 ? today
                    : Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()).toLocalDate();
            if (nextDay) {
                if (tomorrowText.isEmpty() || timestamp > tomorrowTime) {
                    tomorrowText = compact;
                    tomorrowTime = timestamp;
                }
            } else if (date.equals(today)
                    && (todayText.isEmpty() || timestamp > todayTime)) {
                todayText = compact;
                todayTime = timestamp;
            }
        }
        return !todayText.isEmpty() ? todayText : tomorrowText;
    }

    private static String fromWeatherExtras(Object target, Class<?> targetClass) {
        try {
            Object action = targetClass.getMethod("getBaseAction").invoke(target);
            if (action == null) return "";
            Object value = action.getClass().getMethod("getExtras").invoke(action);
            if (!(value instanceof Bundle)) return "";
            Bundle extras = (Bundle) value;
            String description = extras.getString("description");
            String rawTemperature = extras.getString("temperature");
            if (TextUtils.isEmpty(description) || TextUtils.isEmpty(rawTemperature)
                    || !extras.containsKey("use_celsius")) return "";
            int temperature = Integer.parseInt(rawTemperature);
            boolean celsius = extras.getBoolean("use_celsius");
            return description.trim() + " · " + temperature + "°" + (celsius ? "C" : "F");
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static String forecast(List<String> parts, boolean tomorrow) {
        ArrayList<String> values = new ArrayList<>();
        for (String value : parts) {
            String part = value;
            if (HEADING.matcher(part).matches()) continue;
            part = PREFIX.matcher(part).replaceFirst("").trim();
            add(values, part);
        }
        if (values.isEmpty()) return "";
        String body = TextUtils.join(" · ", values);
        if (body.isEmpty()) return "";
        if (TOMORROW.matcher(body).find()) return body;
        return (tomorrow ? "明日 " : "今日 ") + body;
    }

    private static String clean(Object value) {
        return value == null ? "" : value.toString()
                .replaceAll("[\\s\\u00a0\\u3000]+", " ").trim();
    }

    private static void add(List<String> values, String value) {
        if (!TextUtils.isEmpty(value) && !values.contains(value)) values.add(value);
    }

    private static void publish(String summary) {
        final String value = summary == null ? "" : summary.trim();
        if (value.equals(currentSummary)) return;
        currentSummary = value;
        MAIN.post(() -> {
            synchronized (FACES) {
                for (LegacyClockFace face : FACES.keySet()) {
                    if (face != null) face.summary(value);
                }
            }
        });
        log("lockscreen weather summary updated: " + (value.isEmpty() ? "<empty>" : value));
    }

    private static void log(String message) {
        XposedBridge.log(TAG + ": " + message);
        Log.i(TAG, message);
    }
}
