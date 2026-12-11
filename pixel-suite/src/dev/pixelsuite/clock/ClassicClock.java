package dev.pixelsuite.clock;

import android.content.Context;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Collections;

/** Q clock views inside Android 17's native clock faces and burn-in-aware layouts. */
public final class ClassicClock {
    private static final String API = "com.android.systemui.plugins.keyguard.ui.clocks.";
    private static final String LAYOUT = "com.android.systemui.customization.clocks.view.DefaultClockFaceLayout";
    private static boolean installed, warned;

    private ClassicClock() { }

    public static synchronized void install(ClassLoader loader) {
        if (installed) return;
        try {
            Class<?> registry = Class.forName("com.android.systemui.shared.clocks.ClockRegistry",false,loader);
            Method create = registry.getDeclaredMethod("createCurrentClock",Context.class);
            // Validate the host contract before installing any interception.
            Class.forName(API+"ClockController",false,loader).getMethod("getSmallClock");
            Class.forName(API+"ClockFaceController",false,loader).getMethod("getLayout");
            Class.forName(LAYOUT,false,loader).getDeclaredField("view");
            ClockPlacement.install(loader);
            try { InlineSmartspace.install(loader); }
            catch(ReflectiveOperationException | RuntimeException | LinkageError error){warn(error);}
            XposedBridge.hookMethod(create,new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (p.hasThrowable() || p.getResult()==null || Looper.myLooper()!=Looper.getMainLooper()) return;
                    try { p.setResult(wrap(loader,(Context)p.args[0],p.getResult())); }
                    catch (Throwable error) { warn(error); } // The original controller remains usable.
                }
            });
            deopt(loader,"com.android.systemui.keyguard.data.repository.KeyguardClockRepositoryImpl$special$$inlined$map$2$2","emit");
            deopt(loader,"com.android.systemui.keyguard.ui.view.layout.sections.ClockSection","applyConstraints");
            installed=true;
        } catch (Throwable error) { warn(error); }
    }

    static Object wrap(ClassLoader loader, Context context, Object nativeClock) throws Exception {
        if (Proxy.isProxyClass(nativeClock.getClass()) && Proxy.getInvocationHandler(nativeClock) instanceof Controller) return nativeClock;
        Controller controller = new Controller(loader,context,nativeClock);
        Object result=proxy(loader,"ClockController",controller);
        // Publish only after both faces, all APIs and the proxy have been prepared.
        try { controller.small.commit(); controller.large.commit(); }
        catch (Throwable error) {
            controller.small.restore(); controller.large.restore();
            throw new IllegalStateException("Clock layout transaction failed",error);
        }
        return result;
    }

    static void place(Object model, Object constraints) throws Exception {
        Controller c=controller(current(model));
        if(c==null)return;
        boolean large = Boolean.TRUE.equals(call(field(model.getClass(),"isLargeClockVisible").get(model),"getValue"));
        boolean centered = Boolean.TRUE.equals(call(field(model.getClass(),"clockShouldBeCentered").get(model),"getValue"));
        c.placement.apply(constraints, large, centered,
                c.small.old.view.getParent() instanceof android.view.ViewGroup
                        ? (android.view.ViewGroup)c.small.old.view.getParent() : null);
    }

    private static Controller controller(Object clock) {
        if(clock==null || !Proxy.isProxyClass(clock.getClass()))return null;
        InvocationHandler h=Proxy.getInvocationHandler(clock);
        return h instanceof Controller?(Controller)h:null;
    }
    private static Object current(Object model) throws Exception {
        return call(field(model.getClass(),"currentClock").get(model),"getValue");
    }
    static Object targetLayout(Object clock,boolean target) {
        Controller c=controller(clock);
        return c==null?null:target?c.large.layout:c.small.layout;
    }
    static android.transition.Transition movement(Object model) throws Exception {
        Controller c=controller(current(model));
        return c==null?null:c.placement.movement(c.large.old.view);
    }

    private static final class Controller implements InvocationHandler {
        final Object nativeClock, events, config;
        final Face small, large;
        final ClockPlacement placement;
        Controller(ClassLoader loader,Context context,Object nativeClock) throws Exception {
            this.nativeClock=nativeClock;
            Object originalConfig=call(nativeClock,"getConfig");
            Class<?> configType=Class.forName(API+"ClockConfig",false,loader);
            config=configType.getConstructor(String.class,String.class,String.class,boolean.class,boolean.class)
                    .newInstance(call(originalConfig,"getId"),call(originalConfig,"getName"),call(originalConfig,"getDescription"),false,false);
            small=new Face(loader,context,call(nativeClock,"getSmallClock"),true);
            large=new Face(loader,context,call(nativeClock,"getLargeClock"),false);
            ((LegacyClockFace.Host)small.old.view).activeFace=large.old.view;
            placement=new ClockPlacement(loader,context,small.old.view,large.old.view);
            ((LegacyClockFace.Host)large.old.view).placement=placement;
            Object originalEvents=call(nativeClock,"getEvents");
            events=proxy(loader,"ClockEvents",(p,m,a)-> {
                if (m.getDeclaringClass()==Object.class) return object(p,m,a);
                if ("onTimeZoneChanged".equals(m.getName()) && a!=null && a[0]!=null) {
                    String id=(String)call(a[0],"getID"); small.old.timezone(id); large.old.timezone(id);
                }
                if ("onLocaleChanged".equals(m.getName()) || "onTimeFormatChanged".equals(m.getName())) {
                    small.old.tick(); large.old.tick();
                }
                return ClassicClock.invoke(originalEvents,m,a);
            });
        }
        @Override public Object invoke(Object p,Method method,Object[] args) throws Throwable {
            if (method.getDeclaringClass()==Object.class) return object(p,method,args);
            switch(method.getName()) {
                case "getSmallClock": return small.proxy;
                case "getLargeClock": return large.proxy;
                case "getEvents": return events;
                case "getConfig": return config;
                case "initialize":
                    Object result=ClassicClock.invoke(nativeClock,method,args);
                    small.applyTheme(call(small.nativeFace,"getTheme"));
                    large.applyTheme(call(large.nativeFace,"getTheme"));
                    if (args!=null && args.length>=2 && args[1] instanceof Number) {
                        small.old.doze(((Number)args[1]).floatValue()); large.old.doze(((Number)args[1]).floatValue());
                    }
                    return result;
                default: return ClassicClock.invoke(nativeClock,method,args);
            }
        }
    }

    private static final class Face implements InvocationHandler {
        final Object nativeFace, layout, proxy, events, animations, config;
        final LegacyClockFace old;
        final Field viewField, viewsField, modifierField;
        final Object originalView, originalViews, originalModifier, neutralModifier;
        final Context context;
        boolean committed;
        Face(ClassLoader loader,Context context,Object nativeFace,boolean small) throws Exception {
            this.context=context; this.nativeFace=nativeFace;
            layout=call(nativeFace,"getLayout");
            if (!LAYOUT.equals(layout.getClass().getName())) throw new IllegalStateException("Unsupported clock layout");
            viewField=field(layout.getClass(),"view"); viewsField=field(layout.getClass(),"views");
            modifierField=field(layout.getClass(),"largeClockModifier");
            originalView=viewField.get(layout); originalViews=viewsField.get(layout); originalModifier=modifierField.get(layout);
            neutralModifier=field(layout.getClass(),"smallClockModifier").get(layout);
            if (!(originalView instanceof View) || ((View)originalView).getParent()!=null)
                throw new IllegalStateException("Clock already attached");
            old=new LegacyClockFace(context,small);
            old.view.setId(((View)originalView).getId());
            // DefaultClockFaceLayout's existing elements use this view through their
            // owner. Keep the real elements, scene keys, modifiers and burnInAware.
            config=Class.forName(API+"ClockFaceConfig",false,loader).getConstructor().newInstance();
            events=proxy(loader,"ClockFaceEvents",(p,m,a)-> {
                if (m.getDeclaringClass()==Object.class) return object(p,m,a);
                if ("onTimeTick".equals(m.getName())) old.tick();
                else if ("onThemeChanged".equals(m.getName()) && a!=null) applyTheme(a[0]);
                // Q's sizes are from its XML resources, not FlexClock's font scale.
                return null;
            });
            animations=proxy(loader,"ClockAnimations",(p,m,a)-> {
                if (m.getDeclaringClass()==Object.class) return object(p,m,a);
                if ("doze".equals(m.getName()) && a!=null) old.doze(((Number)a[0]).floatValue());
                // Position/fold/enter transforms remain owned by the native clock
                // element's parent. Do not reset translation or scale here.
                return null;
            });
            proxy=proxy(loader,"ClockFaceController",this);
            applyTheme(call(nativeFace,"getTheme"));
        }
        void applyTheme(Object theme) {
            if (theme==null) return;
            try { old.theme(((Number)theme.getClass().getMethod("getDefaultColor",Context.class).invoke(theme,context)).intValue()); }
            catch (ReflectiveOperationException error) { warn(error); }
        }
        void commit() throws IllegalAccessException {
            committed=true;
            viewField.set(layout,old.view); viewsField.set(layout,Collections.singletonList(old.view));
            // FlexClock's large-only callback closes over its hidden digit grid.
            // The default neutral modifier keeps the outer native burn-in modifier.
            modifierField.set(layout,neutralModifier);
        }
        void restore() {
            if (!committed) return;
            try { viewField.set(layout,originalView); viewsField.set(layout,originalViews); modifierField.set(layout,originalModifier); }
            catch (IllegalAccessException error) { warn(error); }
            committed=false;
        }
        @Override public Object invoke(Object p,Method method,Object[] args) throws Throwable {
            if (method.getDeclaringClass()==Object.class) return object(p,method,args);
            switch(method.getName()) {
                case "getView": return old.view;
                case "getLayout": return layout;
                case "getEvents": return events;
                case "getAnimations": return animations;
                case "getConfig": return config;
                case "setTheme":
                    Object result=ClassicClock.invoke(nativeFace,method,args); applyTheme(args[0]); return result;
                default: return ClassicClock.invoke(nativeFace,method,args);
            }
        }
    }

    private static Object proxy(ClassLoader loader,String name,InvocationHandler handler) throws ClassNotFoundException {
        return Proxy.newProxyInstance(loader,new Class<?>[]{Class.forName(API+name,false,loader)},handler);
    }
    private static Object object(Object proxy,Method method,Object[] args) {
        if ("equals".equals(method.getName())) return proxy==args[0];
        if ("hashCode".equals(method.getName())) return System.identityHashCode(proxy);
        return "Pixel Android 10 Clock";
    }
    private static Object call(Object target,String name) throws ReflectiveOperationException {
        Method method=target.getClass().getMethod(name); method.setAccessible(true); return method.invoke(target);
    }
    private static Object invoke(Object target,Method method,Object[] args) throws Throwable {
        try { return method.invoke(target,args); }
        catch (InvocationTargetException error) { throw error.getCause(); }
    }
    private static Field field(Class<?> type,String name) throws NoSuchFieldException {
        Field field=type.getDeclaredField(name);field.setAccessible(true);return field;
    }
    private static void deopt(ClassLoader loader,String name,String target) {
        try {
            Method deopt=XposedBridge.class.getMethod("deoptimizeMethod",java.lang.reflect.Member.class);
            for (Method method:Class.forName(name,false,loader).getDeclaredMethods())
                if (method.getName().equals(target)) deopt.invoke(null,method);
        } catch (ReflectiveOperationException|RuntimeException ignored) { }
    }
    static void warn(Throwable error) {
        if(warned)return;warned=true;
        if(error instanceof InvocationTargetException && error.getCause()!=null)error=error.getCause();
        Log.w("PixelClassicClock","Q clock unavailable; retaining native clock",error);
    }
}
