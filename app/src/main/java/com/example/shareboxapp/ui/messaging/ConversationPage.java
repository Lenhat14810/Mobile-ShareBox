package com.example.shareboxapp.ui.messaging;

import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.example.shareboxapp.R;
import com.example.shareboxapp.data.Models.Message;
import com.example.shareboxapp.ui.Page;

abstract class ConversationPage extends Page {
    ConversationPage(int layout){super(layout);}

    protected View bubble(Message message){
        LinearLayout outside=col();
        outside.setGravity(message.mine?Gravity.END:Gravity.START);
        LinearLayout inside=col();
        inside.setPadding(dp(12),dp(9),dp(12),dp(9));
        inside.setBackgroundResource(message.mine?R.drawable.sb_blue:R.drawable.sb_card);
        TextView text=body(message.text);
        if(message.mine)text.setTextColor(WHITE);
        add(inside,text,0);
        int max=getResources().getConfiguration().screenWidthDp;
        outside.addView(inside,new LinearLayout.LayoutParams(dp(Math.min(310,Math.max(195,max-100))),-2));
        add(outside,meta(message.time),4);
        return outside;
    }

    protected void scrollLatest(int count){if(count>0)frame.items.post(()->{if(frame!=null)frame.items.scrollToPosition(count-1);});}
}
