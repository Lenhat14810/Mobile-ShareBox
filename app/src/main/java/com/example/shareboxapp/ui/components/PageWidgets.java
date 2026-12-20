package com.example.shareboxapp.ui.components;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.AppCompatEditText;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.example.shareboxapp.R;
import com.example.shareboxapp.databinding.ComponentFieldBinding;
import com.example.shareboxapp.databinding.ComponentGradientBannerBinding;
import com.example.shareboxapp.databinding.ComponentPanelBinding;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

public final class PageWidgets {
    public static final int WHITE = 0xffffffff;
    private final Context ctx;
    private final LayoutInflater inflater;

    public PageWidgets(Context ctx, LayoutInflater inflater) {
        this.ctx = ctx;
        this.inflater = inflater;
    }

    public int dp(float n) { return Math.round(n * ctx.getResources().getDisplayMetrics().density); }
    public int color(int res) { return ContextCompat.getColor(ctx, res); }

    public LinearLayout col() {
        LinearLayout l = new LinearLayout(ctx);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public LinearLayout row() {
        LinearLayout l = new LinearLayout(ctx);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public void add(LinearLayout l, View v, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
            l.getOrientation() == LinearLayout.VERTICAL ? -1 : -2, -2);
        params.topMargin = dp(top);
        l.addView(v, params);
    }

    public void weight(LinearLayout row, View view) {
        row.addView(view, new LinearLayout.LayoutParams(0, -2, 1));
    }

    public TextView text(CharSequence s, float size, int tone, boolean bold) {
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color(tone));
        t.setIncludeFontPadding(false);
        t.setLineSpacing(dp(2), 1f);
        if (bold) t.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        return t;
    }

    public GradientDrawable shape(int color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        return g;
    }

    public void click(View target, int background, float cornerRadius, Runnable action) {
        GradientDrawable mask = shape(WHITE, 0);
        mask.setCornerRadius(cornerRadius);
        target.setBackground(new RippleDrawable(
            ColorStateList.valueOf(0x24265de6),
            background == 0 ? null : ContextCompat.getDrawable(ctx, background),
            mask));
        target.setClickable(true);
        target.setFocusable(true);
        target.setOnClickListener(v -> action.run());
    }

