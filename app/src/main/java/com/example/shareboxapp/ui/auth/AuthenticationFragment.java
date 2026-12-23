package com.example.shareboxapp.ui.auth;

import android.os.CancellationSignal;
import android.text.InputFilter;
import android.text.InputType;
import android.text.method.HideReturnsTransformationMethod;
import android.text.method.PasswordTransformationMethod;
import android.util.Patterns;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import androidx.activity.OnBackPressedCallback;
import com.example.shareboxapp.R;
import com.example.shareboxapp.BuildConfig;
import com.example.shareboxapp.databinding.ComponentAuthHeaderBinding;
import com.example.shareboxapp.databinding.ComponentPasswordBinding;
import com.example.shareboxapp.ui.Page;
import com.example.shareboxapp.ui.SupabaseSessionViewModel;

public final class AuthenticationFragment extends Page {
    private boolean observingSession;
    private OnBackPressedCallback backToLogin;
    private SupabaseSessionViewModel.Stage renderedStage;
    private TextView authFeedback, authSubmit, authResend;
    private final ResendCooldown cooldown=new ResendCooldown();
    private TextView googleButton, googleFeedback;
    private CancellationSignal googleRequest;
    private boolean registrationSubmit;
    public AuthenticationFragment(){super(R.layout.screen_auth);}
    @Override public void onStart(){
        super.onStart();
        if(!observingSession){
            observingSession=true;
            host.authSession().observe().observe(getViewLifecycleOwner(),session->{
                if(session.stage==SupabaseSessionViewModel.Stage.READY)return;
                if(session.stage==SupabaseSessionViewModel.Stage.SIGNED_OUT && isRecovering()){
                    memory.putInt("mode",0);
                    memory.putString("email",session.email);
                }
                if(session.stage!=renderedStage)refresh();
                else showAuthFeedback(session);
            });
        }
    }
    @Override protected void render(){
        SupabaseSessionViewModel auth=host.authSession();
        renderedStage=auth.current().stage;
        cooldown.cancel();
        authFeedback=authSubmit=authResend=null;
        clearGoogleRequest();
        googleButton=googleFeedback=null;
        registrationSubmit=false;
        boolean retry=renderedStage==SupabaseSessionViewModel.Stage.RETRY;
        int mode=retry?0:memory.getInt("mode");
        boolean registration=mode==1, recover=mode==2;
        if(backToLogin==null){
            backToLogin=new OnBackPressedCallback(false){
                @Override public void handleOnBackPressed(){returnToLogin();}
            };
            host.getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(),backToLogin);
        }
        boolean recovering=isRecovering();
        backToLogin.setEnabled(mode!=0||recovering);
        if(renderedStage==SupabaseSessionViewModel.Stage.SETUP_PASSWORD){
            backToLogin.setEnabled(false);
            ComponentAuthHeaderBinding header = ComponentAuthHeaderBinding.inflate(getLayoutInflater(),frame.above,false);
            header.authTitle.setText(R.string.sb_google_setup_title);
            header.authSubtitle.setText(getString(R.string.sb_google_setup_hint,auth.current().email));
            frame.above.addView(header.getRoot());
            newPasswordForm(auth,true);
            showAuthFeedback(auth.current());
            return;
        }
        if(recovering){
            recovery(auth);
            return;
        }
        registrationSubmit=registration;
        ComponentAuthHeaderBinding brand=ComponentAuthHeaderBinding.inflate(getLayoutInflater(),frame.above,false);
        brand.authTitle.setText(registration?"Tạo tài khoản":recover?"Quên mật khẩu":"Chào mừng trở lại");
        brand.authSubtitle.setText(registration?"Bắt đầu chia sẻ cùng ShareBox":recover?"Nhập email đăng nhập của bạn":"Đăng nhập để tiếp tục chia sẻ");
        frame.above.addView(brand.getRoot());
        if(retry){
            sessionActions(auth, R.string.sb_auth_retry, auth::retry);
            return;
        }
        EditText name=registration?field(frame.content,"Họ và tên","Nguyễn Minh Anh","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_WORDS,1):null;
        String emailHint=auth.current().email==null?"":auth.current().email;
        EditText email=field(frame.content,"Email","minhanh@gmail.com",memory.getString("email",emailHint),InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,1);
        watch(email,s->memory.putString("email",s));
        EditText pass=recover?null:password(R.string.sb_password_label);
        EditText again=registration?password(R.string.sb_password_confirmation_label):null;
        if(again!=null)watch(again,s->{if(!s.isEmpty()&&!s.equals(pass.getText().toString()))again.setError("Mật khẩu xác nhận không khớp");else again.setError(null);});
        if(!registration&&!recover){
            TextView forgot = text(getString(R.string.sb_forgot_password),14,R.color.sb_ink,true);
            click(forgot,0,()->mode(2));
            LinearLayout.LayoutParams bounds = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            bounds.gravity = Gravity.END;
            bounds.topMargin = dp(10);
            bounds.bottomMargin = dp(6);
            frame.content.addView(forgot,bounds);
        }
        TextView feedback=text("",13,R.color.sb_success,true);
        TextView submit=button(registration?getString(R.string.sb_auth_register):recover?getString(R.string.sb_auth_recovery_send):"Đăng nhập",true,()->{
            boolean ok=true;
            String password=pass==null?"":pass.getText().toString();
            String confirmation=again==null?"":again.getText().toString();
            if(name!=null && value(name).isEmpty()){name.setError("Vui lòng nhập họ và tên");ok=false;}
            if(!Patterns.EMAIL_ADDRESS.matcher(value(email)).matches()){email.setError("Email không hợp lệ, ví dụ: ten@gmail.com");ok=false;}
            if(pass!=null){
                int error=registration ? PasswordValidator.error(password)
                        : (password.isEmpty() ? R.string.sb_password_required : 0);
                if(error!=0){pass.setError(getString(error));ok=false;}
            }
            if(again!=null&&(confirmation.isEmpty()||!confirmation.equals(password))){
                again.setError(confirmation.isEmpty()?"Vui lòng nhập lại mật khẩu":"Mật khẩu xác nhận không khớp");ok=false;
            }
            if(!ok||auth.current().busy)return;
            keyboardHide(email);
            if(recover)auth.requestPasswordReset(value(email));
            else auth.authenticate(value(email),name==null?"":value(name),password,registration);
        });
        addAction(frame.content,submit,14);
        if(!registration)add(frame.content,feedback,10);
        if(mode==0){
            TextView or=meta("────────       hoặc       ────────");or.setGravity(Gravity.CENTER);add(frame.content,or,10);
            googleButton=button(getString(R.string.sb_auth_google_continue),false,()->startGoogle(email));
            addAction(frame.content,googleButton,12);
            googleFeedback=meta("");
            googleFeedback.setVisibility(View.GONE);
            googleFeedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            add(frame.content,googleFeedback,8);
        }
        add(frame.content,link(mode==0?"Chưa có tài khoản? Đăng ký":"Đã có tài khoản? Đăng nhập",Gravity.CENTER,
                ()->mode(mode==0?1:0)),registration?0:14);
        if(registration)add(frame.content,feedback,0);
        TextView version=meta(getString(R.string.sb_app_version,BuildConfig.VERSION_NAME));
        version.setGravity(Gravity.CENTER);
        version.setPadding(0,dp(8),0,dp(8));
        add(frame.footer,version,0);
        authSubmit=submit;
        authFeedback=feedback;
        feedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        showAuthFeedback(auth.current());
    }
    private void startGoogle(EditText email){
        SupabaseSessionViewModel.State session=host.authSession().current();
        if(googleRequest!=null||session.busy||session.stage!=SupabaseSessionViewModel.Stage.SIGNED_OUT)return;
        keyboardHide(email);
        CancellationSignal request=new CancellationSignal();
        googleRequest=request;
        showAuthFeedback(session);
        GoogleIdTokenRequest.launch(requireActivity(),request,new GoogleIdTokenRequest.Callback(){
            @Override public void onReadingCredential(){
                if(googleRequest==request)showAuthFeedback(host.authSession().current());
            }

            @Override public void onToken(GoogleIdTokenRequest.Result result){
                onGoogleIdTokenReceived(request,result);
            }

            @Override public void onFailure(int message,boolean neutral){
                finishGoogle(request,message,!neutral);
            }
        });
    }

