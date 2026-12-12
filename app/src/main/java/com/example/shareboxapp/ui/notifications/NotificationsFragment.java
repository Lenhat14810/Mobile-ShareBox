package com.example.shareboxapp.ui.notifications;

import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.example.shareboxapp.R;
import com.example.shareboxapp.ui.Page;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import static com.example.shareboxapp.data.Models.*;

public final class NotificationsFragment extends Page {
    public NotificationsFragment() {
        super(R.layout.screen_notifications);
    }

    @Override
    protected void reloadPage(Consumer<Boolean> done) {
        vm.refreshHome(done);
    }

    @Override
    protected void render() {
        header();

        long totalUnread = state.notices.stream().filter(n -> !n.read).count();
        if (totalUnread > 0) {
            ImageButton read = icon(
                    R.drawable.sb_ic_mark_read,
                    getString(R.string.sb_mark_notifications_read),
                    () -> vm.markNotifications(null)
            );
            frame.header.addView(read);
        }

        int filter = memory.getInt("filter");
        String[] labels = new String[NoticeType.values().length + 1];
        labels[0] = label("Tất cả", totalUnread);
        for (NoticeType t : NoticeType.values()) {
            long unreadByType = state.notices.stream().filter(n -> !n.read && n.type == t).count();
            labels[t.ordinal() + 1] = label(t.label, unreadByType);
        }

        frame.above.setPadding(dp(16), dp(2), dp(16), dp(8));
        chips(frame.above, labels, filter, i -> {
            memory.putInt("filter", i);
            refresh();
        });

        List<Notice> rows = state.notices.stream()
                .filter(n -> filter == 0 || n.type.ordinal() + 1 == filter)
                .collect(Collectors.toList());

        if (rows.isEmpty()) {
            String emptyTitle = filter == 0 ? "Chưa có thông báo" : "Không có thông báo mục này";
            String emptyBody = filter == 0
                    ? "Thông báo về tin nhắn, yêu cầu thuê và thanh toán sẽ xuất hiện ở đây."
                    : "Chuyển sang tab Tất cả để xem toàn bộ thông báo của bạn.";
            empty(frame.content, "🔔", emptyTitle, emptyBody, filter == 0 ? "" : "Xem tất cả",
                    filter == 0 ? null : () -> {
                        memory.putInt("filter", 0);
                        refresh();
                    });
        } else {
            pageList(rows, 1, this::card);
        }
    }

    private String label(String text, long unread) {
        return unread > 0 ? text + " · " + unread : text;
    }

    private View card(Notice n) {
        int bg = n.read ? R.drawable.sb_card : R.drawable.sb_tint;
        LinearLayout card = panel();

        LinearLayout wrapper = row();
        wrapper.setGravity(Gravity.TOP);

        // Huy hiệu icon phân loại thông báo
        TextView badge = text(badgeSymbol(n.type), 15, badgeInk(n.type), true);
        badge.setGravity(Gravity.CENTER);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setShape(GradientDrawable.OVAL);
        badgeBg.setColor(badgeFill(n.type));
        badge.setBackground(badgeBg);
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(dp(38), dp(38));
        badgeLp.setMarginEnd(dp(12));
        wrapper.addView(badge, badgeLp);

        // Nội dung tiêu đề, thời gian và mô tả
        LinearLayout bodyCol = col();
        LinearLayout titleRow = row();
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        weight(titleRow, text(n.title, 14, R.color.sb_ink, !n.read));
        titleRow.addView(meta(n.time));

        if (!n.read) {
            View dot = new View(requireContext());
            dot.setBackground(shape(color(R.color.sb_error), 10));
            dot.setContentDescription(getString(R.string.sb_notification_unread));
            dot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(8), dp(8));
            dotLp.setMarginStart(dp(6));
            titleRow.addView(dot, dotLp);
        }

        add(bodyCol, titleRow, 0);
        add(bodyCol, meta(n.body), 4);
        weight(wrapper, bodyCol);
        add(card, wrapper, 0);

        click(card, bg, () -> {
            if (!n.read) vm.markNotifications(n);
            if (n.type == NoticeType.CHAT && state.chats.containsKey(n.target)) {
                open(R.id.chat, n.target);
            } else if (vm.liveRentals.containsKey(n.target)) {
                open(n.type == NoticeType.PAYMENT ? R.id.payment : R.id.tx_detail, n.target);
            }
        });

        return card;
    }

    private String badgeSymbol(NoticeType type) {
        if (type == null) return "🔔";
        switch (type) {
            case CHAT:
                return "💬";
            case PAYMENT:
                return "💳";
            default:
                String name = type.name();
                if (name.contains("DISPUTE")) return "⚠️";
                if (name.contains("RATING")) return "★";
                if (name.contains("RENTAL") || name.contains("TX") || name.contains("HANDOVER") || name.contains("RETURN")) return "📦";
                return "🔔";
        }
    }

    private int badgeFill(NoticeType type) {
        if (type == null) return 0x1A64748B;
        switch (type) {
            case CHAT:
                return 0x1A2563EB;
            case PAYMENT:
                return 0x1A059669;
            default:
                String name = type.name();
                if (name.contains("DISPUTE")) return 0x1ADC2626;
                if (name.contains("RATING")) return 0x1AD97706;
                return 0x1A0D9488;
        }
    }

    private int badgeInk(NoticeType type) {
        if (type != null && type.name().contains("DISPUTE")) {
            return R.color.sb_error;
        }
        return R.color.sb_ink;
    }
}