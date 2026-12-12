package dev.pixelsuite.clock;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

/**
 * Android 10-style single-line clock adapted to the Gradle refactor build.
 * Native Android 17 still owns the outer clock lifecycle, burn-in movement,
 * date/weather row, notifications and wakefulness.
 */
final class LegacyClockFace {
    static final class Host extends FrameLayout {
        View activeFace;
        ClockPlacement placement;
        private int lastLoggedWidth = -1, lastLoggedHeight = -1;

        Host(Context context) {
            super(context);
            setClipChildren(false);
            setClipToPadding(false);
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            Log.i("PixelClassicClock", "clock host attached id=" + getId() + " tag=" + getTag()
                    + " measured=" + getMeasuredWidth() + "x" + getMeasuredHeight());
        }

        @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w != lastLoggedWidth || h != lastLoggedHeight) {
                lastLoggedWidth = w;
                lastLoggedHeight = h;
                Log.i("PixelClassicClock", "clock host size id=" + getId() + " tag=" + getTag()
                        + " size=" + w + "x" + h + " scale=" + getScaleX() + "x" + getScaleY());
            }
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
    private final TextView summary;

    LegacyClockFace(Context context, boolean small) {
        Host host = new Host(context);
        host.setId(ClockServices.Ids.clock_view);
        host.setTag(small ? "pixelmotion-small-clock" : "pixelmotion-large-clock");
        LinearLayout face = new LinearLayout(context);
        face.setOrientation(LinearLayout.VERTICAL);
        face.setGravity(Gravity.CENTER_HORIZONTAL);
        face.setClipChildren(false);
        face.setClipToPadding(false);
        regular = new ClockServices.LegacyTextClock(context, null);
        regular.setId(ClockServices.Ids.default_clock_view);
        regular.setSingleLine(true);
        regular.setGravity(Gravity.CENTER);
        regular.setIncludeFontPadding(false);
        regular.setTextColor(Color.WHITE);
        regular.setTextSize(TypedValue.COMPLEX_UNIT_SP, small ? 72f : 104f);
        regular.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        regular.setFormat12Hour("h:mm");
        regular.setFormat24Hour("kk:mm");
        regular.setPadding(0, 0, 0, dp(context, 4));
        LinearLayout.LayoutParams timeParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        face.addView(regular, timeParams);

        bold = new ClockServices.LegacyTextClock(context, null);
        bold.setId(ClockServices.Ids.default_clock_view_bold);
        bold.setVisibility(View.GONE);
        bold.setSingleLine(true);
        bold.setGravity(Gravity.CENTER);
        bold.setIncludeFontPadding(false);
        bold.setTextColor(Color.WHITE);
        bold.setTextSize(TypedValue.COMPLEX_UNIT_SP, small ? 72f : 104f);
        bold.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        bold.setFormat12Hour("h:mm");
        bold.setFormat24Hour("kk:mm");
        face.addView(bold, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        summary = new TextView(context);
        summary.setSingleLine(true);
        summary.setEllipsize(android.text.TextUtils.TruncateAt.END);
        summary.setIncludeFontPadding(false);
        summary.setGravity(Gravity.CENTER);
        summary.setTextColor(Color.WHITE);
        summary.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        summary.setVisibility(View.GONE);
        LinearLayout.LayoutParams summaryParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        summaryParams.topMargin = dp(context, 8);
        face.addView(summary, summaryParams);
        host.addView(face, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        view = host;
        Log.i("PixelClassicClock", "legacy face created tag=" + host.getTag()
                + " timeSizePx=" + regular.getTextSize() + " timeSizeSp=" + (small ? 72 : 104)
                + " summarySizePx=" + summary.getTextSize());
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    void summary(String value) {
        String text = value == null ? "" : value.trim();
        summary.setText(text);
        summary.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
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
