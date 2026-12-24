package com.example.shareboxapp.ui;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import com.example.shareboxapp.R;
import com.example.shareboxapp.ui.notifications.ShareBoxSystemNotifier;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.ChatHistory;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.ChatImageSource;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.ChatInboxAction;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.ChatMessage;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.Recommendation;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.RentalDecision;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.RentalPhase;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.RentalProgress;
import com.example.shareboxapp.data.supabase.SupabaseSessionRepository.Account;
import com.example.shareboxapp.data.supabase.api.ApiFailure;
import com.example.shareboxapp.data.supabase.api.SupabaseRealtime;
import com.example.shareboxapp.ui.controllers.AssistantController;
import com.example.shareboxapp.ui.controllers.ChatController;
import com.example.shareboxapp.ui.controllers.RentalProgressController;
import static com.example.shareboxapp.data.Models.*;
import org.json.JSONException;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;

public final class ShareBoxViewModel extends ViewModel {
    public static final int MAX_ASSISTANT_MESSAGE_LENGTH = 500;

    public State state = new State();
    private String sessionUid;
    private SupabaseSessionViewModel auth;
    private SupabaseDataRepository data;
    private SupabaseDataRepository.Catalog catalog;
    private SupabaseDataRepository.Inbox inbox;
    private final ShareBoxSystemNotifier systemNotifier = new ShareBoxSystemNotifier();
    private boolean noticeLoading, noticeDirty;
    private int noticeScope;
    private final List<Consumer<Boolean>> noticeCallbacks = new ArrayList<>();
    private long catalogAt, noticesAt, resumedAt, catalogRevision;
    private int catalogError, noticeError;
    public long catalogRevision() { return catalogRevision; }
    public int catalogError() { return catalogError; }
    public boolean loadingNotices() { return noticeLoading && inbox == null; }
    public int noticeError() { return noticeError; }
    public int rentalListError() { return rentalController.listError(); }
    public void ensureCatalog() {
        if (catalog == null || stale(catalogAt)) refreshCatalog();
    }
    public void ensureNotifications() {
        if (inbox == null || stale(noticesAt)) refreshNotifications(null);
    }
    public void resumeData() {
        if (stale(resumedAt)) reload();
    }
    private static boolean stale(long time) {
        return time == 0 || android.os.SystemClock.elapsedRealtime() - time >= 30_000;
    }

    public Notice notificationTarget(String remote) {
        if (inbox == null) return null;
        for (Notice notice : inbox.notices) {
            if (remote.equals(inbox.noticeIds.get(notice.id))) return notice;
        }
        return null;
    }

    private final MutableLiveData<State> live = new MutableLiveData<>(state);
    private final MutableLiveData<Integer> cloud = new MutableLiveData<>(0);
    private final MutableLiveData<Integer> feedback = new MutableLiveData<>();

    private final RentalProgressController rentalController = new RentalProgressController(this::cloudChanged);
    private final AssistantController assistantController = new AssistantController(() -> state, () -> catalog);
    public final Map<Integer, SupabaseDataRepository.Rental> liveRentals = rentalController.liveRentals;
    private final ChatController chatController = new ChatController(
            () -> state, () -> catalog, liveRentals, feedback, this::cloudChanged);
    
    private boolean noticeRealtimeAuthLoading;
    private final SupabaseRealtime noticeRealtime = new SupabaseRealtime(
            this::onLiveNoticeArrived,
            this::connectNoticeRealtime,
            connected -> {}
    );

    private final Set<Integer> favoriteWrites = new HashSet<>();
    private boolean catalogLoading;
    private int catalogWrites;
    private final Map<String, List<Consumer<SupabaseDataRepository.ProductFeedback>>> reviewRequests = new LinkedHashMap<>();
    private final List<Consumer<Boolean>> catalogRefreshCallbacks = new ArrayList<>();
    private boolean listingCategoriesLoading;
    private final MutableLiveData<ListingCategories> listingCategories = new MutableLiveData<>();

    public LiveData<State> changes() { return live; }
    public void changed() { live.setValue(state); }

    public void attach(SupabaseSessionViewModel auth) {
        this.auth = auth;
        rentalController.bindSession(auth, data, sessionUid);
        assistantController.bindSession(auth, data, sessionUid);
        chatController.bindSession(auth, data, sessionUid);
    }

