package com.example.shareboxapp.ui.catalog;

import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.example.shareboxapp.R;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.ProductFeedback;
import com.example.shareboxapp.ui.Page;
import com.example.shareboxapp.ui.messaging.RentalDateSheet;
import com.example.shareboxapp.ui.components.PageImageLoader;
import com.example.shareboxapp.ui.RatingView;
import java.util.OptionalDouble;
import static com.example.shareboxapp.data.Models.*;

public final class ProductDetailFragment extends Page {
    public ProductDetailFragment(){super(R.layout.screen_product);}

    @Override protected void render(){
        Product p = product();
        if(p == null || p.status == Status.REMOVED){missing(getString(R.string.sb_detail_missing)); return;}

        gallery(p);
        LinearLayout box = frame.content;

        // Hàng nhãn trạng thái (HOT / NEW)
        LinearLayout badgeRow = row();
        if(p.hot()){
            ImageView hot = new ImageView(requireContext());
            hot.setImageResource(R.drawable.hot_art);
            hot.setContentDescription(getString(R.string.sb_product_featured));
            LinearLayout.LayoutParams hotLp = new LinearLayout.LayoutParams(dp(44), dp(38));
            hotLp.setMarginEnd(dp(6));
            badgeRow.addView(hot, hotLp);
        }
        if(p.recent()){
            TextView newTag = tag(getString(R.string.sb_product_new), R.color.sb_accent);
            LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(-2, -2);
            tagLp.setMarginEnd(dp(6));
            badgeRow.addView(newTag, tagLp);
        }
        if (badgeRow.getChildCount() > 0) add(box, badgeRow, 2);

        // Tên sản phẩm & Đánh giá sao
        add(box, text(p.name, 22, R.color.sb_ink, true), 8);
        LinearLayout score = col();
        add(box, score, 6);

        // Thẻ Giá thuê & Tiền cọc đặt cạnh nhau
        LinearLayout pricingRow = row();
        LinearLayout rateCard = priceMetricCard(getString(R.string.sb_detail_rate), p.price(),
                p.rate == 0 ? R.color.sb_success : R.color.sb_accent,
                p.rate == 0 ? getString(R.string.sb_detail_free) : getString(R.string.sb_detail_daily));
        LinearLayout depositCard = priceMetricCard(getString(R.string.sb_detail_deposit),
                p.deposit == 0 ? getString(R.string.sb_detail_zero) : money(p.deposit),
                R.color.sb_ink,
                p.deposit == 0 ? getString(R.string.sb_detail_no_deposit) : getString(R.string.sb_detail_refunded));

        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(0, -1, 1);
        leftLp.setMarginEnd(dp(8));
        pricingRow.addView(rateCard, leftLp);
        pricingRow.addView(depositCard, new LinearLayout.LayoutParams(0, -1, 1));
        add(box, pricingRow, 12);

        // Lưới 2x2 thông số nhanh (Khu vực, Danh mục, Tình trạng, Số lượng)
        LinearLayout specsCard = panel();
        add(specsCard, text(getString(R.string.sb_detail_specs), 15, R.color.sb_ink, true), 0);

        LinearLayout row1 = row();
        LinearLayout locCell = specCell(getString(R.string.sb_detail_region), p.location);
        LinearLayout catCell = specCell(getString(R.string.sb_detail_category), p.category);
        LinearLayout.LayoutParams c1 = new LinearLayout.LayoutParams(0, -2, 1);
        c1.setMarginEnd(dp(8));
        row1.addView(locCell, c1);
        row1.addView(catCell, new LinearLayout.LayoutParams(0, -2, 1));
        add(specsCard, row1, 10);

        LinearLayout row2 = row();
        LinearLayout condCell = specCell(getString(R.string.sb_detail_condition), p.condition);
        LinearLayout qtyCell = specCell(getString(R.string.sb_detail_availability), getString(R.string.sb_detail_stock_count,p.quantity));
        LinearLayout.LayoutParams c2 = new LinearLayout.LayoutParams(0, -2, 1);
        c2.setMarginEnd(dp(8));
        row2.addView(condCell, c2);
        row2.addView(qtyCell, new LinearLayout.LayoutParams(0, -2, 1));
        add(specsCard, row2, 8);
        add(box, specsCard, 10);
        LinearLayout calendar = panel();
        add(calendar, title(getString(R.string.sb_bookings)), 0);
        calendarSpinner = skeleton(calendar, 160);
        TextView dates = body("");
        dates.setVisibility(View.GONE);
        add(calendar, dates, 6);
        add(box, calendar, 10);
        if (calendarProduct != p.id) {
            calendarProduct = p.id;
            datesAttempted = false;
            ranges = null;
        }
        calendarText = dates;
        if (datesAttempted && !loadingDates) showRanges();
        else if (!loadingDates) loadDates(p.id);

        // Thẻ Mô tả sản phẩm
        LinearLayout descCard = panel();
        add(descCard, text(getString(R.string.sb_detail_description), 15, R.color.sb_ink, true), 0);
        TextView descBody = body(p.description.isEmpty() ? getString(R.string.sb_detail_no_description) : p.description);
        descBody.setLineSpacing(dp(2), 1.05f);
        add(descCard, descBody, 6);
        add(box, descCard, 10);

        // Thẻ Chủ sản phẩm
        LinearLayout ownerCard = panel();
        add(ownerCard, text(getString(R.string.sb_detail_owner), 13, R.color.sb_muted, true), 0);
        LinearLayout ownerRow = row();
        TextView ownerAvatar = avatar(initialsOf(p.owner));
        ownerAvatar.setBackground(shape(color(R.color.sb_inbox_avatar_surface), 100));
        ownerAvatar.setTextColor(color(R.color.sb_inbox_avatar_ink));
        LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams(dp(42), dp(42));
        avLp.setMarginEnd(dp(12));
        ownerRow.addView(ownerAvatar, avLp);

        LinearLayout ownerInfo = col();
        add(ownerInfo, text(p.owner, 15, R.color.sb_ink, true), 0);
        add(ownerInfo, meta(getString(R.string.sb_detail_negotiate)), 2);
        weight(ownerRow, ownerInfo);
        add(ownerCard, ownerRow, 8);
        add(box, ownerCard, 10);
        LinearLayout reviews = panel();
        add(box, reviews, 10);
        showReviews(p.id, score, reviews);

        // Thanh hành động đáy màn hình gọn gàng
        if(p.own){
            footer(getString(R.string.sb_detail_edit_product), true, () -> open(R.id.create_product, p.id));
        }else{
            frame.footer.setPadding(dp(16), dp(3), dp(16), dp(8));
            chatButton = button(getString(R.string.sb_chat_product_owner), true, () -> openChat(p));
            add(frame.footer, chatButton, 5);
            rentButton = button(getString(R.string.sb_detail_request), false, () -> requestRental(p));
            addAction(frame.footer, rentButton, 5);
            updateRentalActions();
        }
    }

