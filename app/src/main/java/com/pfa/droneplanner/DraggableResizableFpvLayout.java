package com.pfa.droneplanner;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/**
 * Fenêtre FPV flottante :
 * - la barre supérieure déplace la fenêtre ;
 * - la poignée en bas à droite redimensionne la fenêtre ;
 * - la fenêtre reste toujours dans les limites de son parent.
 *
 * Purement UI : cette classe ne démarre et n'arrête jamais le flux DJI.
 */
public class DraggableResizableFpvLayout extends FrameLayout {

    private View dragHandle;
    private View resizeHandle;

    private float downRawX;
    private float downRawY;
    private float startX;
    private float startY;
    private int startWidth;
    private int startHeight;

    private final int minWidthPx;
    private final int minHeightPx;

    public DraggableResizableFpvLayout(Context context) {
        super(context);
        minWidthPx = dp(280);
        minHeightPx = dp(220);
        init();
    }

    public DraggableResizableFpvLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
        minWidthPx = dp(280);
        minHeightPx = dp(220);
        init();
    }

    public DraggableResizableFpvLayout(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        minWidthPx = dp(280);
        minHeightPx = dp(220);
        init();
    }

    private void init() {
        setClipChildren(false);
        setClipToPadding(false);
        setClickable(true);
        setFocusable(true);
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();

        dragHandle = findViewById(R.id.fpv_drag_handle);
        resizeHandle = findViewById(R.id.fpv_resize_handle);

        if (dragHandle != null) {
            dragHandle.setOnTouchListener(this::handleDragTouch);
        }
        if (resizeHandle != null) {
            resizeHandle.setOnTouchListener(this::handleResizeTouch);
        }
    }

    private boolean handleDragTouch(View view, MotionEvent event) {
        View parent = parentView();
        if (parent == null) {
            return false;
        }

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                bringToFront();
                requestParentNotToIntercept(true);
                downRawX = event.getRawX();
                downRawY = event.getRawY();
                startX = getX();
                startY = getY();
                return true;

            case MotionEvent.ACTION_MOVE:
                float wantedX = startX + event.getRawX() - downRawX;
                float wantedY = startY + event.getRawY() - downRawY;
                float maxX = Math.max(0f, parent.getWidth() - getWidth());
                float maxY = Math.max(0f, parent.getHeight() - getHeight());
                setX(clamp(wantedX, 0f, maxX));
                setY(clamp(wantedY, 0f, maxY));
                return true;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                requestParentNotToIntercept(false);
                keepInsideParent();
                return true;

            default:
                return false;
        }
    }

    private boolean handleResizeTouch(View view, MotionEvent event) {
        View parent = parentView();
        if (parent == null) {
            return false;
        }

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                bringToFront();
                requestParentNotToIntercept(true);
                keepInsideParent();
                ensureRoomForMinimumSize(parent);
                downRawX = event.getRawX();
                downRawY = event.getRawY();
                startWidth = getWidth();
                startHeight = getHeight();
                return true;

            case MotionEvent.ACTION_MOVE:
                int parentWidth = parent.getWidth();
                int parentHeight = parent.getHeight();
                if (parentWidth <= 0 || parentHeight <= 0) {
                    return true;
                }

                int wantedWidth = Math.round(startWidth + event.getRawX() - downRawX);
                int wantedHeight = Math.round(startHeight + event.getRawY() - downRawY);

                int minW = Math.min(minWidthPx, parentWidth);
                int minH = Math.min(minHeightPx, parentHeight);
                int maxW = Math.max(1, Math.round(parentWidth - getX()));
                int maxH = Math.max(1, Math.round(parentHeight - getY()));

                int finalWidth = clampInt(wantedWidth, Math.min(minW, maxW), maxW);
                int finalHeight = clampInt(wantedHeight, Math.min(minH, maxH), maxH);

                ViewGroup.LayoutParams params = getLayoutParams();
                params.width = finalWidth;
                params.height = finalHeight;
                setLayoutParams(params);
                return true;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                requestParentNotToIntercept(false);
                keepInsideParent();
                return true;

            default:
                return false;
        }
    }

    private void ensureRoomForMinimumSize(View parent) {
        int minW = Math.min(minWidthPx, parent.getWidth());
        int minH = Math.min(minHeightPx, parent.getHeight());

        if (parent.getWidth() - getX() < minW) {
            setX(Math.max(0f, parent.getWidth() - minW));
        }
        if (parent.getHeight() - getY() < minH) {
            setY(Math.max(0f, parent.getHeight() - minH));
        }
    }

    public void keepInsideParent() {
        View parent = parentView();
        if (parent == null || parent.getWidth() <= 0 || parent.getHeight() <= 0) {
            return;
        }

        ViewGroup.LayoutParams params = getLayoutParams();
        int maxAllowedWidth = parent.getWidth();
        int maxAllowedHeight = parent.getHeight();

        if (getWidth() > maxAllowedWidth) {
            params.width = maxAllowedWidth;
        }
        if (getHeight() > maxAllowedHeight) {
            params.height = maxAllowedHeight;
        }
        setLayoutParams(params);

        post(() -> {
            View p = parentView();
            if (p == null) return;
            float maxX = Math.max(0f, p.getWidth() - getWidth());
            float maxY = Math.max(0f, p.getHeight() - getHeight());
            setX(clamp(getX(), 0f, maxX));
            setY(clamp(getY(), 0f, maxY));
        });
    }

    private View parentView() {
        return getParent() instanceof View ? (View) getParent() : null;
    }

    private void requestParentNotToIntercept(boolean disallow) {
        if (getParent() != null) {
            getParent().requestDisallowInterceptTouchEvent(disallow);
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static int clampInt(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