    public LiveData<Integer> cloudChanges() { return cloud; }
    public LiveData<Integer> cloudFeedback() { return feedback; }
    public void clearFeedback() { feedback.setValue(null); }
    public boolean initialCatalogLoading() {
        return catalog == null && catalogLoading;
    }
    public void retryNotifications() { refreshNotifications(null); }
    private void cloudChanged() { changed(); cloud.setValue(cloud.getValue() + 1); }

    // =========================================================================
    // BOX CHAT & REALTIME (DELEGATED TO ChatController)
    // =========================================================================

    public boolean updatingInbox() { return chatController.updatingInbox(); }
    public void ensureChats() { chatController.ensureChats(); }
    public void reloadChats() { chatController.reloadChats(); }
    public void reloadChats(Consumer<Boolean> done) { chatController.reloadChats(done); }
    public void updateChatInbox(int id, ChatInboxAction action, int successMessage) {
        chatController.updateChatInbox(id, action, successMessage);
    }
    public LiveData<Integer> typingPeer() { return chatController.typingPeer(); }
    public void composing(int id,boolean active) { chatController.composing(id,active); }
    public void openLiveChat(int id) { chatController.openLiveChat(id); }
    public void closeLiveChat(int id) { chatController.closeLiveChat(id); }
    public void retryLiveChat() { chatController.retryLiveChat(); }
    public void refreshLiveChat(int id, Consumer<Boolean> done) { chatController.refreshLiveChat(id, done); }
    public boolean realtimeFailed() { return chatController.realtimeFailed(); }
    public boolean chatsFailed() { return chatController.chatsFailed(); }
    public boolean loadingChats() { return chatController.loadingChats(); }
    public ChatHistory chatHistory(int id) { return chatController.chatHistory(id); }
    public int chatHistoryError(int id) { return chatController.chatHistoryError(id); }
    public boolean chatReadNeedsRetry(int id) { return chatController.chatReadNeedsRetry(id); }
    public boolean loadingChatHistory(int id) { return chatController.loadingChatHistory(id); }
    public int quickReplies(int id) { return chatController.quickReplies(id); }
    public boolean chatOwner(int id) { return chatController.chatOwner(id); }
    public Integer chatTransaction(int id) { return chatController.chatTransaction(id); }
    public boolean loadingChatRent(int id) { return chatController.loadingChatRent(id); }
    public boolean sendingChat(int id) { return chatController.sendingChat(id); }
    public String acknowledgedMessage(int id) { return chatController.acknowledgedMessage(id); }
    public void loadMessages() { chatController.loadMessages(); }
    public void loadOlderMessages() { chatController.loadOlderMessages(); }
    public void startLiveChat(int productId, IntConsumer opened) { chatController.startLiveChat(productId, opened); }
    public boolean sendLiveChat(int id, String messageId, String text) {
        return chatController.sendLiveChat(id, messageId, text);
    }
    public boolean canRequestRent(int id) { return chatController.canRequestRent(id); }
    public void requestProductRent(int productId, LocalDate start, LocalDate end, IntConsumer done) {
        chatController.requestProductRent(productId, start, end, error -> {
            if (error == 0 || error == R.string.sb_chat_rent_link_conflict) rentalController.invalidateRentals();
            done.accept(error);
        });
    }
    public void requestRent(int id, LocalDate start, LocalDate end, IntConsumer opened) {
        chatController.requestRent(id, start, end, opened);
    }
    public boolean sendChatImages(int id, String messageId, String type, String caption, List<ChatImageSource> images) {
        return chatController.sendChatImages(id, messageId, type, caption, images);
    }
    public int imageRevision() { return chatController.imageRevision(); }
    public List<ChatController.ImageSend> pendingImages(int id) { return chatController.pendingImages(id); }
    public void retryImages(int id, ChatController.ImageSend send) { chatController.retryImages(id, send); }
    public void reconcileDiscardedDraft(int id, String messageId, Runnable cleared) {
        chatController.reconcileDiscardedDraft(id, messageId, cleared);
    }
    public <T> void loadChatImage(int id, ChatMessage message, int position, Function<byte[], T> decode, BiConsumer<T, Integer> done) {
        chatController.loadChatImage(id, message, position, decode, done);
    }

    // =========================================================================
    // RENTAL PROGRESS (DELEGATED TO RentalProgressController)
    // =========================================================================

