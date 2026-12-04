package com.lifecheck.personal;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ScrollView;

final class EditorScrollThumb extends View {
    private final ScrollView scroll;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int tint;
    private float grabOffset;

    EditorScrollThumb(ScrollView scroll, int tint) {
        super(scroll.getContext());
        this.scroll = scroll;
        this.tint = tint;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        scroll.setOnScrollChangeListener((view, x, y, oldX, oldY) -> invalidate());
        OnLayoutChangeListener layout = (view, l, t, r, b, oldL, oldT, oldR, oldB) -> invalidate();
        scroll.addOnLayoutChangeListener(layout);
        scroll.getChildAt(0).addOnLayoutChangeListener(layout);
    }

    private int range() {
        return Math.max(0, scroll.getChildAt(0).getHeight() - scroll.getHeight());
    }

    private float thumbHeight(int range) {
        float fraction = scroll.getHeight() / (float) (range + scroll.getHeight());
        return Math.min(getHeight(), Math.max(dp(44), getHeight() * fraction));
    }

    private float thumbTop(int range, float thumb) {
        return Math.max(0, Math.min(1, scroll.getScrollY() / (float) range)) * (getHeight() - thumb);
    }

    private float dp(int value) {
        return value * getResources().getDisplayMetrics().density;
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int range = range();
        if (range == 0 || getHeight() == 0) return;
        float middle = getWidth() / 2f;
        float thumb = thumbHeight(range);
        float top = thumbTop(range, thumb);
        paint.setColor(tint);
        paint.setAlpha(65);
        canvas.drawRoundRect(middle - dp(2), 0, middle + dp(2), getHeight(), dp(2), dp(2), paint);
        paint.setAlpha(isPressed() ? 255 : 195);
        canvas.drawRoundRect(middle - dp(6), top, middle + dp(6), top + thumb, dp(6), dp(6), paint);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        int range = range();
        if (range == 0 || getHeight() == 0) return false;
        float thumb = thumbHeight(range);
        float travel = getHeight() - thumb;
        if (travel <= 0) return false;

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                float top = thumbTop(range, thumb);
                float offset = event.getY() - top;
                grabOffset = offset >= 0 && offset <= thumb ? offset : thumb / 2f;
                setPressed(true);
                getParent().requestDisallowInterceptTouchEvent(true);
                scrollToTouch(event.getY(), travel, range);
                return true;
            case MotionEvent.ACTION_MOVE:
                scrollToTouch(event.getY(), travel, range);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                setPressed(false);
                getParent().requestDisallowInterceptTouchEvent(false);
                invalidate();
                return true;
            default:
                return true;
        }
    }

    private void scrollToTouch(float y, float travel, int range) {
        float fraction = Math.max(0, Math.min(1, (y - grabOffset) / travel));
        scroll.scrollTo(0, Math.round(fraction * range));
        invalidate();
    }
}
