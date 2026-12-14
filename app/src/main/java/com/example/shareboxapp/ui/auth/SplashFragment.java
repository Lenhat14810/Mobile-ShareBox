package com.example.shareboxapp.ui.auth;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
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
import com.example.shareboxapp.R;
import com.example.shareboxapp.ui.Page;

public final class SplashFragment extends Page {
    private AnimatorSet animator;
    private ValueAnimator finishAnimator;
    private ProgressBar bar;
    private TextView percent;
    private boolean started;
    private boolean finishing;

    public SplashFragment(){super(R.layout.screen_splash);}

    @Override protected void render(){
        bar=requireView().findViewById(R.id.splash_progress);
        TextView hint=requireView().findViewById(R.id.splash_hint);
        percent=requireView().findViewById(R.id.splash_percent);

        int message=host.authSession().current().message;
        hint.setText(message==0?R.string.sb_auth_checking:message);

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

        animator=new AnimatorSet();
        animator.playSequentially(fastPhase,slowPhase);
        animator.start();
    }

    /** Chạy nốt phần trăm còn lại lên 100% trước khi chuyển sang màn hình kế tiếp. */
    public void completeAndNavigate(Runnable onComplete){
        if(finishing)return;
        finishing=true;
        if(animator!=null){
            animator.cancel();
            animator=null;
        }
        int current=bar!=null?bar.getProgress():95;
        if(current>=100){
            setProgressValue(100);
            onComplete.run();
            return;
        }
        finishAnimator=ValueAnimator.ofInt(current,100);
        finishAnimator.setDuration(240);
        finishAnimator.setInterpolator(new DecelerateInterpolator());
        finishAnimator.addUpdateListener(a->setProgressValue((int)a.getAnimatedValue()));
        finishAnimator.addListener(new AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(Animator animation){
                onComplete.run();
            }
        });
        finishAnimator.start();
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
        finishing=false;
        if(animator!=null){
            animator.cancel();
            animator=null;
        }
        if(finishAnimator!=null){
            finishAnimator.cancel();
            finishAnimator=null;
        }
        bar=null;
        percent=null;
        super.onDestroyView();
    }
}