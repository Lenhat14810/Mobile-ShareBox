package com.example.shareboxapp.ui.transactions;

import android.text.InputType;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.Attachment;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.CaseAction;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import com.example.shareboxapp.R;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.Obligation;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.Rental;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.RentalDecision;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.RentalPhase;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.RentalProgress;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.TransactionRating;
import com.example.shareboxapp.ui.Page;
import com.example.shareboxapp.ui.RatingView;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import static com.example.shareboxapp.data.Models.*;

abstract class TransactionPage extends Page {
    TransactionPage(int layout){super(layout);}

    void liveSummary(LinearLayout card, Rental rental){
        liveSummary(card, rental, rental.status);
    }

    private void liveSummary(LinearLayout card, Rental rental, String status){
        LinearLayout topRow = row();
        Product listing = state.product(rental.productId);
        String roleText = rental.owner ? "Bạn cho thuê" : "Bạn thuê";
        if(listing != null){
            View summary = productSummary(listing, roleText);
            weight(topRow, summary);
        }else{
            TextView role = body(roleText);
            weight(topRow, role);
        }
        topRow.addView(statusBadge(status));
        add(card, topRow, 0);

        // Khối thời gian thuê gọn trong khung nền nhạt
        LinearLayout periodBox = row();
        periodBox.setBackground(shape(color(R.color.sb_tint), 12));
        periodBox.setPadding(dp(12), dp(8), dp(12), dp(8));
        TextView periodLabel = meta("Thời gian thuê");
        weight(periodBox, periodLabel);
        TextView periodValue = text(date(rental.start) + " → " + date(rental.end), 13, R.color.sb_ink, true);
        periodBox.addView(periodValue);
        add(card, periodBox, 10);

        // 2 thẻ số liệu Phí thuê & Tiền cọc đặt cạnh nhau
        LinearLayout moneyRow = row();
        LinearLayout feeBox = metricBox("Phí thuê", money(rental.fee), R.color.sb_accent);
        LinearLayout depBox = metricBox("Tiền cọc", money(rental.deposit), R.color.sb_ink);
        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(0, -2, 1);
        leftLp.setMarginEnd(dp(8));
        moneyRow.addView(feeBox, leftLp);
        moneyRow.addView(depBox, new LinearLayout.LayoutParams(0, -2, 1));
        add(card, moneyRow, 8);
    }

    private LinearLayout metricBox(String label, String amount, int tone){
        LinearLayout box = col();
        box.setBackground(shape(0x0a0f172a, 12));
        box.setPadding(dp(12), dp(8), dp(12), dp(8));
        add(box, meta(label), 0);
        add(box, text(amount, 15, tone, true), 3);
        return box;
    }

    private TextView statusBadge(String status){
        int bgColor = color(R.color.sb_tint);
        int textColor = R.color.sb_accent;
        switch(status){
            case "COMPLETED":
                bgColor = 0x1a10b981;
                textColor = R.color.sb_accent;
                break;
            case "IN_PROGRESS":
            case "ACCEPTED":
                bgColor = 0x1a265de6;
                textColor = R.color.sb_blue;
                break;
            case "PENDING":
            case "OVERDUE":
            case "HOLD":
            case "DISPUTED":
                bgColor = 0x1af59e0b;
                textColor = R.color.sb_warning;
                break;
            case "REJECTED":
            case "EXPIRED":
            case "CANCELLED":
                bgColor = 0x1464748b;
                textColor = R.color.sb_muted;
                break;
        }
        TextView badge = text(rentalStatusLabel(status), 11, textColor, true);
        badge.setBackground(shape(bgColor, 20));
        badge.setPadding(dp(10), dp(5), dp(10), dp(5));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMarginStart(dp(6));
        badge.setLayoutParams(lp);
        return badge;
    }

