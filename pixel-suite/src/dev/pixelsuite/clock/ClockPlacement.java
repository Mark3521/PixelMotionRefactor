package dev.pixelsuite.clock;

import android.content.Context;
import android.content.res.Resources;
import android.view.View;
import android.view.ViewGroup;
import android.transition.ChangeBounds;
import android.transition.Transition;
import android.transition.TransitionSet;
import android.view.animation.PathInterpolator;
import android.widget.LinearLayout;
import android.view.Gravity;
import android.widget.TextView;
import android.transition.TransitionManager;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Static ConstraintLayout geometry only; native transitions and burn-in remain owners. */
final class ClockPlacement {
    private static final String SECTIONS = "com.android.systemui.keyguard.ui.view.layout.sections.";
    private static int midpoint;
    private static int burnInDateSmall, burnInDateLarge;
    private static boolean installed;
    private static final int TOP=3, BOTTOM=4, START=6, END=7, WRAP=-2;
    private final Context context;
    private final View active;
    private final int small, large, dateSmall, dateLarge, smartspace, split, dateHeight, dateGap, smallTop, barrierBottom, barrierTop, burnIn;
    private final Method clear, connect, width, height, constrainedWidth, maxHeight, biasX, biasY, create, percent, visibility, barrier;
    private final Method getReferences, setReferences;
    private final Method guidelineBegin, cloneSet, applySet;
    private final Class<?> setClass;
    private final Field contentHeight;
    private final int stackId, notificationBounds;
    private boolean lastLarge, lastCentered=true, refreshPosted;
    private int lastContent=-1;

    static boolean isInstalled() { return installed; }