    public void openRentalProgress(int id) { rentalController.openRentalProgress(id); }
    public void closeRentalProgress(int id) { rentalController.closeRentalProgress(id); }
    public RentalProgress rentalProgress() { return rentalController.rentalProgress(); }
    public boolean rentalProgressLoading() { return rentalController.rentalProgressLoading(); }
    public int rentalProgressReadError() { return rentalController.rentalProgressReadError(); }
    public int rentalProgressWriteError() { return rentalController.rentalProgressWriteError(); }
    public void retryRentalProgress() { rentalController.retryRentalProgress(); }
    public void confirmRentalProgress(int id, RentalPhase phase, int expectedVersion) {
        rentalController.confirmRentalProgress(id, phase, expectedVersion);
    }
    public void resolveRentalRequest(int id, RentalDecision decision, int expectedVersion) {
        rentalController.resolveRentalRequest(id, decision, expectedVersion);
    }
    public void updateCase(int id, int version, SupabaseDataRepository.CaseAction action,
                           String reason, String description, SupabaseDataRepository.Attachment attachment) {
        rentalController.updateCase(id, version, action, reason, description, attachment);
    }

    public void saveEvidence(String path, android.content.ContentResolver resolver, android.net.Uri destination, java.util.function.Consumer<Boolean> done) {
        SupabaseDataRepository source = data;
        if (source == null || sessionUid == null) { done.accept(false); return; }
        auth.loadData(sessionUid, token -> {
            byte[] bytes = source.downloadEvidence(token, path);
            try (var stream = resolver.openOutputStream(destination)) {
                if (stream == null) throw new java.io.IOException();
                stream.write(bytes);
            }
            return true;
        }, (result, error) -> done.accept(error == null));
    }

    public void confirmPayment(int id, int version, String obligation, String method, String note) {
        rentalController.confirmPayment(id, version, obligation, method, note);
    }

    public void settleDeposit(int id, int version, long refund, long deduction, String note) {
        rentalController.settleDeposit(id, version, refund, deduction, note);
    }

    public boolean loadingRentals() { return rentalController.loadingRentals(); }
    public void refreshChatRental(Runnable onLoaded) {
        rentalController.refreshRentals(() -> feedback.setValue(R.string.sb_rental_progress_failed), onLoaded);
    }

    public void ensureRentals() { rentalController.ensureRentals(); }
    public void refreshRentals() { rentalController.refreshRentals(null); }

    private final Map<Integer, SupabaseDataRepository.RatingState> transactionRatings = new LinkedHashMap<>();
    private final Set<Integer> loadingRatings=new HashSet<>(), failedRatings=new HashSet<>();
    public boolean ratingReadFailed(int id){return failedRatings.contains(id);}
    private final Set<Integer> ratingSubmitting = new HashSet<>();

    public String sessionUid() { return sessionUid; }
    public SupabaseDataRepository.RatingState transactionRatings(int id) {
        return transactionRatings.get(id);
    }
    public boolean submittingRating(int id) { return ratingSubmitting.contains(id); }

    public void loadTransactionRatings(int id) {
        var rental = liveRentals.get(id);
        if(data==null || auth==null || rental==null || ratingSubmitting.contains(id) || !loadingRatings.add(id))return;
        failedRatings.remove(id);
        SupabaseDataRepository source=data;
        auth.loadRead(sessionUid,token->source.transactionRatings(token,rental),(rows,error)->{
            if(source!=data)return;
            loadingRatings.remove(id);
            if(error==null)transactionRatings.put(id,rows);
            else failedRatings.add(id);
            cloudChanged();
        });
    }

    public void submitTransactionRating(int id, int score, String comment, IntConsumer done) {
        var rental = liveRentals.get(id);
        if (data == null || auth == null || rental == null || loadingRatings.contains(id) || !ratingSubmitting.add(id)) {
            done.accept(R.string.sb_live_operation_failed);
            return;
        }
        SupabaseDataRepository source = data;
        String uid = sessionUid;
        cloudChanged();
        auth.loadData(uid, token -> {
            source.submitRating(token, uid, rental, score, comment);
            source.invalidateFeedback();
            return source.transactionRatings(token, rental);
        }, (rows, error) -> {
            if (source != data) return;
            ratingSubmitting.remove(id);
            if (error != null) loadTransactionRatings(id);
            if (error == null) {
                transactionRatings.put(id, rows);
                cloudChanged();
                done.accept(0);
            } else {
                cloudChanged();
                done.accept(R.string.sb_live_operation_failed);
            }
        });
    }

