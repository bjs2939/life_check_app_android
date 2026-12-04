package com.lifecheck.personal;

import android.graphics.drawable.GradientDrawable;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

final class EditorTaskDrag {
    private final LinearLayout root;
    private final FrameLayout viewport;
    private final ScrollView scroll;
    private final LinearLayout tasks;
    private final View indicator;
    private final Runnable scrollFrame = this::scrollAtEdge;
    private View moving;
    private float fingerY;
    private float downY;
    private final int touchSlop;
    private boolean dragging;
    private boolean frameQueued;
    private final int[] viewportPosition = new int[2];
    private int dropSlot = -1;

    EditorTaskDrag(LinearLayout root, FrameLayout viewport, ScrollView scroll, LinearLayout tasks, int tint) {
        this.root = root;
        this.viewport = viewport;
        this.scroll = scroll;
        this.tasks = tasks;
        touchSlop = ViewConfiguration.get(root.getContext()).getScaledTouchSlop();
        indicator = new View(root.getContext());
        GradientDrawable line = new GradientDrawable();
        line.setColor(tint);
        line.setCornerRadius(dp(2));
        indicator.setBackground(line);
        indicator.setVisibility(View.INVISIBLE);
        indicator.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        FrameLayout.LayoutParams layout = new FrameLayout.LayoutParams(-1, dp(3));
        layout.setMargins(dp(12), 0, dp(12), 0);
        viewport.addView(indicator, layout);

        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) {}
            @Override public void onViewDetachedFromWindow(View view) { endDrag(); }
        });
    }

    void attachHandle(View handle, View task) {
        handle.setOnTouchListener((view, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (moving != null) return false;
                    moving = task;
                    downY = event.getRawY();
                    scroll.requestDisallowInterceptTouchEvent(true);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (moving != task) return true;
                    if (!dragging && Math.abs(event.getRawY() - downY) >= touchSlop) {
                        dragging = true;
                        task.setAlpha(0.45f);
                        handle.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                    }
                    if (dragging) {
                        locate(event.getRawY());
                        queueScroll();
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    if (moving == task && dragging) {
                        locate(event.getRawY());
                        drop();
                    } else {
                        endDrag();
                        handle.performClick();
                    }
                    return true;
                case MotionEvent.ACTION_CANCEL:
                case MotionEvent.ACTION_POINTER_DOWN:
                    if (moving == task) endDrag();
                    return true;
                default:
                    return true;
            }
        });
    }

    private void locate(float screenY) {
        viewport.getLocationOnScreen(viewportPosition);
        fingerY = screenY - viewportPosition[1];
        updateDropSlot();
    }

    private void queueScroll() {
        if (!frameQueued) {
            frameQueued = true;
            viewport.postOnAnimation(scrollFrame);
        }
    }

    private void scrollAtEdge() {
        frameQueued = false;
        if (!dragging || moving == null) return;
        float height = viewport.getHeight();
        float edge = Math.min(dp(88), height / 3f);
        int step = scrollStep(fingerY, height, edge, dp(22));
        if (step == 0 || !scroll.canScrollVertically(step > 0 ? 1 : -1)) return;
        scroll.scrollBy(0, step);
        updateDropSlot();
        queueScroll();
    }

    static int scrollStep(float y, float height, float edge, int maxStep) {
        if (edge <= 0) return 0;
        float proximity;
        int direction;
        if (y < edge) {
            proximity = (edge - y) / edge;
            direction = -1;
        } else if (y > height - edge) {
            proximity = (y - height + edge) / edge;
            direction = 1;
        } else {
            return 0;
        }
        proximity = Math.min(1, proximity);
        return direction * Math.max(1, Math.round(maxStep * proximity * proximity));
    }

    private void updateDropSlot() {
        if (moving == null || viewport.getHeight() == 0) return;
        float visibleY = Math.max(0, Math.min(viewport.getHeight(), fingerY));
        float localY = visibleY + scroll.getScrollY() - tasks.getTop();
        int lineY = moving.getTop();
        dropSlot = tasks.indexOfChild(moving);
        for (int i = 0; i < tasks.getChildCount(); i++) {
            View task = tasks.getChildAt(i);
            if (task == moving || task.getVisibility() != View.VISIBLE) continue;
            if (localY < (task.getTop() + task.getBottom()) / 2f) {
                dropSlot = i;
                lineY = task.getTop();
                break;
            }
            dropSlot = i + 1;
            lineY = task.getBottom();
        }
        int viewportY = lineY + tasks.getTop() - scroll.getScrollY();
        indicator.setTranslationY(Math.max(0, Math.min(viewport.getHeight() - dp(3), viewportY - dp(1))));
        indicator.setVisibility(View.VISIBLE);
    }

    private void drop() {
        View task = moving;
        int slot = dropSlot;
        endDrag();
        if (task == null || slot < 0) return;

        // Reorder after Android finishes dispatching the touch event to the handle.
        tasks.post(() -> {
            if (!tasks.isAttachedToWindow() || task.getParent() != tasks) return;
            int from = tasks.indexOfChild(task);
            int to = insertionIndex(from, slot);
            if (to == from || to < 0 || to >= tasks.getChildCount()) return;
            View focused = task.findFocus();
            tasks.removeView(task);
            tasks.addView(task, to);
            if (focused != null) focused.requestFocus();
        });
    }

    static int insertionIndex(int from, int slot) {
        return slot > from ? slot - 1 : slot;
    }

    private void endDrag() {
        viewport.removeCallbacks(scrollFrame);
        frameQueued = false;
        dragging = false;
        scroll.requestDisallowInterceptTouchEvent(false);
        indicator.setVisibility(View.INVISIBLE);
        if (moving != null) moving.setAlpha(1f);
        moving = null;
        dropSlot = -1;
    }

    private int dp(int value) {
        return Math.round(value * root.getResources().getDisplayMetrics().density);
    }
}



