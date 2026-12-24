package com.example.shareboxapp.ui.catalog;

import android.graphics.Rect;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.lifecycle.Observer;

import com.example.shareboxapp.R;
import com.example.shareboxapp.ui.Page;
import com.example.shareboxapp.ui.VoiceInputController;

import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static com.example.shareboxapp.data.Models.search;

abstract class CatalogSearchPage extends Page {
    private final VoiceInputController voice = new VoiceInputController(this);
    private PopupWindow dropdown;
    private EditText input;

    CatalogSearchPage(int layout) { super(layout); }

    protected LinearLayout catalogSearch(LinearLayout parent, Consumer<String> changed,
                                         Consumer<String> submitted) {
        dismissSuggestions();
        Consumer<String> submit = query -> {
            dismissSuggestions();
            input.clearFocus();
            if (!input.getText().toString().equals(query)) {
                input.setText(query);
                input.setSelection(input.length());
            }
            keyboardHide(input);
            submitted.accept(query);
        };
        LinearLayout bar = searchBar(parent, getString(R.string.sb_product_search_hint),
                memory.getString("query", ""), query -> {
                    memory.putString("query", query);
                    changed.accept(query);
                }, submit);
        input = (EditText) bar.getChildAt(1);
        voice.attachSearch(bar, vm, submit);
        Runnable show = () -> suggest(bar, input.getText().toString(), submit);
        input.setOnFocusChangeListener((v, focused) -> {
            if (focused) show.run();
            else dismissSuggestions();
        });
        input.setOnClickListener(v -> { if (dropdown == null) show.run(); });
        watch(input, query -> {
            if (input.hasFocus()) show.run();
        });
        return bar;
    }

    private void suggest(LinearLayout bar, String query, Consumer<String> submit) {
        if (!bar.isAttachedToWindow() || !isResumed()) return;
        LinearLayout rows = col();
        rows.setPadding(dp(6), dp(6), dp(6), dp(6));
        boolean popular = query.trim().isEmpty();
        TextView heading = title(getString(popular ? R.string.sb_search_popular : R.string.sb_search_suggested));
        heading.setPadding(dp(12), dp(10), dp(12), dp(6));
        add(rows, heading, 0);
        List<String> terms = popular ? Arrays.asList(getResources().getStringArray(R.array.sb_search_examples)) :
                CatalogSearch.available(state, query).stream().map(p -> p.name).distinct().limit(5).collect(Collectors.toList());
        for (String term : terms) {
            TextView row = suggestionRow(rows, term, () -> submit.accept(term));
            int start = search(term).indexOf(search(query));
            if (!popular && start >= 0 && start + query.length() <= term.length()) {
                SpannableString bold = new SpannableString(term);
                bold.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), start,
                        start + query.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                row.setText(bold);
            }
        }
        if (!popular) {
            if (terms.isEmpty()) {
                TextView empty = meta(getString(R.string.sb_search_no_match));
                empty.setPadding(dp(12), dp(8), dp(12), dp(8));
                add(rows, empty, 0);
            }
            suggestionRow(rows, getString(R.string.sb_search_submit, query),
                    () -> submit.accept(query)).setTextColor(color(R.color.sb_accent));
        }

        if (dropdown == null) {
            ScrollView scroll = new ScrollView(requireContext());
            scroll.setClipToOutline(true);
            scroll.setBackground(shape(color(R.color.sb_paper), 16));
            PopupWindow popup = new PopupWindow(scroll, bar.getWidth(), 0, false);
            popup.setBackgroundDrawable(shape(color(R.color.sb_paper), 16));
            popup.setElevation(dp(6));
            popup.setOutsideTouchable(true);
            popup.setInputMethodMode(PopupWindow.INPUT_METHOD_NEEDED);
            dropdown = popup;
            View root = requireView();
            View.OnLayoutChangeListener resize = (v,l,t,r,b,ol,ot,or,ob) -> position(bar);
            root.addOnLayoutChangeListener(resize);
            OnBackPressedCallback back = new OnBackPressedCallback(true) {
                @Override public void handleOnBackPressed() { popup.dismiss(); }
            };
            requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(), back);
            // Back may close the IME before the activity receives a back event.
            Observer<Boolean> ime = new Observer<Boolean>() {
                boolean visible;
                @Override public void onChanged(Boolean open) {
                    if (visible && !open) popup.dismiss();
                    visible = open;
                }
            };
            host.imeVisible().observe(getViewLifecycleOwner(), ime);
            popup.setOnDismissListener(() -> {
                root.removeOnLayoutChangeListener(resize);
                host.imeVisible().removeObserver(ime);
                back.remove();
                if (dropdown == popup) dropdown = null;
            });
        }
        ScrollView scroll = (ScrollView) dropdown.getContentView();
        scroll.removeAllViews();
        scroll.addView(rows);
        scroll.scrollTo(0, 0);
        position(bar);
    }

    private TextView suggestionRow(LinearLayout parent, String label, Runnable select) {
        TextView row = text(label, 15, R.color.sb_ink, false);
        row.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        row.setPaddingRelative(dp(12), dp(12), dp(12), dp(12));
        row.setMinHeight(dp(48));
        click(row, 0, dp(10), select);
        add(parent, row, 0);
        return row;
    }

    private void position(LinearLayout bar) {
        if (dropdown == null || !bar.isAttachedToWindow()) return;
        Rect anchor = new Rect(), viewport = new Rect();
        bar.getGlobalVisibleRect(anchor);
        requireView().getGlobalVisibleRect(viewport);
        int gap = dp(6);
        int available = viewport.bottom - anchor.bottom - 2 * gap;
        if (available <= 0) { dismissSuggestions(); return; }
        View content = dropdown.getContentView();
        content.measure(View.MeasureSpec.makeMeasureSpec(bar.getWidth(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(available, View.MeasureSpec.AT_MOST));
        if (dropdown.isShowing()) {
            dropdown.update(bar, 0, gap, bar.getWidth(), content.getMeasuredHeight());
        } else {
            dropdown.setHeight(content.getMeasuredHeight());
            dropdown.showAsDropDown(bar, 0, gap);
        }
    }

    private void dismissSuggestions() {
        if (dropdown != null) dropdown.dismiss();
    }

    @Override public void onStop() {
        dismissSuggestions();
        super.onStop();
    }

    @Override public void onDestroyView() {
        dismissSuggestions();
        input = null;
        super.onDestroyView();
    }
}
