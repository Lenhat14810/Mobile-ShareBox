package com.example.shareboxapp.ui.account;

import android.view.Gravity;
import android.widget.*;
import androidx.core.widget.TextViewCompat;
import com.example.shareboxapp.R;
import com.example.shareboxapp.ui.RatingView;
import java.util.*;
import static com.example.shareboxapp.data.Models.*;

public final class ProfileFragment extends AccountPage {
    public ProfileFragment(){super(R.layout.screen_profile);}
    @Override protected void render(){
        LinearLayout summary=panel();summary.setBackgroundResource(R.drawable.sb_gradient);
        LinearLayout row=row();row.addView(profileAvatar(state.profile,68));
        LinearLayout words=col();words.setPadding(dp(13),0,0,0);
        for(String label:new String[]{state.profile.name,state.profile.email}){
            TextView t=text(label,label.equals(state.profile.name)?20:12,R.color.sb_paper,label.equals(state.profile.name));
            t.setTextColor(WHITE);add(words,t,4);
        }
        weight(row,words);add(summary,row,0);
        add(summary,RatingView.profile(this,state.profile.rating),6);
        TextView edit=button("Chỉnh sửa hồ sơ",false,()->open(R.id.edit_profile));
        edit.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.sb_ic_edit,0,0,0);
        TextViewCompat.setCompoundDrawableTintList(edit,android.content.res.ColorStateList.valueOf(color(R.color.sb_ink)));
        add(summary,edit,14);add(frame.content,summary,5);
        LinearLayout menu=panel();menu.setPadding(dp(5),0,dp(5),0);
        menu(menu,R.drawable.sb_ic_package,"Sản phẩm của tôi","",0,()->open(R.id.my_products));
        menu(menu,R.drawable.sb_ic_exchange,"Giao dịch của tôi","",(int)vm.liveRentals.values().stream().filter(rental->"PENDING".equals(rental.status)).count(),()->open(R.id.transactions));
        menu(menu,R.drawable.sb_ic_heart,"Yêu thích","",0,()->open(R.id.wishlist));
        menu(menu,R.drawable.sb_ic_chat,"Chat của tôi","",state.chats.values().stream().mapToInt(c->c.unread).sum(),()->host.openTab(R.id.chats));
        menu(menu,R.drawable.sb_ic_finance,"Tài chính","",0,()->open(R.id.finance));
        menu(menu,R.drawable.sb_ic_bell,"Thông báo","",(int)state.notices.stream().filter(n->!n.read).count(),()->open(R.id.notifications));
        menu(menu,R.drawable.sb_ic_settings,"Cài đặt","",0,()->open(R.id.settings));
        menu(menu,R.drawable.sb_ic_help,"Trợ giúp & hỗ trợ","",0,()->open(R.id.settings,1));
        menu(menu,R.drawable.sb_ic_info,"Về ShareBox","",0,this::about);
        menu(menu,R.drawable.sb_ic_logout,"Đăng xuất","",0,false,this::logout);
        add(frame.content,menu,13);
        TextView version=meta("ShareBox 1.0.0");version.setGravity(Gravity.CENTER);add(frame.content,version,12);
    }
}
