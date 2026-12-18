package dev.pixelsuite.splash;

import android.app.ActivityOptions;
import android.app.BroadcastOptions;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.os.*;
import android.util.Log;
import android.view.View;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.WeakHashMap;

public final class HomeSplash {
    private static final WeakHashMap<View,Ticket> fetched = new WeakHashMap<>(), launched = new WeakHashMap<>();
    private static final ThreadLocal<Ticket> click = new ThreadLocal<>();
    private static final ThreadLocal<Object> nativeIcon = new ThreadLocal<>();
    private static Handler worker;
    private static boolean installed;

    private static final class Ticket {
        final Object load;
        final long stamp = SystemClock.uptimeMillis();
        ComponentName target;
        volatile boolean accepted;
        Ticket(Object load) { this.load = load; }
    }

    public static boolean nativeFrame(Object icon) { return installed && nativeIcon.get() == icon; }

    /** Resolve startIconLoad across Launcher releases that append optional flags. */
    private static Method findStartIconLoad(Class<?> floating, Class<?> launcher, Class<?> item, Class<?> state) throws Exception {
        Method match = null;
        int bestCount = 0;
        for (Method candidate : floating.getDeclaredMethods()) {
            if (!"startIconLoad".equals(candidate.getName()) || candidate.getReturnType() != state
                    || !java.lang.reflect.Modifier.isStatic(candidate.getModifiers())) continue;
            Class<?>[] parameters = candidate.getParameterTypes();
            if ((parameters.length != 5 && parameters.length != 6)
                    || parameters[0] != launcher || parameters[1] != View.class || parameters[2] != item
                    || parameters[3] != RectF.class || parameters[4] != Drawable.class
                    || (parameters.length == 6 && parameters[5] != boolean.class)) continue;
            if (parameters.length > bestCount) {
                match = candidate;
                bestCount = parameters.length;
            } else if (parameters.length == bestCount) {
                throw new NoSuchMethodException("Ambiguous FloatingIconView.startIconLoad overload: " + candidate);
            }
        }
        if (match == null) {
            throw new NoSuchMethodException("No compatible FloatingIconView.startIconLoad method in " + floating.getName());
        }
        match.setAccessible(true);
        return match;
    }

