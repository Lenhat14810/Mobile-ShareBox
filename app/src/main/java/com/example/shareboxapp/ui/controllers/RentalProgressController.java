package com.example.shareboxapp.ui.controllers;

import com.example.shareboxapp.R;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.Rental;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.RentalDecision;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.RentalPhase;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.RentalProgress;
import com.example.shareboxapp.data.supabase.api.ApiFailure;
import com.example.shareboxapp.data.supabase.api.SupabaseRealtime;
import com.example.shareboxapp.ui.SupabaseSessionViewModel;
import java.util.LinkedHashMap;
import java.util.Map;

public final class RentalProgressController {
    public final Map<Integer, Rental> liveRentals = new LinkedHashMap<>();
    private final SupabaseRealtime rentalRealtime = new SupabaseRealtime(
        this::loadRentalProgress, this::connectRentalRealtime, connected -> {});
    private final SupabaseRealtime evidenceRealtime = new SupabaseRealtime(
            this::loadRentalProgress, this::connectRentalRealtime, connected -> {});
    private String subscribedDispute;
    private final Runnable onStateChanged;

    private SupabaseSessionViewModel auth;
    private SupabaseDataRepository data;
    private String sessionUid;

    private int activeRental;
    private long rentalScope;
    private boolean rentalProgressLoading, rentalProgressDirty, rentalRealtimeAuthLoading;
    private boolean rentalExpiryAttempted;
    private int rentalProgressReadError, rentalProgressWriteError;
    private RentalProgress rentalProgress;

    public RentalProgressController(Runnable onStateChanged) {
        this.onStateChanged = onStateChanged;
    }

    public void bindSession(SupabaseSessionViewModel auth, SupabaseDataRepository data, String sessionUid) {
        this.auth = auth;
        this.data = data;
        this.sessionUid = sessionUid;
    }

    public void reset() {
        rentalScope++;
        rentalRealtime.close();
        evidenceRealtime.close();
        subscribedDispute = null;
        activeRental = 0;
        rentalProgress = null;
        rentalProgressReadError = 0;
        rentalProgressWriteError = 0;
        rentalProgressLoading = false;
        rentalProgressDirty = false;
        rentalRealtimeAuthLoading = false;
        rentalExpiryAttempted = false;
    }

    public void clearAll() {
        reset();
        pendingLists = 0;
        liveRentals.clear();
    }

    public void openRentalProgress(int id) {
        if (activeRental == id) return;
        reset();
        activeRental = id;
        if (liveRentals.containsKey(id)) loadRentalProgress();
        else refreshRentals(null);
    }

    public void closeRentalProgress(int id) {
        if (activeRental == id) reset();
    }

    public RentalProgress rentalProgress() { return rentalProgress; }
    public boolean rentalProgressLoading() { return rentalProgressLoading; }
    public int rentalProgressReadError() { return rentalProgressReadError; }
    public int rentalProgressWriteError() { return rentalProgressWriteError; }

    public void retryRentalProgress() {
        rentalProgressWriteError = 0;
        loadRentalProgress();
    }

    private void connectRentalRealtime() {
        var rental = liveRentals.get(activeRental);
        if (data == null || auth == null || rental == null || rentalProgress == null || rentalRealtimeAuthLoading) return;
        rentalRealtimeAuthLoading = true;
        long scope = rentalScope;
        auth.loadData(sessionUid, token -> token, (token, error) -> {
            if (scope != rentalScope) return;
            rentalRealtimeAuthLoading = false;
            if (error == null) {
                rentalRealtime.authenticateRental(token, rental.remoteId);
                if (subscribedDispute != null) evidenceRealtime.authenticateEvidence(token, subscribedDispute);
            } else rentalRealtime.retryLater();
        });
    }

    public void loadRentalProgress() {
        var rental = liveRentals.get(activeRental);
        if (data == null || auth == null || rental == null) return;
        if (rentalProgressLoading) {
            rentalProgressDirty = true;
            return;
        }
        SupabaseDataRepository source = data;
        long scope = rentalScope;
        rentalProgressLoading = true;
        onStateChanged.run();
        String uid = sessionUid;
        auth.loadData(uid, token -> source.rentalProgress(token, rental.remoteId, uid), (result, error) -> {
            if (scope != rentalScope) return;
            rentalProgressLoading = false;
            if (error == null) {
                boolean first = rentalProgress == null;
                rentalProgress = result;
                rentalProgressReadError = 0;
                String dispute = result.detail == null || result.detail.disputeId.isEmpty() ? null : result.detail.disputeId;
                if (!java.util.Objects.equals(dispute, subscribedDispute)) {
                    evidenceRealtime.close();
                    subscribedDispute = dispute;
                    connectRentalRealtime();
                } else if (first) connectRentalRealtime();
                if (result.canDecide(RentalDecision.EXPIRE, rental.owner) && !rentalExpiryAttempted) {
                    rentalExpiryAttempted = true;
                    resolveRentalRequest(rental.id, RentalDecision.EXPIRE, result.version);
                    return;
                }
            } else {
                rentalProgressReadError = rentalProgressError(error);
            }
            onStateChanged.run();
            if (rentalProgressDirty) {
                rentalProgressDirty = false;
                loadRentalProgress();
            }
        });
    }

    public void confirmRentalProgress(int id, RentalPhase phase, int expectedVersion) {
        var rental = liveRentals.get(id);
        if (rental == null || rentalProgress == null || !rentalProgress.canConfirm(phase, rental.owner)) return;
        runRentalProgressWrite(id, expectedVersion,
            (source, token, remote, version) -> source.confirmRentalProgress(token, remote, phase, version));
    }

