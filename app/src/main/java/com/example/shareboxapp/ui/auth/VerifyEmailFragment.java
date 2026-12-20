package com.example.shareboxapp.ui.auth;

import android.view.View;
import android.widget.*;
import androidx.activity.OnBackPressedCallback;
import com.example.shareboxapp.R;
import com.example.shareboxapp.databinding.ComponentAuthHeaderBinding;
import com.example.shareboxapp.ui.Page;
import com.example.shareboxapp.ui.SupabaseSessionViewModel;

public final class VerifyEmailFragment extends Page {
    private OnBackPressedCallback returnToLogin;
    private TextView verificationFeedback, resend, login;
    private final ResendCooldown cooldown=new ResendCooldown();

    public VerifyEmailFragment(){super(R.layout.screen_auth);}

    @Override public void onStart(){
        super.onStart();
        if(returnToLogin==null){
            returnToLogin=new OnBackPressedCallback(true){
                @Override public void handleOnBackPressed(){host.authSession().leaveEmailWaiting();}
            };
            host.getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(),returnToLogin);
            host.authSession().observe().observe(getViewLifecycleOwner(),this::showVerificationState);
        }
    }

    @Override public void onDestroyView(){
        cooldown.cancel();
        returnToLogin=null;
        verificationFeedback=resend=login=null;
        super.onDestroyView();
    }

    @Override protected void render(){
        SupabaseSessionViewModel.State session=host.authSession().current();
        if(session.stage!=SupabaseSessionViewModel.Stage.VERIFY_EMAIL)return;
        ComponentAuthHeaderBinding brand=ComponentAuthHeaderBinding.inflate(getLayoutInflater(),frame.above,false);
        brand.authTitle.setText(R.string.sb_auth_verify_title);
        brand.authSubtitle.setText(getString(R.string.sb_auth_verify_inbox,session.email));
        frame.above.addView(brand.getRoot());
        verificationFeedback=body("");
        verificationFeedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(frame.content,verificationFeedback,0);
        add(frame.content,meta(getString(R.string.sb_auth_verify_instruction)),8);
        resend=button(getString(R.string.sb_auth_verify_resend),true,()->{});
        cooldown.bind(resend,memory,R.string.sb_auth_verify_resend,session.email,host.authSession()::resendEmailVerification);
        addAction(frame.content,resend,14);
        login=button(getString(R.string.sb_auth_back_to_login),false,host.authSession()::leaveEmailWaiting);
        add(frame.content,login,8);
        showVerificationState(session);
    }

    private void showVerificationState(SupabaseSessionViewModel.State session){
        if(session.stage!=SupabaseSessionViewModel.Stage.VERIFY_EMAIL||verificationFeedback==null)return;
        int message=session.message==0?R.string.sb_auth_waiting_for_verification:session.message;
        if(!getString(message).contentEquals(verificationFeedback.getText())){
            verificationFeedback.setText(message);
        }
        verificationFeedback.setTextColor(color(session.failure?R.color.sb_error:R.color.sb_ink));
        actionLoading(resend,session.busy);
        cooldown.update(resend,session.busy||session.emailRequestCoolingDown);
        login.setEnabled(!session.busy);
    }
}