    // =========================================================================
    // SHAREBOX AI ASSISTANT (DELEGATED TO AssistantController)
    // =========================================================================

    public LiveData<Integer> assistantUpdates() { return assistantController.updates(); }
    public List<Recommendation> recommendations(Message reply) { return assistantController.recommendations(reply); }
    public boolean canRetryAssistant() { return assistantController.canRetry(); }
    public int assistantError() { return assistantController.error(); }
    public void availableNow() { assistantController.availableNow(); }
    public boolean askCatalog(String input) { return assistantController.askCatalog(input); }
    public boolean ask(String input) { return assistantController.ask(input); }
    public void retryAssistant() { assistantController.retry(); }
    public void openRecommendation(Recommendation item, IntConsumer opened, Runnable unavailable) {
        assistantController.openRecommendation(item, opened, unavailable);
    }

    // =========================================================================
    // CATALOG, LISTINGS, NOTIFICATIONS & SESSION
    // =========================================================================

    public void refreshCatalog() { refreshCatalog(null); }

    public void refreshCatalog(Consumer<Boolean> done) {
        if (data == null) {
            if (done != null) done.accept(false);
            return;
        }
        if (done != null) catalogRefreshCallbacks.add(done);
        if (catalogLoading) return;
        String uid = sessionUid;
        SupabaseDataRepository source = data;
        catalogLoading = true;
        if (catalog == null) cloudChanged();
        int writes = catalogWrites;
        auth.loadRead(uid, token -> source.catalog(token, uid), (value, error) -> {
            if (source != data) return;
            catalogLoading = false;
            // A listing or favorite was saved while this snapshot was in transit.
            if (writes != catalogWrites) {
                refreshCatalog();
                return;
            }
            catalogRevision++;
            catalogError = error == null ? 0 : SupabaseSessionViewModel.loadError(error);
            if (error == null) {
                catalogAt = android.os.SystemClock.elapsedRealtime();
                if (!value.missingMedia.isEmpty()) catalogError = R.string.sb_media_retry;
                catalog = value;
                state.products.clear(); state.products.addAll(value.products);
                state.favorites.clear(); state.favorites.addAll(value.favorites);
            }
            cloudChanged();
            finishRefresh(catalogRefreshCallbacks, error == null);
        });
    }

    private static void finishRefresh(List<Consumer<Boolean>> callbacks, boolean success) {
        List<Consumer<Boolean>> completed = new ArrayList<>(callbacks);
        callbacks.clear();
        for (Consumer<Boolean> done : completed) done.accept(success);
    }

    public void refreshHome(Consumer<Boolean> done) {
        if (data == null) { done.accept(false); return; }
        // All three completions are delivered on the main thread.
        Consumer<Boolean> completion = new Consumer<Boolean>() {
            int left = 3;
            boolean ok = true;
            @Override public void accept(Boolean success) {
                ok &= Boolean.TRUE.equals(success);
                if (--left == 0) done.accept(ok);
            }
        };
        refreshCatalog(completion);
        refreshNotifications(completion);
        auth.refreshProfile(updated -> {
            if (updated) cloudChanged();
            completion.accept(updated);
        });
    }

    public void refreshNotifications(Consumer<Boolean> done) {
        if (data == null || sessionUid == null) { if (done != null) done.accept(false); return; }
        if (done != null) noticeCallbacks.add(done);
        if (noticeLoading) return;
        noticeLoading = true;
        if (inbox == null) cloudChanged();
        SupabaseDataRepository source = data;
        String uid = sessionUid;
        auth.loadRead(uid, token -> source.notifications(token, uid), (value, error) -> {
            if (source != data) return;
            noticeLoading = false;
            noticeError = error == null ? 0 : SupabaseSessionViewModel.loadError(error);
            if (error == null) {
                noticesAt = android.os.SystemClock.elapsedRealtime();
                java.util.EnumSet<NoticeType> added = java.util.EnumSet.noneOf(NoticeType.class);
                if (inbox != null) for (Notice row : value.notices)
                    if (!inbox.noticeIds.containsKey(row.id)) added.add(row.type);
                inbox = value;
                systemNotifier.sync(auth.getApplication(), value);
                state.notices.clear(); state.notices.addAll(value.notices);
                if (added.remove(NoticeType.CHAT)) chatController.reloadChats();
                if (added.remove(NoticeType.RATING)) {
                    source.invalidateFeedback();
                    catalogRevision++;
                    auth.refreshProfile(updated -> cloudChanged());
                }
                if (!added.isEmpty()) {
                    rentalController.invalidateRentals();
                    if (financeSummary != null || financeLoading) refreshFinance();
                }
            }
            cloudChanged();
            finishRefresh(noticeCallbacks, error == null);
            if (noticeDirty) { noticeDirty = false; refreshNotifications(null); }
        });
    }