    public void resolveRentalRequest(int id, RentalDecision decision, int expectedVersion) {
        var rental = liveRentals.get(id);
        if (rental == null || rentalProgress == null || !rentalProgress.canDecide(decision, rental.owner)) return;
        runRentalProgressWrite(id, expectedVersion,
            (source, token, remote, version) -> source.resolveRentalRequest(token, remote, decision, version));
    }

    public void updateCase(int id, int version, SupabaseDataRepository.CaseAction action,
                           String reason, String description, SupabaseDataRepository.Attachment attachment) {
        RentalProgress current = rentalProgress;
        if (current == null || !current.writeAllowed) return;
        String uid = sessionUid;
        String disputeId = current.detail == null ? "" : current.detail.disputeId;
        if (action == SupabaseDataRepository.CaseAction.EVIDENCE && disputeId.isEmpty()) return;
        runRentalProgressWrite(id, version, (source, token, remote, expected) -> {
            source.updateCase(token, uid, remote, expected, action, reason, description, disputeId, attachment);
            return current;
        });
    }

    public void confirmPayment(int id, int version, String obligation, String method, String note) {
        if (rentalProgress == null || rentalProgress.frozen || !rentalProgress.writeAllowed) return;
        boolean allowed = rentalProgress.payments.stream().anyMatch(row -> row.remoteId.equals(obligation)
                && row.payeeId.equals(sessionUid) && "PENDING".equals(row.status));
        if (!allowed) return;
        RentalProgress current = rentalProgress;
        runRentalProgressWrite(id, version, (source, token, remote, ignored) -> {
            source.confirmPayment(token, remote, obligation, method, note);
            return current;
        });
    }

    public void settleDeposit(int id, int version, long refund, long deduction, String note) {
        Rental rental = liveRentals.get(id);
        RentalProgress current = rentalProgress;
        if (rental == null || !rental.owner || current == null || !current.writeAllowed || current.frozen
                || !current.ownerReturn || !current.requesterReturn || !"COMPLETED".equals(current.status)) return;
        runRentalProgressWrite(id, version, (source, token, remote, ignored) -> {
            source.settleDeposit(token, remote, refund, deduction, note);
            return current;
        });
    }

    @FunctionalInterface
    private interface RentalProgressWrite {
        RentalProgress run(SupabaseDataRepository source, String token, String transactionId, int version) throws Exception;
    }

    private void runRentalProgressWrite(int id, int expectedVersion, RentalProgressWrite write) {
        var rental = liveRentals.get(id);
        if (data == null || auth == null || id != activeRental || rental == null || rentalProgress == null
                || rentalProgressLoading || rentalProgressReadError != 0) return;
        if (rentalProgress.version != expectedVersion) {
            rentalProgressWriteError = R.string.sb_rental_progress_changed;
            onStateChanged.run();
            return;
        }
        SupabaseDataRepository source = data;
        long scope = rentalScope;
        rentalProgressLoading = true;
        rentalProgressWriteError = 0;
        onStateChanged.run();
        auth.loadData(sessionUid, token -> write.run(source, token, rental.remoteId, expectedVersion), (result, error) -> {
            if (scope != rentalScope) return;
            rentalProgressLoading = false;
            rentalProgressDirty = false;
            if (error == null) {
                rentalProgress = result;
                refreshRentals(null);
            } else {
                rentalProgressWriteError = rentalProgressError(error);
            }
            loadRentalProgress();
        });
    }

    private int pendingLists;
    private long listRequest, listApplied;
    public boolean loadingRentals() { return pendingLists > 0 && liveRentals.isEmpty(); }

    public void refreshRentals(Runnable onError) {
        refreshRentals(onError, null);
    }

    public void refreshRentals(Runnable onError, Runnable onLoaded) {
        SupabaseDataRepository source = data;
        if (source == null || auth == null) return;
        String uid = sessionUid;
        long request = ++listRequest;
        pendingLists++;
        if (liveRentals.isEmpty()) onStateChanged.run();
        auth.loadData(uid, token -> source.rentals(token, uid), (value, error) -> {
            if (source != data) return;
            pendingLists--;
            if (error == null && request > listApplied) {
                listApplied = request;
                liveRentals.clear();
                liveRentals.putAll(value);
                if (activeRental != 0 && rentalProgress == null) loadRentalProgress();
            } else if (error != null && onError != null) {
                onError.run();
            }
            onStateChanged.run();
            if (error == null && onLoaded != null) onLoaded.run();
        });
    }

    private static int rentalProgressError(Exception error) {
        if (error instanceof ApiFailure) {
            String code = ((ApiFailure) error).code;
            if ("case_invalid".equals(code)) return R.string.sb_case_invalid;
            if ("case_file_failed".equals(code)) return R.string.sb_case_file_error;
            if ("payment_invalid".equals(code)) return R.string.sb_pay_invalid;
            if ("payment_conflict".equals(code)) return R.string.sb_pay_conflict;
            if ("rental_progress_unavailable".equals(code) || "PGRST202".equals(code))
                return R.string.sb_rental_progress_unavailable;
            if ("rental_progress_frozen".equals(code)) return R.string.sb_rental_progress_frozen;
            if ("rental_write_not_enabled".equals(code)) return R.string.sb_rental_write_unavailable;
            if ("chat_rent_unavailable".equals(code)) return R.string.sb_chat_rent_unavailable;
            if ("rental_progress_conflict".equals(code) || "rental_response_not_due".equals(code))
                return R.string.sb_rental_progress_changed;
        }
        return R.string.sb_rental_progress_failed;
    }
}