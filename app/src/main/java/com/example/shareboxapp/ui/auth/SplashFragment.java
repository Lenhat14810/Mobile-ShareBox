package com.example.shareboxapp.ui.auth;

import android.widget.*;
import com.example.shareboxapp.R;
import com.example.shareboxapp.ui.Page;

public final class SplashFragment extends Page {
    public SplashFragment(){super(R.layout.screen_splash);}
    @Override protected void render(){
        ProgressBar bar=requireView().findViewById(R.id.splash_progress);
        TextView hint=requireView().findViewById(R.id.splash_hint);
        bar.setIndeterminate(true);
        int message=host.authSession().current().message;
        hint.setText(message==0?R.string.sb_auth_checking:message);
    }
}
