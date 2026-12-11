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