    private void onGoogleIdTokenReceived(CancellationSignal request,GoogleIdTokenRequest.Result result){
        if(googleRequest!=request)return;
        googleRequest=null;
        googleFeedback.setVisibility(View.GONE);
        host.authSession().signInWithGoogleIdToken(result.idToken,result.rawNonce);
    }

    private void finishGoogle(CancellationSignal request,int message,boolean failure){
        if(googleRequest!=request)return;
        googleRequest=null;
        showAuthFeedback(host.authSession().current());
        authFeedback.setVisibility(View.GONE);
        showGoogleFeedback(message,failure);
    }

    private void showGoogleFeedback(int message,boolean failure){
        googleFeedback.setText(message);
        googleFeedback.setTextColor(color(failure?R.color.sb_error:R.color.sb_muted));
        googleFeedback.setVisibility(View.VISIBLE);
    }

    private void clearGoogleRequest(){
        CancellationSignal request=googleRequest;
        googleRequest=null;
        if(request!=null)request.cancel();
    }

    private boolean isRecovering(){
        return renderedStage==SupabaseSessionViewModel.Stage.RECOVERY_CODE
                || renderedStage==SupabaseSessionViewModel.Stage.RECOVERY_PASSWORD;
    }

    private void returnToLogin(){
        if(isRecovering())host.authSession().cancelPasswordReset();
        else mode(0);
    }