    static synchronized void install(ClassLoader loader) throws Exception {
        if (installed) return;
        Class<?> constraints=Class.forName("androidx.constraintlayout.widget.ConstraintSet",false,loader);
        // Prepare both entry points before registering; never intercept unrelated
        // ConstraintSets, previews, external displays or third-party clock faces.
        Class<?> clock=Class.forName(SECTIONS+"ClockSection",false,loader);
        Class<?> smart=Class.forName(SECTIONS+"SmartspaceSection",false,loader);
        Method a=findConstraintMethod(clock,constraints);
        Method b=findConstraintMethod(smart,constraints);
        Field clockModel=clock.getDeclaredField("keyguardClockViewModel"); clockModel.setAccessible(true);
        Field smartModel=smart.getDeclaredField("keyguardClockViewModel"); smartModel.setAccessible(true);
        hook(a,clockModel); hook(b,smartModel);
        Class<?> burnIn=Class.forName(SECTIONS+"AodBurnInLayer",false,loader);
        XposedBridge.hookMethod(burnIn.getDeclaredMethod("addView",View.class),new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if(p.args[0] instanceof View)p.args[0]=retargetBurnIn((View)p.args[0]);
            }
        });
        Class<?> helper=Class.forName("androidx.constraintlayout.widget.ConstraintHelper",false,loader);
        Field liveIds=helper.getDeclaredField("mIds");liveIds.setAccessible(true);
        Field liveCount=helper.getDeclaredField("mCount");liveCount.setAccessible(true);
        Method setLiveReferences=burnIn.getMethod("setReferencedIds",int[].class);
        XposedBridge.hookMethod(burnIn.getDeclaredMethod("updatePostLayout"),new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                try { normalizeBurnIn((View)p.thisObject,liveIds,liveCount,setLiveReferences); }
                catch(Exception error){ClassicClock.warn(error);}
            }
        });
        Class<?> stack=Class.forName("com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayout",false,loader);
        XposedBridge.hookMethod(stack.getDeclaredMethod("updateContentHeight"),new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if(p.hasThrowable())return;
                View root=((View)p.thisObject).getRootView();
                if(burnInDateLarge==0)return;
                View date=root.findViewById(burnInDateLarge);
                if(date==null || !(date.getParent() instanceof ViewGroup))return;
                ViewGroup parent=(ViewGroup)date.getParent();
                for(int i=0;i<parent.getChildCount();i++) {
                    View child=parent.getChildAt(i);
                    if(child instanceof LegacyClockFace.Host) {
                        ClockPlacement placement=((LegacyClockFace.Host)child).placement;
                        if(placement!=null){placement.onContentChanged();break;}
                    }
                }
            }
        });
        Class<?> controller=Class.forName("com.android.systemui.plugins.keyguard.ui.clocks.ClockController",false,loader);
        for(String name:new String[]{"getTargetClockFace","getNonTargetClockFace"}) {
            final boolean target=name.equals("getTargetClockFace");
            XposedBridge.hookMethod(clock.getDeclaredMethod(name,controller),new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    Object replacement=ClassicClock.targetLayout(p.args[0],target);
                    if(replacement!=null)p.setResult(replacement);
                }
            });
        }
        Class<?> intra=Class.forName("com.android.systemui.keyguard.ui.view.layout.blueprints.transitions.IntraBlueprintTransition",false,loader);
        XposedBridge.hookAllConstructors(intra,new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if(p.hasThrowable() || p.args.length<2)return;
                try {
                    Transition replacement=ClassicClock.movement(p.args[1]);
                    if(replacement==null)return;
                    TransitionSet set=(TransitionSet)p.thisObject;
                    for(int i=0;i<set.getTransitionCount();i++) {
                        Transition child=set.getTransitionAt(i);
                        if(child.getClass().getName().equals(SECTIONS+"transitions.ClockSizeTransition")) {
                            set.removeTransition(child);set.addTransition(replacement);break;
                        }
                    }
                } catch(Exception error){ClassicClock.warn(error);}
            }
        });
        installed=true;
    }

    private static Method findConstraintMethod(Class<?> owner,Class<?> constraints) throws NoSuchMethodException {
        for (Method method : owner.getDeclaredMethods()) {
            if (!"applyConstraints".equals(method.getName())) continue;
            for (Class<?> parameter : method.getParameterTypes()) {
                if (parameter.isAssignableFrom(constraints) || constraints.isAssignableFrom(parameter)) {
                    method.setAccessible(true);
                    XposedBridge.log("PixelClassicClock: constraint entry found " + owner.getName()
                            + "#" + method.getName() + " params=" + java.util.Arrays.toString(method.getParameterTypes()));
                    return method;
                }
            }
        }
        throw new NoSuchMethodException(owner.getName() + ".applyConstraints(ConstraintSet*)");
    }

    private static void hook(Method method,Field model) {
        final int constraintIndex = constraintIndex(method);
        XposedBridge.hookMethod(method,new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable() || p.args == null || constraintIndex >= p.args.length) return;
                try { ClassicClock.place(model.get(p.thisObject),p.args[constraintIndex]); }
                catch (Exception error) { ClassicClock.warn(error); }
            }
        });
    }

    private static int constraintIndex(Method method) {
        Class<?>[] types = method.getParameterTypes();
        for (int i=0;i<types.length;i++) {
            String name = types[i].getName();
            if ("androidx.constraintlayout.widget.ConstraintSet".equals(name)) return i;
        }
        return 0;
    }

    ClockPlacement(ClassLoader loader,Context context,View small,View large) throws Exception {
        this.context=context; this.small=small.getId(); this.large=large.getId(); this.active=large;
        Resources r=context.getResources();
        dateSmall=id(r,"date_smartspace_view"); dateLarge=id(r,"date_smartspace_view_large");
        burnInDateSmall=dateSmall; burnInDateLarge=dateLarge;
        smartspace=id(r,"bc_smartspace_view"); split=id(r,"split_shade_guideline");
        smallTop=id(r,"small_clock_guideline_top");
        barrierBottom=id(r,"smart_space_barrier_bottom"); barrierTop=id(r,"smart_space_barrier_top");
        burnIn=id(r,"burn_in_layer");
        dateHeight=dp(24);
        dateGap=dp(12);
        stackId=id(r,"notification_stack_scroller"); notificationBounds=id(r,"nssl_placeholder");
        contentHeight=Class.forName("com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayout",false,loader)
                .getDeclaredField("mContentHeight");contentHeight.setAccessible(true);
        Class<?> set=Class.forName("androidx.constraintlayout.widget.ConstraintSet",false,loader);
        setClass=set;
        Class<?> parentType=Class.forName("androidx.constraintlayout.widget.ConstraintLayout",false,loader);
        cloneSet=set.getMethod("clone",parentType); applySet=set.getMethod("applyTo",parentType);
        clear=set.getMethod("clear",int.class,int.class);
        connect=set.getMethod("connect",int.class,int.class,int.class,int.class,int.class);
        width=set.getMethod("constrainWidth",int.class,int.class); height=set.getMethod("constrainHeight",int.class,int.class);
        constrainedWidth=set.getMethod("constrainedWidth",int.class,boolean.class);
        maxHeight=set.getMethod("constrainMaxHeight",int.class,int.class);
        biasX=set.getMethod("setHorizontalBias",int.class,float.class); biasY=set.getMethod("setVerticalBias",int.class,float.class);
        create=set.getMethod("create",int.class,int.class); percent=set.getMethod("setGuidelinePercent",int.class,float.class);
        guidelineBegin=set.getMethod("setGuidelineBegin",int.class,int.class);
        visibility=set.getMethod("setVisibility",int.class,int.class);
        barrier=set.getMethod("createBarrier",int.class,int.class,int.class,int[].class);
        getReferences=set.getMethod("getReferencedIds",int.class);
        setReferences=set.getMethod("setReferencedIds",int.class,int[].class);
        synchronized (ClockPlacement.class) { if(midpoint==0)midpoint=View.generateViewId(); }
    }

    static View retargetBurnIn(View view) {
        if(view instanceof LegacyClockFace.Host) {
            View active=((LegacyClockFace.Host)view).activeFace;
            return active!=null?active:view;
        }
        if(view.getId()!=burnInDateSmall || !(view.getParent() instanceof ViewGroup))return view;
        ViewGroup parent=(ViewGroup)view.getParent();
        for(int i=0;i<parent.getChildCount();i++)if(parent.getChildAt(i) instanceof LegacyClockFace.Host) {
            View date=parent.findViewById(burnInDateLarge);
            return date!=null?date:view;
        }
        return view;
    }

    static void normalizeBurnIn(View helper,Field liveIds,Field liveCount,Method set) throws Exception {
        if(!(helper.getParent() instanceof ViewGroup))return;
        ViewGroup parent=(ViewGroup)helper.getParent();
        LegacyClockFace.Host retired=null;
        for(int i=0;i<parent.getChildCount();i++) {
            View child=parent.getChildAt(i);
            if(child instanceof LegacyClockFace.Host && ((LegacyClockFace.Host)child).activeFace!=null) {
                retired=(LegacyClockFace.Host)child;break;
            }
        }
        if(retired==null)return;
        View active=retired.activeFace;
        java.util.LinkedHashSet<Integer> refs=new java.util.LinkedHashSet<>();
        int[] old=java.util.Arrays.copyOf((int[])liveIds.get(helper),liveCount.getInt(helper));
        for(int id:old)refs.add(id==retired.getId()?active.getId():id==burnInDateSmall?burnInDateLarge:id);
        refs.add(active.getId());
        if(parent.findViewById(burnInDateLarge)!=null)refs.add(burnInDateLarge);
        int[] mapped=new int[refs.size()];int i=0;for(int id:refs)mapped[i++]=id;
        if(!java.util.Arrays.equals(old,mapped))set.invoke(helper,(Object)mapped);
        if(retired.getVisibility()!=View.GONE)retired.setVisibility(View.GONE);
        View smallDate=parent.findViewById(burnInDateSmall);
        if(smallDate!=null && smallDate.getVisibility()!=View.GONE)smallDate.setVisibility(View.GONE);
    }

    void apply(Object set,boolean largeVisible,boolean centered,ViewGroup parent) throws Exception {
        lastLarge=largeVisible; lastCentered=centered;
        int end=centered?0:split;
        center(set,small,end); center(set,large,end);
        height.invoke(set,small,WRAP); height.invoke(set,large,WRAP);
        maxHeight.invoke(set,large,0);
        clear.invoke(set,small,BOTTOM);

        // Q's position formula, expressed as a constraint rather than resetting
        // translation. Adapt the minimum to this display/reference and the
        // available modern notification region above the fingerprint area.
        create.invoke(set,midpoint,0);
        int screenHeight=parent!=null && parent.getHeight()>0?parent.getHeight():context.getResources().getDisplayMetrics().heightPixels;
        int screenWidth=parent!=null && parent.getWidth()>0?parent.getWidth():context.getResources().getDisplayMetrics().widthPixels;
        boolean portrait=screenHeight>screenWidth;
        int inset=dp(24);
        if(parent!=null && parent.getRootWindowInsets()!=null)
            inset=parent.getRootWindowInsets().getInsetsIgnoringVisibility(android.view.WindowInsets.Type.statusBars()).top;
        int minimum=Math.max(inset+dp(78),Math.round(screenHeight*(portrait?.21f:.12f)));
        int shadeBottom=screenHeight-dp(40);
        if(parent!=null) {
            View bounds=parent.findViewById(notificationBounds);
            if(bounds!=null && bounds.getBottom()>screenHeight/2)shadeBottom=bounds.getBottom();
        }
        int content=largeVisible?0:readContent(parent);
        int clockHeight=active.getMeasuredHeight()>0?active.getMeasuredHeight():dp(64);
        View date=parent==null?null:parent.findViewById(dateLarge);
        TextView summary=InlineSmartspace.label(date);
        int statusHeight=clockHeight+dateGap+dateHeight;
        if (summary!=null && summary.getVisibility()==View.VISIBLE) {
            ViewGroup.MarginLayoutParams margins=(ViewGroup.MarginLayoutParams)summary.getLayoutParams();
            statusHeight+=summary.getLineHeight()+margins.topMargin+margins.bottomMargin;
        }
        float digitsCenter=active instanceof LegacyClockFace.Host
                ?((LegacyClockFace.Host)active).digitsCenterY():clockHeight/2f;
        int resting=restingClockY(minimum,digitsCenter,screenHeight);
        int y=content==0?resting:Math.min(resting,
                expandedClockY(minimum,shadeBottom,statusHeight,dp(30),content,screenHeight));
        guidelineBegin.invoke(set,midpoint,y);
        clear.invoke(set,large,TOP); clear.invoke(set,large,BOTTOM);
        connect.invoke(set,large,TOP,midpoint,TOP,0);
        biasY.invoke(set,large,0f);
        visibility.invoke(set,large,View.VISIBLE); visibility.invoke(set,small,View.GONE);

        below(set,dateSmall,small,end); below(set,dateLarge,large,end);
        height.invoke(set,dateLarge,summary==null?dateHeight:WRAP);
        if (summary!=null) constrainedWidth.invoke(set,dateLarge,true);
        visibility.invoke(set,dateLarge,View.VISIBLE); visibility.invoke(set,dateSmall,View.GONE);
        normalizeDate(date);
        // Rich Smartspace cards still follow the active date row. Keep their
        // native visibility, margins, touch targets, colors and data subscriptions.
        clear.invoke(set,smartspace,BOTTOM);
        connect.invoke(set,smartspace,TOP,dateLarge,BOTTOM,dp(12));
        barrier.invoke(set,barrierBottom,3,0,new int[]{dateLarge,smartspace}); // Barrier.BOTTOM
        barrier.invoke(set,barrierTop,2,0,new int[]{dateLarge,smartspace}); // Barrier.TOP
        // ConstraintSet.clone snapshots helper membership, then applyTo restores
        // it after all per-view visibility. Remap that snapshot too, otherwise
        // the helper makes the retired small faces visible again during layout.
        int[] references=(int[])getReferences.invoke(set,burnIn);
        if(references!=null) {
            java.util.LinkedHashSet<Integer> ids=new java.util.LinkedHashSet<>();
            for(int id:references)ids.add(id==small?large:id==dateSmall?dateLarge:id);
            int[] mapped=new int[ids.size()];int i=0;for(int id:ids)mapped[i++]=id;
            setReferences.invoke(set,burnIn,mapped);
        }
    }

    // Android 10 KeyguardClockPositionAlgorithm.getExpandedClockPosition():
    // CLOCK_HEIGHT_WEIGHT=.7; candidate, minimum clamp, then getMaxClockY clamp.
    static int expandedClockY(int minimum,int maxShade,int statusHeight,int margin,int notifications,int height) {
        float y=(maxShade-minimum)/2+minimum-statusHeight*.7f-margin-notifications/2;
        return (int)Math.min(Math.max(y,minimum),height/2-statusHeight-margin);
    }
    static int restingClockY(int minimum,float digitsCenter,int height) {
        // Position the visible digits, independent of font line height/date gap.
        // Forecasts follow below; notification placement keeps its existing cap.
        // User's R reference places the digits around 36% of the screen;
        // centering the status block near 44-46% left the clock too low.
        return Math.max(minimum,Math.round(height*.36f-digitsCenter));
    }
    private int readContent(ViewGroup parent) throws IllegalAccessException {
        View stack=parent==null?null:parent.getRootView().findViewById(stackId);
        return stack!=null && contentHeight.getDeclaringClass().isInstance(stack)
                ?Math.max(0,contentHeight.getInt(stack)):Integer.MAX_VALUE/4;
    }
    private void onContentChanged() {
        if(!(active.getParent() instanceof ViewGroup))return;
        ViewGroup parent=(ViewGroup)active.getParent();
        try {
            int content=readContent(parent);
            if(content==lastContent)return;
            lastContent=content;
        } catch(Exception error){ClassicClock.warn(error);return;}
        if(refreshPosted)return;
        refreshPosted=true;
        active.post(()->{
            refreshPosted=false;
            if(!active.isAttachedToWindow() || !(active.getParent() instanceof ViewGroup))return;
            ViewGroup root=(ViewGroup)active.getParent();
            try {
                Object set=setClass.getConstructor().newInstance();cloneSet.invoke(set,root);
                apply(set,lastLarge,lastCentered,root);
                TransitionManager.beginDelayedTransition(root,movement(active));
                applySet.invoke(set,root);
            } catch(Exception error){ClassicClock.warn(error);}
        });
    }

    Transition movement(View face) {
        ChangeBounds bounds=new ChangeBounds();
        bounds.addTarget(face); bounds.addTarget(dateLarge); bounds.addTarget(smartspace);
        bounds.setDuration(300); bounds.setInterpolator(new PathInterpolator(.4f,0f,.2f,1f));
        return bounds;
    }

    static void normalizeDate(View date) {
        if(!(date instanceof LinearLayout))return;
        LinearLayout row=(LinearLayout)date;
        boolean stacked=InlineSmartspace.label(row)!=null;
        int orientation=stacked?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL;
        if(row.getOrientation()!=orientation)row.setOrientation(orientation);
        row.setGravity(stacked?Gravity.CENTER_HORIZONTAL:Gravity.CENTER);
        View header=stacked?row.getChildAt(0):row;
        compactRow(header);
        if (stacked) header.setMinimumHeight(InlineSmartspace.dp(row,24));
        // Native date/weather chips end with an 8dp margin intended for the next
        // chip. Remove only the trailing one; internal chip spacing stays intact.
        View last=lastVisibleLeaf(header);
        if(last==null)return;
        ViewGroup.LayoutParams p=last.getLayoutParams();
        if(p instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams margin=(ViewGroup.MarginLayoutParams)p;
            if(margin.getMarginEnd()!=0){margin.setMarginEnd(0);last.setLayoutParams(margin);}
        }
    }
    private static void compactRow(View view) {
        view.setMinimumHeight(0);
        if(view instanceof TextView)((TextView)view).setIncludeFontPadding(false);
        if(view instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++) {
                View child=group.getChildAt(i);
                ViewGroup.LayoutParams p=child.getLayoutParams();
                if(p.height==ViewGroup.LayoutParams.MATCH_PARENT){p.height=ViewGroup.LayoutParams.WRAP_CONTENT;child.setLayoutParams(p);}
                compactRow(child);
            }
        }
    }
    private static View lastVisibleLeaf(View view) {
        if(view.getVisibility()!=View.VISIBLE)return null;
        if(view instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)view;
            for(int i=group.getChildCount()-1;i>=0;i--){View leaf=lastVisibleLeaf(group.getChildAt(i));if(leaf!=null)return leaf;}
            return null;
        }
        return view;
    }

    private void below(Object set,int id,int clock,int end) throws Exception {
        center(set,id,end);
        clear.invoke(set,id,TOP); clear.invoke(set,id,BOTTOM); clear.invoke(set,id,5); // baseline
        height.invoke(set,id,WRAP);
        connect.invoke(set,id,TOP,clock,BOTTOM,dateGap);
    }
    private void center(Object set,int id,int end) throws Exception {
        for(int side:new int[]{1,2,START,END})clear.invoke(set,id,side);
        width.invoke(set,id,WRAP);
        connect.invoke(set,id,START,0,START,0); connect.invoke(set,id,END,end,END,0);
        biasX.invoke(set,id,.5f);
    }
    private int dp(int value) { return Math.round(value*context.getResources().getDisplayMetrics().density); }
    private static int id(Resources r,String name) {
        int result=r.getIdentifier(name,"id","com.android.systemui");
        if(result==0)throw new Resources.NotFoundException(name);
        return result;
    }
}
