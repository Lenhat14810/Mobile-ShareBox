package com.example.shareboxapp.ui;

import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatEditText;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.CircularProgressDrawable;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import com.example.shareboxapp.MainActivity;
import com.example.shareboxapp.R;
import com.example.shareboxapp.databinding.ScreenFrameBinding;
import com.example.shareboxapp.ui.components.PageImageLoader;
import com.example.shareboxapp.ui.components.PageWidgets;
import com.example.shareboxapp.ui.components.ProductCardRenderer;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import static com.example.shareboxapp.data.Models.*;

public abstract class Page extends Fragment {
    protected ScreenFrameBinding frame;
    protected MainActivity host;
    protected ShareBoxViewModel vm;
    protected State state;
    protected final Bundle memory = new Bundle();
    protected static final int WHITE = 0xffffffff;
    protected static final int PINK = 0xffea5578;

    private PageWidgets widgets;
    private ProductCardRenderer cardRenderer;
    private java.util.List<?> lastCatalogState;
    private final int layout;

    protected Page(int layout) { super(layout); this.layout = layout; }

    @Override
    public final void onViewCreated(@NonNull View view, @Nullable Bundle saved) {
        super.onViewCreated(view, saved);
        frame = ScreenFrameBinding.bind(view.findViewById(R.id.screen_frame));
        host = (MainActivity) requireActivity();
        vm = host.model;
        state = vm.state;
        widgets = new PageWidgets(requireContext(), getLayoutInflater());
        cardRenderer = new ProductCardRenderer(requireContext(), getLayoutInflater(), widgets, vm, getViewLifecycleOwner());

        if (saved != null && saved.getBundle("inputs") != null) memory.putAll(saved.getBundle("inputs"));
        render();
        if (view instanceof SwipeRefreshLayout) configurePullToRefresh((SwipeRefreshLayout) view);
        if (cloudScreen()) {
            lastCatalogState = null;
            vm.cloudChanges().observe(getViewLifecycleOwner(), revision -> {
                if (layout == R.layout.screen_home || layout == R.layout.screen_explore
                        || layout == R.layout.screen_product) {
                    boolean home = layout == R.layout.screen_home;
                    java.util.List<?> key = java.util.Arrays.asList(vm.catalogRevision(), vm.initialCatalogLoading(),
                            home ? vm.state.profile.name : null, home ? vm.state.profile.photo : null,
                            home ? vm.state.notices.stream().filter(n -> !n.read).count() : 0, vm.state.dark);
                    if (key.equals(lastCatalogState)) return;
                    lastCatalogState = key;
                }
                refresh();
            });
            vm.cloudFeedback().observe(getViewLifecycleOwner(), message -> {
                if (message != null) { shortNote(getString(message)); vm.clearFeedback(); }
            });
        }
    }

    private void configurePullToRefresh(SwipeRefreshLayout swipe) {
        ScreenFrameBinding screen = frame;
        swipe.setColorSchemeColors(color(R.color.sb_accent));
        swipe.setProgressBackgroundColorSchemeColor(android.graphics.Color.TRANSPARENT);
        // SwipeRefreshLayout elevates its indicator independently of the background color.
        for (int i = 0; i < swipe.getChildCount(); i++) {
            View child = swipe.getChildAt(i);
            if (child instanceof ImageView && ((ImageView) child).getDrawable() instanceof CircularProgressDrawable) {
                child.setElevation(0f);
                child.setOutlineProvider(null);
            }
        }
        swipe.setOnChildScrollUpCallback((layout, child) -> {
            View scroller = screen.items.getVisibility() == View.VISIBLE ? screen.items : screen.scroll;
            return scroller.canScrollVertically(-1);
        });
        Runnable refresh = () -> {
            swipe.setRefreshing(true);
            reloadPage(success -> {
                if (frame != screen) return;
                swipe.setRefreshing(false);
                if (!success) shortNote(getString(R.string.sb_refresh_failed));
            });
        };
        swipe.setOnRefreshListener(refresh::run);
        for (View scroller : new View[]{screen.scroll, screen.items}) {
            ViewCompat.addAccessibilityAction(scroller, getString(R.string.sb_refresh), (v, args) -> {
                if (!swipe.isRefreshing()) refresh.run();
                return true;
            });
        }
    }

    protected void reloadPage(Consumer<Boolean> done) { done.accept(false); }

