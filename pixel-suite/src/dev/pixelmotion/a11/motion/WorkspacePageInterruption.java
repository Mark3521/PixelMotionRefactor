package dev.pixelmotion.a11.motion;

import android.view.View;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import java.lang.reflect.Field;
import java.lang.reflect.Member;
import java.lang.reflect.Method;

/** Hand desktop spring ownership to native paging as soon as its drag is accepted. */
final class WorkspacePageInterruption {
    interface Handoff { void finish(Object launcher) throws Throwable; }

    static void install(ClassLoader loader,Handoff handoff)throws ReflectiveOperationException {
        Class<?> paged=Motion.load("com.android.launcher3.PagedView",loader);
        Class<?> workspace=Motion.load("com.android.launcher3.Workspace",loader);
        Class<?> launcher=Motion.load("com.android.launcher3.Launcher",loader);
        Field owner=Motion.field(workspace,"mLauncher");
        Field manager=Motion.field(launcher,"mStateManager");
        Field current=Motion.field(manager.getType(),"mState");
        Field dragging=Motion.field(paged,"mIsBeingDragged");
        Object normal=Motion.field(Motion.load("com.android.launcher3.LauncherState",loader),"NORMAL").get(null);
        Method begin=Motion.method(paged,"pageBeginTransition");
        Method deopt=XposedBridge.class.getMethod("deoptimizeMethod",Member.class);
        // Native determineScrollingStart sets mIsBeingDragged, then calls this
        // before the page consumes movement. It also calls here when resuming a
        // drag during an existing page snap, even if onPageBeginTransition skips.
        XposedBridge.hookMethod(begin,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p)throws Throwable {
                if(!Motion.onUiThread()||!workspace.isInstance(p.thisObject)
                        ||!dragging.getBoolean(p.thisObject)||!((View)p.thisObject).hasWindowFocus())return;
                Object activity=owner.get(p.thisObject);
                if(activity==null||current.get(manager.get(activity))!=normal)return;
                try{handoff.finish(activity);}
                catch(Throwable error){Motion.log("Workspace page handoff unavailable: "+error);}
            }
        });
        // ART may inline the small begin method into these current native callers.
        deopt.invoke(null,begin);
        for(Method method:paged.getDeclaredMethods())if(method.getName().equals("determineScrollingStart")
                ||method.getName().equals("onInterceptTouchEvent")||method.getName().equals("onTouchEvent"))deopt.invoke(null,method);
    }
    private WorkspacePageInterruption(){}
}
