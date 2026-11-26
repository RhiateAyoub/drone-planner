package com.pfa.droneplanner;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.widget.NestedScrollView;


public class MapAwareNestedScrollView extends NestedScrollView {

    private boolean touchStartedInsideMap = false;

    public MapAwareNestedScrollView(@NonNull Context context) {
        super(context);
    }

    public MapAwareNestedScrollView(
            @NonNull Context context,
            @Nullable AttributeSet attrs
    ) {
        super(context, attrs);
    }

    public MapAwareNestedScrollView(
            @NonNull Context context,
            @Nullable AttributeSet attrs,
            int defStyleAttr
    ) {
        super(context, attrs, defStyleAttr);
    }


    @Override
    public boolean onInterceptTouchEvent(MotionEvent event) {

        int action = event.getActionMasked();


        if (action == MotionEvent.ACTION_DOWN) {

            View mapContainer = findViewById(R.id.map_container);

            touchStartedInsideMap =
                    mapContainer != null
                            && isPointInsideView(
                            event.getRawX(),
                            event.getRawY(),
                            mapContainer
                    );
        }


        if (touchStartedInsideMap) {

            if (action == MotionEvent.ACTION_UP
                    || action == MotionEvent.ACTION_CANCEL) {

                touchStartedInsideMap = false;
            }

            return false;
        }


        return super.onInterceptTouchEvent(event);
    }


    private boolean isPointInsideView(
            float rawX,
            float rawY,
            View view
    ) {
        int[] location = new int[2];

        view.getLocationOnScreen(location);

        int left = location[0];
        int top = location[1];
        int right = left + view.getWidth();
        int bottom = top + view.getHeight();

        return rawX >= left
                && rawX <= right
                && rawY >= top
                && rawY <= bottom;
    }
}