    private void onLiveNoticeArrived() {
        if (noticeLoading) noticeDirty = true;
        else refreshNotifications(null);
    }

    public void connectNoticeRealtime() {
        if (data == null || auth == null || sessionUid == null || noticeRealtimeAuthLoading) return;
        noticeRealtimeAuthLoading = true;
        int scope = noticeScope;
        SupabaseDataRepository source = data;
        String uid = sessionUid;
        auth.loadData(uid, token -> token, (token, error) -> {
            if (scope != noticeScope || source != data || !Objects.equals(uid, sessionUid)) return;
            noticeRealtimeAuthLoading = false;
            if (error == null) {
                noticeRealtime.authenticateNotifications(token, uid);
            } else {
                noticeRealtime.retryLater();
            }
        });
    }

    public void disconnectNoticeRealtime() {
        noticeScope++;
        noticeRealtimeAuthLoading = false;
        noticeRealtime.close();
    }

    public void reload() {
        if (sessionUid == null || data == null) return;
        resumedAt = android.os.SystemClock.elapsedRealtime();
        ensureCatalog();
        ensureNotifications();
        rentalController.ensureRentals();
        chatController.ensureChats();
    }

    public void productFeedback(int id, Consumer<SupabaseDataRepository.ProductFeedback> done) {
        SupabaseDataRepository source = data;
        String uid = sessionUid;
        String product = catalog == null ? null : catalog.productIds.get(id);
        String owner = product == null ? null : catalog.ownerIds.get(product);
        if (source == null || uid == null || auth == null || owner == null) {
            done.accept(null);
            return;
        }
        List<Consumer<SupabaseDataRepository.ProductFeedback>> waiting =
                reviewRequests.computeIfAbsent(product, key -> new ArrayList<>());
        waiting.add(done);
        if (waiting.size() > 1) return;
        auth.loadRead(uid, token -> source.feedback(token, product, owner), (feedback, error) -> {
            if (source != data || reviewRequests.remove(product) != waiting) return;
            for (Consumer<SupabaseDataRepository.ProductFeedback> callback : waiting)
                callback.accept(error == null ? feedback : null);
        });
    }

    public void bookedRanges(int id, Consumer<List<BookedRange>> done) {
        SupabaseDataRepository source = data;
        String uid = sessionUid;
        String product = catalog == null ? null : catalog.productIds.get(id);
        if (source == null || uid == null || auth == null || product == null) {
            done.accept(null);
            return;
        }
        auth.loadRead(uid, token -> source.bookedRanges(token, product), (ranges, error) -> {
            if (source == data && uid.equals(sessionUid)) done.accept(error == null ? ranges : null);
        });
    }

    public FinanceSummary financeSummary;
    public boolean financeFailed;
    private boolean financeLoading, financeDirty;

    public void refreshFinance() {
        SupabaseDataRepository source = data;
        String uid = sessionUid;
        if (source == null || auth == null || uid == null) return;
        if (financeLoading) { financeDirty = true; return; }
        financeLoading = true;
        financeFailed = false;
        auth.loadRead(uid, source::summary, (value, error) -> {
            if (source != data) return;
            financeLoading = false;
            financeFailed = error != null || value == null;
            if (!financeFailed) financeSummary = value;
            cloudChanged();
            if (financeDirty) { financeDirty = false; refreshFinance(); }
        });
    }

    public void financeHistory(Consumer<List<Entry>> done) {
        SupabaseDataRepository source = data;
        String uid = sessionUid;
        if (source == null || uid == null || auth == null) { done.accept(null); return; }
        auth.loadRead(uid, token -> source.finance(token, uid), (entries, error) -> {
            if (source == data) done.accept(error == null ? entries : null);
        });
    }