    private String rentalStatusLabel(String status){
        switch(status){
            case "CANCEL_PENDING": return getString(R.string.sb_case_pending);
            case "CANCELLED": return getString(R.string.sb_case_cancelled);
            case "PENDING": return "Chờ duyệt";
            case "ACCEPTED": return "Đã duyệt";
            case "IN_PROGRESS": return "Đang thuê";
            case "COMPLETED": return "Hoàn thành";
            case "OVERDUE": return "Quá hạn trả";
            case "HOLD": return getString(R.string.sb_case_hold);
            case "DISPUTED": return getString(R.string.sb_case_dispute);
            case "REJECTED": return "Đã từ chối";
            case "EXPIRED": return "Hết hạn duyệt";
            default: return status;
        }
    }

    void liveDetail(boolean payment){
        Rental rental = vm.liveRentals.get(itemId());
        if(rental == null){missing("Không tìm thấy giao dịch"); return;}
        header();
        LinearLayout summary = panel();
        RentalProgress progress = vm.rentalProgress();
        liveSummary(summary, rental, progress == null ? rental.status : progress.status);
        add(frame.content, summary, 5);
        if (!payment) renderProgress(rental, progress);
        if (!payment || (progress != null && progress.frozen)) caseControls(rental, progress);
        renderPayments(rental, progress, payment);
        if (!payment) renderRating(rental, progress == null ? rental.status : progress.status);
    }

