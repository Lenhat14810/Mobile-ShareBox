package com.example.shareboxapp.ui.messaging;

import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;
import androidx.fragment.app.Fragment;

import com.example.shareboxapp.R;
import com.example.shareboxapp.data.Models.BookedRange;
import com.example.shareboxapp.ui.components.PageWidgets;
import com.example.shareboxapp.ui.components.ShareBoxSheet;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;

public final class RentalDateSheet {
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/uuuu", Locale.ROOT);
    private static final int MAX_DAYS = 14;

    private final ShareBoxSheet sheet;
    private final PageWidgets ui;
    private final List<BookedRange> booked;
    private final BiConsumer<LocalDate, LocalDate> submit;
    private YearMonth month = YearMonth.now(ZONE);
    private LocalDate start, end;
    private TextView summary, monthTitle, confirm, reset;
    private ImageButton previous, next;
    private LinearLayout grid;

    public RentalDateSheet(Fragment page, List<BookedRange> booked, BiConsumer<LocalDate, LocalDate> submit) {
        sheet = new ShareBoxSheet(page, R.string.sb_dates_title);
        ui = new PageWidgets(page.requireContext(), page.getLayoutInflater());
        this.booked = booked;
        this.submit = submit;
    }

    private String label(int id, Object... args) {
        return sheet.getContext().getString(id, args);
    }

    public void show() {
        calendar();
        sheet.show();
    }

