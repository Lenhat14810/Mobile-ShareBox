package com.example.shareboxapp.ui.account;

import android.text.InputType;
import android.text.method.PasswordTransformationMethod;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import com.example.shareboxapp.R;
import com.example.shareboxapp.BuildConfig;
import com.example.shareboxapp.ui.components.ShareBoxSheet;
import com.example.shareboxapp.ui.auth.PasswordValidator;
import com.example.shareboxapp.ui.SupabaseSessionViewModel;
import static com.example.shareboxapp.data.Models.*;

public final class SettingsFragment extends AccountPage {
    public SettingsFragment(){super(R.layout.screen_settings);}

    @Override protected void render(){
        header();
        section("GIAO DIỆN & TRỢ LÝ", p -> {
            switchRow(p, "Chế độ tối",
                    state.dark ? "Đang bật giao diện tối dịu mắt" : "Đang dùng giao diện sáng tiêu chuẩn",
                    state.dark, host::dark);
            switchRow(p, getString(R.string.sb_ai_home_setting),
                    getString(R.string.sb_ai_home_description),
                    host.showsHomeAiShortcut(), host::setHomeAiShortcut);
        });
        section("TÀI KHOẢN & BẢO MẬT", p -> {
            menu(p, R.drawable.sb_ic_profile, "Thông tin tài khoản", state.profile.name, 0, () -> open(R.id.edit_profile));
            menu(p, R.drawable.sb_ic_lock, "Đổi mật khẩu", "Cập nhật mật khẩu đăng nhập", 0, this::changePassword);
            menu(p, R.drawable.sb_ic_pin, "Khu vực mặc định", state.profile.area, 0, false, () -> open(R.id.edit_profile));
        });
        section("HỖ TRỢ & THÔNG TIN", p -> {
            menu(p, R.drawable.sb_ic_help, "Trung tâm trợ giúp", "Hướng dẫn thuê, cọc và bàn giao", 0, this::help);
            menu(p, R.drawable.sb_ic_info, "Về ShareBox", getString(R.string.sb_app_version,BuildConfig.VERSION_NAME), 0, false, this::about);
        });

        TextView signOutBtn = button("Đăng xuất tài khoản", false, this::logout);
        signOutBtn.setTextColor(color(R.color.sb_error));
        add(frame.content, signOutBtn, 16);
        SupabaseSessionViewModel session = host.authSession();
        TextView delete = button(getString(R.string.sb_account_delete), false, () -> {
            SupabaseSessionViewModel.State current = session.current();
            if (current.busy || current.account == null) return;
            confirm(getString(R.string.sb_account_delete), getString(R.string.sb_account_delete_confirm, current.email),
                    getString(R.string.sb_account_delete), () -> session.deleteAccount(current.account.id, message -> {
                        if (isAdded() && frame != null) shortNote(getString(message));
                    }));
        });
        delete.setTextColor(color(R.color.sb_error));
        add(frame.content, delete, 8);

        if(itemId() != 0 && !memory.getBoolean("opened")){
            memory.putBoolean("opened", true);
            frame.content.post(() -> {
                if(frame != null){
                    if(itemId() == 1) help();
                    else about();
                }
            });
        }
    }

    private void section(String title, java.util.function.Consumer<LinearLayout> content){
        add(frame.content, meta(title), 14);
        LinearLayout section = panel();
        section.setPadding(dp(6), dp(3), dp(6), dp(3));
        content.accept(section);
        add(frame.content, section, 6);
    }

    private void switchRow(LinearLayout card, String name, String description, boolean enabled,
                           java.util.function.Consumer<Boolean> change){
        LinearLayout line = row();
        line.setPadding(dp(9), dp(6), dp(9), dp(6));
        line.setMinimumHeight(dp(56));
        LinearLayout text = col();
        add(text, body(name), 0);
        if(!description.isEmpty()) add(text, meta(description), 3);
        weight(line, text);
        androidx.appcompat.widget.SwitchCompat toggle = new androidx.appcompat.widget.SwitchCompat(requireContext());
        toggle.setContentDescription(name);
        toggle.setChecked(enabled);
        toggle.setMinHeight(dp(48));
        toggle.setOnCheckedChangeListener((button, on) -> change.accept(on));
        line.addView(toggle);
        add(card, line, 0);
    }

    private LinearLayout dialogBody(){
        LinearLayout v = col();
        v.setPadding(dp(16), 0, dp(16), dp(12));
        return v;
    }

