package com.hendrig.networkvolume;

import android.content.Context;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The receiver menu card, bottom-right: a frosted panel with one row per setting. Pure display;
 * {@link ReceiverMenuController} decides what the rows say and which one is selected. An
 * accessibility overlay cannot take focus, so the selection is drawn here from the controller's
 * state rather than by Android's focus system.
 */
final class ReceiverMenuOverlay {
    static final int ROW_COUNT = 6;
    static final int ROW_POWER = 0;
    static final int ROW_BASS = 1;
    static final int ROW_EXTRA_BASS = 2;
    static final int ROW_ENHANCER = 3;
    static final int ROW_SOUND_PROGRAM = 4;
    static final int ROW_INPUT = 5;

    private static final long SHOW_ANIMATION_MS = 170;
    private static final long HIDE_ANIMATION_MS = 160;
    private static final int CARD_WIDTH_DP = 320;
    private static final int CARD_CORNER_DP = 20;
    private static final int ROW_CORNER_DP = 12;
    private static final int OVERSCAN_MARGIN_X_DP = 48;
    private static final int OVERSCAN_MARGIN_Y_DP = 27;
    private static final int BLUR_RADIUS_DP = 40;
    private static final float DIMMED_ROW_ALPHA = 0.38f;
    private static final int WRAP_CONTENT = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final int MATCH_PARENT = ViewGroup.LayoutParams.MATCH_PARENT;

    private final Context context;
    private final WindowManager windowManager;
    private final int[] rowLabelResourceIds = {
            R.string.menu_row_power, R.string.menu_row_bass, R.string.menu_row_extra_bass, R.string.menu_row_enhancer,
            R.string.menu_row_sound_program, R.string.menu_row_input};
    private final View[] rowViews = new View[ROW_COUNT];
    private final TextView[] rowValueViews = new TextView[ROW_COUNT];
    private final TextView[] rowLabelViews = new TextView[ROW_COUNT];
    private View rootFrame;
    private View cardLayout;
    private boolean isHideAnimationRunning;
    private boolean isBlurBehindUsed;

    ReceiverMenuOverlay(Context context) {
        this.context = context;
        this.windowManager = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
    }

    boolean isShowing() {
        return rootFrame != null && !isHideAnimationRunning;
    }

    /** Adds the card to the screen (or cancels a running fade-out); false if the window could not be shown. */
    boolean show() {
        if (rootFrame == null && !attachCardToWindow()) return false;
        if (isHideAnimationRunning) {
            isHideAnimationRunning = false;
            cardLayout.animate().cancel();
            cardLayout.setAlpha(1f);
            cardLayout.setTranslationY(0f);
            return true;
        }
        cardLayout.setAlpha(0f);
        cardLayout.setTranslationY(toPixels(8));
        cardLayout.setScaleX(0.98f);
        cardLayout.setScaleY(0.98f);
        cardLayout.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                .setDuration(SHOW_ANIMATION_MS).setInterpolator(new DecelerateInterpolator()).start();
        return true;
    }

    void fadeOut() {
        final View rootAtHideStart = rootFrame;
        if (rootAtHideStart == null || isHideAnimationRunning) return;
        isHideAnimationRunning = true;
        cardLayout.animate().alpha(0f).translationY(toPixels(4)).setDuration(HIDE_ANIMATION_MS).withEndAction(() -> {
            if (!isHideAnimationRunning || rootFrame != rootAtHideStart) return; // shown again meanwhile
            removeWindow();
        }).start();
    }

    /** Removes the card immediately; for service teardown. */
    void detachNow() {
        if (rootFrame == null) return;
        cardLayout.animate().cancel();
        removeWindow();
    }

    void setRow(int rowIndex, String valueText, boolean isEnabled) {
        if (rootFrame == null) return;
        rowValueViews[rowIndex].setText(valueText);
        float rowAlpha = isEnabled ? 1f : DIMMED_ROW_ALPHA;
        rowLabelViews[rowIndex].setAlpha(rowAlpha);
        rowValueViews[rowIndex].setAlpha(rowAlpha);
    }

    void setSelectedRow(int selectedRowIndex) {
        if (rootFrame == null) return;
        for (int rowIndex = 0; rowIndex < ROW_COUNT; rowIndex++) {
            boolean isSelected = rowIndex == selectedRowIndex;
            rowViews[rowIndex].setBackground(isSelected ? createSelectedRowDrawable() : null);
            rowLabelViews[rowIndex].setTextColor(context.getColor(isSelected ? R.color.overlay_text_primary : R.color.menu_label));
        }
    }

    boolean isBlurBehindUsed() {
        return isBlurBehindUsed;
    }

    private void removeWindow() {
        try {
            windowManager.removeView(rootFrame);
        } catch (Exception windowAlreadyGone) {
            // The system removes accessibility overlays itself when the service stops.
        }
        rootFrame = null;
        isHideAnimationRunning = false;
    }

