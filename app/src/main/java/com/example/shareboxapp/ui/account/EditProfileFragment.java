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

    public EditProfileFragment(){super(R.layout.screen_edit_profile);}

    private final androidx.activity.result.ActivityResultLauncher<String> pickAvatar=
            registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.GetContent(),uri->{
                if(uri!=null && frame!=null){
                    memory.putString("avatar",uri.toString());
                    refresh();
                }
            });

    @Override protected void render(){
        header();
        Profile saved=state.profile;
        LinearLayout portrait=row();
        portrait.setGravity(Gravity.CENTER);
        String selection=memory.getString("avatar");
        String photo=selection==null?saved.photo:selection.isEmpty()?null:selection;
        portrait.addView(profileAvatar(new Profile(saved.name,saved.email,saved.phone,saved.area,saved.bio,photo),88));
        add(frame.content,portrait,10);
        add(frame.content,meta(getString(R.string.sb_avatar_limits)),6);
        LinearLayout actions=row();
        weight(actions,button(getString(photo==null?R.string.sb_avatar_select:R.string.sb_avatar_replace),false,()->{
            if(!host.authSession().current().busy)pickAvatar.launch("image/*");
        }));
        if(photo!=null)weight(actions,button(getString(R.string.sb_avatar_remove),false,()->{
            if(host.authSession().current().busy)return;
            if(saved.photo==null)memory.remove("avatar");else memory.putString("avatar","");
            refresh();
        }));
        add(frame.content,actions,8);

        EditText name=field(frame.content,getString(R.string.sb_edit_name),"",memory.getString("name",saved.name),
                InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_WORDS,1);
        EditText email=field(frame.content,getString(R.string.sb_edit_email),"",saved.email,InputType.TYPE_CLASS_TEXT,1);
        email.setKeyListener(null);
        email.setFocusable(false);
        add(frame.content,meta(getString(R.string.sb_edit_email_note)),5);
        EditText area=field(frame.content,getString(R.string.sb_detail_region),getString(R.string.sb_edit_placeholder),memory.getString("area",saved.area),
                InputType.TYPE_CLASS_TEXT,1);
        EditText bio=field(frame.content,getString(R.string.sb_edit_bio),getString(R.string.sb_edit_placeholder),memory.getString("bio",saved.bio),
                InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE,3);
        bio.setFilters(new InputFilter[]{new InputFilter.LengthFilter(150)});
        TextView remaining=meta(getString(R.string.sb_bio_length,bio.length()));
        remaining.setGravity(Gravity.END);
        add(frame.content,remaining,3);
        TextView feedback=text("",13,R.color.sb_error,true);
        feedback.setVisibility(View.GONE);
        feedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(frame.content,feedback,6);
        var profileFrame=frame;
        TextView save=button(getString(R.string.sb_edit_save),true,()->{});
        frame.footer.setPadding(dp(16),dp(3),dp(16),dp(8));
        add(frame.footer,save,5);
        save.setOnClickListener(v->{
            if(value(name).isEmpty()){
                name.setError(getString(R.string.sb_edit_required));
                return;
            }
            if(host.authSession().current().busy)return;
            save.setEnabled(false);
            name.setEnabled(false);
            area.setEnabled(false);
            bio.setEnabled(false);
            feedback.setVisibility(View.GONE);
            keyboardHide(name);
            host.authSession().saveProfile(value(name),value(area),value(bio),selection,(profile,error)->{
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
                shortNote(getString(R.string.sb_edit_success));
                refresh();
            });
        });
        Runnable visibility=()->frame.footer.setVisibility(
                selection==null&&value(name).equals(saved.name)&&value(area).equals(saved.area)&&value(bio).equals(saved.bio)
                        ?View.GONE:View.VISIBLE);
        watch(name,s->{memory.putString("name",s);visibility.run();});
        watch(area,s->{memory.putString("area",s);visibility.run();});
        watch(bio,s->{memory.putString("bio",s);remaining.setText(getString(R.string.sb_bio_length,s.length()));visibility.run();});
        visibility.run();
    }
}