    private void recovery(SupabaseSessionViewModel auth){
        SupabaseSessionViewModel.State session=auth.current();
        boolean enterCode=session.stage==SupabaseSessionViewModel.Stage.RECOVERY_CODE;
        ComponentAuthHeaderBinding brand=ComponentAuthHeaderBinding.inflate(getLayoutInflater(),frame.above,false);
        brand.authTitle.setText(enterCode?R.string.sb_auth_recovery_code_title:R.string.sb_auth_recovery_password_title);
        brand.authSubtitle.setText(enterCode?getString(R.string.sb_auth_recovery_code_instruction,session.email)
                :getString(R.string.sb_auth_recovery_password_instruction));
        frame.above.addView(brand.getRoot());

        if(enterCode){
            EditText code=field(frame.content,getString(R.string.sb_auth_recovery_code_label),
                    getString(R.string.sb_auth_recovery_code_hint),"",InputType.TYPE_CLASS_NUMBER,1);
            code.setFilters(new InputFilter[]{new InputFilter.LengthFilter(10)});
            code.setSaveEnabled(false);
            sessionSubmit(R.string.sb_auth_recovery_verify,()->{
                if(auth.current().busy)return;
                String otp=value(code);
                if(!otp.matches("[0-9]{6,10}")){
                    code.setError(getString(R.string.sb_auth_recovery_code_format));
                    return;
                }
                keyboardHide(code);
                auth.verifyPasswordResetCode(otp);
            });
            authResend=button(getString(R.string.sb_auth_recovery_resend),false,()->{});
            cooldown.bind(authResend,memory,R.string.sb_auth_recovery_resend,session.email,
                    ()->auth.requestPasswordReset(session.email));
            add(frame.content,authResend,8);
        }else{
            newPasswordForm(auth,false);
        }
        showAuthFeedback(session);
    }

    private void newPasswordForm(SupabaseSessionViewModel auth, boolean setup){
        EditText next=password(setup ? R.string.sb_password_label : R.string.sb_auth_recovery_new_password);
        EditText again=password(R.string.sb_password_confirmation_label);
        sessionSubmit(setup ? R.string.sb_google_setup_save : R.string.sb_auth_recovery_save,()->{
            if(auth.current().busy)return;
            String newPassword=next.getText().toString();
            int error=PasswordValidator.error(newPassword);
            if(error!=0){
                next.setError(getString(error));
                return;
            }
            if(!newPassword.equals(again.getText().toString())){
                again.setError(getString(R.string.sb_auth_recovery_password_mismatch));
                return;
            }
            keyboardHide(again);
            if(setup) auth.setupGooglePassword(newPassword, () -> {
                if(isResumed() && next.isAttachedToWindow() && googleRequest == null)
                    reauthenticateForSetup(next, again);
            });
            else auth.completePasswordReset(newPassword);
        });
    }

    private void reauthenticateForSetup(EditText next, EditText again){
        SupabaseSessionViewModel auth = host.authSession();
        CancellationSignal request = new CancellationSignal();
        googleRequest = request;
        authSubmit.setEnabled(false);
        GoogleIdTokenRequest.launch(requireActivity(), request, new GoogleIdTokenRequest.Callback(){
            @Override public void onReadingCredential(){}
            @Override public void onToken(GoogleIdTokenRequest.Result result){
                if(googleRequest != request)return;
                googleRequest = null;
                showAuthFeedback(auth.current());
                String password = next.getText().toString();
                if(!password.equals(again.getText().toString())){
                    again.setError(getString(R.string.sb_auth_recovery_password_mismatch));
                    return;
                }
                auth.retryGooglePassword(password,result.idToken,result.rawNonce);
            }
            @Override public void onFailure(int message,boolean neutral){
                if(googleRequest != request)return;
                googleRequest = null;
                showAuthFeedback(auth.current());
                if(!neutral)authFeedback.setText(message);
            }
        });
    }