    public boolean setSessionIdentity(Account account) {
        String uid = account == null ? null : account.id;
        if (Objects.equals(sessionUid, uid)) {
            if (account != null && state.profile != account.profile) {
                if (!Objects.equals(state.profile.photo, account.profile.photo))
                    com.example.shareboxapp.ui.components.PageImageLoader.forgetAvatar(state.profile.photo);
                state.profile = account.profile;
                changed();
            }
            return false;
        }
        loadingRatings.clear();
        failedRatings.clear();
        transactionRatings.clear();
        ratingSubmitting.clear();
        financeSummary = null;
        financeFailed = false;
        if (auth != null) systemNotifier.clear(auth.getApplication());
        sessionUid = uid;
        boolean dark = state.dark;
        state = new State();
        data = account == null ? null : new SupabaseDataRepository();

        rentalController.bindSession(auth, data, sessionUid);
        assistantController.bindSession(auth, data, sessionUid);
        chatController.bindSession(auth, data, sessionUid);

        rentalController.clearAll();
        assistantController.reset();
        chatController.clearAll();

        catalog = null;
        inbox = null;
        favoriteWrites.clear();
        catalogLoading = noticeLoading = noticeDirty = financeLoading = financeDirty = false;
        catalogAt = noticesAt = resumedAt = 0;
        catalogRevision++;
        catalogError = noticeError = 0;
        noticeCallbacks.clear();
        catalogRefreshCallbacks.clear();
        reviewRequests.clear();
        listingCategoriesLoading = false;
        listingCategories.setValue(null);
        clearFeedback();
        state.dark = dark;
        if (account != null) {
            state.profile = account.profile;
        }
        disconnectNoticeRealtime();
        changed();
        if (data != null) {
            reload();
            connectNoticeRealtime();
        }
        return true;
    }

    public void favorite(int id) {
        String uid = sessionUid, remote = catalog == null ? null : catalog.productIds.get(id);
        if (remote == null || !favoriteWrites.add(id)) return;
        boolean selected = !state.favorites.contains(id);
        SupabaseDataRepository source = data;
        auth.loadData(uid, token -> { source.favorite(token, uid, remote, selected); return null; }, (ignored, error) -> {
            if (source != data) return;
            favoriteWrites.remove(id);
            if (error != null) { feedback.setValue(R.string.sb_live_operation_failed); return; }
            catalogRevision++;
            catalogWrites++;
            if (selected) state.favorites.add(id); else state.favorites.remove(id);
            cloudChanged();
        });
    }

    private void listing(Product p) {
        catalogWrites++;
        catalogRevision++;
        for (int i = 0; i < state.products.size(); i++) {
            if (state.products.get(i).id == p.id) { state.products.set(i, p); cloudChanged(); return; }
        }
        state.products.add(0, p); cloudChanged();
    }

    public int nextProduct() { return state.products.stream().mapToInt(p -> p.id).max().orElse(0) + 1; }

    public static final class ListingCategories {
        public final Map<String, String> names;
        public final int errorMessage;

        ListingCategories(Map<String, String> names, int errorMessage) {
            this.names = names;
            this.errorMessage = errorMessage;
        }

        public int unavailableMessage() {
            if (errorMessage != 0) return errorMessage;
            return names.isEmpty() ? R.string.sb_listing_categories_empty : R.string.sb_listing_category_required;
        }
    }

    public LiveData<ListingCategories> listingCategories() { return listingCategories; }

    public void refreshListingCategories() {
        if (listingCategoriesLoading) return;
        if (data == null) {
            listingCategories.setValue(new ListingCategories(Collections.emptyMap(), R.string.sb_listing_categories_permission));
            return;
        }
        SupabaseDataRepository source = data;
        listingCategoriesLoading = true;
        listingCategories.setValue(null);
        auth.loadRead(sessionUid, source::activeCategories, (names, error) -> {
            if (source != data) return;
            listingCategoriesLoading = false;
            listingCategories.setValue(error == null ? new ListingCategories(names, 0) :
                    new ListingCategories(Collections.emptyMap(), categoryLoadError(error)));
        });
    }

