package com.example.shareboxapp.ui.transactions;

import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.TextView;

import androidx.fragment.app.Fragment;

import com.example.shareboxapp.R;
import com.example.shareboxapp.databinding.PaymentMethodsBinding;
import com.example.shareboxapp.ui.components.PageWidgets;
import com.example.shareboxapp.ui.components.ShareBoxSheet;

import java.util.function.BiConsumer;

final class PaymentReceiptSheet {
    private PaymentReceiptSheet() {}

    static void show(Fragment page, String amount, String type, BiConsumer<String, String> submit) {
        ShareBoxSheet sheet = new ShareBoxSheet(page, R.string.sb_pay_confirm);
        PageWidgets ui = new PageWidgets(page.requireContext(), page.getLayoutInflater());
        LinearLayout body = sheet.body();
        String title = page.getString(R.string.sb_pay_confirm);
        LinearLayout header = ui.row();
        ui.weight(header, ui.text(title, 20, R.color.sb_ink, true));
        header.addView(ui.icon(R.drawable.sb_ic_close, page.getString(R.string.sb_filter_close), false, sheet::dismiss));
        ui.add(body, header, 0);

        TextView summary = ui.text(page.getString(R.string.sb_pay_received, amount, type),
                15, R.color.sb_accent, true);
        summary.setBackground(ui.shape(ui.color(R.color.sb_tint), 14));
        summary.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));
        ui.add(body, summary, 8);
        ui.add(body, ui.text(page.getString(R.string.sb_pay_method), 14, R.color.sb_ink, true), 18);
        PaymentMethodsBinding methods = PaymentMethodsBinding.inflate(page.getLayoutInflater(), body, false);
        ui.add(body, methods.getRoot(), 8);
        var note = ui.field(body, page.getString(R.string.sb_pay_note), page.getString(R.string.sb_pay_note_hint),
                "", InputType.TYPE_CLASS_TEXT, 1);
        note.setFilters(new InputFilter[]{new InputFilter.LengthFilter(500)});

        LinearLayout actions = ui.row();
        actions.addView(ui.button(page.getString(R.string.sb_pay_cancel), false, sheet::dismiss));
        TextView confirm = ui.button(title, true, () -> {
            if (!sheet.isShowing() || (!methods.cash.isChecked() && !methods.bank.isChecked())) return;
            String method = methods.cash.isChecked() ? "CASH" : "BANK_TRANSFER";
            String memo = note.getText() == null ? "" : note.getText().toString().trim();
            sheet.dismiss();
            submit.accept(method, memo);
        });
        LinearLayout.LayoutParams fill = new LinearLayout.LayoutParams(0, -2, 1);
        fill.setMarginStart(ui.dp(10));
        actions.addView(confirm, fill);
        ui.add(body, actions, 18);

        Runnable render = () -> {
            style(ui, methods.cash);
            style(ui, methods.bank);
            boolean enabled = methods.getRoot().getCheckedRadioButtonId() != View.NO_ID;
            confirm.setEnabled(enabled);
            confirm.setAlpha(enabled ? 1f : .42f);
        };
        methods.getRoot().setOnCheckedChangeListener((group, checked) -> render.run());
        render.run();
        sheet.show();
    }

    private static void style(PageWidgets ui, RadioButton option) {
        boolean selected = option.isChecked();
        GradientDrawable card = ui.shape(ui.color(selected ? R.color.sb_tint : R.color.sb_paper), 14);
        card.setStroke(ui.dp(1), ui.color(selected ? R.color.sb_accent : R.color.sb_stroke));
        option.setTextColor(ui.color(selected ? R.color.sb_accent : R.color.sb_ink));
        option.setBackground(new RippleDrawable(ColorStateList.valueOf(ui.color(R.color.sb_nav_pressed)), card, null));
    }
}
