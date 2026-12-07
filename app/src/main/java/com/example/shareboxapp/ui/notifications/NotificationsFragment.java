package com.example.shareboxapp.ui.notifications;

import android.view.View;
import android.widget.*;
import com.example.shareboxapp.R;
import com.example.shareboxapp.ui.Page;
import java.util.*;
import java.util.stream.Collectors;
import static com.example.shareboxapp.data.Models.*;

public final class NotificationsFragment extends Page {
    public NotificationsFragment(){super(R.layout.screen_notifications);}
    @Override protected void render(){
        header();
        ImageButton read=icon(R.drawable.sb_ic_mark_read,getString(R.string.sb_mark_notifications_read),
                ()->vm.markNotifications(null));
        frame.header.addView(read);
        int filter=memory.getInt("filter");
        String[] labels=new String[NoticeType.values().length+1];
        labels[0]=label("Tất cả",state.notices.stream().filter(n->!n.read).count());
        for(NoticeType t:NoticeType.values())labels[t.ordinal()+1]=label(t.label,state.notices.stream().filter(n->!n.read&&n.type==t).count());
        frame.above.setPadding(dp(16),0,dp(16),dp(5));
        chips(frame.above,labels,filter,i->{memory.putInt("filter",i);refresh();});
        List<Notice> rows=state.notices.stream().filter(n->filter==0||n.type.ordinal()+1==filter).collect(Collectors.toList());
        if(rows.isEmpty())empty(frame.content,"♧","Chưa có thông báo","Thông báo về tin nhắn và giao dịch sẽ xuất hiện ở đây.","",null);
        else pageList(rows,1,this::card);
    }
    private String label(String text,long unread){return text+(unread>0?"  "+unread:"");}
    private View card(Notice n){
        int bg=n.read?R.drawable.sb_card:R.drawable.sb_tint;
        LinearLayout card=panel();LinearLayout title=row();
        weight(title,text(n.title,14,R.color.sb_ink,true));
        title.addView(meta(n.time));
        if(!n.read){
            View dot=new View(requireContext());
            dot.setBackground(shape(color(R.color.sb_error),10));
            dot.setContentDescription(getString(R.string.sb_notification_unread));
            dot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(dp(9),dp(9));
            size.setMarginStart(dp(6));
            title.addView(dot,size);
        }
        add(card,title,0);add(card,meta(n.body),6);
        click(card,bg,()->{
            vm.markNotifications(n);
            if(n.type==NoticeType.CHAT&&state.chats.containsKey(n.target))open(R.id.chat,n.target);
            else if(vm.liveRentals.containsKey(n.target))open(n.type==NoticeType.PAYMENT?R.id.payment:R.id.tx_detail,n.target);
        });
        return card;
    }
}
