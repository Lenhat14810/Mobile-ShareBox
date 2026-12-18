package com.example.shareboxapp.ui;

import android.content.res.ColorStateList;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.content.res.AppCompatResources;
import com.example.shareboxapp.R;
import com.example.shareboxapp.data.Models.UserRating;
import java.text.NumberFormat;
import java.util.Locale;
import java.util.OptionalDouble;
import java.util.function.IntConsumer;

public final class RatingView {
    private static final String[] LABELS = {
            "Rất không hài lòng",
            "Không hài lòng",
            "Bình thường",
            "Hài lòng",
            "Tuyệt vời"
    };

    private RatingView(){}

    public static View create(Page page, OptionalDouble rating){
        String label = rating.isPresent()
                ? page.getString(R.string.sb_product_rating, format(rating.getAsDouble()))
                : page.getString(R.string.sb_product_rating_unavailable);
        return render(page, rating.orElse(0), label, label, false);
    }

    public static View product(Page page, double average, long count) {
        String score = String.format(Locale.ROOT, "%.2f", average);
        String label = page.getString(R.string.sb_review_product, score, count);
        return render(page, average, label, label, false);
    }

    public static View profile(Page page, UserRating rating){
        if(rating == null){
            String label = page.getString(R.string.sb_product_rating_unavailable);
            return render(page, 0, label, label, true);
        }
        String average = format(rating.average);
        String count = page.getResources().getQuantityString(R.plurals.sb_profile_rating_count, rating.count, rating.count);
        String label = page.getString(R.string.sb_profile_rating, average, count);
        String description = page.getString(R.string.sb_profile_rating_description, average, count);
        return render(page, rating.average, label, description, true);
    }

    /** Hiển thị hàng 5 sao tĩnh kèm điểm số (vd: 5/5 · Tuyệt vời). */
    public static View stars(Page page, int score){
        int clamped = Math.max(1, Math.min(5, score));
        LinearLayout row = page.row();
        int starSize = page.dp(22);
        for(int i = 0; i < 5; i++){
            ImageView star = new ImageView(page.requireContext());
            boolean filled = i < clamped;
            star.setImageResource(filled ? R.drawable.sb_ic_star_fill : R.drawable.sb_ic_star_outline);
            star.setImageTintList(ColorStateList.valueOf(page.color(filled ? R.color.sb_rating_gold : R.color.sb_muted)));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(starSize, starSize);
            if(i > 0) lp.setMarginStart(page.dp(3));
            row.addView(star, lp);
        }
        TextView caption = page.text(clamped + "/5 " + LABELS[clamped - 1], 13, R.color.sb_ink, true);
        caption.setPaddingRelative(page.dp(10), 0, 0, 0);
        page.weight(row, caption);
        return row;
    }

    /** Thanh chọn 1–5 sao tương tác trực tiếp bằng icon vector. */
    public static View interactive(Page page, int selected, IntConsumer onSelect){
        int current = Math.max(1, Math.min(5, selected));
        LinearLayout box = page.col();
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(page.dp(12), page.dp(10), page.dp(12), page.dp(10));
        box.setBackground(page.shape(page.color(R.color.sb_tint), 14));

        LinearLayout starsRow = page.row();
        starsRow.setGravity(Gravity.CENTER);
        int size = page.dp(38);
        for(int i = 1; i <= 5; i++){
            final int score = i;
            boolean active = i <= current;
            ImageView star = new ImageView(page.requireContext());
            star.setImageResource(active ? R.drawable.sb_ic_star_fill : R.drawable.sb_ic_star_outline);
            star.setImageTintList(ColorStateList.valueOf(page.color(active ? R.color.sb_rating_gold : R.color.sb_muted)));
            star.setPadding(page.dp(4), page.dp(4), page.dp(4), page.dp(4));
            star.setContentDescription(score + " sao");
            page.click(star, 0, page.dp(18), () -> onSelect.accept(score));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            if(i > 1) lp.setMarginStart(page.dp(6));
            starsRow.addView(star, lp);
        }
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-2, -2);
        box.addView(starsRow, rowLp);

        TextView label = page.text(current + " sao — " + LABELS[current - 1], 13, R.color.sb_accent, true);
        label.setGravity(Gravity.CENTER);
        page.add(box, label, 6);
        return box;
    }

    private static View render(Page page, double rating, String label, String description, boolean onGradient){
        LinearLayout score = page.row();
        int starSize = page.dp(22);
        for(int i = 0; i < 5; i++){
            Drawable filled = AppCompatResources.getDrawable(page.requireContext(), R.drawable.sb_ic_star_fill);
            Drawable outline = AppCompatResources.getDrawable(page.requireContext(), R.drawable.sb_ic_star_outline);
            if(onGradient){
                int tint = page.color(R.color.sb_rating_on_gradient);
                filled = filled.mutate();
                outline = outline.mutate();
                filled.setTint(tint);
                outline.setTint(page.color(R.color.sb_splash_subtitle));
            }
            if (!onGradient && rating <= i) outline.mutate().setTint(page.color(R.color.sb_muted));
            ClipDrawable fill = new ClipDrawable(filled, Gravity.START, ClipDrawable.HORIZONTAL);
            ImageView star = new ImageView(page.requireContext());
            star.setImageDrawable(new LayerDrawable(new Drawable[]{outline, fill}));
            star.setImageLevel((int) Math.round(Math.max(0, Math.min(1, rating - i)) * 10000));
            star.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            score.addView(star, new LinearLayout.LayoutParams(starSize, starSize));
        }

        TextView value = page.meta(label);
        if(onGradient) value.setTextColor(page.color(R.color.white));
        value.setPaddingRelative(page.dp(7), 0, 0, 0);
        value.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        page.weight(score, value);
        score.setContentDescription(description);
        score.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        return score;
    }

    private static String format(double rating){
        NumberFormat format = NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN"));
        format.setMinimumFractionDigits(1);
        format.setMaximumFractionDigits(2);
        return format.format(rating);
    }
}