    private TextView rentButton, chatButton;
    private boolean pickingDates, submittingRent;

    private void updateRentalActions() {
        if (rentButton == null) return;
        boolean busy = pickingDates || submittingRent;
        actionLoading(rentButton, busy);
        chatButton.setEnabled(!busy);
    }

    private void requestRental(Product product) {
        if (pickingDates || submittingRent || !isResumed()) return;
        pickingDates = true;
        updateRentalActions();
        // Join an in-flight calendar read, otherwise fetch fresh availability for selection.
        if (!loadingDates) loadDates(product.id);
    }

    private void showRentalPicker(int productId) {
        pickingDates = false;
        updateRentalActions();
        View origin = getView();
        if (origin == null || !isResumed() || getParentFragmentManager().isStateSaved()) return;
        if (ranges == null) {
            shortNote(getString(R.string.sb_dates_error));
            return;
        }
        new RentalDateSheet(this, ranges, (start, end) -> {
            if (getView() != origin || !isResumed() || submittingRent) return;
            submittingRent = true;
            updateRentalActions();
            vm.requestProductRent(productId, start, end, error -> {
                if (getView() != origin) return;
                submittingRent = false;
                updateRentalActions();
                if (!isResumed()) return;
                shortNote(getString(error == 0 ? R.string.sb_detail_rent_sent : error));
                if (error == R.string.sb_chat_rent_unavailable && !loadingDates) loadDates(productId);
            });
        }).show();
    }