    private void calendar() {
        sheet.clearPage(label(R.string.sb_dates_title));
        LinearLayout body = sheet.body();
        LinearLayout header = ui.row();
        ui.weight(header, ui.text(label(R.string.sb_dates_title), 20, R.color.sb_ink, true));
        header.addView(ui.icon(R.drawable.sb_ic_close, label(R.string.sb_filter_close), false, sheet::dismiss));
        ui.add(body, header, 0);
        ui.add(body, ui.text(label(R.string.sb_dates_hint), 13, R.color.sb_muted, false), 0);

        LinearLayout bar = ui.row();
        previous = ui.icon(R.drawable.sb_ic_back, label(R.string.sb_dates_previous), false, () -> move(-1));
        next = ui.icon(R.drawable.sb_ic_next, label(R.string.sb_dates_next), false, () -> move(1));
        monthTitle = ui.text("", 16, R.color.sb_ink, true);
        monthTitle.setGravity(Gravity.CENTER);
        monthTitle.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        bar.addView(previous);
        ui.weight(bar, monthTitle);
        bar.addView(next);
        ui.add(body, bar, 10);

        LinearLayout weekdays = ui.row();
        for (String day : body.getResources().getStringArray(R.array.sb_dates_week)) {
            TextView name = ui.text(day, 13, R.color.sb_muted, true);
            name.setGravity(Gravity.CENTER);
            ui.weight(weekdays, name);
        }
        ui.add(body, weekdays, 6);
        grid = ui.col();
        ui.add(body, grid, 6);
        LinearLayout legend = ui.row();
        legend.setGravity(Gravity.CENTER);
        TextView reserved = ui.text(label(R.string.sb_dates_reserved), 12, R.color.sb_error, true);
        reserved.setPadding(ui.dp(12), ui.dp(6), ui.dp(12), ui.dp(6));
        reserved.setBackground(ui.shape(ColorUtils.setAlphaComponent(ui.color(R.color.sb_error), 24), 10));
        legend.addView(reserved, LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ui.add(body, legend, 12);
        summary = ui.text("", 14, R.color.sb_ink, true);
        summary.setGravity(Gravity.CENTER);
        summary.setMinHeight(ui.dp(46));
        summary.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        ui.add(body, summary, 6);
        LinearLayout actions = ui.row();
        reset = ui.button(label(R.string.sb_dates_reset), false, () -> {
            start = end = null;
            month = YearMonth.now(ZONE);
            draw();
        });
        actions.addView(reset);
        confirm = ui.button(label(R.string.sb_dates_confirm), true, this::review);
        LinearLayout.LayoutParams fill = new LinearLayout.LayoutParams(0, -2, 1);
        fill.setMarginStart(ui.dp(10));
        actions.addView(confirm, fill);
        ui.add(body, actions, 4);
        draw();
    }

    private boolean overlaps(LocalDate first, LocalDate last) {
        for (BookedRange range : booked) if (range.overlaps(first, last)) return true;
        return false;
    }

    private boolean valid() {
        return start != null && end != null && !start.isBefore(LocalDate.now(ZONE))
                && end.isAfter(start) && end.isBefore(start.plusDays(MAX_DAYS)) && !overlaps(start, end);
    }

    private void move(int delta) {
        month = month.plusMonths(delta);
        draw();
    }

    private void enabled(View v, boolean enabled) {
        v.setEnabled(enabled);
        v.setAlpha(enabled ? 1f : .42f);
    }

    private void draw() {
        LocalDate today = LocalDate.now(ZONE);
        monthTitle.setText(label(R.string.sb_dates_month, month.getMonthValue(), month.getYear()));
        enabled(previous, month.isAfter(YearMonth.from(today)));
        enabled(next, start == null || end != null || month.isBefore(YearMonth.from(start.plusDays(MAX_DAYS - 1))));
        enabled(reset, start != null);
        enabled(confirm, valid());
        summary.setTextColor(ui.color(R.color.sb_ink));
        if (start == null) summary.setText(R.string.sb_chat_rent_pick_start);
        else if (end == null) summary.setText(label(R.string.sb_dates_start, DATE.format(start), label(R.string.sb_chat_rent_pick_end)));
        else {
            int days = (int) ChronoUnit.DAYS.between(start, end) + 1;
            summary.setText(summary.getResources().getQuantityString(R.plurals.sb_dates_summary, days,
                    DATE.format(start), DATE.format(end), days));
        }

        grid.removeAllViews();
        int offset = month.atDay(1).getDayOfWeek().getValue() - 1;
        for (int first = 1 - offset; first <= month.lengthOfMonth(); first += 7) {
            LinearLayout week = ui.row();
            for (int day = first; day < first + 7; day++) {
                View cell = day < 1 || day > month.lengthOfMonth()
                        ? new View(grid.getContext()) : dayCell(month.atDay(day), today);
                week.addView(cell, new LinearLayout.LayoutParams(0, ui.dp(48), 1));
            }
            ui.add(grid, week, 0);
        }
    }

    private View dayCell(LocalDate date, LocalDate today) {
        boolean past = date.isBefore(today);
        boolean busy = overlaps(date, date);
        boolean endpoint = date.equals(start) || date.equals(end);
        boolean within = end != null && !date.isBefore(start) && !date.isAfter(end);
        boolean pickingEnd = start != null && end == null;
        // A free day immediately before a booking is a valid return, but cannot start a two-day rental.
        boolean canPick = !past && !busy && (pickingEnd && !date.isBefore(start)
                ? date.isAfter(start) && date.isBefore(start.plusDays(MAX_DAYS)) && !overlaps(start, date)
                : !overlaps(date, date.plusDays(1)));
        int tone = endpoint ? R.color.sb_paper : busy ? R.color.sb_error
                : within ? R.color.sb_success : canPick ? R.color.sb_ink : R.color.sb_muted;
        FrameLayout slot = new FrameLayout(grid.getContext());
        TextView number = ui.text(Integer.toString(date.getDayOfMonth()), 14, tone, true);
        number.setGravity(Gravity.CENTER);
        slot.addView(number, new FrameLayout.LayoutParams(-1, ui.dp(38), Gravity.CENTER));
        int green = ui.color(R.color.sb_success);
        if (within) {
            GradientDrawable band = ui.shape(ColorUtils.setAlphaComponent(green, 38), 0);
            float a = date.equals(start) ? ui.dp(20) : 0;
            float b = date.equals(end) ? ui.dp(20) : 0;
            band.setCornerRadii(new float[]{a,a,b,b,b,b,a,a});
            View strip = new View(grid.getContext());
            strip.setBackground(band);
            slot.addView(strip, 0, new FrameLayout.LayoutParams(-1, ui.dp(38), Gravity.CENTER));
        }
        if (endpoint) {
            number.setBackground(ui.shape(green, 20));
            number.setSelected(true);
        } else if (busy) {
            number.setBackground(ui.shape(ColorUtils.setAlphaComponent(ui.color(R.color.sb_error), 30), 12));
        } else if (!canPick) number.setAlpha(.42f);
        number.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        String full = DATE.format(date);
        if (pickingEnd && date.isAfter(start) && !busy && overlaps(start, date))
            full += " " + label(R.string.sb_dates_conflict);
        slot.setContentDescription(busy ? label(R.string.sb_dates_unavailable, full) : full);
        slot.setSelected(endpoint || within);
        slot.setEnabled(canPick);
        if (canPick) ui.click(slot, 0, ui.dp(14), () -> {
            if (start == null || end != null || date.isBefore(start)) {
                start = date;
                end = null;
            } else end = date;
            draw();
        });
        return slot;
    }

    private void review() {
        if (!valid()) {
            start = end = null;
            month = YearMonth.now(ZONE);
            calendar();
            summary.setText(R.string.sb_chat_rent_dates);
            summary.setTextColor(ui.color(R.color.sb_error));
            return;
        }
        sheet.clearPage(label(R.string.sb_chat_rent_submit));
        LinearLayout header = ui.row();
        header.addView(ui.icon(R.drawable.sb_ic_back, label(R.string.sb_detail_back), false, this::calendar));
        ui.weight(header, ui.text(label(R.string.sb_chat_rent_submit), 19, R.color.sb_ink, true));
        ui.add(sheet.body(), header, 0);
        TextView details = ui.text(label(R.string.sb_chat_rent_submit_summary, DATE.format(start), DATE.format(end)),
                15, R.color.sb_ink, false);
        details.setLineSpacing(ui.dp(5), 1);
        ui.add(sheet.body(), details, 12);
        ui.add(sheet.body(), ui.button(label(R.string.sb_chat_rent_submit), true, () -> {
            if (!valid()) { calendar(); return; }
            sheet.dismiss();
            submit.accept(start, end);
        }), 20);
    }
}