    private void help(){
        ShareBoxSheet sheet = new ShareBoxSheet(this, R.string.sb_help_title);
        showTopics(sheet);
        sheet.show();
    }

    private void showTopics(ShareBoxSheet sheet){
        sheet.clearPage(getString(R.string.sb_help_title));
        LinearLayout content = sheet.body();
        LinearLayout header = row();
        weight(header, text(getString(R.string.sb_help_title), 21, R.color.sb_ink, true));
        header.addView(icon(R.drawable.sb_ic_close, getString(R.string.sb_filter_close), false, sheet::dismiss));
        add(content, header, 0);
        topic(sheet, R.drawable.sb_ic_search, R.string.sb_help_rent, R.string.sb_help_rent_preview, R.string.sb_help_rent_detail);
        topic(sheet, R.drawable.sb_ic_finance, R.string.sb_help_pay, R.string.sb_help_pay_preview, R.string.sb_help_pay_detail);
        topic(sheet, R.drawable.sb_ic_package, R.string.sb_help_return, R.string.sb_help_return_preview, R.string.sb_help_return_detail);
    }

    private void topic(ShareBoxSheet sheet, int symbol, int label, int preview, int detail){
        LinearLayout card = col();
        card.setBackgroundResource(R.drawable.sb_card);
        card.setPadding(dp(4), dp(9), dp(4), dp(9));
        menu(card, symbol, getString(label), getString(preview), 0, false, () -> {
            sheet.clearPage(getString(label));
            LinearLayout header = row();
            header.addView(icon(R.drawable.sb_ic_back, getString(R.string.sb_detail_back), false, () -> showTopics(sheet)));
            weight(header, title(getString(label)));
            add(sheet.body(), header, 0);
            String answer = getString(detail);
            if(label == R.string.sb_help_pay) answer = EXTERNAL_PAYMENT + "\n\n" + answer;
            TextView article = text(answer, 15, R.color.sb_ink, false);
            article.setLineSpacing(dp(5), 1);
            article.setPadding(dp(14), dp(14), dp(14), dp(14));
            article.setBackground(shape(color(R.color.sb_canvas), 16));
            add(sheet.body(), article, 12);
            add(sheet.body(), button(getString(R.string.sb_filter_close), true, sheet::dismiss), 18);
        });
        add(sheet.body(), card, 12);
    }

    private void changePassword(){
        LinearLayout v = dialogBody();
        EditText old = maskedPasswordField(v, getString(R.string.sb_password_current), getString(R.string.sb_password_hint));
        EditText next = maskedPasswordField(v, getString(R.string.sb_auth_recovery_new_password), getString(R.string.sb_password_hint));
        add(v, meta(getString(R.string.sb_auth_weak_password)), 6);
        EditText again = maskedPasswordField(v, getString(R.string.sb_password_confirmation_label), getString(R.string.sb_password_repeat));

        AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setTitle("Đổi mật khẩu")
                .setView(v)
                .setPositiveButton("Lưu", null)
                .setNegativeButton("Hủy", null)
                .create();
        dialog.setOnShowListener(unused -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(save -> {
            String current = old.getText().toString(), password = next.getText().toString();
            if(current.isEmpty()){old.setError(getString(R.string.sb_password_required)); return;}
            int policyError = PasswordValidator.error(password);
            if(policyError != 0){next.setError(getString(policyError)); return;}
            if(password.equals(current)){next.setError(getString(R.string.sb_auth_recovery_same_password)); return;}
            if(!password.equals(again.getText().toString())){again.setError("Mật khẩu xác nhận không khớp"); return;}
            save.setEnabled(false);
            host.authSession().changePassword(current, password, (ignored, error) -> {
                if(!dialog.isShowing() || !isAdded() || frame == null) return;
                save.setEnabled(true);
                if(error == null){
                    dialog.dismiss();
                    shortNote(getString(R.string.sb_auth_password_changed));
                }else{
                    old.setError(getString(SupabaseSessionViewModel.errorMessage(error)));
                }
            });
        }));
        dialog.show();
    }

    private EditText maskedPasswordField(LinearLayout parent, String label, String hint){
        int inputType = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD;
        EditText input = field(parent, label, hint, "", inputType, 1);
        input.setTransformationMethod(PasswordTransformationMethod.getInstance());
        input.setSaveEnabled(false);
        return input;
    }
}
