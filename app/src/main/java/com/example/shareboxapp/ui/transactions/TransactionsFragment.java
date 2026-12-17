package com.example.shareboxapp.ui.transactions;

import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.example.shareboxapp.R;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.Rental;
import java.util.List;
import java.util.stream.Collectors;

public final class TransactionsFragment extends TransactionPage {
    public TransactionsFragment(){super(R.layout.screen_transactions);}

    @Override public void onStart(){
        super.onStart();
        vm.refreshRentals();
    }

    @Override protected void render(){
        header();
        frame.header.addView(icon(R.drawable.sb_ic_finance, "Tài chính", () -> open(R.id.finance)));

        int role = memory.getInt("role_filter");
        int filter = memory.getInt("filter");

        // Hàng 1: Lọc theo vai trò (Tất cả / Bạn thuê / Bạn cho thuê)
        String[] roleLabels = {"Tất cả vai trò", "Bạn thuê", "Bạn cho thuê"};
        statusFilters(frame.above, roleLabels, role, i -> {
            memory.putInt("role_filter", i);
            refresh();
        }, true);

        // Hàng 2: Lọc theo trạng thái kèm số lượng theo vai trò đang chọn
        List<Rental> byRole = vm.liveRentals.values().stream()
                .filter(row -> matchesRole(row, role))
                .collect(Collectors.toList());

        String[] statusLabels = {"Tất cả", "Chờ xác nhận", "Đang diễn ra", "Hoàn tất", "Đã hủy"};
        for(int i = 0; i < statusLabels.length; i++){
            int tab = i;
            long count = byRole.stream().filter(row -> liveMatches(row, tab)).count();
            statusLabels[i] += " (" + count + ")";
        }
        statusFilters(frame.above, statusLabels, filter, i -> {
            memory.putInt("filter", i);
            refresh();
        }, true);

        List<Rental> visible = byRole.stream()
                .filter(row -> liveMatches(row, filter))
                .collect(Collectors.toList());

        if(vm.loadingRentals()){
            pageLoading(true);
        }else if(visible.isEmpty()){
            empty(frame.content, "◇", "Chưa có giao dịch",
                    "Các giao dịch thuê và cho thuê phù hợp sẽ xuất hiện tại đây.", "", null);
        }else{
            pageList(visible, 1, rental -> {
                LinearLayout card = panel();
                liveSummary(card, rental);

                LinearLayout footerRow = row();
                footerRow.setPadding(0, dp(8), 0, 0);
                TextView hint = text(actionHint(rental), 12, actionTone(rental), true);
                weight(footerRow, hint);
                TextView arrow = text("Chi tiết ›", 12, R.color.sb_accent, true);
                arrow.setGravity(Gravity.END);
                footerRow.addView(arrow);
                add(card, footerRow, 6);

                click(card, R.drawable.sb_card, () -> open(R.id.tx_detail, rental.id));
                return card;
            });
        }
    }

    private boolean matchesRole(Rental row, int role){
        if(role == 1) return !row.owner;
        if(role == 2) return row.owner;
        return true;
    }

    private boolean liveMatches(Rental row, int tab){
        if(tab == 0) return true;
        switch(row.status){
            case "PENDING": return tab == 1;
            case "COMPLETED": return tab == 3;
            case "CANCELLED":
            case "EXPIRED":
            case "REJECTED": return tab == 4;
            default: return tab == 2;
        }
    }

    private String actionHint(Rental rental){
        switch(rental.status){
            case "PENDING":
                return rental.owner ? "Cần phản hồi yêu cầu thuê" : "Đang chờ chủ đồ duyệt";
            case "ACCEPTED":
                return "Đã duyệt · Sẵn sàng bàn giao đồ";
            case "IN_PROGRESS":
                return "Đang trong thời gian thuê";
            case "OVERDUE":
                return "Đã quá hạn trả đồ · Cần xác nhận";
            case "COMPLETED":
                return rental.owner ? "Giao dịch đã hoàn tất" : "Hoàn tất · Xem hoặc đánh giá";
            case "DISPUTED":
            case "HOLD":
                return "Giao dịch đang tạm giữ / xử lý";
            default:
                return "Giao dịch đã kết thúc";
        }
    }

    private int actionTone(Rental rental){
        switch(rental.status){
            case "PENDING":
            case "OVERDUE":
            case "DISPUTED":
            case "HOLD":
                return R.color.sb_warning;
            case "ACCEPTED":
            case "IN_PROGRESS":
                return R.color.sb_blue;
            case "COMPLETED":
                return R.color.sb_accent;
            default:
                return R.color.sb_muted;
        }
    }
}