    private static int categoryLoadError(Exception error) {
        if (error instanceof ApiFailure) {
            ApiFailure failure = (ApiFailure) error;
            if (failure.invalidSession() || failure.status == 403 || "42501".equals(failure.code)) {
                return R.string.sb_listing_categories_permission;
            }
        } else if (error instanceof IOException) {
            return R.string.sb_listing_categories_network;
        } else if (error instanceof JSONException) {
            return R.string.sb_listing_categories_invalid_response;
        }
        return R.string.sb_listing_categories_failed;
    }

    public void saveLiveListing(Product p, String draftId, String categoryId, boolean statusOnly, android.content.ContentResolver resolver, IntConsumer done) {
        if (data == null) { done.accept(R.string.sb_live_operation_failed); return; }
        boolean creating = draftId != null;
        String uid = sessionUid;
        String remote = creating ? draftId : catalog == null ? null : catalog.productIds.get(p.id);
        Product original = creating ? null : state.product(p.id);
        if (!statusOnly && !creating && catalog != null && catalog.missingMedia.contains(remote)) {
            done.accept(R.string.sb_media_retry);
            return;
        }
        if (!p.own || remote == null || (!creating && (original == null || !original.own || original.status == Status.REMOVED))) {
            done.accept(R.string.sb_live_operation_failed);
            return;
        }
        ListingCategories categories = listingCategories.getValue();
        if (!statusOnly && (categories == null || categoryId == null || !p.category.equals(categories.names.get(categoryId)))) {
            done.accept(R.string.sb_listing_category_required);
            return;
        }
        SupabaseDataRepository source = data;
        auth.loadData(uid, token -> {
            if (!statusOnly) return source.saveListing(token, uid, remote, categoryId, p, original, resolver);
            source.listingStatus(token, uid, remote, p.status);
            return p;
        }, (saved, error) -> {
            if (source != data) return;
            if (error == null) {
                if (catalog == null) catalog = new SupabaseDataRepository.Catalog();
                catalog.productIds.put(saved.id, remote);
                catalog.ownerIds.put(remote, uid);
                listing(saved);
                done.accept(0);
                return;
            }
            if (error instanceof ApiFailure) {
                ApiFailure failure = (ApiFailure) error;
                if ("invalid_image".equals(failure.code) || "gallery_failed".equals(failure.code)) {
                    refreshCatalog();
                    done.accept("invalid_image".equals(failure.code)?R.string.sb_image_invalid:R.string.sb_gallery_failed);
                    return;
                }
                if ("listing_exists_with_other_values".equals(failure.code)) {
                    refreshCatalog();
                    done.accept(R.string.sb_listing_already_saved);
                    return;
                }
                if (statusOnly && p.status == Status.REMOVED) {
                    if ("PGRST202".equals(failure.code)) {
                        done.accept(R.string.sb_listing_remove_unavailable);
                        return;
                    }
                    if ("PT409".equals(failure.code)) {
                        done.accept(R.string.sb_listing_remove_blocked);
                        return;
                    }
                }
                if (!statusOnly) {
                    if ("23503".equals(failure.code)) {
                        refreshListingCategories();
                        done.accept(R.string.sb_listing_category_changed);
                        return;
                    }
                    if ("42501".equals(failure.code) || failure.status == 403) {
                        done.accept(R.string.sb_listing_access_denied);
                        return;
                    }
                    if ("23514".equals(failure.code) || "22003".equals(failure.code)) {
                        done.accept(R.string.sb_listing_invalid_values);
                        return;
                    }
                }
            }
            done.accept(R.string.sb_live_operation_failed);
        });
    }

    public void markNotifications(Notice notice) {
        if (inbox == null || sessionUid == null) return;
        if (notice != null && notice.read) return;
        String uid = sessionUid, remote = notice == null ? null : inbox.noticeIds.get(notice.id);
        if (notice != null && remote == null) return;
        SupabaseDataRepository source = data;
        auth.loadData(uid, token -> { source.markRead(token, uid, remote); return null; }, (ignored, error) -> {
            if (source != data) return;
            if (error != null) { feedback.setValue(R.string.sb_live_operation_failed); return; }
            if (noticeLoading) noticeDirty = true;
            for (Notice row : state.notices) if (notice == null || row.id == notice.id) row.read = true;
            systemNotifier.sync(auth.getApplication(), inbox);
            cloudChanged();
        });
    }

    public static String clock() { return LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm")); }

    @Override
    protected void onCleared() {
        disconnectNoticeRealtime();
        chatController.dispose();
        rentalController.reset();
    }
}