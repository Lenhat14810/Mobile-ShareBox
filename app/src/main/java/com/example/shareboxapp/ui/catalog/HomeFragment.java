package com.example.shareboxapp.ui.catalog;

import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.view.ViewCompat;
import com.example.shareboxapp.R;
import com.example.shareboxapp.ui.VoiceInputController;
import com.example.shareboxapp.databinding.ComponentHomeHeroBinding;
import com.example.shareboxapp.ui.Page;
import com.example.shareboxapp.ui.components.FloatingAiBotHelper;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import static com.example.shareboxapp.data.Models.*;
import static com.example.shareboxapp.ui.catalog.CatalogSearch.available;

public final class HomeFragment extends Page {
    private FloatingAiBotHelper aiBot;

    private final VoiceInputController voice = new VoiceInputController(this);

    public HomeFragment(){super(R.layout.screen_home);}

    @Override public void onStart(){
        super.onStart();
        vm.refreshCatalog();
    }

    @Override protected void reloadPage(Consumer<Boolean> done){vm.refreshHome(done);}

    @Override protected void render(){
        if(aiBot != null) aiBot.detach();
        homeHeader();

        LinearLayout suggestions = col(), results = col();
        final EditText[] searchInput = {null};
        final boolean[] submitting = {false};
        final Consumer<String> submit = query -> {
            if(searchInput[0] != null && !value(searchInput[0]).equals(query)){
                submitting[0] = true;
                searchInput[0].setText(query);
                submitting[0] = false;
                searchInput[0].setSelection(query.length());
            }
            memory.putString("query", query);
            memory.putString("committed", query);
            suggestions.removeAllViews();
            showResults(results, query);
            keyboardHide(frame.content);
        };
        LinearLayout bar = searchBar(frame.content, getString(R.string.sb_product_search_hint), memory.getString("query", ""), query -> {
            memory.putString("query", query);
            if(query.isEmpty()){memory.remove("committed"); results.removeAllViews();}
            if (!submitting[0]) suggest(suggestions, query, submit);
        }, submit);
        voice.attachSearch(bar, vm, submit);
        searchInput[0] = (EditText) bar.getChildAt(1);
        bar.getChildAt(1).setOnFocusChangeListener((v, focus) -> {if(focus) suggest(suggestions, memory.getString("query", ""), submit);});
        frame.content.setFocusableInTouchMode(true);
        frame.content.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        frame.content.requestFocus();
        add(frame.content, suggestions, 0);
        add(frame.content, results, 0);
        showResults(results, memory.getString("committed", ""));
        hero();

        List<Product> products = available(state, "");
        featured("Sản phẩm nổi bật", products.stream().filter(Product::hot).collect(Collectors.toList()));
        featured("Sản phẩm mới đăng", products.stream().filter(p -> !p.hot() && p.recent())
                .sorted(Comparator.comparing((Product p) -> p.posted).reversed()).collect(Collectors.toList()));
        featured("Khám phá thêm", products.stream().filter(p -> !p.hot() && !p.recent()).collect(Collectors.toList()));

        if(host.showsHomeAiShortcut()){
            if(aiBot == null) aiBot = new FloatingAiBotHelper(requireContext(), this, memory, () -> open(R.id.ai_chat));
            aiBot.attach(frame.getRoot());
        }
    }

    @Override public void onDestroyView(){
        if(aiBot != null){
            aiBot.detach();
            aiBot = null;
        }
        super.onDestroyView();
    }

