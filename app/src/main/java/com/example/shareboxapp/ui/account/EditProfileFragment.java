package com.example.shareboxapp.ui.account;

import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import com.example.shareboxapp.R;
import com.example.shareboxapp.ui.SupabaseSessionViewModel;
import java.util.*;
import static com.example.shareboxapp.data.Models.*;

public final class EditProfileFragment extends AccountPage {
    private static final String EMAIL_NOTE="Email dùng để đăng nhập nên không thể thay đổi.";

    public EditProfileFragment(){super(R.layout.screen_edit_profile);}

    @Override protected void render(){
        header();
        Profile saved=state.profile;
        LinearLayout portrait=row();
        portrait.setGravity(Gravity.CENTER);
        portrait.addView(profileAvatar(saved,88));
        add(frame.content,portrait,10);

        EditText name=field(frame.content,"Họ và tên","",memory.getString("name",saved.name),
                InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_WORDS,1);
        EditText email=field(frame.content,"Email · Đã xác minh","",saved.email,InputType.TYPE_CLASS_TEXT,1);
        email.setKeyListener(null);
        email.setFocusable(false);
        add(frame.content,meta(EMAIL_NOTE),5);
        EditText area=field(frame.content,"Khu vực","Chưa cập nhật",memory.getString("area",saved.area),
                InputType.TYPE_CLASS_TEXT,1);
        EditText bio=field(frame.content,"Giới thiệu bản thân","Chưa cập nhật",memory.getString("bio",saved.bio),
                InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE,3);
        bio.setFilters(new InputFilter[]{new InputFilter.LengthFilter(150)});
        TextView remaining=meta(bio.length()+"/150");
        remaining.setGravity(Gravity.END);
        add(frame.content,remaining,3);
        TextView feedback=text("",13,R.color.sb_error,true);
        feedback.setVisibility(View.GONE);
        feedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(frame.content,feedback,6);
        var profileFrame=frame;
        TextView save=button("Lưu thay đổi",true,()->{});
        frame.footer.setPadding(dp(16),dp(3),dp(16),dp(8));
        add(frame.footer,save,5);
        save.setOnClickListener(v->{
            if(value(name).isEmpty()){
                name.setError("Vui lòng nhập họ và tên");
                return;
            }
            if(host.authSession().current().busy)return;
            save.setEnabled(false);
            name.setEnabled(false);
            area.setEnabled(false);
            bio.setEnabled(false);
            feedback.setVisibility(View.GONE);
            keyboardHide(name);
            host.authSession().saveProfile(value(name),value(area),value(bio),(profile,error)->{
                if(frame!=profileFrame)return;
                save.setEnabled(true);
                name.setEnabled(true);
                area.setEnabled(true);
                bio.setEnabled(true);
                if(error!=null){
                    feedback.setText(SupabaseSessionViewModel.errorMessage(error));
                    feedback.setVisibility(View.VISIBLE);
                    return;
                }
                memory.clear();
                shortNote("Đã lưu hồ sơ của bạn");
                refresh();
            });
        });
        Runnable visibility=()->frame.footer.setVisibility(
                value(name).equals(saved.name)&&value(area).equals(saved.area)&&value(bio).equals(saved.bio)
                        ?View.GONE:View.VISIBLE);
        watch(name,s->{memory.putString("name",s);visibility.run();});
        watch(area,s->{memory.putString("area",s);visibility.run();});
        watch(bio,s->{memory.putString("bio",s);remaining.setText(s.length()+"/150");visibility.run();});
        visibility.run();
    }
}
