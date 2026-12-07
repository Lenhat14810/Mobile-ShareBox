package com.example.shareboxapp;

import android.animation.RectEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;

public final class BottomNavBar extends FrameLayout {
    private final GradientDrawable indicator=new GradientDrawable();
    private final Rect destination=new Rect();
    private final int inset;
    private View selected;
    private ValueAnimator motion;

    public BottomNavBar(Context context,AttributeSet attrs){
        super(context,attrs);
        inset=getResources().getDimensionPixelOffset(R.dimen.sb_nav_indicator_inset);
        indicator.setColor(context.getColor(R.color.sb_tint));
        indicator.setCornerRadius(getResources().getDimensionPixelSize(R.dimen.sb_nav_indicator_corner));
    }

    void showSelection(View item){
        selected=item;
        // A destination's bold label can request a new layout before its final bounds are known.
        if(item==null||!isLayoutRequested())positionIndicator(item!=null);
    }

    @Override protected void onLayout(boolean changed,int left,int top,int right,int bottom){
        super.onLayout(changed,left,top,right,bottom);
        positionIndicator(true);
    }

    private void positionIndicator(boolean animate){
        Rect bounds=new Rect();
        if(selected!=null&&selected.getWidth()>0&&selected.getHeight()>0){
            bounds.set(0,0,selected.getWidth(),selected.getHeight());
            offsetDescendantRectToMyCoords(selected,bounds);
            bounds.inset(inset,inset);
        }
        if(destination.equals(bounds))return;
        destination.set(bounds);
        cancelMotion();

        Rect start=indicator.copyBounds();
        if(!animate||start.isEmpty()||bounds.isEmpty()||!ValueAnimator.areAnimatorsEnabled()){
            drawIndicatorAt(bounds);
            return;
        }
        motion=ValueAnimator.ofObject(new RectEvaluator(new Rect()),start,bounds);
        motion.setDuration(240);
        motion.setInterpolator(new DecelerateInterpolator());
        motion.addUpdateListener(animation->drawIndicatorAt((Rect)animation.getAnimatedValue()));
        motion.start();
    }

    private void drawIndicatorAt(Rect bounds){
        indicator.setBounds(bounds);
        invalidate();
    }

    @Override protected void dispatchDraw(Canvas canvas){
        indicator.draw(canvas);
        super.dispatchDraw(canvas);
    }

    private void cancelMotion(){
        if(motion!=null){
            motion.cancel();
            motion=null;
        }
    }

    @Override protected void onDetachedFromWindow(){
        cancelMotion();
        drawIndicatorAt(destination);
        super.onDetachedFromWindow();
    }
}
