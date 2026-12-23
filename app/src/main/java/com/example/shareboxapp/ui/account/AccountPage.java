package com.example.shareboxapp.ui.account;

import android.view.View;
import android.widget.*;
import android.view.Gravity;
import com.example.shareboxapp.ui.components.ShareBoxSheet;
import com.example.shareboxapp.R;
import com.example.shareboxapp.BuildConfig;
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
        ShareBoxSheet sheet = new ShareBoxSheet(this, R.string.sb_about_title);
        LinearLayout content = sheet.body();
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView logo = new ImageView(requireContext());
        logo.setImageResource(R.mipmap.ic_launcher);
        logo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        content.addView(logo, new LinearLayout.LayoutParams(dp(88), dp(88)));
        TextView name = text(getString(R.string.app_name), 26, R.color.sb_ink, true);
        name.setGravity(Gravity.CENTER);
        add(content, name, 10);
        TextView version = text(getString(R.string.sb_app_version, BuildConfig.VERSION_NAME), 13, R.color.sb_accent, true);
        version.setBackground(shape(color(R.color.sb_tint), 18));
        version.setPadding(dp(13), dp(6), dp(13), dp(6));
        LinearLayout.LayoutParams pill = new LinearLayout.LayoutParams(-2, -2);
        pill.topMargin = dp(8);
        content.addView(version, pill);
        TextView tagline = text(getString(R.string.sb_about_tagline), 15, R.color.sb_ink, true);
        tagline.setGravity(Gravity.CENTER);
        add(content, tagline, 20);
        TextView description = text(getString(R.string.sb_about_description), 14, R.color.sb_muted, false);
        description.setLineSpacing(dp(4), 1);
        description.setGravity(Gravity.CENTER);
        add(content, description, 10);
        add(content, button(getString(R.string.sb_filter_close), true, sheet::dismiss), 24);
        sheet.show();
    }

    protected void logout(){
        confirm("Đăng xuất?","Bạn sẽ trở về màn hình đăng nhập.","Đăng xuất",()->{
            host.authSession().signOut();
        });
    }
    protected View profileAvatar(Profile profile,int size){
        return portrait(initials(profile.name), profile.photo, size);
    }
}