    private boolean cloudScreen() {
        return layout == R.layout.screen_home || layout == R.layout.screen_explore || layout == R.layout.screen_product
            || layout == R.layout.screen_wishlist || layout == R.layout.screen_my_products
            || layout == R.layout.screen_notifications || layout == R.layout.screen_finance || layout == R.layout.screen_profile
            || layout == R.layout.screen_chat || layout == R.layout.screen_chats || layout == R.layout.screen_transactions
            || layout == R.layout.screen_tx_detail || layout == R.layout.screen_payment;
    }

    protected abstract void render();

    protected View spinner(ViewGroup parent) {
        return getLayoutInflater().inflate(R.layout.component_loading, parent, false);
    }

    protected View inlineLoading(LinearLayout parent, int top) {
        View progress = spinner(parent);
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) progress.getLayoutParams();
        params.topMargin = dp(top);
        parent.addView(progress, params);
        return progress;
    }

    protected View loadingRow() {
        FrameLayout slot = new FrameLayout(requireContext());
        int gap = getResources().getDimensionPixelSize(R.dimen.sb_spinner_gap);
        slot.setPadding(0, gap, 0, gap);
        slot.addView(spinner(slot));
        return slot;
    }

    protected void pageLoading(boolean active) {
        frame.pageProgress.setVisibility(active ? View.VISIBLE : View.GONE);
    }

    // Reserve the measured button space so showing progress never shifts the form.
    protected void addAction(LinearLayout parent, TextView button, int top) {
        FrameLayout slot = new FrameLayout(requireContext());
        slot.addView(button, new FrameLayout.LayoutParams(-1, -2));
        View progress = spinner(slot);
        progress.setVisibility(View.GONE);
        slot.addView(progress);
        add(parent, slot, top);
    }

    protected void actionLoading(TextView button, boolean active) {
        FrameLayout slot = (FrameLayout) button.getParent();
        button.setEnabled(!active);
        button.setVisibility(active ? View.INVISIBLE : View.VISIBLE);
        slot.getChildAt(1).setVisibility(active ? View.VISIBLE : View.GONE);
    }

    private void retryLoad(int message, Runnable retry) {
        if (message != 0) add(frame.above, button(getString(message), false, retry), 8);
    }

    protected void refresh() {
        if (frame == null) return;
        state = vm.state;
        int top = frame.scroll.getScrollY();
        pageLoading(false);
        frame.header.removeAllViews(); frame.header.setVisibility(View.GONE);
        frame.above.removeAllViews(); frame.content.removeAllViews(); frame.footer.removeAllViews();
        frame.scroll.setVisibility(View.VISIBLE); frame.items.setVisibility(View.GONE); frame.items.setAdapter(null);
        render();
        if (cloudScreen()) {
            boolean catalogTab = layout == R.layout.screen_home || layout == R.layout.screen_explore;
            if (catalogTab && vm.initialCatalogLoading()) {
                frame.scroll.setVisibility(View.INVISIBLE);
                frame.items.setVisibility(View.GONE);
                pageLoading(true);
            }
            else if (catalogTab || layout == R.layout.screen_product || layout == R.layout.screen_my_products
                    || layout == R.layout.screen_wishlist) retryLoad(vm.catalogError(), vm::refreshCatalog);
            else if (layout == R.layout.screen_notifications) retryLoad(vm.noticeError(), vm::retryNotifications);
            else if (layout == R.layout.screen_transactions || layout == R.layout.screen_tx_detail
                    || layout == R.layout.screen_payment || layout == R.layout.screen_profile)
                retryLoad(vm.rentalListError(), vm::refreshRentals);
        }
        frame.scroll.post(() -> { if (frame != null) frame.scroll.scrollTo(0, top); });
    }

    @Override public void onSaveInstanceState(@NonNull Bundle out) { out.putBundle("inputs", memory); super.onSaveInstanceState(out); }
    @Override public void onDestroyView() { frame = null; widgets = null; cardRenderer = null; super.onDestroyView(); }

    protected int dp(float n) { return widgets.dp(n); }
    protected int color(int res) { return widgets.color(res); }
    protected Bundle args() { return getArguments() == null ? Bundle.EMPTY : getArguments(); }
    protected int itemId() { return args().getInt("id", 0); }
    protected Product product() { return state.product(itemId()); }
    protected void open(int route) { host.open(route, null); }
    protected void open(int route, int id) { Bundle b = new Bundle(); b.putInt("id", id); host.open(route, b); }

    protected void openChat(Product p) {
        if (p.own) { shortNote(getString(R.string.sb_chat_own_listing)); return; }
        View origin = getView();
        vm.startLiveChat(p.id, id -> { if (origin != null && getView() == origin) open(R.id.chat, id); });
    }

    protected void back() { if (!host.back()) host.openTab(R.id.home); }
    protected String screenTitle() {
        TextView title = requireView().findViewById(R.id.title_config);
        return title == null ? "" : title.getText().toString();
    }
    // MainActivity consumes the status bar inset once for every tab.
    protected LinearLayout tabHeader() {
        LinearLayout bar = frame.header;
        int vertical = getResources().getDimensionPixelSize(R.dimen.sb_tab_header_vertical);
        bar.setLayoutParams(new LinearLayout.LayoutParams(-1,
                getResources().getDimensionPixelSize(R.dimen.sb_tab_header_height)));
        bar.setMinimumHeight(0);
        bar.setPaddingRelative(dp(12), vertical, dp(12), vertical);
        bar.setBackgroundResource(R.drawable.sb_home_header);
        bar.setElevation(0);
        bar.setVisibility(View.VISIBLE);
        return bar;
    }

    protected ImageButton backArrow() {
        ImageButton arrow = icon(R.drawable.sb_ic_back, getString(R.string.sb_detail_back), false, this::back);
        android.util.TypedValue ripple = new android.util.TypedValue();
        requireContext().getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true);
        arrow.setBackgroundResource(ripple.resourceId);
        return arrow;
    }

    protected void header() { header(screenTitle()); }
    protected TextView header(String title) {
        LinearLayout row = frame.header;
        row.setVisibility(View.VISIBLE);
        row.addView(backArrow());
        TextView label = text(title, 20, R.color.sb_ink, true);
        LinearLayout.LayoutParams width = new LinearLayout.LayoutParams(0, -2, 1);
        width.leftMargin = dp(8);
        row.addView(label, width);
        return label;
    }

    protected LinearLayout col() { return widgets.col(); }
    protected LinearLayout row() { return widgets.row(); }
    protected void add(LinearLayout l, View v, int top) { widgets.add(l, v, top); }
    protected void weight(LinearLayout row, View view) { widgets.weight(row, view); }
    protected TextView text(CharSequence s, float size, int tone, boolean bold) { return widgets.text(s, size, tone, bold); }
    protected TextView title(String s) { return text(s, 18, R.color.sb_ink, true); }
    protected TextView body(String s) { return text(s, 14, R.color.sb_ink, false); }
    protected TextView meta(String s) { return text(s, 12, R.color.sb_muted, false); }
    protected TextView tag(String s, int tone) {
        TextView t = text(s, 12, tone, true);
        t.setPadding(dp(9), dp(5), dp(9), dp(5));
        t.setBackgroundResource(R.drawable.sb_tint);
        return t;
    }
    protected TextView button(String s, boolean primary, Runnable run) { return widgets.button(s, primary, run); }
    protected TextView textAction(String label, Runnable action) {
        TextView link = text(label, 14, R.color.sb_accent, true);
        link.setGravity(Gravity.CENTER);
        link.setMinHeight(dp(48));
        click(link, 0, action);
        link.setPaddingRelative(dp(8), 0, dp(8), 0);
        return link;
    }
    protected ImageButton icon(int asset, String label, Runnable run) { return icon(asset, label, true, run); }
    protected ImageButton icon(int asset, String label, boolean framed, Runnable run) { return widgets.icon(asset, label, framed, run); }
    protected void click(View target, int background, Runnable action) { click(target, background, dp(14), action); }
    protected void click(View target, int background, float cornerRadius, Runnable action) { widgets.click(target, background, cornerRadius, action); }
    protected GradientDrawable shape(int color, int radius) { return widgets.shape(color, radius); }
    protected LinearLayout panel() { return widgets.panel(); }
    protected void details(LinearLayout p, String label, String value) {
        LinearLayout line = row();
        TextView name = meta(label);
        weight(line, name);
        TextView amount = text(value, 14, R.color.sb_ink, true);
        amount.setGravity(Gravity.END);
        line.addView(amount);
        add(p, line, 8);
    }
    protected void space(LinearLayout p, int height) { p.addView(new View(requireContext()), new LinearLayout.LayoutParams(1, dp(height))); }
    protected void note(LinearLayout p, String message, int tone) {
        TextView t = text(message, 13, tone, false);
        t.setBackgroundResource(R.drawable.sb_tint);
        t.setPadding(dp(12), dp(10), dp(12), dp(10));
        add(p, t, 10);
    }
    protected void footer(String s, boolean primary, Runnable click) {
        frame.footer.setPadding(dp(16), dp(3), dp(16), dp(8));
        add(frame.footer, button(s, primary, click), 5);
    }
    protected void banner(LinearLayout p, String heading, String title, String subtitle) { widgets.banner(p, heading, title, subtitle); }
    protected void chips(LinearLayout parent, String[] options, int current, Consumer<Integer> choose) {
        HorizontalScrollView scroll = widgets.chipScroll(options, current, choose);
        add(parent, scroll, 8);
        LinearLayout row = (LinearLayout) scroll.getChildAt(0);
        if (current > 2) scroll.post(() -> { if (current < row.getChildCount()) scroll.smoothScrollTo(row.getChildAt(current).getLeft(), 0); });
    }
    protected void statusFilters(LinearLayout parent, String[] options, int current, Consumer<Integer> choose) {
        statusFilters(parent, options, current, choose, false);
    }
    protected void statusFilters(LinearLayout parent, String[] options, int current, Consumer<Integer> choose,
                                 boolean compact) {
        HorizontalScrollView scroll = widgets.chipScroll(options, current, choose);
        LinearLayout row = (LinearLayout) scroll.getChildAt(0);
        if (compact) {
            int edge = getResources().getDimensionPixelSize(R.dimen.sb_filter_edge);
            int pad = getResources().getDimensionPixelSize(R.dimen.sb_filter_horizontal);
            int inset = getResources().getDimensionPixelSize(R.dimen.sb_filter_vertical_inset);
            scroll.setPaddingRelative(edge, 0, edge, 0);
            scroll.setClipToPadding(false);
            for (int i = 0; i < row.getChildCount(); i++) {
                TextView pill = (TextView) row.getChildAt(i);
                pill.setBackground(new android.graphics.drawable.InsetDrawable(pill.getBackground(), 0, inset, 0, inset));
                pill.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, getResources().getDimension(R.dimen.sb_filter_text));
                pill.setPaddingRelative(pad, inset, pad, inset);
                if (i == row.getChildCount() - 1)
                    ((LinearLayout.LayoutParams) pill.getLayoutParams()).setMarginEnd(0);
            }
        }
        add(parent, scroll, compact ? 0 : 8);
        View selected = row.getChildAt(current);
        if (selected != null) {
            selected.setSelected(true);
            scroll.post(() -> {
                int viewport = scroll.getWidth() - scroll.getPaddingStart() - scroll.getPaddingEnd();
                if (selected.getRight() > viewport) scroll.scrollTo(selected.getRight() - viewport, 0);
            });
        }
    }
    protected void equalWidthOptions(LinearLayout parent, int available, int gapDp, TextView... options) {
        int width = 0, gap = dp(gapDp);
        for (TextView option : options) {
            int label = (int) Math.ceil(option.getPaint().measureText(option.getText().toString()));
            width = Math.max(width, Math.max(option.getMinWidth(), label + option.getPaddingStart() + option.getPaddingEnd()));
        }
        width = Math.min(available, width);
        int columns = options.length;
        while (columns > 1 && columns * width + (columns - 1) * gap > available) columns = (columns + 1) / 2;
        LinearLayout group = null;
        for (int i = 0; i < options.length; i++) {
            if (i % columns == 0) { group = row(); add(parent, group, 6); }
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(width, -2);
            if (i % columns != 0) size.setMarginStart(gap);
            group.addView(options[i], size);
        }
    }
    protected TextView chip(String label, boolean selected, Runnable choice) { return widgets.chip(label, selected, choice); }
    protected AppCompatEditText field(LinearLayout p, String title, String hint, String value, int type, int lines) {
        return widgets.field(p, title, hint, value, type, lines);
    }
    protected LinearLayout searchBar(LinearLayout parent, String hint, String initial, Consumer<String> change, Consumer<String> enter) {
        return widgets.searchBar(parent, hint, initial, change, enter);
    }
    protected void watch(EditText input, Consumer<String> callback) {
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { callback.accept(s.toString()); }
            @Override public void afterTextChanged(Editable s) {}
        });
    }
    protected String value(EditText e) { return e.getText() == null ? "" : e.getText().toString().trim(); }
    protected long number(EditText e) { try { return Long.parseLong(value(e)); } catch (NumberFormatException e1) { return 0; } }
    protected void keyboardHide(View input) {
        InputMethodManager manager = (InputMethodManager) requireContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (manager != null) manager.hideSoftInputFromWindow(input.getWindowToken(), 0);
    }
    protected void empty(LinearLayout p, String glyph, String title, String message, String action, Runnable run) {
        widgets.empty(p, glyph, title, message, action, run);
    }
    protected void confirm(String title, String detail, String action, Runnable run) { widgets.confirm(title, detail, action, run); }
    protected void choose(String title, String[] options, Consumer<Integer> action) { widgets.choose(title, options, action); }
    protected void shortNote(String text) { Toast.makeText(requireContext(), text, Toast.LENGTH_SHORT).show(); }
    protected View portrait(String initials, String source, int size) {
        return portrait(initials, source, size, false);
    }

    protected View portrait(String initials, String source, int size, boolean localSelection) {
        FrameLayout circle = new FrameLayout(requireContext());
        circle.setLayoutParams(new LinearLayout.LayoutParams(dp(size), dp(size)));
        circle.setBackground(shape(color(R.color.sb_tint), 100));
        circle.setClipToOutline(true);
        TextView letters = avatar(initials == null || initials.trim().isEmpty() ? initials(getString(R.string.app_name)) : initials);
        letters.setTextSize(size / 3f);
        circle.addView(letters, new FrameLayout.LayoutParams(-1, -1));
        if (source != null && (source.startsWith("https://")
                || (localSelection && source.startsWith("content://")))) {
            ImageView image = new ImageView(requireContext());
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            circle.addView(image, new FrameLayout.LayoutParams(-1, -1));
            PageImageLoader.loadAvatar(image, source);
        }
        return circle;
    }

    protected TextView avatar(String initials) {
        TextView v = text(initials, 18, R.color.sb_accent, true);
        v.setGravity(Gravity.CENTER);
        v.setBackground(shape(color(R.color.sb_tint), 100));
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        return v;
    }
    protected int artId(Art a) { return PageImageLoader.artId(a); }
    protected int artBg(Art a) { return PageImageLoader.artBg(a); }
    protected ImageView image(Art a, String uri, boolean large) {
        ImageView image = new ImageView(requireContext());
        int padding = dp(large ? 25 : 8);
        image.setPadding(padding, padding, padding, padding);
        image.setBackground(shape(artBg(a), 12));
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        load(image, uri, artId(a));
        return image;
    }
    protected void load(ImageView target, String source, int fallback) { PageImageLoader.load(target, source, fallback); }
    protected String cover(Product p) { return PageImageLoader.cover(p); }
    protected int pictureCount(Product product) { return PageImageLoader.pictureCount(product); }
    protected View productCard(Product p, boolean grid, boolean wish, Runnable repaint) { return productCard(p, grid, wish, repaint, null); }
    protected View productCard(Product p, boolean grid, boolean wish, Runnable repaint, Bundle pictures) {
        return cardRenderer.render(p, grid, wish, repaint, pictures, this::openChat, id -> {
            Bundle args = new Bundle();
            args.putInt("id", id);
            if (pictures != null) args.putInt("picture", pictures.getInt(Integer.toString(id)));
            host.open(R.id.product, args);
        });
    }
    protected void bindFavorite(ImageButton view, Product product, Runnable repaint) { cardRenderer.bindFavorite(view, product, repaint); }
    protected View productSummary(Product p, String second) {
        LinearLayout row = row();
        ImageView pic = new ImageView(requireContext());
        PageImageLoader.loadProduct(pic, cover(p), p.art);
        pic.setBackground(shape(color(R.color.sb_tint), 12));
        pic.setClipToOutline(true);
        row.addView(pic, new LinearLayout.LayoutParams(dp(60), dp(60)));
        LinearLayout words = col();
        words.setPadding(dp(12), 0, 0, 0);
        add(words, text(p.name, 14, R.color.sb_ink, true), 0);
        add(words, meta(second), 4);
        weight(row, words);
        return row;
    }
    protected <T> void list(RecyclerView list, List<T> data, int columns, Function<T, View> factory) { widgets.list(list, data, columns, factory); }
    protected List<List<Product>> productRows(List<Product> products) {
        List<List<Product>> rows = new ArrayList<>();
        for (int start = 0; start < products.size(); start += 7) {
            rows.add(products.subList(start, Math.min(start + 7, products.size())));
        }
        return rows;
    }

    protected View productStrip(List<Product> products, Function<Product, View> card, int bottom) {
        RecyclerView strip = new RecyclerView(requireContext());
        strip.setLayoutManager(new androidx.recyclerview.widget.LinearLayoutManager(
                requireContext(), RecyclerView.HORIZONTAL, false));
        strip.setPaddingRelative(0, 0, dp(24), 0);
        strip.setClipToPadding(false);
        strip.setAdapter(new Rows<>(products, card, dp(5), dp(184)));
        FrameLayout row = new FrameLayout(requireContext());
        row.setPadding(0, 0, 0, dp(bottom));
        row.addView(strip, new FrameLayout.LayoutParams(-1, -2));
        if (products.size() > 1) {
            ImageButton next = icon(R.drawable.sb_scroll_cue, getString(R.string.sb_next_products), false,
                    () -> strip.smoothScrollBy(dp(194), 0));
            next.setPadding(dp(15), dp(15), dp(15), dp(15));
            next.setAlpha(.78f);
            next.setImageTintList(null);
            next.setVisibility(View.INVISIBLE);
            // Keep the row action below the favorite control and above the product caption.
            FrameLayout.LayoutParams action = new FrameLayout.LayoutParams(dp(48), dp(48),
                    Gravity.END | Gravity.TOP);
            action.topMargin = dp(86);
            row.addView(next, action);
            strip.addOnScrollListener(new RecyclerView.OnScrollListener() {
                @Override public void onScrolled(@NonNull RecyclerView list, int dx, int dy) {
                    next.setVisibility(list.canScrollHorizontally(1) ? View.VISIBLE : View.INVISIBLE);
                }
            });
        }
        return row;
    }

    protected <T> void embedded(LinearLayout parent, List<T> data, int columns, Function<T, View> factory) {
        RecyclerView list = new RecyclerView(requireContext());
        list.setNestedScrollingEnabled(false);
        list.setClipToPadding(false);
        list(list, data, columns, factory);
        add(parent, list, 4);
    }
    protected <T> void pageList(List<T> data, int columns, Function<T, View> factory) {
        frame.items.setVisibility(View.VISIBLE);
        frame.scroll.setVisibility(View.GONE);
        list(frame.items, data, columns, factory);
    }
    protected String date(LocalDate date) { return date.format(DateTimeFormatter.ofPattern("dd/MM/yyyy")); }
    protected void missing(String title) { header(title); empty(frame.content, "!", title, "Vui lòng quay lại và thử lại.", "Quay lại", this::back); }
    protected static final class Rows<T> extends RecyclerView.Adapter<Rows.Holder> {
        final List<T> data; final Function<T, View> factory; final int margin, width;
        public Rows(List<T> data, Function<T, View> factory, int margin) {
            this(data, factory, margin, -1);
        }
        Rows(List<T> data, Function<T, View> factory, int margin, int width) {
            this.width = width;
            this.data = new ArrayList<>(data);
            this.factory = factory;
            this.margin = margin;
        }
        @NonNull @Override public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            FrameLayout container = new FrameLayout(parent.getContext());
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(width, -2);
            lp.setMargins(margin, margin, margin, margin);
            container.setLayoutParams(lp);
            return new Holder(container);
        }
        @Override public void onBindViewHolder(@NonNull Holder holder, int pos) {
            holder.container.removeAllViews();
            holder.container.addView(factory.apply(data.get(pos)), new FrameLayout.LayoutParams(-1, -2));
        }
        @Override public int getItemCount() { return data.size(); }
        static final class Holder extends RecyclerView.ViewHolder {
            final FrameLayout container;
            Holder(FrameLayout container) { super(container); this.container = container; }
        }
    }
}