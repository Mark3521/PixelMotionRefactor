package dev.pixelsuite.clock;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextClock;

/**
 * Android 10-style single-line clock adapted to the Gradle refactor build.
 * Native Android 17 still owns the outer clock lifecycle, burn-in movement,
 * date/weather row, notifications and wakefulness.
 */
final class LegacyClockFace {
    static final class Host extends FrameLayout {
        View activeFace;
        ClockPlacement placement;

        Host(Context context) {
            super(context);
            setClipChildren(false);
            setClipToPadding(false);
        }

        @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            TextClock time = findViewById(ClockServices.Ids.default_clock_view);
            if (time == null || time.getBaseline() < 0) return;
            Rect digits = new Rect();
            String text = time.getText().toString();
            time.getPaint().getTextBounds(text, 0, text.length(), digits);
            int bottom = time.getBaseline() + digits.bottom + time.getPaddingBottom();
            setMeasuredDimension(getMeasuredWidth(),
                    resolveSize(Math.min(getMeasuredHeight(), bottom), heightMeasureSpec));
        }

        float digitsCenterY() {
            TextClock time = findViewById(ClockServices.Ids.default_clock_view);
            if (time == null || time.getBaseline() < 0) return getMeasuredHeight() / 2f;
            Rect bounds = new Rect();
            String text = time.getText().toString();
            time.getPaint().getTextBounds(text, 0, text.length(), bounds);
            float top = 0f;
            for (View child = time; child != this && child.getParent() instanceof View;
                    child = (View) child.getParent()) top += child.getTop();
            return top + time.getBaseline() + (bounds.top + bounds.bottom) / 2f;
        }
    }

    final ViewGroup view;
    private final ClockServices.LegacyTextClock regular;
    private final ClockServices.LegacyTextClock bold;

    LegacyClockFace(Context context, boolean small) {
        Host host = new Host(context);
        host.setId(ClockServices.Ids.clock_view);
        FrameLayout face = new FrameLayout(context);
        face.setClipChildren(false);
        face.setClipToPadding(false);
        regular = new ClockServices.LegacyTextClock(context, null);
        regular.setId(ClockServices.Ids.default_clock_view);
        regular.setSingleLine(true);
        regular.setGravity(Gravity.CENTER);
        regular.setIncludeFontPadding(false);
        regular.setTextColor(Color.WHITE);
        regular.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 44f);
        regular.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        regular.setFormat12Hour("h:mm");
        regular.setFormat24Hour("kk:mm");
        regular.setPadding(0, 0, 0, dp(context, 4));
        FrameLayout.LayoutParams timeParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        face.addView(regular, timeParams);

        bold = new ClockServices.LegacyTextClock(context, null);
        bold.setId(ClockServices.Ids.default_clock_view_bold);
        bold.setVisibility(View.GONE);
        bold.setSingleLine(true);
        bold.setGravity(Gravity.CENTER);
        bold.setIncludeFontPadding(false);
        bold.setTextColor(Color.WHITE);
        bold.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 44f);
        bold.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        bold.setFormat12Hour("h:mm");
        bold.setFormat24Hour("kk:mm");
        face.addView(bold, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));
        host.addView(face, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        view = host;
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    void tick() {
        regular.setTimeZone(regular.getTimeZone());
        bold.setTimeZone(bold.getTimeZone());
    }
    void timezone(String id) {
        regular.setTimeZone(id);
        bold.setTimeZone(id);
        tick();
    }
    void theme(int value) {
        regular.setTextColor(Color.WHITE);
        bold.setTextColor(Color.WHITE);
    }
    void doze(float amount) {
        regular.shadow(amount);
        bold.shadow(amount);
    }
}
