package com.example.shareboxapp.ui.account;

import android.view.View;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import com.example.shareboxapp.R;
import com.example.shareboxapp.ui.Page;
import java.util.*;
import static com.example.shareboxapp.data.Models.*;

abstract class AccountPage extends Page {
    AccountPage(int layout){super(layout);}
    protected void menu(LinearLayout parent,int icon,String label,String detail,int unread,Runnable action){
        menu(parent,icon,label,detail,unread,true,action);
    }
    protected void menu(LinearLayout parent,int icon,String label,String detail,int unread,boolean divider,Runnable action){
        LinearLayout line=row();line.setPadding(dp(8),dp(4),dp(8),dp(4));line.setMinimumHeight(dp(53));
        ImageView symbol=new ImageView(requireContext());
        symbol.setImageResource(icon);
        symbol.setImageTintList(android.content.res.ColorStateList.valueOf(color(
                icon==R.drawable.sb_ic_logout?R.color.sb_error:R.color.sb_ink)));
        symbol.setBackground(shape(color(R.color.sb_tint),12));
        symbol.setPadding(dp(6),dp(6),dp(6),dp(6));
        symbol.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        line.addView(symbol,new LinearLayout.LayoutParams(dp(36),dp(36)));
        LinearLayout info=col();info.setPadding(dp(10),0,dp(7),0);
        add(info,text(label,14,label.equals("Đăng xuất")?R.color.sb_error:R.color.sb_ink,true),0);
        if(!detail.isEmpty())add(info,meta(detail),2);
        weight(line,info);
        if(unread>0){TextView dot=tag(""+unread,R.color.sb_paper);dot.setTextColor(WHITE);dot.setBackground(shape(PINK,20));line.addView(dot);}
        ImageView arrow=new ImageView(requireContext());
        arrow.setImageResource(R.drawable.sb_ic_next);
        arrow.setImageTintList(android.content.res.ColorStateList.valueOf(color(R.color.sb_muted)));
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        line.addView(arrow,new LinearLayout.LayoutParams(dp(20),dp(20)));
        click(line,0,action);
        add(parent,line,0);
        if(divider){
            View rule=new View(requireContext());rule.setBackgroundColor(color(R.color.sb_stroke));
            parent.addView(rule,new LinearLayout.LayoutParams(-1,dp(1)));
        }
    }
    protected void about(){
        new AlertDialog.Builder(requireContext()).setTitle("Về ShareBox")
                .setMessage("ShareBox 1.0.0\nChia sẻ tiện ích – Kết nối cộng đồng.")
                .setPositiveButton("Đóng",null).show();
    }
    protected void logout(){
        confirm("Đăng xuất?","Bạn sẽ trở về màn hình đăng nhập.","Đăng xuất",()->{
            host.authSession().signOut();
        });
    }
    protected View profileAvatar(Profile profile,int size){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(size),dp(size));
        if(profile.photo!=null){
            ImageView pic=image(Art.CAMERA,profile.photo,false);pic.setPadding(0,0,0,0);
            pic.setScaleType(ImageView.ScaleType.CENTER_CROP);pic.setBackground(shape(color(R.color.sb_tint),100));pic.setClipToOutline(true);
            pic.setLayoutParams(lp);pic.setContentDescription("Ảnh đại diện");return pic;
        }
        TextView p=avatar(initials(profile.name));p.setTextSize(size/3f);p.setLayoutParams(lp);return p;
    }
}