    private View skeleton(LinearLayout parent, int width) {
        View line = new View(requireContext());
        line.setBackground(shape(color(R.color.sb_stroke), 6));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(width), dp(12));
        params.topMargin = dp(8);
        parent.addView(line, params);
        return line;
    }

    private void showReviews(int id, LinearLayout score, LinearLayout reviews) {
        score.removeAllViews();
        reviews.removeAllViews();
        skeleton(score, 112);
        add(reviews, title(getString(R.string.sb_reviews_title)), 0);
        LinearLayout content = frame.content;
        View placeholder = skeleton(reviews, 180);
        vm.productFeedback(id, result -> {
            reviews.removeView(placeholder);
            if (frame == null || frame.content != content || reviews.getParent() == null) return;
            score.removeAllViews();
            if (result == null) {
                add(score, textAction(getString(R.string.sb_review_error), () -> showReviews(id, score, reviews)), 0);
                return;
            }
            if (result.reviews.isEmpty()) {
                if (result.ownerRating != null) {
                    add(score, RatingView.create(this, OptionalDouble.of(result.ownerRating.average)), 0);
                    add(score, meta(getString(R.string.sb_review_owner, result.ownerRating.count)), 2);
                }
                add(reviews, meta(getString(R.string.sb_review_empty)), 8);
                return;
            }
            add(score, RatingView.product(this, result.averageScore, result.totalCount), 0);
            if (result.totalCount > ProductFeedback.RECENT_LIMIT) {
                add(reviews, meta(getString(R.string.sb_review_recent_caption, result.totalCount)), 4);
            }
            for (var review : result.reviews) {
                String author = review.name.isEmpty() ? getString(R.string.sb_review_member) : review.name;
                LinearLayout identity = row();
                android.view.View avatar = portrait(initials(author), review.avatarUrl, 40);
                avatar.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
                identity.addView(avatar);
                LinearLayout words = col();
                words.setPaddingRelative(dp(10), 0, 0, 0);
                add(words, text(author, 15, R.color.sb_ink, true), 0);
                add(words, meta(review.time), 2);
                weight(identity, words);
                add(reviews, identity, 14);
                add(reviews, RatingView.stars(this, review.stars), 4);
                if (!review.comment.isEmpty()) add(reviews, body(review.comment), 6);
            }
        });
    }

    private int calendarProduct;
    private TextView calendarText;
    private View calendarSpinner;
    private boolean loadingDates, datesAttempted;
    private long datesAt;
    private java.util.List<BookedRange> ranges;

    @Override public void onStart() {
        super.onStart();
        if (calendarText != null && !loadingDates && android.os.SystemClock.elapsedRealtime() - datesAt >= 30_000) loadDates(calendarProduct);
    }

    @Override public void onDestroyView() {
        rentButton = chatButton = null;
        pickingDates = submittingRent = false;
        calendarText = null;
        calendarSpinner = null;
        super.onDestroyView();
    }

    private void loadDates(int product) {
        datesAttempted = loadingDates = true;
        datesAt = android.os.SystemClock.elapsedRealtime();
        calendarText.setVisibility(View.GONE);
        calendarSpinner.setVisibility(View.VISIBLE);
        calendarText.setClickable(false);
        vm.bookedRanges(product, result -> {
            loadingDates = false;
            if (product != calendarProduct) return;
            ranges = result;
            if (calendarText == null) return;
            showRanges();
            if (pickingDates) showRentalPicker(product);
        });
    }

    private void showRanges() {
        calendarSpinner.setVisibility(View.GONE);
        calendarText.setVisibility(View.VISIBLE);
        if (ranges == null) {
            calendarText.setText(R.string.sb_live_retry);
            calendarText.setMinHeight(dp(48));
            calendarText.setOnClickListener(v -> loadDates(calendarProduct));
            return;
        }
        calendarText.setClickable(false);
        StringBuilder label = new StringBuilder(getString(ranges.isEmpty() ? R.string.sb_dates_free : R.string.sb_dates_busy));
        java.time.format.DateTimeFormatter fmt = java.time.format.DateTimeFormatter.ofPattern("dd/MM/uuuu");
        for (BookedRange range : ranges) {
            label.append('\n').append(getString(R.string.sb_dates_range,fmt.format(range.start),fmt.format(range.end)));
        }
        calendarText.setText(label);
    }

    private LinearLayout priceMetricCard(String label, String value, int valueTone, String sub){
        LinearLayout card = panel();
        card.setPadding(dp(12), dp(10), dp(12), dp(10));
        add(card, meta(label), 0);
        add(card, text(value, 18, valueTone, true), 3);
        add(card, text(sub, 11, R.color.sb_muted, false), 3);
        return card;
    }

    private LinearLayout specCell(String label, String value){
        LinearLayout cell = col();
        cell.setBackground(shape(color(R.color.sb_tint), 12));
        cell.setPadding(dp(10), dp(8), dp(10), dp(8));
        add(cell, text(label, 11, R.color.sb_muted, false), 0);
        add(cell, text(value, 13, R.color.sb_ink, true), 2);
        return cell;
    }

    private String initialsOf(String name){
        if(name == null || name.trim().isEmpty()) return "SB";
        String[] parts = name.trim().split("\\s+");
        if(parts.length == 1) return parts[0].substring(0, Math.min(2, parts[0].length())).toUpperCase(java.util.Locale.ROOT);
        return ("" + parts[0].charAt(0) + parts[parts.length - 1].charAt(0)).toUpperCase(java.util.Locale.ROOT);
    }

    private GradientDrawable overlayCircle(){
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color(R.color.sb_gallery_overlay));
        bg.setCornerRadius(dp(100));
        bg.setStroke(dp(1), color(R.color.sb_gallery_border));
        return bg;
    }

    private void gallery(Product p){
        FrameLayout frameImage = new FrameLayout(requireContext());

        int count = pictureCount(p);
        int initial = getArguments() == null ? 0 : getArguments().getInt("picture");
        int shown = Math.floorMod(memory.getInt("picture", initial), count);
        ImageView art = new ImageView(requireContext());
        PageImageLoader.loadProduct(art, p.images.isEmpty() ? null : p.images.get(shown), p.art);
        FrameLayout.LayoutParams picture = new FrameLayout.LayoutParams(-1, -1);
        art.setContentDescription(p.name);
        frameImage.addView(art, picture);

        // Nút Quay lại nổi rõ trên mọi nền ảnh
        View shade = new View(requireContext());
        int surface = color(R.color.sb_gallery_overlay);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{surface, surface, android.graphics.Color.TRANSPARENT}));
        frameImage.addView(shade, new FrameLayout.LayoutParams(-1, dp(96), Gravity.TOP));
        ImageButton backBtn = backArrow();
        backBtn.setImageTintList(android.content.res.ColorStateList.valueOf(color(R.color.sb_gallery_arrow)));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP | Gravity.START);
        lp.setMargins(dp(14), dp(12), 0, 0);
        frameImage.addView(backBtn, lp);

        // Nút Yêu thích nổi rõ góc trên phải
        ImageButton heart = icon(R.drawable.sb_ic_heart, getString(R.string.sb_detail_favorite), () -> {});
        heart.setBackground(overlayCircle());
        bindFavorite(heart, p, null);
        FrameLayout.LayoutParams right = new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP | Gravity.END);
        right.setMargins(0, dp(12), dp(14), 0);
        frameImage.addView(heart, right);

        if(count > 1){
            TextView prevBtn = textAction(getString(R.string.sb_detail_prev), () -> changeImage(shown - 1, count));
            prevBtn.setBackground(overlayCircle());
            prevBtn.setTextSize(20);
            prevBtn.setContentDescription(getString(R.string.sb_previous_product_image,p.name));
            FrameLayout.LayoutParams left = new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.START | Gravity.CENTER_VERTICAL);
            left.leftMargin = dp(12);
            frameImage.addView(prevBtn, left);

            TextView nextBtn = textAction(getString(R.string.sb_detail_next), () -> changeImage(shown + 1, count));
            nextBtn.setBackground(overlayCircle());
            nextBtn.setTextSize(20);
            nextBtn.setContentDescription(getString(R.string.sb_next_product_image,p.name));
            FrameLayout.LayoutParams next = new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.END | Gravity.CENTER_VERTICAL);
            next.rightMargin = dp(12);
            frameImage.addView(nextBtn, next);

            // Pill đếm số thứ tự ảnh góc dưới phải
            TextView counter = text(getString(R.string.sb_photo_counter,shown+1,count), 11, R.color.sb_ink, true);
            counter.setBackground(overlayCircle());
            counter.setPadding(dp(10), dp(4), dp(10), dp(4));
            FrameLayout.LayoutParams counterLp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
            counterLp.setMargins(0, 0, dp(14), dp(12));
            frameImage.addView(counter, counterLp);
        }

        frame.above.addView(frameImage, new LinearLayout.LayoutParams(-1,
                dp(Math.min(300, getResources().getConfiguration().screenHeightDp / 3))));
    }

    private void changeImage(int image, int count){
        memory.putInt("picture", Math.floorMod(image, count));
        refresh();
    }
}
