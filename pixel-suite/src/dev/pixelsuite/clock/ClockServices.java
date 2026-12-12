package dev.pixelsuite.clock;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;
import android.widget.TextClock;

/** Small compatibility surface for the Android 10-style clock face. */
public final class ClockServices {
    private ClockServices() { }

    public static final class LegacyTextClock extends TextClock {
        public LegacyTextClock(Context context, AttributeSet attrs) {
            super(context, attrs);
            shadow(0f);
        }
        public void refresh() {
            String zone = getTimeZone();
            setTimeZone(zone == null ? java.util.TimeZone.getDefault().getID() : zone);
        }
        void shadow(float doze) {
            int alpha = Math.round(0xb2 * (1f - Math.max(0f, Math.min(1f, doze))));
            int color = Color.argb(alpha, 0, 0, 0);
            float radius = alpha == 0 ? 0f : 5f;
            if (getShadowRadius() != radius || getShadowColor() != color) {
                setShadowLayer(radius, 0f, 0f, color);
            }
        }
    }

    public static final class Ids {
        public static final int clock_view = View.generateViewId();
        public static final int default_clock_view = View.generateViewId();
        public static final int default_clock_view_bold = View.generateViewId();
    }
}
