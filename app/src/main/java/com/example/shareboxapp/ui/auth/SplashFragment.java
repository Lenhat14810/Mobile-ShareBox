package com.example.shareboxapp.ui.auth;

import android.animation.Animator;
import android.animation.AnimatorSet;
import android.os.SystemClock;
import android.animation.AnimatorListenerAdapter;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewGroupOverlay;
import android.animation.ValueAnimator;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.view.Gravity;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.core.view.OneShotPreDrawListener;
import com.example.shareboxapp.R;
import com.example.shareboxapp.ui.Page;
import com.example.shareboxapp.ui.SupabaseSessionViewModel;

public final class SplashFragment extends Page {
    private static final long FULL_PROGRESS_MS = 150;
    private static final long CROSSFADE_MS = 300;
    private ProgressBar bar;
    private Animator animator;
    private boolean finishing;
    private final Runnable navigate = () -> {
        finishing = false;
        if (isResumed() && bar != null && bar.getProgress() == 100) host.onSplashComplete(this);
    };
    private final Runnable hold = () -> {
        if (isResumed() && bar != null && bar.getProgress() == 100) {
            bar.postDelayed(navigate, FULL_PROGRESS_MS);
        }
    };
    private TextView percent;
    private boolean started;
    private boolean firstFrame;

    public SplashFragment(){super(R.layout.screen_splash);}

    @Override protected void render(){
        bar=requireView().findViewById(R.id.splash_progress);
        percent=requireView().findViewById(R.id.splash_percent);
        if(started)return;
        started=true;

        bar.setSaveEnabled(false);
        bar.setIndeterminate(false);
        bar.setMax(100);
        styleRoundedBar(bar);
        setProgressValue(0);

        ValueAnimator fastPhase=ValueAnimator.ofInt(0,85);
        fastPhase.setDuration(1500);
        fastPhase.setInterpolator(new LinearInterpolator());
        fastPhase.addUpdateListener(a->setProgressValue((int)a.getAnimatedValue()));

        ValueAnimator slowPhase=ValueAnimator.ofInt(85,98);
        slowPhase.setDuration(2500);
        slowPhase.setInterpolator(new DecelerateInterpolator(1.5f));
        slowPhase.addUpdateListener(a->setProgressValue((int)a.getAnimatedValue()));

        AnimatorSet phases = new AnimatorSet();
        phases.setStartDelay(180);
        phases.playSequentially(fastPhase, slowPhase);
        animator = phases;
        // Start the clock only after the first 0% frame, even on a slow cold boot.
        OneShotPreDrawListener.add(bar, () -> bar.postOnAnimation(() -> {
            if (animator != phases) return;
            firstFrame = true;
            phases.start();
            finishWhenReady();
        }));
    }

    @Override public void onResume() {
        super.onResume();
        finishWhenReady();
    }

    public void finishWhenReady() {
        if (!firstFrame || !isResumed() || bar == null || finishing
                || host.authSession().current().stage == SupabaseSessionViewModel.Stage.CHECKING) return;
        finishing = true;
        if (animator != null) animator.cancel();
        int progress = bar.getProgress();
        if (progress == 100) {
            bar.postOnAnimation(hold);
            return;
        }
        ValueAnimator fill = ValueAnimator.ofInt(progress, 100);
        fill.setDuration(progress < 40 ? 720 : 300);
        fill.setInterpolator(new DecelerateInterpolator());
        fill.addUpdateListener(a -> setProgressValue((int) a.getAnimatedValue()));
        fill.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                if (animator != animation || bar == null) return;
                setProgressValue(100);
                // Let the final frame draw before starting the real-time hold.
                OneShotPreDrawListener.add(bar, () -> bar.postOnAnimation(hold));
                bar.invalidate();
            }
        });
        animator = fill;
        fill.start();
    }

    @Override public void onPause() {
        if (finishing && animator != null) {
            Animator running = animator;
            animator = null;
            running.cancel();
        }
        bar.removeCallbacks(hold);
        bar.removeCallbacks(navigate);
        finishing = false;
        super.onPause();
    }

    @Override public Animator onCreateAnimator(int transit, boolean enter, int nextAnim) {
        if (enter || bar == null || bar.getProgress() != 100)
            return super.onCreateAnimator(transit, enter, nextAnim);
        View content = requireView().findViewById(R.id.splash_content);
        ViewGroup root = (ViewGroup) requireActivity().getWindow().getDecorView();
        ViewGroupOverlay overlay = root.getOverlay();
        overlay.add(content);
        fadeOut(content, overlay);
        return null;
    }

    private static void fadeOut(View content, ViewGroupOverlay overlay) {
        if (!ValueAnimator.areAnimatorsEnabled()) {
            overlay.remove(content);
            return;
        }
        content.postOnAnimation(new Runnable() {
            private long last = SystemClock.uptimeMillis();
            private long elapsed;

            @Override public void run() {
                if (!content.isAttachedToWindow()) {
                    overlay.remove(content);
                    return;
                }
                long now = SystemClock.uptimeMillis();
                // A stalled frame during startup must not skip the entire crossfade.
                elapsed += Math.min(now - last, CROSSFADE_MS / 10);
                last = now;
                if (elapsed >= CROSSFADE_MS) {
                    overlay.remove(content);
                    return;
                }
                content.setAlpha(1f - (float) elapsed / CROSSFADE_MS);
                content.postOnAnimation(this);
            }
        });
    }

    private void setProgressValue(int value){
        if(bar!=null)bar.setProgress(value);
        if(percent!=null)percent.setText(percent.getResources().getString(R.string.sb_splash_progress,value));
    }

    private void styleRoundedBar(ProgressBar target){
        GradientDrawable bg=new GradientDrawable();
        bg.setColor(color(R.color.sb_splash_track));
        bg.setCornerRadius(dp(100));

        GradientDrawable fill=new GradientDrawable();
        fill.setColor(color(R.color.white));
        fill.setCornerRadius(dp(100));
        ClipDrawable clip=new ClipDrawable(fill,Gravity.START,ClipDrawable.HORIZONTAL);

        LayerDrawable layers=new LayerDrawable(new Drawable[]{bg,clip});
        layers.setId(0,android.R.id.background);
        layers.setId(1,android.R.id.progress);
        target.setProgressDrawable(layers);
    }

    @Override public void onDestroyView(){
        started=false;
        firstFrame=false;
        if(animator!=null){
            Animator running = animator;
            animator = null;
            running.cancel();
        }
        bar=null;
        percent=null;
        super.onDestroyView();
    }
}
