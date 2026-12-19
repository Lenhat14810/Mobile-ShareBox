package com.example.shareboxapp.ui.account;

import android.content.res.ColorStateList;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.widget.TextViewCompat;
import com.example.shareboxapp.R;
import com.example.shareboxapp.BuildConfig;
import com.example.shareboxapp.ui.RatingView;
import java.util.function.Consumer;

public final class ProfileFragment extends AccountPage {
    public ProfileFragment(){super(R.layout.screen_profile);}

    @Override protected void reloadPage(Consumer<Boolean> done){
        host.authSession().refreshProfile(success -> {
            if(success && frame!=null) refresh();
            done.accept(success);
        });
    }

    @Override protected void render(){
        weight(tabHeader(), text(getString(R.string.sb_tab_profile_title), 20, R.color.sb_ink, true));
        // 1. Thẻ thông tin hồ sơ trên nền gradient
        LinearLayout summary = panel();
        summary.setBackgroundResource(R.drawable.sb_gradient);
        LinearLayout row = row();
        row.addView(profileAvatar(state.profile, 68));

        LinearLayout words = col();
        words.setPadding(dp(14), 0, 0, 0);
        TextView name = text(state.profile.name, 20, R.color.sb_paper, true);
        name.setTextColor(WHITE);
        add(words, name, 2);

        TextView email = text(state.profile.email, 12, R.color.sb_paper, false);
        email.setTextColor(0xe6ffffff);
        add(words, email, 3);

        if(state.profile.area != null && !state.profile.area.isEmpty()){
            TextView area = text("⌖  " + state.profile.area, 12, R.color.sb_paper, false);
            area.setTextColor(0xd9ffffff);
            add(words, area, 4);
        }
        weight(row, words);
        add(summary, row, 0);
        if(!state.profile.bio.isEmpty())add(summary,text(state.profile.bio,14,R.color.sb_paper,false),8);
        add(summary, RatingView.profile(this, state.profile.rating), 10);

        TextView edit = button("Chỉnh sửa hồ sơ", false, () -> open(R.id.edit_profile));
        edit.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.sb_ic_edit, 0, 0, 0);
        TextViewCompat.setCompoundDrawableTintList(edit, ColorStateList.valueOf(color(R.color.sb_ink)));
        add(summary, edit, 12);
        add(frame.content, summary, 5);

        // 2. Thanh thống kê nhanh 3 cột (Sản phẩm / Giao dịch / Yêu thích)
        long myItems = state.products.stream().filter(p -> p.own).count();
        long activeRentals = vm.liveRentals.values().stream()
                .filter(r -> "PENDING".equals(r.status) || "ACCEPTED".equals(r.status)
                        || "IN_PROGRESS".equals(r.status) || "OVERDUE".equals(r.status))
                .count();
        int favCount = state.favorites.size();

        LinearLayout statsRow = row();
        LinearLayout stat1 = statCard(Long.toString(myItems), "Tin đăng", () -> open(R.id.my_products));
        LinearLayout stat2 = statCard(Long.toString(activeRentals), "Đang giao dịch", () -> open(R.id.transactions));
        LinearLayout stat3 = statCard(Integer.toString(favCount), "Yêu thích", () -> open(R.id.wishlist));

        LinearLayout.LayoutParams s1 = new LinearLayout.LayoutParams(0, -2, 1);
        s1.setMarginEnd(dp(8));
        LinearLayout.LayoutParams s2 = new LinearLayout.LayoutParams(0, -2, 1);
        s2.setMarginEnd(dp(8));
        statsRow.addView(stat1, s1);
        statsRow.addView(stat2, s2);
        statsRow.addView(stat3, new LinearLayout.LayoutParams(0, -2, 1));
        add(frame.content, statsRow, 10);

        // 3. Nhóm menu Hoạt động chia sẻ
        if (state.profile.isAdmin) {
            add(frame.content,button(getString(R.string.sb_admin_center),true,
                    () -> open(R.id.admin_disputes)),14);
        }
        add(frame.content, meta("HOẠT ĐỘNG CHIA SẺ"), 14);
        LinearLayout activityMenu = panel();
        activityMenu.setPadding(dp(5), dp(2), dp(5), dp(2));
        int pendingCount = (int) vm.liveRentals.values().stream()
                .filter(rental -> "PENDING".equals(rental.status)).count();
        int unreadChats = state.chats.values().stream().mapToInt(c -> c.unread).sum();
        int unreadNotices = (int) state.notices.stream().filter(n -> !n.read).count();

        menu(activityMenu, R.drawable.sb_ic_package, "Sản phẩm của tôi", "", 0, () -> open(R.id.my_products));
        menu(activityMenu, R.drawable.sb_ic_exchange, getString(R.string.sb_rental_history), "", pendingCount, () -> open(R.id.transactions));
        menu(activityMenu, R.drawable.sb_ic_heart, "Yêu thích", "", 0, () -> open(R.id.wishlist));
        menu(activityMenu, R.drawable.sb_ic_chat, "Chat của tôi", "", unreadChats, () -> host.openTab(R.id.chats));
        menu(activityMenu, R.drawable.sb_ic_finance, getString(R.string.sb_cashflow), "", 0, false, () -> open(R.id.finance));
        add(frame.content, activityMenu, 6);

        // 4. Nhóm menu Hệ thống & Hỗ trợ
        add(frame.content, meta("HỆ THỐNG & HỖ TRỢ"), 14);
        LinearLayout systemMenu = panel();
        systemMenu.setPadding(dp(5), dp(2), dp(5), dp(2));
        menu(systemMenu, R.drawable.sb_ic_bell, "Thông báo", "", unreadNotices, () -> open(R.id.notifications));
        menu(systemMenu, R.drawable.sb_ic_settings, "Cài đặt", "", 0, () -> open(R.id.settings));
        menu(systemMenu, R.drawable.sb_ic_help, "Trợ giúp & hỗ trợ", "", 0, () -> open(R.id.settings, 1));
        menu(systemMenu, R.drawable.sb_ic_info, "Về ShareBox", "", 0, this::about);
        menu(systemMenu, R.drawable.sb_ic_logout, "Đăng xuất", "", 0, false, this::logout);
        add(frame.content, systemMenu, 6);

        TextView version = meta(getString(R.string.sb_app_version,BuildConfig.VERSION_NAME));
        version.setGravity(Gravity.CENTER);
        add(frame.content, version, 12);
    }

    private LinearLayout statCard(String number, String label, Runnable action){
        LinearLayout card = panel();
        card.setGravity(Gravity.CENTER);
        card.setPadding(dp(8), dp(12), dp(8), dp(12));
        TextView num = text(number, 18, R.color.sb_accent, true);
        num.setGravity(Gravity.CENTER);
        add(card, num, 0);
        TextView sub = text(label, 11, R.color.sb_muted, false);
        sub.setGravity(Gravity.CENTER);
        add(card, sub, 3);
        click(card, R.drawable.sb_card, action);
        return card;
    }
}