    private Attachment selectedEvidence;
    private String selectedDispute;
    private String downloadPath;
    private final ActivityResultLauncher<String[]> pickEvidence = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri == null || !isAdded()) return;
                var resolver = requireContext().getApplicationContext().getContentResolver();
                try {
                    String mime = resolver.getType(uri);
                    if (mime == null) throw new IllegalArgumentException();
                    selectedEvidence = new Attachment(mime, () -> resolver.openInputStream(uri));
                    if (getView() != null) refresh();
                } catch (IllegalArgumentException | SecurityException invalid) {
                    shortNote(getString(R.string.sb_case_file_error));
                }
            });
    private final ActivityResultLauncher<String> saveEvidence = registerForActivityResult(
            new ActivityResultContracts.CreateDocument("application/octet-stream"), uri -> {
                if (uri == null || downloadPath == null || !isAdded()) return;
                vm.saveEvidence(downloadPath, requireContext().getContentResolver(), uri, ok -> {
                    if (isAdded()) shortNote(getString(ok ? R.string.sb_case_saved : R.string.sb_case_file_error));
                });
            });

    private void caseControls(Rental rental, RentalProgress progress) {
        if (progress == null || !progress.writeAllowed) return;
        boolean ready = !vm.rentalProgressLoading() && vm.rentalProgressReadError() == 0;
        var detail = progress.detail;
        LinearLayout card = panel();
        if ("CANCEL_PENDING".equals(progress.status) && detail != null && detail.deadline != null) {
            add(card, title(getString(R.string.sb_case_pending)), 0);
            add(card, body(detail.reason), 6);
            var format = DateTimeFormatter.ofPattern("dd/MM/uuuu HH:mm", Locale.getDefault());
            add(card, meta(getString(R.string.sb_case_deadline,
                    format.format(detail.deadline.atZoneSameInstant(ZoneId.systemDefault())))), 6);
            if (detail.canRespond) {
                for (var decision : new CaseAction[]{CaseAction.APPROVE, CaseAction.DECLINE}) {
                    boolean approve = decision == CaseAction.APPROVE;
                    int label = approve ? R.string.sb_case_approve : R.string.sb_case_decline;
                    TextView action = button(getString(label), approve, () -> new AlertDialog.Builder(requireContext())
                            .setTitle(label).setMessage(R.string.sb_case_ask)
                            .setNegativeButton(android.R.string.cancel, null)
                            .setPositiveButton(R.string.sb_case_confirm, (d,w) ->
                                    vm.updateCase(rental.id, progress.version, decision, "", "", null)).show());
                    action.setEnabled(ready);
                    add(card, action, 8);
                }
            } else add(card, meta(getString(R.string.sb_case_wait)), 6);
        } else if ("DISPUTED".equals(progress.status) && detail != null && !detail.disputeId.isEmpty()) {
            note(card, getString(R.string.sb_case_frozen), R.color.sb_warning);
            if ("UNDER_REVIEW".equals(detail.status)) add(card, title(getString(R.string.sb_case_review)), 6);
            add(card, title(detail.reason), 8);
            add(card, body(detail.description), 4);
            for (var entry : detail.evidence) {
                String actor = getString(entry.author.equals(vm.sessionUid()) ? R.string.sb_case_mine : R.string.sb_case_other);
                add(card, meta(getString(R.string.sb_case_author, actor, entry.date)), 12);
                if (!entry.description.isEmpty()) add(card, body(entry.description), 4);
                if (!entry.path.isEmpty()) {
                    add(card, button(getString(R.string.sb_case_save), false, () -> {
                        downloadPath = entry.path;
                        saveEvidence.launch(entry.path.substring(entry.path.lastIndexOf('/') + 1));
                    }), 6);
                }
            }
            if ("OPEN".equals(detail.status) || "UNDER_REVIEW".equals(detail.status)) {
                add(card, meta(getString(R.string.sb_case_hint)), 8);
                boolean attached = selectedEvidence != null && detail.disputeId.equals(selectedDispute);
                if (attached) add(card, body(getString(R.string.sb_case_attached)), 6);
                add(card, button(getString(attached ? R.string.sb_case_remove : R.string.sb_case_attach), false, () -> {
                    if (attached) {
                        selectedEvidence = null;
                        refresh();
                    } else {
                        selectedDispute = detail.disputeId;
                        pickEvidence.launch(new String[]{"image/jpeg","image/png","image/webp","application/pdf"});
                    }
                }), 8);
                int label = attached ? R.string.sb_case_submit : R.string.sb_case_note;
                TextView send = button(getString(label), true, () -> caseDialog(rental, progress, label,
                        CaseAction.EVIDENCE, attached ? selectedEvidence : null));
                send.setEnabled(ready);
                add(card, send, 8);
            }
        } else {
            boolean withdraw = "PENDING".equals(progress.status) && !rental.owner && !progress.responseOverdue;
            boolean cancel = "ACCEPTED".equals(progress.status) && !progress.ownerHandover && !progress.requesterHandover;
            boolean dispute = "IN_PROGRESS".equals(progress.status) || "OVERDUE".equals(progress.status)
                    || "HOLD".equals(progress.status);
            if (!dispute && (!(withdraw || cancel) || progress.frozen)) return;
            int label = dispute ? R.string.sb_case_open : withdraw ? R.string.sb_case_withdraw : R.string.sb_case_cancel;
            TextView action = button(getString(label), false, () -> caseDialog(rental, progress, label,
                    dispute ? CaseAction.DISPUTE : CaseAction.CANCEL, null));
            action.setEnabled(ready);
            add(card, action, 0);
        }
        add(frame.content, card, 8);
    }

    private void caseDialog(Rental rental, RentalProgress progress, int label, CaseAction action, Attachment attachment) {
        LinearLayout form = panel();
        boolean evidence = action == CaseAction.EVIDENCE;
        var reason = evidence ? null : field(form, getString(R.string.sb_case_reason), "", "", InputType.TYPE_CLASS_TEXT, 1);
        var description = action == CaseAction.CANCEL ? null : field(form, getString(R.string.sb_case_description),
                "", "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE, 3);
        if (reason != null) reason.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(500)});
        if (description != null) description.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(2000)});
        AlertDialog dialog = new AlertDialog.Builder(requireContext()).setTitle(label).setView(form)
                .setNegativeButton(android.R.string.cancel, null).setPositiveButton(R.string.sb_case_send, null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String why = reason == null ? "" : value(reason).trim();
            String text = description == null ? "" : value(description).trim();
            if (reason != null && why.isEmpty()) { reason.setError(getString(R.string.sb_case_invalid)); return; }
            if (description != null && text.isEmpty() && attachment == null) {
                description.setError(getString(R.string.sb_case_invalid));
                return;
            }
            vm.updateCase(rental.id, progress.version, action, why, text, attachment);
            selectedEvidence = null;
            dialog.dismiss();
        });
    }

    private int paymentLabel(String type) {
        switch (type) {
            case "RENTAL_REFUND": return R.string.sb_case_refund;
            case "RENTAL_FEE": return R.string.sb_pay_fee;
            case "DEPOSIT": return R.string.sb_pay_deposit;
            case "DEPOSIT_REFUND": return R.string.sb_pay_refund;
            case "DEPOSIT_DEDUCTION": return R.string.sb_pay_deduction;
            default: return R.string.sb_pay_other;
        }
    }

    private void renderPayments(Rental rental, RentalProgress progress, boolean standalone) {
        if (standalone) {
            int error = vm.rentalProgressReadError() != 0 ? vm.rentalProgressReadError() : vm.rentalProgressWriteError();
            if (error != 0) {
                add(frame.content, meta(getString(error)), 8);
                add(frame.content, button(getString(R.string.sb_pay_retry), false, vm::retryRentalProgress), 8);
            }
        }
        if (progress == null || progress.payments.isEmpty()) {
            if (standalone && !vm.rentalProgressLoading()) add(frame.content, meta(getString(R.string.sb_pay_empty)), 8);
            return;
        }
        LinearLayout paymentHeader = row();
        weight(paymentHeader, title(getString(R.string.sb_pay_heading)));
        if (!standalone) {
            TextView view = textAction(getString(R.string.sb_pay_view), () -> open(R.id.payment, rental.id));
            view.setMinHeight(dp(48));
            paymentHeader.addView(view);
        }
        add(frame.content, paymentHeader, 12);
        add(frame.content, meta(getString(R.string.sb_pay_notice)), 4);
        boolean writable = progress.writeAllowed && !progress.frozen && !vm.rentalProgressLoading()
                && vm.rentalProgressReadError() == 0 && !"CANCEL_PENDING".equals(progress.status);
        boolean depositReceived = false;
        boolean splitRecorded = false;
        for (var item : progress.payments) {
            boolean confirmed = "CONFIRMED".equals(item.status);
            boolean pending = "PENDING".equals(item.status);
            depositReceived |= confirmed && "DEPOSIT".equals(item.type);
            splitRecorded |= "DEPOSIT_REFUND".equals(item.type) || "DEPOSIT_DEDUCTION".equals(item.type);
            LinearLayout card = panel();
            details(card, getString(paymentLabel(item.type)), money(item.amount));
            int status = confirmed ? R.string.sb_pay_confirmed : pending ? R.string.sb_pay_pending
                    : "CANCELLED".equals(item.status) ? R.string.sb_pay_cancelled : R.string.sb_pay_frozen;
            TextView badge = text(getString(R.string.sb_pay_detail,
                    getString(item.payable ? R.string.sb_pay_payer : R.string.sb_pay_payee), getString(status)),
                    12, confirmed ? R.color.sb_success : R.color.sb_ink, true);
            badge.setBackground(shape(color(R.color.sb_tint), 16));
            badge.setPadding(dp(10), dp(5), dp(10), dp(5));
            add(card, badge, 6);
            if (confirmed && !item.method.isEmpty()) {
                int method = "CASH".equals(item.method) ? R.string.sb_pay_cash
                        : "BANK_TRANSFER".equals(item.method) ? R.string.sb_pay_bank : R.string.sb_pay_deducted;
                add(card, meta(getString(method)), 6);
            }
            if (!item.note.isEmpty()) add(card, meta(item.note), 4);
            if (pending && item.payeeId.equals(vm.sessionUid()) && progress.writeAllowed && !progress.frozen
                    && !"CANCEL_PENDING".equals(progress.status) && !"DEPOSIT_DEDUCTION".equals(item.type)
                    && (!"CANCELLED".equals(progress.status) || "RENTAL_REFUND".equals(item.type)
                        || "DEPOSIT_REFUND".equals(item.type))
                    && paymentLabel(item.type) != R.string.sb_pay_other) {
                TextView action = button(getString(R.string.sb_pay_confirm), true,
                        () -> confirmReceipt(rental, progress, item));
                action.setEnabled(writable);
                add(card, action, 8);
            }
            add(frame.content, card, 8);
        }
        if (rental.owner && "COMPLETED".equals(progress.status) && progress.ownerReturn && progress.requesterReturn
                && depositReceived && !splitRecorded && !progress.frozen && progress.writeAllowed) {
            TextView action = button(getString(R.string.sb_pay_settle), true, () -> settle(rental, progress));
            action.setEnabled(writable);
            add(frame.content, action, 8);
        }
    }

    private void confirmReceipt(Rental rental, RentalProgress progress, Obligation item) {
        LinearLayout form = panel();
        add(form, body(getString(R.string.sb_pay_received, money(item.amount), getString(paymentLabel(item.type)))), 4);
        add(form, meta(getString(R.string.sb_pay_method)), 8);
        android.widget.RadioGroup methods = new android.widget.RadioGroup(requireContext());
        for (int label : new int[]{R.string.sb_pay_cash, R.string.sb_pay_bank}) {
            android.widget.RadioButton choice = new android.widget.RadioButton(requireContext());
            choice.setText(label);
            choice.setId(View.generateViewId());
            choice.setMinHeight(dp(48));
            methods.addView(choice);
        }
        add(form, methods, 4);
        var note = field(form, getString(R.string.sb_pay_note), "", "", InputType.TYPE_CLASS_TEXT, 1);
        note.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(500)});
        AlertDialog dialog = new AlertDialog.Builder(requireContext()).setTitle(R.string.sb_pay_confirm)
                .setView(form).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.sb_pay_confirm, (d, which) -> {
                    String method = methods.getCheckedRadioButtonId() == methods.getChildAt(0).getId() ? "CASH" : "BANK_TRANSFER";
                    vm.confirmPayment(rental.id, progress.version, item.remoteId, method, value(note));
                }).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
        methods.setOnCheckedChangeListener((group, checked) ->
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(checked != View.NO_ID));
    }

    private void settle(Rental rental, RentalProgress progress) {
        LinearLayout form = panel();
        add(form, body(getString(R.string.sb_pay_balance, money(rental.deposit))), 4);
        var refund = field(form, getString(R.string.sb_pay_amount), "", Long.toString(rental.deposit),
                InputType.TYPE_CLASS_NUMBER, 1);
        TextView split = body(getString(R.string.sb_pay_split, money(rental.deposit), money(0)));
        add(form, split, 6);
        var note = field(form, getString(R.string.sb_pay_note), "", "", InputType.TYPE_CLASS_TEXT, 1);
        note.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(500)});
        AlertDialog dialog = new AlertDialog.Builder(requireContext()).setTitle(R.string.sb_pay_settle)
                .setView(form).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.sb_pay_settle, null).show();
        watch(refund, input -> {
            long amount = refundAmount(input);
            boolean valid = amount >= 0 && amount <= rental.deposit;
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(valid);
            split.setText(valid ? getString(R.string.sb_pay_split, money(amount), money(rental.deposit - amount))
                    : getString(R.string.sb_pay_invalid));
        });
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            long amount = refundAmount(value(refund));
            if (amount < 0 || amount > rental.deposit) return;
            vm.settleDeposit(rental.id, progress.version, amount, rental.deposit - amount, value(note));
            dialog.dismiss();
        });
    }

    private long refundAmount(String input) {
        try { return Long.parseLong(input); }
        catch (NumberFormatException invalid) { return -1; }
    }

    private void renderProgress(Rental rental, RentalProgress progress){
        LinearLayout card = panel();
        LinearLayout headerRow = row();
        TextView heading = text("Tiến độ giao dịch", 15, R.color.sb_ink, true);
        weight(headerRow, heading);

        boolean loading = vm.rentalProgressLoading();
        TextView refreshLink = textAction(loading ? "Đang tải..." : "Làm mới", vm::retryRentalProgress);
        refreshLink.setMinHeight(dp(34));
        refreshLink.setEnabled(!loading);
        headerRow.addView(refreshLink);
        add(card, headerRow, 0);

        int readError = vm.rentalProgressReadError();
        int writeError = vm.rentalProgressWriteError();
        if(progress != null){
            boolean busy = loading || readError != 0;
            if(progress.awaitingOwnerResponse()){
                renderOwnerResponse(card, rental, progress, busy);
            }else if("ACCEPTED".equals(progress.status) || progress.ownerHandover || progress.requesterHandover){
                renderTimeline(card, rental, progress, busy);
            }
            if(!progress.writeAllowed && (progress.awaitingOwnerResponse() || "ACCEPTED".equals(progress.status)
                    || "IN_PROGRESS".equals(progress.status) || "OVERDUE".equals(progress.status))){
                note(card, getString(R.string.sb_rental_write_unavailable), R.color.sb_muted);
            }
            if(progress.frozen && writeError != R.string.sb_rental_progress_frozen){
                note(card, getString(R.string.sb_rental_progress_frozen), R.color.sb_warning);
            }
        }
        if(writeError != 0) note(card, getString(writeError), R.color.sb_warning);
        if(readError != 0 && readError != writeError) note(card, getString(readError), R.color.sb_warning);
        add(frame.content, card, 8);
    }

    private void renderTimeline(LinearLayout card, Rental rental, RentalProgress progress, boolean busy){
        boolean handoverDone = progress.ownerHandover && progress.requesterHandover;
        boolean returnDone = progress.ownerReturn && progress.requesterReturn;

        // Chặng 1: Bàn giao đồ
        addTimelineStep(card, 1, "Bàn giao đồ",
                progress.ownerHandover, progress.requesterHandover,
                handoverDone, true, true);
        addConfirmAction(card, rental, progress, RentalPhase.HANDOVER, busy);

        // Chặng 2: Trả đồ (chỉ mở khóa sau khi hoàn tất bàn giao)
        addTimelineStep(card, 2, "Trả đồ & hoàn tất",
                progress.ownerReturn, progress.requesterReturn,
                returnDone, handoverDone, false);
        if(handoverDone){
            addConfirmAction(card, rental, progress, RentalPhase.RETURN, busy);
        }
    }

    private void addTimelineStep(LinearLayout card, int stepNumber, String titleText,
                                 boolean ownerDone, boolean requesterDone,
                                 boolean stepCompleted, boolean stepActive, boolean showConnector){
        LinearLayout container = row();
        container.setGravity(Gravity.TOP);

        // Cột trái: Nút tròn trạng thái + đường kẻ nối xuống bước sau
        LinearLayout rail = col();
        rail.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView dot = text(stepCompleted ? "✓" : Integer.toString(stepNumber), 12,
                stepCompleted || stepActive ? R.color.sb_paper : R.color.sb_muted, true);
        dot.setGravity(Gravity.CENTER);
        int dotColor = stepCompleted ? color(R.color.sb_accent)
                : (stepActive ? color(R.color.sb_blue) : 0x2264748b);
        if(!stepCompleted && !stepActive) dot.setTextColor(color(R.color.sb_muted));
        else dot.setTextColor(WHITE);
        dot.setBackground(shape(dotColor, 100));
        rail.addView(dot, new LinearLayout.LayoutParams(dp(26), dp(26)));

        if(showConnector){
            View line = new View(requireContext());
            line.setBackgroundColor(stepCompleted ? color(R.color.sb_accent) : 0x2264748b);
            LinearLayout.LayoutParams lineLp = new LinearLayout.LayoutParams(dp(2), dp(46));
            lineLp.topMargin = dp(4);
            lineLp.bottomMargin = dp(4);
            rail.addView(line, lineLp);
        }
        container.addView(rail, new LinearLayout.LayoutParams(dp(30), -2));

        // Cột phải: Nội dung xác nhận của 2 bên
        LinearLayout bodyCol = col();
        bodyCol.setPaddingRelative(dp(10), dp(2), 0, dp(4));
        TextView stepTitle = text(titleText, 14, stepActive ? R.color.sb_ink : R.color.sb_muted, true);
        add(bodyCol, stepTitle, 0);

        addParticipantPill(bodyCol, getString(R.string.sb_rental_owner), ownerDone);
        addParticipantPill(bodyCol, getString(R.string.sb_rental_requester), requesterDone);

        weight(container, bodyCol);
        add(card, container, stepNumber == 1 ? 8 : 2);
    }

    private void addParticipantPill(LinearLayout parent, String roleLabel, boolean recorded){
        LinearLayout line = row();
        TextView role = meta(roleLabel);
        weight(line, role);

        TextView status = text(recorded ? "✓ Đã xác nhận" : "Chờ xác nhận", 11,
                recorded ? R.color.sb_accent : R.color.sb_muted, recorded);
        status.setBackground(shape(recorded ? 0x1610b981 : 0x1064748b, 12));
        status.setPadding(dp(8), dp(3), dp(8), dp(3));
        line.addView(status);
        add(parent, line, 5);
    }

    private void addConfirmAction(LinearLayout card, Rental rental, RentalProgress progress,
                                  RentalPhase phase, boolean busy){
        if(!progress.canConfirm(phase, rental.owner)) return;
        boolean handover = phase == RentalPhase.HANDOVER;
        int action = handover
                ? (rental.owner ? R.string.sb_rental_owner_handover : R.string.sb_rental_requester_handover)
                : (rental.owner ? R.string.sb_rental_owner_return : R.string.sb_rental_requester_return);
        TextView confirm = button(getString(action), true, () -> new AlertDialog.Builder(requireContext())
                .setTitle(action)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.sb_rental_confirm, (dialog, which) ->
                        vm.confirmRentalProgress(rental.id, phase, progress.version))
                .show());
        confirm.setEnabled(!busy);
        add(card, confirm, 8);
    }

    private void renderOwnerResponse(LinearLayout card, Rental rental, RentalProgress progress, boolean busy){
        if(progress.responseDeadline != null){
            DateTimeFormatter format = DateTimeFormatter.ofPattern("HH:mm dd/MM/uuuu z", Locale.forLanguageTag("vi-VN"))
                    .withZone(ZoneId.of("Asia/Ho_Chi_Minh"));
            details(card, getString(R.string.sb_rental_response_deadline), format.format(progress.responseDeadline));
        }
        if(progress.responseOverdue){
            note(card, getString(R.string.sb_rental_response_overdue), R.color.sb_warning);
            addDecision(card, rental, progress, RentalDecision.EXPIRE, R.string.sb_rental_record_expired, busy);
            return;
        }
        note(card, getString(rental.owner ? R.string.sb_rental_owner_request : R.string.sb_rental_request_wait),
                R.color.sb_muted);
        addDecision(card, rental, progress, RentalDecision.APPROVE, R.string.sb_rental_approve, busy);
        addDecision(card, rental, progress, RentalDecision.DECLINE, R.string.sb_rental_decline, busy);
    }

    private void addDecision(LinearLayout card, Rental rental, RentalProgress progress, RentalDecision decision,
                             int label, boolean busy){
        if(!progress.canDecide(decision, rental.owner)) return;
        TextView action = button(getString(label), decision == RentalDecision.APPROVE, () -> new AlertDialog.Builder(requireContext())
                .setTitle(label)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.sb_rental_confirm, (dialog, which) ->
                        vm.resolveRentalRequest(rental.id, decision, progress.version))
                .show());
        action.setEnabled(!busy);
        add(card, action, 8);
    }

    private void renderRating(Rental rental, String status){
        if(!"COMPLETED".equals(status)) return;

        var ratings = vm.transactionRatings(rental.id);
        if(ratings == null){
            vm.loadTransactionRatings(rental.id);
            if(!rental.owner){
                LinearLayout card = panel();
                add(card, text("Đánh giá giao dịch", 15, R.color.sb_ink, true), 0);
                note(card, "Đang tải thông tin đánh giá...", R.color.sb_muted);
                add(frame.content, card, 8);
            }
            return;
        }

        TransactionRating requesterRating = null;
        for(var r : ratings){
            if(rental.requesterId.equals(r.reviewerId)){
                requesterRating = r;
                break;
            }
        }

        // Chủ đồ: chỉ xem đánh giá từ người thuê (không có form đánh giá)
        if(rental.owner){
            if(requesterRating == null) return;
            LinearLayout card = panel();
            add(card, text("Đánh giá từ người thuê", 15, R.color.sb_ink, true), 0);
            add(card, RatingView.stars(this, requesterRating.score), 8);
            if(!requesterRating.comment.isEmpty()){
                note(card, "“" + requesterRating.comment + "”", R.color.sb_ink);
            }
            add(frame.content, card, 8);
            return;
        }

        // Người thuê: xem đánh giá đã gửi hoặc chọn sao trực quan để gửi
        LinearLayout card = panel();
        add(card, text("Đánh giá giao dịch", 15, R.color.sb_ink, true), 0);
        if(requesterRating != null){
            add(card, RatingView.stars(this, requesterRating.score), 8);
            if(!requesterRating.comment.isEmpty()){
                note(card, "“" + requesterRating.comment + "”", R.color.sb_ink);
            }
        }else{
            add(card, meta("Trải nghiệm của bạn với sản phẩm và chủ đồ thế nào?"), 4);
            int selected = memory.getInt("rating_score_" + rental.id, 5);
            String savedComment = memory.getString("rating_comment_" + rental.id, "");
            add(card, RatingView.interactive(this, selected, score -> {
                memory.putInt("rating_score_" + rental.id, score);
                refresh();
            }), 10);

            var input = field(card, "Nhận xét (tùy chọn)", "Chia sẻ thêm về tình trạng đồ, sự đúng hẹn...", savedComment,
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE, 3);
            watch(input, text -> memory.putString("rating_comment_" + rental.id, text));

            boolean submitting = vm.submittingRating(rental.id);
            TextView send = button(submitting ? "Đang gửi đánh giá..." : "Gửi đánh giá", true, () -> {
                keyboardHide(input);
                int finalScore = memory.getInt("rating_score_" + rental.id, 5);
                String finalComment = value(input);
                vm.submitTransactionRating(rental.id, finalScore, finalComment, err -> {
                    if(err == 0){
                        memory.remove("rating_score_" + rental.id);
                        memory.remove("rating_comment_" + rental.id);
                        shortNote("Đã gửi đánh giá thành công");
                    }else{
                        shortNote("Không thể gửi đánh giá (có thể đã quá hạn 48 giờ hoặc đã đánh giá).");
                    }
                });
            });
            send.setEnabled(!submitting);
            add(card, send, 10);
        }
        add(frame.content, card, 8);
    }
}