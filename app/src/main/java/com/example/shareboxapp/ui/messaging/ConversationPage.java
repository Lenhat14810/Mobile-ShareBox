package com.example.shareboxapp.ui.messaging;

import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.example.shareboxapp.R;
import com.example.shareboxapp.data.Models.Message;
import com.example.shareboxapp.ui.Page;

abstract class ConversationPage extends Page {
    ConversationPage(int layout){super(layout);}

    protected GradientDrawable bubbleShape(boolean mine){
        float r=dp(16), tail=dp(4);
        GradientDrawable shape=new GradientDrawable();
        shape.setColor(color(mine?R.color.sb_blue:R.color.sb_paper));
        shape.setCornerRadii(mine
                ?new float[]{r,r,r,r,tail,tail,r,r}
                :new float[]{r,r,r,r,r,r,tail,tail});
        if(!mine)shape.setStroke(dp(1),0x180f172a);
        return shape;
    }

    protected View typingBubble(){
        LinearLayout row=row();
        row.setGravity(Gravity.START);
        LinearLayout dots=new LinearLayout(requireContext()){
            private android.animation.ValueAnimator wave;
            private void startWave(){
                if(wave!=null||!android.animation.ValueAnimator.areAnimatorsEnabled())return;
                android.animation.ValueAnimator animation=android.animation.ValueAnimator.ofFloat(0f,1f);
                wave=animation;
                animation.setRepeatCount(android.animation.ValueAnimator.INFINITE);
                animation.setDuration(1050);
                animation.setInterpolator(new android.view.animation.LinearInterpolator());
                animation.addUpdateListener(a->{
                    for(int i=0;i<getChildCount();i++){
                        double rise=Math.max(0,Math.sin(2*Math.PI*((float)a.getAnimatedValue()-i*.16)));
                        getChildAt(i).setTranslationY((float)(-dp(4)*rise));
                        getChildAt(i).setAlpha(.5f+.5f*(float)rise);
                    }
                });
                animation.start();
            }
            private void stopWave(){
                if(wave!=null)wave.cancel();
                wave=null;
            }
            @Override public void onVisibilityAggregated(boolean visible){
                super.onVisibilityAggregated(visible);
                if(visible)startWave();
                else stopWave();
            }
            @Override protected void onDetachedFromWindow(){
                stopWave();
                super.onDetachedFromWindow();
            }
        };
        dots.setClipToPadding(false);
        dots.setContentDescription(getString(R.string.sb_typing));
        dots.setBackground(bubbleShape(false));
        dots.setPadding(dp(12),dp(15),dp(12),dp(12));
        for(int i=0;i<3;i++){
            View dot=new View(requireContext());
            dot.setBackground(shape(color(R.color.sb_accent),8));
            LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(dp(7),dp(7));
            size.setMarginStart(i==0?0:dp(5));
            dots.addView(dot,size);
        }
        row.addView(dots,new LinearLayout.LayoutParams(-2,-2));
        return row;
    }

    protected View bubble(Message message){
        LinearLayout outside=col();
        outside.setGravity(message.mine?Gravity.END:Gravity.START);

        LinearLayout inside=col();
        inside.setPadding(dp(13),dp(9),dp(13),dp(8));
        inside.setBackground(bubbleShape(message.mine));
        inside.setElevation(dp(1));

        int maxDp=Math.min(300,(int)(getResources().getConfiguration().screenWidthDp*0.76f));
        TextView text=body(message.text);
        text.setMaxWidth(dp(maxDp));
        text.setLineSpacing(dp(2),1.05f);
        if(message.mine)text.setTextColor(WHITE);
        inside.addView(text,new LinearLayout.LayoutParams(-2,-2));

        if(message.time!=null&&!message.time.isEmpty()){
            TextView time=text(message.time,10,R.color.sb_muted,false);
            if(message.mine)time.setTextColor(0xd9ffffff);
            LinearLayout.LayoutParams timeLp=new LinearLayout.LayoutParams(-2,-2);
            timeLp.topMargin=dp(4);
            timeLp.gravity=Gravity.END;
            inside.addView(time,timeLp);
        }

        outside.addView(inside,new LinearLayout.LayoutParams(-2,-2));
        return outside;
    }

    protected void scrollLatest(int count){if(count>0)frame.items.post(()->{if(frame!=null)frame.items.scrollToPosition(count-1);});}
}