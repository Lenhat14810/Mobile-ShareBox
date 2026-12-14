package com.example.shareboxapp.ui.components;

import android.content.Context;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import androidx.core.view.ViewCompat;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.Observer;
import com.example.shareboxapp.R;
import com.example.shareboxapp.data.Models.Product;
import com.example.shareboxapp.data.Models.State;
import com.example.shareboxapp.databinding.CardProductBinding;
import com.example.shareboxapp.ui.ShareBoxViewModel;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import static com.example.shareboxapp.data.Models.money;

public final class ProductCardRenderer {
    private final Context ctx;
    private final LayoutInflater inflater;
    private final PageWidgets widgets;
    private final ShareBoxViewModel vm;
    private final LifecycleOwner owner;

    public ProductCardRenderer(Context ctx, LayoutInflater inflater, PageWidgets widgets,
                               ShareBoxViewModel vm, LifecycleOwner owner) {
        this.ctx = ctx;
        this.inflater = inflater;
        this.widgets = widgets;
        this.vm = vm;
        this.owner = owner;
    }

    public View render(Product p, boolean grid, boolean wish, Runnable repaint, Bundle pictures,
                       Consumer<Product> onChat, IntConsumer onOpenProduct) {
        CardProductBinding b = CardProductBinding.inflate(inflater);
        b.getRoot().setClipToOutline(true);
        if (!grid) {
            b.getRoot().setOrientation(LinearLayout.HORIZONTAL);
            b.artFrame.setLayoutParams(new LinearLayout.LayoutParams(widgets.dp(120), widgets.dp(136)));
            LinearLayout.LayoutParams capLp = new LinearLayout.LayoutParams(0, -2, 1);
            b.caption.setLayoutParams(capLp);
            b.caption.setPadding(widgets.dp(12), widgets.dp(10), widgets.dp(12), widgets.dp(10));
            b.name.setMinLines(1);
            b.name.setMaxLines(2);
        }
        b.artFrame.setBackgroundColor(PageImageLoader.artBg(p.art));
        if (pictures == null || PageImageLoader.pictureCount(p) == 1) {
            PageImageLoader.load(b.image, PageImageLoader.cover(p), PageImageLoader.artId(p.art));
        } else {
            bindCardPictures(b, p, pictures);
        }
        b.hot.setVisibility(p.hot() ? View.VISIBLE : View.GONE);
        b.newTag.setVisibility(p.recent() ? View.VISIBLE : View.GONE);
        b.name.setText(p.name);
        b.price.setText(p.price());
        b.price.setTextColor(widgets.color(p.rate == 0 ? R.color.sb_success : R.color.sb_accent));
        b.deposit.setText(p.deposit > 0
                ? ctx.getString(R.string.sb_product_deposit, money(p.deposit))
                : ctx.getString(R.string.sb_product_no_deposit));
        b.location.setText(ctx.getString(R.string.sb_card_region,p.location));
        b.quantity.setText(ctx.getString(R.string.sb_product_quantity, p.quantity));

        bindFavorite(b.favorite, p, wish ? repaint : null);
        b.chatAction.setVisibility(wish ? View.VISIBLE : View.GONE);
        widgets.click(b.chatAction, 0, widgets.dp(14), () -> onChat.accept(p));
        widgets.click(b.getRoot(), R.drawable.sb_card, widgets.dp(14), () -> onOpenProduct.accept(p.id));
        return b.getRoot();
    }

    public void bindFavorite(ImageButton view, Product product, Runnable repaint) {
        Observer<State> show = updated -> {
            boolean selected = updated.favorites.contains(product.id);
            view.setImageResource(selected ? R.drawable.sb_ic_heart_filled : R.drawable.sb_ic_heart);
            view.setImageTintList(ColorStateList.valueOf(selected ? widgets.color(R.color.sb_favorite_selected) : widgets.color(R.color.sb_ink)));
            view.setSelected(selected);
            view.setContentDescription(ctx.getString(
                    selected ? R.string.sb_remove_product_favorite : R.string.sb_add_product_favorite,
                    product.name));
        };
        show.onChanged(vm.state);
        view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) { vm.changes().observe(owner, show); }
            @Override public void onViewDetachedFromWindow(View v) { vm.changes().removeObserver(show); }
        });
        if (view.isAttachedToWindow()) vm.changes().observe(owner, show);
        widgets.click(view, R.drawable.sb_card, widgets.dp(14), () -> {
            vm.favorite(product.id);
            if (repaint != null) repaint.run();
        });
    }

    private void bindCardPictures(CardProductBinding card, Product product, Bundle pictures) {
        String key = Integer.toString(product.id);
        int count = PageImageLoader.pictureCount(product);
        card.imagePrevious.setVisibility(View.VISIBLE);
        card.imageNext.setVisibility(View.VISIBLE);
        card.imagePrevious.setContentDescription(ctx.getString(R.string.sb_previous_product_image, product.name));
        card.imageNext.setContentDescription(ctx.getString(R.string.sb_next_product_image, product.name));
        showCardPicture(card, product, Math.floorMod(pictures.getInt(key), count), count);
        card.imagePrevious.setOnClickListener(v -> advanceCardPicture(card, product, pictures, key, count, -1));
        card.imageNext.setOnClickListener(v -> advanceCardPicture(card, product, pictures, key, count, 1));
    }

    private void advanceCardPicture(CardProductBinding card, Product product, Bundle pictures,
                                    String key, int count, int step) {
        int index = Math.floorMod(pictures.getInt(key) + step, count);
        pictures.putInt(key, index);
        showCardPicture(card, product, index, count);
    }

    private void showCardPicture(CardProductBinding card, Product product, int index, int count) {
        String source = product.images.isEmpty() ? null : product.images.get(index);
        PageImageLoader.load(card.image, source, PageImageLoader.artId(product.art));
        String position = ctx.getString(R.string.sb_product_image_position, index + 1, count);
        ViewCompat.setStateDescription(card.imagePrevious, position);
        ViewCompat.setStateDescription(card.imageNext, position);
    }
}