    private boolean attachCardToWindow() {
        isBlurBehindUsed = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && windowManager.isCrossWindowBlurEnabled();

        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(toPixels(16), toPixels(16), toPixels(16), toPixels(14));
        card.setBackground(createCardDrawable());
        card.setClipToOutline(true);
        card.setElevation(toPixels(12)); // the soft shadow around the card

        TextView captionTextView = createTextView(context.getString(R.string.overlay_caption), R.font.inter_semibold, 10, context.getColor(R.color.overlay_text_secondary));
        captionTextView.setLetterSpacing(0.18f);
        LinearLayout.LayoutParams captionLayoutParams = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        captionLayoutParams.leftMargin = toPixels(12);
        captionLayoutParams.bottomMargin = toPixels(8);
        card.addView(captionTextView, captionLayoutParams);

        for (int rowIndex = 0; rowIndex < ROW_COUNT; rowIndex++) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(toPixels(12), 0, toPixels(12), 0);
            TextView labelTextView = createTextView(context.getString(rowLabelResourceIds[rowIndex]), R.font.inter_medium, 14, context.getColor(R.color.menu_label));
            row.addView(labelTextView, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f));
            TextView valueTextView = createTextView("", R.font.inter_semibold, 14, context.getColor(R.color.overlay_text_primary));
            valueTextView.setGravity(Gravity.END);
            valueTextView.setMaxLines(1);
            row.addView(valueTextView, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
            LinearLayout.LayoutParams rowLayoutParams = new LinearLayout.LayoutParams(MATCH_PARENT, toPixels(40));
            rowLayoutParams.topMargin = rowIndex == 0 ? 0 : toPixels(2);
            card.addView(row, rowLayoutParams);
            rowViews[rowIndex] = row;
            rowLabelViews[rowIndex] = labelTextView;
            rowValueViews[rowIndex] = valueTextView;
        }
        cardLayout = card;

        FrameLayout frame = new FrameLayout(context);
        int framePaddingPx = toPixels(24); // room for the shadow to draw outside the card
        frame.setPadding(framePaddingPx, framePaddingPx, framePaddingPx, framePaddingPx);
        frame.setClipToPadding(false);
        frame.setClipChildren(false);
        frame.addView(card, new FrameLayout.LayoutParams(toPixels(CARD_WIDTH_DP), WRAP_CONTENT));
        try {
            windowManager.addView(frame, createWindowLayoutParams());
        } catch (Exception windowGone) {
            Log.w(Logging.TAG, "Could not show the menu: " + windowGone.getMessage());
            return false;
        }
        rootFrame = frame;
        return true;
    }

    private WindowManager.LayoutParams createWindowLayoutParams() {
        int windowFlags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;
        if (isBlurBehindUsed) windowFlags |= WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
        WindowManager.LayoutParams windowLayoutParams = new WindowManager.LayoutParams(WRAP_CONTENT, WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, windowFlags, PixelFormat.TRANSLUCENT);
        windowLayoutParams.gravity = Gravity.BOTTOM | Gravity.END;
        windowLayoutParams.x = toPixels(OVERSCAN_MARGIN_X_DP - 24); // minus the frame's shadow padding
        windowLayoutParams.y = toPixels(OVERSCAN_MARGIN_Y_DP - 24);
        if (isBlurBehindUsed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            windowLayoutParams.setBlurBehindRadius(toPixels(BLUR_RADIUS_DP));
        }
        return windowLayoutParams;
    }

    /** Frosted glass when the system blurs behind the window; a dark translucent panel otherwise. */
    private GradientDrawable createCardDrawable() {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(context.getColor(isBlurBehindUsed ? R.color.menu_panel_glass : R.color.menu_panel_solid));
        drawable.setCornerRadius(toPixels(CARD_CORNER_DP));
        drawable.setStroke(toPixels(1), context.getColor(R.color.menu_panel_stroke));
        return drawable;
    }

    private GradientDrawable createSelectedRowDrawable() {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(context.getColor(R.color.menu_row_selected_fill));
        drawable.setCornerRadius(toPixels(ROW_CORNER_DP));
        drawable.setStroke(toPixels(1), context.getColor(R.color.menu_row_selected_stroke));
        return drawable;
    }

    private TextView createTextView(String initialText, int fontResourceId, int textSizeSp, int textColor) {
        TextView textView = new TextView(context);
        textView.setText(initialText);
        textView.setTypeface(context.getResources().getFont(fontResourceId));
        textView.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp);
        textView.setTextColor(textColor);
        textView.setIncludeFontPadding(false);
        return textView;
    }

    private int toPixels(float densityIndependentPixels) {
        return Math.round(densityIndependentPixels * context.getResources().getDisplayMetrics().density);
    }
}
