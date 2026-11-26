package com.pfa.droneplanner;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;

/**
 * Séparation horizontale redimensionnable pour les écrans tablette paysage.
 *
 * Enfants attendus :
 * 0 = panneau gauche (carte)
 * 1 = poignée centrale
 * 2 = panneau droit (commandes)
 *
 * Objectif important : le panneau de commandes ne doit jamais devenir
 * tellement étroit que les textes soient coupés ou invisibles.
 *
 * Purement UI : aucun accès DJI et aucun accès Google Maps.
 */
public class ResizableSplitLayout extends LinearLayout {

    /** Répartition de départ : carte 58 %, commandes 42 %. */
    private static final float DEFAULT_LEFT_RATIO = 0.58f;

    /** Limites relatives supplémentaires. */
    private static final float MIN_LEFT_RATIO = 0.45f;
    private static final float MAX_LEFT_RATIO = 0.68f;

    /** Largeurs minimales lisibles sur tablette paysage. */
    private static final int MIN_LEFT_PANE_DP = 320;
    private static final int MIN_RIGHT_PANE_DP = 320;

    private View leftPane;
    private View divider;
    private View rightPane;

    private float currentRatio = DEFAULT_LEFT_RATIO;

    public ResizableSplitLayout(Context context) {
        super(context);
        init();
    }

    public ResizableSplitLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public ResizableSplitLayout(
            Context context,
            AttributeSet attrs,
            int defStyleAttr
    ) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        setOrientation(HORIZONTAL);
        setBaselineAligned(false);
        setClipChildren(false);
        setClipToPadding(false);
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();

        if (getChildCount() != 3) {
            throw new IllegalStateException(
                    "ResizableSplitLayout attend exactement 3 enfants : "
                            + "gauche, séparateur, droite."
            );
        }

        leftPane = getChildAt(0);
        divider = getChildAt(1);
        rightPane = getChildAt(2);

        applyRatio(DEFAULT_LEFT_RATIO);
        divider.setOnTouchListener(this::onDividerTouch);
    }

    @Override
    protected void onSizeChanged(
            int w,
            int h,
            int oldw,
            int oldh
    ) {
        super.onSizeChanged(w, h, oldw, oldh);

        // Après mesure réelle de l'écran, on réapplique la contrainte de
        // largeur minimale afin de garantir la lisibilité du panneau droit.
        if (w > 0 && leftPane != null && rightPane != null) {
            applyRatio(currentRatio);
        }
    }

    private boolean onDividerTouch(
            View view,
            MotionEvent event
    ) {
        switch (event.getActionMasked()) {

            case MotionEvent.ACTION_DOWN:
                requestParentNotToIntercept(true);
                view.setPressed(true);
                return true;

            case MotionEvent.ACTION_MOVE:
                updateRatioFromRawX(event.getRawX());
                return true;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                view.setPressed(false);
                requestParentNotToIntercept(false);
                return true;

            default:
                return false;
        }
    }

    private void updateRatioFromRawX(float rawX) {
        if (divider == null || getWidth() <= 0) {
            return;
        }

        int[] location = new int[2];
        getLocationOnScreen(location);

        float usableWidth = getUsableWidthPx();
        if (usableWidth <= 0f) {
            return;
        }

        // Le doigt reste visuellement centré sur la poignée.
        float wantedLeftWidth =
                rawX
                        - location[0]
                        - divider.getWidth() / 2f;

        applyRatio(wantedLeftWidth / usableWidth);
    }

    /**
     * Applique le ratio en respectant à la fois :
     * - les bornes relatives ;
     * - une largeur minimale de carte ;
     * - une largeur minimale de panneau de commandes.
     */
    public void applyRatio(float requestedRatio) {
        float safeRatio = clampToReadableBounds(requestedRatio);
        currentRatio = safeRatio;

        if (leftPane == null || rightPane == null) {
            return;
        }

        LayoutParams leftParams = asLinearParams(leftPane);
        leftParams.width = 0;
        leftParams.weight = safeRatio;
        leftPane.setLayoutParams(leftParams);

        LayoutParams rightParams = asLinearParams(rightPane);
        rightParams.width = 0;
        rightParams.weight = 1f - safeRatio;
        rightPane.setLayoutParams(rightParams);

        requestLayout();
    }

    public float getLeftRatio() {
        return currentRatio;
    }

    public float getRightRatio() {
        return 1f - currentRatio;
    }

    private float clampToReadableBounds(float ratio) {
        float minRatio = MIN_LEFT_RATIO;
        float maxRatio = MAX_LEFT_RATIO;

        float usableWidth = getUsableWidthPx();

        if (usableWidth > 0f) {
            float minLeftRatioFromDp =
                    dpToPx(MIN_LEFT_PANE_DP) / usableWidth;

            float maxLeftRatioFromRightDp =
                    1f - dpToPx(MIN_RIGHT_PANE_DP) / usableWidth;

            minRatio = Math.max(
                    minRatio,
                    minLeftRatioFromDp
            );

            maxRatio = Math.min(
                    maxRatio,
                    maxLeftRatioFromRightDp
            );

            // Cas exceptionnel d'un écran très petit : on conserve une
            // répartition équilibrée plutôt que de produire une largeur
            // négative ou un panneau illisible.
            if (minRatio > maxRatio) {
                float middle = clamp(
                        DEFAULT_LEFT_RATIO,
                        MIN_LEFT_RATIO,
                        MAX_LEFT_RATIO
                );
                minRatio = middle;
                maxRatio = middle;
            }
        }

        return clamp(ratio, minRatio, maxRatio);
    }

    private float getUsableWidthPx() {
        if (getWidth() <= 0) {
            return 0f;
        }

        int dividerWidth =
                divider != null
                        ? divider.getWidth()
                        : 0;

        return Math.max(
                0f,
                getWidth() - dividerWidth
        );
    }

    private int dpToPx(int dp) {
        return Math.round(
                dp
                        * getResources()
                        .getDisplayMetrics()
                        .density
        );
    }

    private LayoutParams asLinearParams(View view) {
        if (view.getLayoutParams() instanceof LayoutParams) {
            return (LayoutParams) view.getLayoutParams();
        }

        return new LayoutParams(
                0,
                LayoutParams.MATCH_PARENT
        );
    }

    private void requestParentNotToIntercept(boolean disallow) {
        if (getParent() != null) {
            getParent().requestDisallowInterceptTouchEvent(disallow);
        }
    }

    private static float clamp(
            float value,
            float min,
            float max
    ) {
        return Math.max(
                min,
                Math.min(max, value)
        );
    }
}