    public static void install(ClassLoader loader) {
        Log.i("PixelSuiteSplash", "HomeSplash.install entered; loader=" + loader);
        try {
            String base = "com.android.launcher3.";
            Class<?> launcher = loader.loadClass(base+"uioverrides.QuickstepLauncher"), item = loader.loadClass(base+"model.data.ItemInfo");
            Class<?> bubble = loader.loadClass(base+"BubbleTextView"), floating = loader.loadClass(base+"views.FloatingIconView");
            Class<?> runner = loader.loadClass(base+"QuickstepTransitionManager$7"), folder = loader.loadClass(base+"dragndrop.FolderAdaptiveIcon");
            Field container = item.getField("container"), type = item.getField("itemType"), user = item.getField("user");
            Field hasSplash = runner.getField("val$hasSplashScreen"), floatingView = runner.getField("val$floatingView"), original = runner.getField("val$v");
            Class<?> state = floating.getField("mIconLoadResult").getType();
            Field owner = state.getField("itemInfo"), loaded = state.getField("isIconLoaded"), drawable = state.getField("drawable"), offset = state.getField("iconOffset");
            Method bounds = bubble.getMethod("getIconBounds",Rect.class), cookie = ActivityOptions.class.getMethod("getLaunchCookie");
            Method options = launcher.getDeclaredMethod("getActivityLaunchOptions",View.class,item);
            Field wrapped = options.getReturnType().getField("options");
            Method launch = launcher.getDeclaredMethod("startActivitySafely",View.class,Intent.class,item);
            // Android 17 QPR2 Launcher no longer exposes fetchIcon(...). Icon loading
            // is initiated through the static FloatingIconView.startIconLoad(...).
            Method fetch = findStartIconLoad(floating,loader.loadClass(base+"Launcher"),item,state);
            Log.i("PixelSuiteSplash", "Resolved Launcher icon-load method: " + fetch.toGenericString());
            Method update = runner.getDeclaredMethod("onUpdate",float.class,boolean.class);
            XposedBridge.hookMethod(fetch,new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam call) throws Exception {
                    Object result = call.getResult();
                    View source = (View)call.args[1];
                    Object info = call.args[2];
                    if (installed && Looper.myLooper()==Looper.getMainLooper()
                            && source!=null && bubble.isInstance(source) && info!=null && result!=null
                            && owner.get(result)==info) {
                        fetched.put(source,new Ticket(result));
                    }
                }
            });
            XposedBridge.hookMethod(launch,new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam call) throws Exception {
                    call.setObjectExtra("previousClick",click.get()); click.remove();
                    View source = (View)call.args[0]; Object info = call.args[2]; Intent intent = (Intent)call.args[1];
                    Ticket ticket = fetched.remove(source); launched.remove(source);
                    if (!installed || ticket==null || info==null || source.getTag()!=info || owner.get(ticket.load)!=info || intent==null || intent.getComponent()==null
                            || !SplashPolicy.fresh(ticket.stamp,SystemClock.uptimeMillis()) || !Intent.ACTION_MAIN.equals(intent.getAction()) || !intent.hasCategory(Intent.CATEGORY_LAUNCHER)
                            || !android.os.Process.myUserHandle().equals(user.get(info)) || !SplashPolicy.launcherApp(container.getInt(info),type.getInt(info))) return;
                    ticket.target = intent.getComponent(); click.set(ticket);
                    call.args[1]=new Intent(intent).putExtra(SplashPolicy.STAMP,ticket.stamp);
                }
                @Override protected void afterHookedMethod(MethodHookParam call) {
                    Ticket previous = (Ticket)call.getObjectExtra("previousClick");
                    if (previous==null) click.remove(); else click.set(previous);
                }
            });
            XposedBridge.hookMethod(options,new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam call) throws Exception {
                    Ticket ticket = click.get(); View source = (View)call.args[0];
                    if (ticket==null || source==null || owner.get(ticket.load)!=source.getTag() || call.getResult()==null) return;
                    Object launchCookie = cookie.invoke(wrapped.get(call.getResult()));
                    if (launchCookie == null) {
                        Log.i("PixelSuiteSplash", "Launcher getLaunchCookie returned null");
                        return;
                    }
                    // Handle both legacy raw IBinder cookies and Android 17 wrapper objects.
                    Log.i("PixelSuiteSplash", "Launcher raw launch-cookie type=" + launchCookie.getClass().getName());
                    IBinder key = SplashPolicy.unwrapLaunchCookie(launchCookie);
                    if (key == null) {
                        Log.w("PixelSuiteSplash", "Launcher launch-cookie could not be unwrapped");
                        return;
                    }
                    Log.i("PixelSuiteSplash", "Launcher cookie extracted: "
                            + launchCookie.getClass().getName());
                    Context context = source.getContext().getApplicationContext(); Rect box = new Rect(); bounds.invoke(source,box);
                    int blurId = context.getResources().getIdentifier("blur_size_medium_outline","dimen",context.getPackageName());
                    int blur = blurId==0 ? 0 : context.getResources().getDimensionPixelSize(blurId);
                    int width = box.width()+blur; if (width<=0) return;
                    launched.put(source,ticket);
                    new Handler(Looper.getMainLooper()).postDelayed(()->{ if (launched.get(source)==ticket) launched.remove(source); },SplashPolicy.LIFETIME);
                    worker.post(new Runnable() {
                        public void run() {
                            try {
                                if (SystemClock.uptimeMillis()-ticket.stamp>180) return;
                                Drawable icon; int padding;
                                synchronized (ticket.load) {
                                    if (!loaded.getBoolean(ticket.load)) { worker.postDelayed(this,2); return; }
                                    icon=(Drawable)drawable.get(ticket.load); padding=offset.getInt(ticket.load)-blur/2;
                                }
                                if (!(icon instanceof AdaptiveIconDrawable) || folder.isInstance(icon)) return;
                                LayerImage image=LayerImage.from((AdaptiveIconDrawable)icon,context.getResources(),padding/(float)width);
                                if (image==null) return;
                                Bundle payload=new Bundle(); payload.putBinder("cookie",key); payload.putLong("time",ticket.stamp);
                                payload.putString("target",ticket.target.flattenToString()); payload.putInt("background",image.background); payload.putIntArray("foreground",image.foreground);
                                payload.putParcelable("accepted",new ResultReceiver(null) {
                                    @Override protected void onReceiveResult(int code,Bundle ignored) {
                                        if (code==1) {
                                            ticket.accepted=true;
                                            Log.i("PixelSuiteSplash", "SystemUI accepted launcher layers for " + ticket.target.flattenToString());
                                        } else {
                                            Log.w("PixelSuiteSplash", "SystemUI returned unexpected layer result=" + code);
                                        }
                                    }
                                });
                                Intent delivery = new Intent(SplashPolicy.ACTION).setPackage(SplashPolicy.SHELL).putExtras(payload)
                                        .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY|Intent.FLAG_RECEIVER_FOREGROUND);
                                BroadcastOptions identity=BroadcastOptions.makeBasic(); identity.setShareIdentityEnabled(true);
                                context.sendBroadcast(delivery,null,identity.toBundle());
                                Log.i("PixelSuiteSplash", "Launcher layers broadcast sent for " + ticket.target.flattenToString());
                            } catch (Throwable failure) {
                                Log.w("PixelSuiteSplash","No launcher layers for this launch",failure);
                                XposedBridge.log(failure);
                            }
                        }
                    });
                }
            });
            Log.i("PixelSuiteSplash", "Launcher splash hooks installed");
            XposedBridge.hookMethod(update,new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam call) throws Exception {
                    call.setObjectExtra("previousIcon",nativeIcon.get()); nativeIcon.remove();
                    if (!installed || !hasSplash.getBoolean(call.thisObject)) return;
                    Ticket ticket = launched.get(original.get(call.thisObject));
                    if (ticket!=null && ticket.accepted && SplashPolicy.fresh(ticket.stamp,SystemClock.uptimeMillis())) nativeIcon.set(floatingView.get(call.thisObject));
                }
                @Override protected void afterHookedMethod(MethodHookParam call) {
                    Object previous=call.getObjectExtra("previousIcon"); if (previous==null) nativeIcon.remove(); else nativeIcon.set(previous);
                }
            });
            HandlerThread thread=new HandlerThread("PixelSuite-icon"); thread.start(); worker=new Handler(thread.getLooper()); installed=true;
        } catch (Throwable failure) {
            Log.w("PixelSuiteSplash","Launcher splash hooks unavailable",failure);
            XposedBridge.log(failure);
        }
    }
}
