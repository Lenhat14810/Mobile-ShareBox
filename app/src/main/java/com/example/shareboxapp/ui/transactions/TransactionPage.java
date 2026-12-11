package com.example.shareboxapp.ui.transactions;

import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import com.example.shareboxapp.R;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.Rental;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.RentalDecision;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.RentalPhase;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.RentalProgress;
import com.example.shareboxapp.ui.Page;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import static com.example.shareboxapp.data.Models.*;

abstract class TransactionPage extends Page {
    TransactionPage(int layout){super(layout);}
    void liveSummary(LinearLayout card,Rental rental){
        liveSummary(card,rental,rental.status);
    }
    private void liveSummary(LinearLayout card,Rental rental,String status){
        Product listing=state.product(rental.productId);
        if(listing!=null)add(card,productSummary(listing,rental.owner?"Bạn cho thuê":"Bạn thuê"),0);
        else add(card,body(rental.owner?"Bạn cho thuê":"Bạn thuê"),0);
        details(card,"Trạng thái",rentalStatus(status));
        details(card,"Ngày nhận",date(rental.start));
        details(card,"Ngày trả",date(rental.end));
        details(card,"Phí thuê",money(rental.fee));
        details(card,"Tiền cọc",money(rental.deposit));
    }
    void liveDetail(boolean payment){
        Rental rental=vm.liveRentals.get(itemId());
        if(rental==null){missing("Không tìm thấy giao dịch");return;}
        header();
        LinearLayout summary=panel();
        RentalProgress progress=payment?null:vm.rentalProgress();
        liveSummary(summary,rental,progress==null?rental.status:progress.status);
        add(frame.content,summary,5);
        if(payment){
            note(frame.content,EXTERNAL_PAYMENT,R.color.sb_warning);
            for(var obligation:rental.obligations){
                LinearLayout card=panel();
                details(card,obligation.type,money(obligation.amount));
                details(card,obligation.payable?"Bạn thanh toán":"Bạn nhận",obligation.status);
                add(frame.content,card,8);
            }
        }else{
            renderProgress(rental,progress);
            String status=progress==null?rental.status:progress.status;
            renderRating(rental,status);
            boolean beforeApproval="PENDING".equals(status)||"REJECTED".equals(status)||"EXPIRED".equals(status);
            if(!beforeApproval){
                add(frame.content,button("Xem thanh toán",false,()->open(R.id.payment,rental.id)),8);
            }
        }
        if(payment)note(frame.content,getString(R.string.sb_live_operation_unavailable),R.color.sb_muted);
    }

    private void renderProgress(Rental rental,RentalProgress progress){
        LinearLayout card=panel();
        boolean loading=vm.rentalProgressLoading();
        int readError=vm.rentalProgressReadError();
        int writeError=vm.rentalProgressWriteError();
        if(progress!=null){
            boolean busy=loading||readError!=0;
            if(progress.awaitingOwnerResponse()){
                renderOwnerResponse(card,rental,progress,busy);
            }else if("ACCEPTED".equals(progress.status)||progress.ownerHandover||progress.requesterHandover){
                renderPhase(card,rental,progress,RentalPhase.HANDOVER,busy);
                if(progress.ownerHandover&&progress.requesterHandover){
                    renderPhase(card,rental,progress,RentalPhase.RETURN,busy);
                }
            }
            if(!progress.writeAllowed&&(progress.awaitingOwnerResponse()||"ACCEPTED".equals(progress.status)
                    ||"IN_PROGRESS".equals(progress.status)||"OVERDUE".equals(progress.status))){
                note(card,getString(R.string.sb_rental_write_unavailable),R.color.sb_muted);
            }
            if(progress.frozen&&writeError!=R.string.sb_rental_progress_frozen){
                note(card,getString(R.string.sb_rental_progress_frozen),R.color.sb_warning);
            }
        }
        if(writeError!=0)note(card,getString(writeError),R.color.sb_warning);
        if(readError!=0&&readError!=writeError)note(card,getString(readError),R.color.sb_warning);
        if(loading)note(card,getString(R.string.sb_rental_progress_loading),R.color.sb_muted);
        TextView refresh=button(getString(R.string.sb_rental_progress_refresh),false,vm::retryRentalProgress);
        refresh.setEnabled(!loading);
        add(card,refresh,8);
        add(frame.content,card,8);
    }

    private String rentalStatus(String status){
        switch(status){
            case "PENDING": return getString(R.string.sb_rental_pending_owner);
            case "ACCEPTED": return getString(R.string.sb_rental_accepted);
            case "REJECTED": return getString(R.string.sb_rental_declined);
            case "EXPIRED": return getString(R.string.sb_rental_expired);
            default: return status;
        }
    }

    private void renderOwnerResponse(LinearLayout card,Rental rental,RentalProgress progress,boolean busy){
        if(progress.responseDeadline!=null){
            DateTimeFormatter format=DateTimeFormatter.ofPattern("HH:mm dd/MM/uuuu z",Locale.forLanguageTag("vi-VN"))
                    .withZone(ZoneId.of("Asia/Ho_Chi_Minh"));
            details(card,getString(R.string.sb_rental_response_deadline),format.format(progress.responseDeadline));
        }
        if(progress.responseOverdue){
            note(card,getString(R.string.sb_rental_response_overdue),R.color.sb_warning);
            addDecision(card,rental,progress,RentalDecision.EXPIRE,R.string.sb_rental_record_expired,busy);
            return;
        }
        note(card,getString(rental.owner?R.string.sb_rental_owner_request:R.string.sb_rental_request_wait),
                R.color.sb_muted);
        addDecision(card,rental,progress,RentalDecision.APPROVE,R.string.sb_rental_approve,busy);
        addDecision(card,rental,progress,RentalDecision.DECLINE,R.string.sb_rental_decline,busy);
    }

