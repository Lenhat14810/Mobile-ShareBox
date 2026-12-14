package com.example.shareboxapp.ui.account;

import android.text.InputType;
import android.text.method.PasswordTransformationMethod;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import com.example.shareboxapp.R;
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
            menu(p, R.drawable.sb_ic_info, "Về ShareBox", "Phiên bản 1.0.0", 0, false, this::about);
        });

        TextView signOutBtn = button("Đăng xuất tài khoản", false, this::logout);
        signOutBtn.setTextColor(color(R.color.sb_error));
        add(frame.content, signOutBtn, 16);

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
        String[] questions = {"Thuê hoặc mượn đồ", "Thanh toán và đặt cọc", "Bàn giao và hoàn trả"};
        String[] answers = {
                "Tìm sản phẩm, chat với chủ đồ và gửi yêu cầu khi đã thống nhất.",
                EXTERNAL_PAYMENT,
                "Hai bên cần xác nhận bàn giao và xác nhận trả đồ. Nếu không thống nhất, báo tranh chấp trong chi tiết giao dịch."
        };
        choose("Trung tâm trợ giúp", questions, i -> new AlertDialog.Builder(requireContext())
                .setTitle(questions[i])
                .setMessage(answers[i])
                .setPositiveButton("Đóng", null)
                .show());
    }

    private void changePassword(){
        LinearLayout v = dialogBody();
        EditText old = maskedPasswordField(v, "Mật khẩu hiện tại", "Tối thiểu 6 ký tự");
        EditText next = maskedPasswordField(v, "Mật khẩu mới", "Tối thiểu 6 ký tự");
        EditText again = maskedPasswordField(v, "Xác nhận mật khẩu", "Nhập lại mật khẩu mới");

        AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setTitle("Đổi mật khẩu")
                .setView(v)
                .setPositiveButton("Lưu", null)
                .setNegativeButton("Hủy", null)
                .create();
        dialog.setOnShowListener(unused -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(save -> {
            String current = old.getText().toString(), password = next.getText().toString();
            if(current.length() < 6){old.setError(getString(R.string.sb_auth_weak_password)); return;}
            if(password.length() < 6){next.setError(getString(R.string.sb_auth_weak_password)); return;}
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