    private void sessionSubmit(int submitLabel,Runnable submit){
        authFeedback=meta("");
        authFeedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(frame.content,authFeedback,0);
        authSubmit=button(getString(submitLabel),true,submit);
        addAction(frame.content,authSubmit,12);
    }

    private void sessionActions(SupabaseSessionViewModel auth, int submitLabel, Runnable submit){
        sessionSubmit(submitLabel,submit);
        add(frame.content,button(getString(R.string.sb_auth_sign_out),false,()->{
            if(auth.current().busy)return;
            memory.clear();
            auth.signOut();
        }),8);
        showAuthFeedback(auth.current());
    }
    private void showAuthFeedback(SupabaseSessionViewModel.State session){
        boolean googleBusy=googleRequest!=null||host.authSession().googleSigningIn();
        boolean busy=session.busy||googleBusy;
        if(authSubmit!=null){
            actionLoading(authSubmit,session.busy&&!googleBusy);
            authSubmit.setEnabled(!busy&&(!registrationSubmit||!session.emailRequestCoolingDown));
            if(registrationSubmit)authSubmit.setText(session.emailRequestCoolingDown
                    ?R.string.sb_auth_register_wait:R.string.sb_auth_register);
        }
        if(authResend!=null)cooldown.update(authResend,session.busy);
        if(googleButton!=null){
            actionLoading(googleButton,googleBusy);
            googleButton.setEnabled(!busy);
            if(busy)googleFeedback.setVisibility(View.GONE);
        }
        if(authFeedback!=null){
            authFeedback.setVisibility(busy||session.message==0?View.GONE:View.VISIBLE);
            if(!busy&&session.message!=0)authFeedback.setText(session.message);
            authFeedback.setTextColor(color(session.failure?R.color.sb_error:R.color.sb_muted));
        }
    }
    private TextView link(String label,int gravity,Runnable action){
        TextView link=text(label,14,R.color.sb_ink,true);
        link.setGravity(gravity|Gravity.CENTER_VERTICAL);link.setMinHeight(dp(48));
        click(link,0,action);return link;
    }
    private EditText password(int title){
        ComponentPasswordBinding form=ComponentPasswordBinding.inflate(getLayoutInflater(),frame.content,false);
        form.passwordLabel.setText(title);
        if(title==R.string.sb_auth_recovery_new_password || ((registrationSubmit || renderedStage==SupabaseSessionViewModel.Stage.SETUP_PASSWORD) && title==R.string.sb_password_label)){
            form.passwordPolicy.setVisibility(View.VISIBLE);
        }
        if(title==R.string.sb_password_confirmation_label)form.passwordInput.setHint(R.string.sb_password_repeat);
        form.passwordInput.setTypeface(android.graphics.Typeface.DEFAULT);
        form.passwordInput.setSaveEnabled(false);
        EditText p=form.passwordInput;
        form.passwordVisibility.setOnClickListener(v->{
            boolean show=p.getTransformationMethod() instanceof PasswordTransformationMethod;
            int start=p.getSelectionStart(), end=p.getSelectionEnd();
            p.setTransformationMethod(show?HideReturnsTransformationMethod.getInstance():PasswordTransformationMethod.getInstance());
            form.passwordVisibility.setImageResource(show?R.drawable.sb_ic_eye_off:R.drawable.sb_ic_eye);
            form.passwordVisibility.setContentDescription(getString(show?R.string.sb_hide_password:R.string.sb_show_password));
            if(start>=0&&end>=0)p.setSelection(start,end);
        });
        add(frame.content,form.getRoot(),12);
        return p;
    }
    private void mode(int mode){
        if(googleRequest!=null||host.authSession().current().busy)return;
        memory.putInt("mode",mode);
        refresh();
    }
    @Override public void onDestroyView(){
        cooldown.cancel();
        backToLogin=null;
        observingSession=false;
        authFeedback=authSubmit=authResend=null;
        clearGoogleRequest();
        googleButton=googleFeedback=null;
        super.onDestroyView();
    }
}
