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

    private String savedPhone;
    private boolean saving;

    private void avatarAction(LinearLayout actions, TextView button) {
        int target = getResources().getDimensionPixelSize(R.dimen.sb_touch_target);
        int height = getResources().getDimensionPixelSize(R.dimen.sb_avatar_action_height);
        int inset = (target - height) / 2;
        button.setBackground(new android.graphics.drawable.InsetDrawable(button.getBackground(), 0, inset, 0, inset));
        button.setPadding(dp(16), dp(4), dp(16), dp(4));
        button.setMinHeight(target);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        if (actions.getChildCount() > 0) {
            params.setMarginStart(getResources().getDimensionPixelSize(R.dimen.sb_avatar_action_gap));
        }
        actions.addView(button, params);
    }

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
        portrait.addView(portrait(initials(saved.name), photo, 88, selection != null));
        add(frame.content,portrait,10);
        LinearLayout actions=row();
        actions.setGravity(Gravity.CENTER);
        avatarAction(actions,button(getString(photo==null?R.string.sb_avatar_select:R.string.sb_avatar_replace),false,()->{
            if(!saving&&!host.authSession().current().busy)pickAvatar.launch("image/*");
        }));
        if(photo!=null)avatarAction(actions,button(getString(R.string.sb_avatar_remove),false,()->{
            if(saving||host.authSession().current().busy)return;
            if(saved.photo==null)memory.remove("avatar");else memory.putString("avatar","");
            refresh();
        }));
        add(frame.content,actions,8);
        TextView hint=meta(getString(R.string.sb_avatar_limits));
        hint.setGravity(Gravity.CENTER);
        add(frame.content,hint,10);

        EditText name=field(frame.content,getString(R.string.sb_edit_name),getString(R.string.sb_edit_placeholder),memory.getString("name",saved.name),
                InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_WORDS,1);
        EditText email=field(frame.content,getString(R.string.sb_edit_email),"",saved.email,InputType.TYPE_CLASS_TEXT,1);
        email.setKeyListener(null);
        email.setFocusable(false);
        add(frame.content,meta(getString(R.string.sb_edit_email_note)),5);
        String uid=vm.sessionUid();
        EditText phone=field(frame.content,getString(R.string.sb_phone_label),getString(R.string.sb_phone_hint),
                memory.getString("phone",""),InputType.TYPE_CLASS_PHONE,1);
        phone.setEnabled(false);
        TextView unavailable=meta(getString(R.string.sb_phone_unavailable));
        unavailable.setVisibility(View.GONE);
        add(frame.content,unavailable,4);
        EditText area=field(frame.content,getString(R.string.sb_detail_region),getString(R.string.sb_edit_placeholder),memory.getString("area",saved.area),
                InputType.TYPE_CLASS_TEXT,1);
        EditText bio=field(frame.content,getString(R.string.sb_edit_bio),getString(R.string.sb_edit_placeholder),memory.getString("bio",saved.bio),
                InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE,3);
        int profileHintColor=color(R.color.sb_input_hint);
        for(EditText input:new EditText[]{name,phone,area,bio})input.setHintTextColor(profileHintColor);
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
        addAction(frame.footer,save,5);
        save.setOnClickListener(v->{
            if(value(name).isEmpty()){
                name.setError(getString(R.string.sb_edit_required));
                return;
            }
            if(saving||host.authSession().current().busy)return;
            String number=value(phone);
            boolean phoneChanged=savedPhone!=null&&!number.equals(savedPhone);
            if(phoneChanged&&!number.isEmpty()&&!PhoneReminder.valid(phone))return;
            saving=true;
            phone.setEnabled(false);
            actionLoading(save,true);
            name.setEnabled(false);
            area.setEnabled(false);
            bio.setEnabled(false);
            feedback.setVisibility(View.GONE);
            keyboardHide(name);
            Runnable saveDetails=()->host.authSession().saveProfile(value(name),value(area),value(bio),selection,(profile,error)->{
                saving=false;
                if (frame != profileFrame) {
                    return;
                }
                phone.setEnabled(savedPhone!=null);
                actionLoading(save,false);
                name.setEnabled(true);
                area.setEnabled(true);
                bio.setEnabled(true);
                if(error!=null){
                    feedback.setText(SupabaseSessionViewModel.errorMessage(error));
                    feedback.setVisibility(View.VISIBLE);
                    return;
                }
                if (selection != null && !selection.isEmpty() && profile != null)
                    com.example.shareboxapp.ui.components.PageImageLoader.keepSelection(selection, profile.photo);
                memory.clear();
                shortNote(getString(R.string.sb_edit_success));
                refresh();
            });
            if(!phoneChanged){
                saveDetails.run();
                return;
            }
            host.authSession().savePhone(uid,number,(stored,error)->{
                if(frame!=profileFrame||!phone.isAttachedToWindow()){saving=false;return;}
                if(error==null){
                    savedPhone=stored;
                    saveDetails.run();
                    return;
                }
                saving=false;
                actionLoading(save,false);
                for(EditText input:new EditText[]{phone,name,area,bio})input.setEnabled(true);
                phone.setError(getString(R.string.sb_phone_error));
                phone.requestFocus();
            });
        });
        Runnable visibility=()->frame.footer.setVisibility(
                selection==null&&(savedPhone==null||value(phone).equals(savedPhone))&&value(name).equals(saved.name)&&value(area).equals(saved.area)&&value(bio).equals(saved.bio)
                        ?View.GONE:View.VISIBLE);
        savedPhone=null;
        host.authSession().loadPhone(uid,(number,error)->{
            if(frame!=profileFrame || phone.getParent()==null || !phone.isAttachedToWindow())return;
            if(error!=null){
                unavailable.setVisibility(View.VISIBLE);
                return;
            }
            savedPhone=number;
            phone.setText(memory.getString("phone",number));
            phone.setEnabled(!saving);
            watch(phone,s->{memory.putString("phone",s);visibility.run();});
            visibility.run();
        });
        watch(name,s->{memory.putString("name",s);visibility.run();});
        watch(area,s->{memory.putString("area",s);visibility.run();});
        watch(bio,s->{memory.putString("bio",s);remaining.setText(getString(R.string.sb_bio_length,s.length()));visibility.run();});
        visibility.run();
    }
}
