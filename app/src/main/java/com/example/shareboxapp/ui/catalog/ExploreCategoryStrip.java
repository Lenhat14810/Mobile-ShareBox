package com.example.shareboxapp.ui.catalog;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import androidx.appcompat.content.res.AppCompatResources;
import com.example.shareboxapp.R;

final class ExploreCategoryStrip extends HorizontalScrollView {
    final LinearLayout options;
    private final Drawable highlight;
    private final int highlightInset;
    private View selected;
    private ValueAnimator motion;

    ExploreCategoryStrip(Context context){
        super(context);
        highlightInset=getResources().getDimensionPixelSize(R.dimen.sb_explore_category_inset);
        highlight=AppCompatResources.getDrawable(context,R.drawable.sb_explore_filter_fill);
        options=new LinearLayout(context){
            @Override protected void dispatchDraw(Canvas canvas){
                highlight.draw(canvas);
                super.dispatchDraw(canvas);
            }
        };
        options.setGravity(Gravity.CENTER_VERTICAL);
        addView(options,new LayoutParams(LayoutParams.WRAP_CONTENT,LayoutParams.WRAP_CONTENT));
        setHorizontalScrollBarEnabled(false);
    }

    void select(View option,boolean animate){
        if(selected!=option){
            if(selected!=null)selected.setSelected(false);
            selected=option;
            selected.setSelected(true);
        }
        moveSelection(animate);
    }

    @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
        super.onLayout(changed,l,t,r,b);
        if(changed||highlight.getBounds().isEmpty())moveSelection(false);
    }

    private void moveSelection(boolean animate){
        if(selected==null||selected.getWidth()==0||getWidth()==0)return;
        Rect target=selectedBounds();
        Rect start=highlight.copyBounds();
        int fromScroll=getScrollX();
        int toScroll=revealScroll(target,fromScroll);
        cancelMotion();
        if(!animate||start.isEmpty()||!ValueAnimator.areAnimatorsEnabled()||
                (start.equals(target)&&fromScroll==toScroll)){
            drawHighlight(target);
            scrollTo(toScroll,0);
            return;
        }

        Rect animated=new Rect();
        motion=ValueAnimator.ofFloat(0f,1f);
        motion.setDuration(200);
        motion.setInterpolator(new DecelerateInterpolator());
        motion.addUpdateListener(animator->{
            float progress=animator.getAnimatedFraction();
            animated.set(interpolate(start.left,target.left,progress),
                    interpolate(start.top,target.top,progress),
                    interpolate(start.right,target.right,progress),
                    interpolate(start.bottom,target.bottom,progress));
            drawHighlight(animated);
            if(fromScroll!=toScroll)scrollTo(interpolate(fromScroll,toScroll,progress),0);
        });
        motion.start();
    }

    private int revealScroll(Rect bounds,int scroll){
        int end=scroll+getWidth();
        // The foreground border supplies the edge margin without leaving a strip of empty surface.
        if(bounds.left<scroll)scroll=bounds.left;
        else if(bounds.right>end)scroll=bounds.right-getWidth();
        return Math.max(0,Math.min(scroll,options.getWidth()-getWidth()));
    }

    private Rect selectedBounds(){
        return new Rect(selected.getLeft(),selected.getTop()+highlightInset,
                selected.getRight(),selected.getBottom()-highlightInset);
    }

    private void drawHighlight(Rect bounds){
        highlight.setBounds(bounds);
        options.invalidate();
    }

    private int interpolate(int start,int end,float progress){
        return start+Math.round((end-start)*progress);
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event){
        boolean intercept=super.onInterceptTouchEvent(event);
        if(intercept&&event.getActionMasked()==MotionEvent.ACTION_MOVE&&motion!=null&&motion.isRunning()){
            cancelMotion();
            drawHighlight(selectedBounds());
        }
        return intercept;
    }

    private void cancelMotion(){
        if(motion!=null){
            motion.cancel();
            motion=null;
        }
    }

    @Override protected void onAttachedToWindow(){
        super.onAttachedToWindow();
        moveSelection(false);
    }

    @Override protected void onDetachedFromWindow(){
        cancelMotion();
        super.onDetachedFromWindow();
    }
}