    private void addDecision(LinearLayout card,Rental rental,RentalProgress progress,RentalDecision decision,
                             int label,boolean busy){
        if(!progress.canDecide(decision,rental.owner))return;
        TextView action=button(getString(label),decision==RentalDecision.APPROVE,()->new AlertDialog.Builder(requireContext())
                .setTitle(label)
                .setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(R.string.sb_rental_confirm,(dialog,which)->
                        vm.resolveRentalRequest(rental.id,decision,progress.version))
                .show());
        action.setEnabled(!busy);
        add(card,action,8);
    }

    private void renderPhase(LinearLayout card,Rental rental,RentalProgress progress,RentalPhase phase,boolean busy){
        boolean handover=phase==RentalPhase.HANDOVER;
        add(card,body(getString(handover?R.string.sb_rental_handover:R.string.sb_rental_return)),8);
        details(card,getString(R.string.sb_rental_owner),getString(confirmationStatus(
                handover?progress.ownerHandover:progress.ownerReturn)));
        details(card,getString(R.string.sb_rental_requester),getString(confirmationStatus(
                handover?progress.requesterHandover:progress.requesterReturn)));
        if(!progress.canConfirm(phase,rental.owner))return;
        int action=handover
                ? rental.owner?R.string.sb_rental_owner_handover:R.string.sb_rental_requester_handover
                : rental.owner?R.string.sb_rental_owner_return:R.string.sb_rental_requester_return;
        TextView confirm=button(getString(action),true,()->new AlertDialog.Builder(requireContext())
                .setTitle(action)
                .setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(R.string.sb_rental_confirm,(dialog,which)->
                        vm.confirmRentalProgress(rental.id,phase,progress.version))
                .show());
        confirm.setEnabled(!busy);
        add(card,confirm,8);
    }

    private static int confirmationStatus(boolean recorded){
        return recorded?R.string.sb_rental_confirmation_recorded:R.string.sb_rental_confirmation_pending;
    }

    private void renderRating(Rental rental, String status) {
        if (!"COMPLETED".equals(status)) return;

        var ratings = vm.transactionRatings(rental.id);
        if (ratings == null) {
            vm.loadTransactionRatings(rental.id);
            if (!rental.owner) {
                LinearLayout card = panel();
                add(card, body("Đánh giá giao dịch"), 0);
                note(card, "Đang tải thông tin đánh giá...", R.color.sb_muted);
                add(frame.content, card, 8);
            }
            return;
        }

        com.example.shareboxapp.data.supabase.SupabaseDataRepository.TransactionRating requesterRating = null;
        for (var r : ratings) {
            if (rental.requesterId.equals(r.reviewerId)) {
                requesterRating = r;
                break;
            }
        }

        // Chủ đồ chỉ xem được đánh giá của người thuê (không có form đánh giá)
        if (rental.owner) {
            if (requesterRating == null) return;
            LinearLayout card = panel();
            add(card, body("Đánh giá từ người thuê"), 0);
            details(card, "Số sao", requesterRating.score + " / 5 sao");
            if (!requesterRating.comment.isEmpty()) note(card, requesterRating.comment, R.color.sb_ink);
            add(frame.content, card, 8);
            return;
        }

        // Người thuê: xem đánh giá đã gửi hoặc hiển thị form đánh giá
        LinearLayout card = panel();
        add(card, body("Đánh giá giao dịch"), 0);
        if (requesterRating != null) {
            details(card, "Đánh giá của bạn", requesterRating.score + " / 5 sao");
            if (!requesterRating.comment.isEmpty()) note(card, requesterRating.comment, R.color.sb_ink);
        } else {
            int selected = memory.getInt("rating_score_" + rental.id, 5);
            String savedComment = memory.getString("rating_comment_" + rental.id, "");
            String[] stars = {"1 ★", "2 ★", "3 ★", "4 ★", "5 ★"};
            chips(card, stars, selected - 1, idx -> {
                memory.putInt("rating_score_" + rental.id, idx + 1);
                refresh();
            });
            var input = field(card, "Nhận xét", "Chia sẻ trải nghiệm thuê đồ...", savedComment,
                    android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE, 3);
            watch(input, text -> memory.putString("rating_comment_" + rental.id, text));

            boolean submitting = vm.submittingRating(rental.id);
            TextView send = button(submitting ? "Đang gửi đánh giá..." : "Gửi đánh giá", true, () -> {
                keyboardHide(input);
                int finalScore = memory.getInt("rating_score_" + rental.id, 5);
                String finalComment = value(input);
                vm.submitTransactionRating(rental.id, finalScore, finalComment, err -> {
                    if (err == 0) {
                        memory.remove("rating_score_" + rental.id);
                        memory.remove("rating_comment_" + rental.id);
                        shortNote("Đã gửi đánh giá thành công");
                    } else {
                        shortNote("Không thể gửi đánh giá (có thể đã quá hạn 48 giờ hoặc đã đánh giá).");
                    }
                });
            });
            send.setEnabled(!submitting);
            add(card, send, 8);
        }
        add(frame.content, card, 8);
    }
}
