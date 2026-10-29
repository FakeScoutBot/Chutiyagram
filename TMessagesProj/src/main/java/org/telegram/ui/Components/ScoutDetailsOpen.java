package org.telegram.ui.Components;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.view.View;

import androidx.recyclerview.widget.RecyclerView;

import java.util.WeakHashMap;

/**
 * Makes rows that appear when a details (dropdown) block is opened slide down from the
 * header instead of just fading in while the content below sweeps over them.
 */
public class ScoutDetailsOpen {

    public static final int NONE = Integer.MIN_VALUE;
    private static final WeakHashMap<View, ObjectAnimator> running = new WeakHashMap<>();

    /** anchorY: bottom of the details header in the list's coordinates. */
    public static void slideFromAnchor(RecyclerView.ViewHolder holder, int anchorY, long duration) {
        if (anchorY == NONE) {
            return;
        }
        final View view = holder.itemView;
        final float from = anchorY - view.getTop();
        if (from >= 0) {
            return;
        }
        cancel(view);
        view.setTranslationY(from);
        final ObjectAnimator animator = ObjectAnimator.ofFloat(view, View.TRANSLATION_Y, from, 0f);
        animator.setDuration(duration);
        animator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator a) {
                view.setTranslationY(0);
                running.remove(view);
            }
        });
        running.put(view, animator);
        animator.start();
    }

    public static void cancel(View view) {
        final ObjectAnimator animator = running.remove(view);
        if (animator != null) {
            animator.cancel();
            view.setTranslationY(0);
        }
    }
}