    private void homeHeader(){
        LinearLayout header = frame.header;
        int touchTarget = getResources().getDimensionPixelSize(R.dimen.sb_touch_target);
        header.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        header.setMinimumHeight(0);
        header.setPaddingRelative(dp(8), dp(4), dp(8), dp(4));
        header.setBackgroundResource(R.drawable.sb_home_header);
        header.setElevation(0);
        header.setVisibility(View.VISIBLE);

        View avatar = avatar(initials(state.profile.name));
        if(state.profile.photo != null){
            ImageView photo = image(Art.CAMERA, state.profile.photo, false);
            photo.setPadding(0, 0, 0, 0);
            photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
            avatar = photo;
        }
        click(avatar, 0, () -> host.openTab(R.id.profile));
        avatar.setContentDescription(getString(R.string.sb_open_profile, state.profile.name));
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(color(R.color.sb_tint));
        avatar.setBackground(new RippleDrawable(ColorStateList.valueOf(0x24265de6), circle, null));
        avatar.setClipToOutline(true);
        header.addView(avatar, new LinearLayout.LayoutParams(touchTarget, touchTarget));

        String[] parts = state.profile.name.trim().split("\\s+");
        String name = parts.length > 1 ? parts[parts.length - 2] + " " + parts[parts.length - 1] : parts[0];
        TextView username = text(name, 18, R.color.sb_ink, true);
        username.setSingleLine(true);
        username.setEllipsize(TextUtils.TruncateAt.END);
        username.setTranslationY(dp(5));
        String financeLabel = getString(R.string.sb_home_finance);
        TextView finance = textAction(getString(R.string.sb_home_finance_link, financeLabel), () -> open(R.id.finance));
        finance.setTextSize(12);
        var cardIcon = AppCompatResources.getDrawable(requireContext(), R.drawable.sb_ic_finance);
        if(cardIcon != null){
            int side = Math.round(finance.getTextSize());
            cardIcon.setBounds(0, 0, side, side);
            cardIcon.setTint(finance.getCurrentTextColor());
            finance.setCompoundDrawablesRelative(cardIcon, null, null, null);
            finance.setCompoundDrawablePadding(dp(4));
        }
        finance.setContentDescription(financeLabel);
        finance.setGravity(Gravity.CENTER);
        finance.setMinHeight(dp(30));
        finance.setPaddingRelative(dp(2), 0, dp(2), 0);
        LinearLayout identity = col();
        add(identity, username, 0);
        FrameLayout financeSlot = new FrameLayout(requireContext());
        financeSlot.setMinimumHeight(getResources().getDimensionPixelSize(R.dimen.sb_home_finance_height));
        financeSlot.addView(finance, new FrameLayout.LayoutParams(-2, -2, Gravity.START | Gravity.CENTER_VERTICAL));
        add(identity, financeSlot, 0);
        LinearLayout.LayoutParams identitySize = new LinearLayout.LayoutParams(0, -2, 1);
        identitySize.setMarginStart(dp(8));
        identitySize.setMarginEnd(dp(8));
        header.addView(identity, identitySize);

        header.addView(headerIcon(state.dark ? R.drawable.sb_ic_sun : R.drawable.sb_ic_moon,
                state.dark ? "Chế độ sáng" : "Chế độ tối", () -> host.dark(!state.dark)));
        FrameLayout notification = new FrameLayout(requireContext());
        notification.addView(headerIcon(R.drawable.sb_ic_bell, "Thông báo", () -> open(R.id.notifications)),
                new LinearLayout.LayoutParams(touchTarget, touchTarget));
        long unread = state.notices.stream().filter(n -> !n.read).count();
        if(unread > 0){
            TextView badge = text(Long.toString(unread), 12, R.color.sb_paper, true);
            badge.setBackground(shape(color(R.color.sb_error), 20));
            badge.setPadding(dp(5), dp(2), dp(5), dp(2));
            notification.addView(badge, new LinearLayout.LayoutParams(-2, -2, Gravity.END | Gravity.TOP));
        }
        header.addView(notification, new LinearLayout.LayoutParams(touchTarget + dp(4), touchTarget));
    }

    private ImageButton headerIcon(int drawable, String label, Runnable action){
        ImageButton button = icon(drawable, label, false, action);
        button.setPadding(dp(9), dp(9), dp(9), dp(9));
        return button;
    }

    private void hero(){
        ComponentHomeHeroBinding hero = ComponentHomeHeroBinding.inflate(getLayoutInflater(), frame.content, false);
        ViewCompat.setAccessibilityHeading(hero.heroTitle, true);
        add(hero.heroWords, button(getString(R.string.sb_home_hero_action), false, () -> host.openTab(R.id.explore)), 12);
        add(frame.content, hero.getRoot(), 14);
    }

    private void featured(String title, List<Product> data){
        if(data.isEmpty()) return;
        LinearLayout bar = row();
        TextView heading = this.title(title);
        ViewCompat.setAccessibilityHeading(heading, true);
        weight(bar, heading);
        bar.addView(textAction("Xem tất cả", () -> host.openTab(R.id.explore)));
        add(frame.content, bar, 12);
        embedded(frame.content, data.subList(0, Math.min(4, data.size())), 2, p -> productCard(p, true, false, () -> {}));
    }

    private void suggest(LinearLayout group, String query, Consumer<String> search){
        group.removeAllViews();
        LinearLayout card = panel();
        add(card, title(query.trim().isEmpty() ? "Tìm kiếm phổ biến" : "Gợi ý sản phẩm"), 0);
        List<String> terms = query.trim().isEmpty() ? Arrays.asList("Máy ảnh", "Laptop", "Loa", "Máy khoan", "Xe đạp", "Giáo trình") :
                available(state, query).stream().map(p -> p.name).limit(5).collect(Collectors.toList());
        if(terms.isEmpty()) add(card, meta("Chưa có gợi ý khớp"), 8);
        for(String term : terms){
            TextView result = button(term, false, () -> search.accept(term));
            int start = search(term).indexOf(search(query));
            if(!query.isEmpty() && start >= 0 && start + query.length() <= term.length()){
                SpannableString bold = new SpannableString(term);
                bold.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), start, start + query.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                result.setText(bold);
            }
            add(card, result, 3);
        }
        if(!query.trim().isEmpty()) add(card, button("Tìm “" + query + "”", true, () -> search.accept(query)), 6);
        add(group, card, 6);
    }

    private void showResults(LinearLayout group, String query){
        group.removeAllViews();
        if(query.trim().isEmpty()) return;
        List<Product> results = available(state, query);
        add(group, title(results.size() + " sản phẩm cho “" + query + "”"), 12);
        if(results.isEmpty()) empty(group, "⌕", "Không tìm thấy sản phẩm", "Thử từ khóa khác hoặc xem tất cả sản phẩm.", "Xem tất cả", () -> host.openTab(R.id.explore));
        else embedded(group, results, 2, p -> productCard(p, true, false, () -> {}));
    }
}