    public TextView button(String s, boolean primary, Runnable run) {
        TextView t = text(s, 14, primary ? R.color.sb_paper : R.color.sb_ink, true);
        if (primary) t.setTextColor(WHITE);
        t.setMinHeight(dp(48));
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(13), dp(8), dp(13), dp(8));
        click(t, primary ? R.drawable.sb_blue : R.drawable.sb_card, dp(14), run);
        return t;
    }

    public ImageButton icon(int asset, String label, boolean framed, Runnable run) {
        ImageButton b = new ImageButton(ctx);
        b.setImageResource(asset);
        b.setImageTintList(ColorStateList.valueOf(color(R.color.sb_ink)));
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        b.setPadding(dp(12), dp(12), dp(12), dp(12));
        b.setScaleType(ImageView.ScaleType.FIT_CENTER);
        b.setContentDescription(label);
        click(b, framed ? R.drawable.sb_card : 0, dp(14), run);
        return b;
    }

    public LinearLayout panel() {
        LinearLayout p = ComponentPanelBinding.inflate(inflater).getRoot();
        p.setElevation(dp(2));
        return p;
    }

    public void banner(LinearLayout p, String heading, String title, String subtitle) {
        ComponentGradientBannerBinding card = ComponentGradientBannerBinding.inflate(inflater, p, false);
        card.kicker.setText(heading);
        card.headline.setText(title);
        card.subtitle.setText(subtitle);
        card.subtitle.setVisibility(subtitle.isEmpty() ? View.GONE : View.VISIBLE);
        add(p, card.getRoot(), 6);
    }

    public TextView chip(String label, boolean selected, Runnable choice) {
        TextView chip = button(label, selected, choice);
        chip.setTextSize(13);
        chip.setBackground(new RippleDrawable(
            ColorStateList.valueOf(0x20265de6),
            shape(color(selected ? R.color.sb_blue : R.color.sb_paper), 28),
            shape(WHITE, 28)));
        return chip;
    }

    public HorizontalScrollView chipScroll(String[] options, int current, Consumer<Integer> choose) {
        HorizontalScrollView scroll = new HorizontalScrollView(ctx);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row = row();
        for (int i = 0; i < options.length; i++) {
            final int n = i;
            TextView t = chip(options[i], i == current, () -> choose.accept(n));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.setMarginEnd(dp(8));
            row.addView(t, lp);
        }
        scroll.addView(row);
        return scroll;
    }

    public AppCompatEditText field(LinearLayout p, String title, String hint, String value, int type, int lines) {
        ComponentFieldBinding field = ComponentFieldBinding.inflate(inflater, p, false);
        field.fieldTitle.setText(title);
        field.fieldTitle.setVisibility(title.isEmpty() ? View.GONE : View.VISIBLE);
        field.fieldInput.setInputType(type);
        field.fieldInput.setSingleLine(lines == 1);
        field.fieldInput.setMinLines(lines);
        if (lines > 1) field.fieldInput.setGravity(Gravity.TOP);
        field.fieldInput.setHint(hint);
        field.fieldInput.setText(value);
        add(p, field.getRoot(), 12);
        return field.fieldInput;
    }

    public LinearLayout searchBar(LinearLayout parent, String hint, String initial,
                                  Consumer<String> change, Consumer<String> enter) {
        LinearLayout box = row();
        box.setBackgroundResource(R.drawable.sb_card);
        AppCompatEditText input = new AppCompatEditText(ctx);
        input.setSingleLine(true);
        input.setTextSize(14);
        input.setMinHeight(dp(50));
        input.setMinWidth(0);
        input.setPaddingRelative(dp(2), dp(8), dp(2), dp(8));
        input.setBackgroundColor(0x00000000);
        input.setHint(hint);
        input.setTextColor(color(R.color.sb_ink));
        input.setHintTextColor(color(R.color.sb_input_hint));
        input.setText(initial);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);

        ImageButton lens = icon(R.drawable.sb_ic_search, "Tìm kiếm", true, () -> {});
        click(lens, 0, dp(14), () -> {
            String val = input.getText() == null ? "" : input.getText().toString().trim();
            if (enter != null) enter.accept(val);
            else if (input.requestFocus()) {
                InputMethodManager manager = ctx.getSystemService(InputMethodManager.class);
                if (manager != null) manager.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
            }
        });
        box.addView(lens);
        weight(box, input);

        ImageButton clear = icon(R.drawable.sb_ic_close, "Xóa tìm kiếm", true, () -> {});
        click(clear, 0, dp(14), () -> input.setText(""));
        clear.setVisibility(initial.isEmpty() ? View.INVISIBLE : View.VISIBLE);
        box.addView(clear);

        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                String v = s.toString();
                clear.setVisibility(v.isEmpty() ? View.INVISIBLE : View.VISIBLE);
                change.accept(v);
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        input.setOnEditorActionListener((v, action, event) -> {
            if (action == EditorInfo.IME_ACTION_SEARCH) {
                String val = input.getText() == null ? "" : input.getText().toString().trim();
                if (enter != null) enter.accept(val);
                InputMethodManager manager = (InputMethodManager) ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
                if (manager != null) manager.hideSoftInputFromWindow(input.getWindowToken(), 0);
                return true;
            }
            return false;
        });
        add(parent, box, 4);
        return box;
    }

    public void empty(LinearLayout p, String glyph, String title, String message, String action, Runnable run) {
        LinearLayout group = col();
        group.setGravity(Gravity.CENTER);
        group.setPadding(dp(12), dp(36), dp(12), dp(20));
        TextView icon = text(glyph, 28, R.color.sb_accent, true);
        icon.setGravity(Gravity.CENTER);
        icon.setBackground(shape(color(R.color.sb_tint), 100));
        group.addView(icon, new LinearLayout.LayoutParams(dp(76), dp(76)));
        TextView h = text(title, 18, R.color.sb_ink, true);
        h.setGravity(Gravity.CENTER);
        add(group, h, 14);
        TextView desc = text(message, 12, R.color.sb_muted, false);
        desc.setGravity(Gravity.CENTER);
        add(group, desc, 8);
        if (run != null) add(group, button(action, true, run), 13);
        add(p, group, 8);
    }

    public void confirm(String title, String detail, String action, Runnable run) {
        new AlertDialog.Builder(ctx).setTitle(title).setMessage(detail)
            .setNegativeButton("Hủy", null)
            .setPositiveButton(action, (dialog, n) -> run.run()).show();
    }

    public void choose(String title, String[] options, Consumer<Integer> action) {
        new AlertDialog.Builder(ctx).setTitle(title)
            .setItems(options, (d, n) -> action.accept(n))
            .setNegativeButton("Đóng", null).show();
    }

    public <T> void list(RecyclerView list, List<T> data, int columns, Function<T, View> factory) {
        list.setLayoutManager(new GridLayoutManager(ctx, columns));
        list.setAdapter(new Rows<>(data, factory, dp(5)));
    }

    public static final class Rows<T> extends RecyclerView.Adapter<Rows.Holder> {
        final List<T> data;
        final Function<T, View> factory;
        final int margin;

        public Rows(List<T> data, Function<T, View> factory, int margin) {
            this.data = new ArrayList<>(data);
            this.factory = factory;
            this.margin = margin;
        }

        @NonNull @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            FrameLayout container = new FrameLayout(parent.getContext());
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(-1, -2);
            lp.setMargins(margin, margin, margin, margin);
            container.setLayoutParams(lp);
            return new Holder(container);
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int pos) {
            holder.container.removeAllViews();
            holder.container.addView(factory.apply(data.get(pos)), new FrameLayout.LayoutParams(-1, -2));
        }

        @Override
        public int getItemCount() { return data.size(); }

        static final class Holder extends RecyclerView.ViewHolder {
            final FrameLayout container;
            Holder(FrameLayout container) { super(container); this.container = container; }
        }
    }
}
