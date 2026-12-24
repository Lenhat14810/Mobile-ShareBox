package com.example.shareboxapp.ui.controllers;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import androidx.lifecycle.MutableLiveData;
import com.example.shareboxapp.R;
import com.example.shareboxapp.data.Models.Conversation;
import com.example.shareboxapp.data.Models.State;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.Catalog;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.ChatHistory;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.ChatImageSource;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.ChatInboxAction;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.ChatMessage;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.ChatThreads;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.Rental;
import com.example.shareboxapp.data.supabase.api.ApiFailure;
import com.example.shareboxapp.data.supabase.api.StorageApi;
import com.example.shareboxapp.data.supabase.api.SupabaseRealtime;
import com.example.shareboxapp.ui.SupabaseSessionViewModel;
import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

public final class ChatController {
    private static final int MAX_CHAT_READ_FAILURES = 3;

    private final Supplier<State> stateSupplier;
    private final Supplier<Catalog> catalogSupplier;
    private final Map<Integer, Rental> liveRentals;
    private final MutableLiveData<Integer> feedback;
    private final Runnable onStateChanged;

    private SupabaseSessionViewModel auth;
    private SupabaseDataRepository data;
    private String sessionUid;

    private ChatThreads chatThreads;
    private final SupabaseRealtime realtime = new SupabaseRealtime(
            this::loadMessages, this::connectRealtime, this::onChatConnection);
    private boolean chatLoading;
    private boolean chatDirty;
    private final List<Consumer<Boolean>> chatRefreshCallbacks = new ArrayList<>();
    private final List<Consumer<Boolean>> chatMessageRefreshCallbacks = new ArrayList<>();
    private int activeChat;
    private boolean realtimeAuthLoading;
    private boolean realtimeFailed;
    private long chatScope;
    private final Map<Integer, ChatHistory> chatHistories = new HashMap<>();
    private final Set<Integer> historyLoads = new HashSet<>();
    private final Map<Integer, Integer> historyFailures = new HashMap<>();
    private final Set<Integer> historyDirty = new HashSet<>();
    private boolean chatsFailed;
    private final Set<Integer> chatOpens = new HashSet<>();
    private final Set<Integer> chatSends = new HashSet<>();
    private final Set<Integer> chatRentRequests = new HashSet<>();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Map<Integer, String> acknowledgedMessages = new HashMap<>();
    private final Set<Integer> chatReads = new HashSet<>();
    private final Set<Integer> chatInboxWrites = new HashSet<>();
    private final Map<Integer, ReadRetry> readRetries = new HashMap<>();

    public ChatController(Supplier<State> stateSupplier,
                          Supplier<Catalog> catalogSupplier,
                          Map<Integer, Rental> liveRentals,
                          MutableLiveData<Integer> feedback,
                          Runnable onStateChanged) {
        this.stateSupplier = stateSupplier;
        this.catalogSupplier = catalogSupplier;
        this.liveRentals = liveRentals;
        this.feedback = feedback;
        this.onStateChanged = onStateChanged;
    }

    public void bindSession(SupabaseSessionViewModel auth, SupabaseDataRepository data, String sessionUid) {
        this.auth = auth;
        this.data = data;
        this.sessionUid = sessionUid;
    }

    public void resetRealtime() {
        chatScope++;
        realtime.close();
        realtimeAuthLoading = false;
        realtimeFailed = false;
    }

    public void clearAll() {
        resetRealtime();
        chatThreads = null;
        activeChat = 0;
        chatLoading = false;
        chatDirty = false;
        chatRefreshCallbacks.clear();
        chatMessageRefreshCallbacks.clear();
        chatsFailed = false;
        checkedRental = null;
        chatHistories.clear();
        historyLoads.clear();
        historyFailures.clear();
        historyDirty.clear();
        chatOpens.clear();
        chatSends.clear();
        for (ImageSend send : outbox.values()) send.discard();
        outbox.clear();
        imageRevision++;
        chatRentRequests.clear();
        acknowledgedMessages.clear();
        chatReads.clear();
        chatInboxWrites.clear();
        readRetries.clear();
    }

    public void dispose() {
        realtime.close();
        ui.removeCallbacksAndMessages(null);
    }

    private void onChatConnection(boolean connected) {
        realtimeFailed = !connected;
        if (connected) readRetries.remove(activeChat);
        onStateChanged.run();
    }

    private void connectRealtime() {
        String remote = chatThreads == null ? null : chatThreads.ids.get(activeChat);
        if (data == null || auth == null || remote == null || realtimeAuthLoading) return;
        realtimeAuthLoading = true;
        SupabaseDataRepository source = data;
        long scope = chatScope;
        auth.loadData(sessionUid, token -> token, (token, error) -> {
            if (source != data || scope != chatScope) return;
            realtimeAuthLoading = false;
            if (error == null) realtime.authenticate(token, remote, sessionUid, chatOwner(activeChat),
                    typing -> typingPeer.setValue(typing && mayWrite(activeChat) ? activeChat : 0));
            else {
                realtimeFailed = true;
                onStateChanged.run();
                realtime.retryLater();
            }
        });
    }

    private long chatsAt;
    public void ensureChats() {
        if (!chatLoading && (chatThreads == null || chatsFailed || SystemClock.elapsedRealtime() - chatsAt >= 10_000))
            reloadChats();
    }

    public void reloadChats() { reloadChats(null); }

    public void reloadChats(Consumer<Boolean> done) {
        if (data == null || auth == null) {
            if (done != null) done.accept(false);
            return;
        }
        if (done != null) chatRefreshCallbacks.add(done);
        if (chatLoading) { chatDirty = true; return; }
        SupabaseDataRepository source = data;
        String uid = sessionUid;
        State state = stateSupplier.get();
        chatLoading = true;
        auth.loadRead(uid, token -> source.threads(token, uid), (value, error) -> {
            if (source != data) return;
            chatLoading = false;
            if (chatDirty) {
                chatDirty = false;
                reloadChats();
                return;
            }
            chatsFailed = error != null;
            if (error == null) {
                if (chatThreads != null) {
                    value.conversations.forEach((id, thread) -> {
                        Instant previous = chatThreads.readTimes.get(id), latest = value.latestTimes.get(id);
                        if (previous != null) {
                            value.readTimes.merge(id, previous, (a, b) -> a.isAfter(b) ? a : b);
                            thread.unread = latest != null && latest.isAfter(value.readTimes.get(id)) ? 1 : 0;
                        }
                    });
                }
                boolean needConnection = activeChat != 0 && (chatThreads == null || !chatThreads.ids.containsKey(activeChat));
                chatsAt = SystemClock.elapsedRealtime();
                chatThreads = value;
                for (Conversation next : value.conversations.values()) {
                    Conversation previous = state.chats.get(next.id);
                    if (previous != null) next.messages.addAll(previous.messages);
                }
                state.chats.clear();
                state.chats.putAll(value.conversations);
                onStateChanged.run();
                if (activeChat != 0 && value.ids.containsKey(activeChat)) {
                    if (needConnection) connectRealtime();
                    ChatHistory history = chatHistories.get(activeChat);
                    Instant latest = value.latestTimes.get(activeChat);
                    if (!historyLoads.contains(activeChat) && (history == null || (latest != null &&
                            (history.latest() == null || latest.isAfter(history.latest().createdAt))))) loadMessages();
                }
            } else {
                onStateChanged.run();
            }
            finishRefresh(chatRefreshCallbacks, error == null);
        });
    }

    public void updateChatInbox(int id, ChatInboxAction action, int successMessage) {
        String remote = chatThreads == null ? null : chatThreads.ids.get(id);
        if (data == null || auth == null || remote == null) {
            feedback.setValue(R.string.sb_chat_action_failed);
            return;
        }
        if (!chatInboxWrites.add(id)) return;
        onStateChanged.run();
        SupabaseDataRepository source = data;
        auth.loadData(sessionUid, token -> { source.updateChatInbox(token, remote, action); return null; }, (ignored, error) -> {
            if (source != data) return;
            if (error != null) {
                chatInboxWrites.remove(id);
                onStateChanged.run();
                feedback.setValue(chatError(error, R.string.sb_chat_action_failed));
                return;
            }
            reloadChats(success -> {
                chatInboxWrites.remove(id);
                feedback.setValue(success ? successMessage : R.string.sb_refresh_failed);
                onStateChanged.run();
            });
        });
    }

    public boolean updatingInbox() { return !chatInboxWrites.isEmpty(); }

    private final MutableLiveData<Integer> typingPeer = new MutableLiveData<>(0);
    public androidx.lifecycle.LiveData<Integer> typingPeer() { return typingPeer; }

    public void composing(int id, boolean active) {
        if(activeChat==id) realtime.composing(active && mayWrite(id));
    }

    public void openLiveChat(int id) {
        if (activeChat != id) {
            resetRealtime();
            activeChat = id;
            readRetries.remove(id);
        }
        ensureChats();
        if (!historyLoads.contains(id)) loadMessages();
        connectRealtime();
    }

    public void closeLiveChat(int id) {
        if (activeChat == id) {
            activeChat = 0;
            resetRealtime();
        }
    }

    public void retryLiveChat() { refreshLiveChat(activeChat, ok -> {}); }

    public void refreshLiveChat(int id, Consumer<Boolean> done) {
        if (data == null || id != activeChat) { done.accept(false); return; }
        readRetries.remove(id);
        if (realtimeFailed) connectRealtime();
        reloadChats(chatsOk -> {
            if (!chatsOk || data == null || id != activeChat || chatThreads == null || !chatThreads.ids.containsKey(id)) {
                done.accept(false);
                return;
            }
            chatMessageRefreshCallbacks.add(done);
            if (!historyLoads.contains(id)) loadMessages();
        });
    }

    public boolean realtimeFailed() { return realtimeFailed; }
    public boolean chatsFailed() { return chatsFailed; }
    public boolean loadingChats() { return chatLoading; }
    public ChatHistory chatHistory(int id) { return chatHistories.get(id); }
    public int chatHistoryError(int id) { return historyFailures.getOrDefault(id, 0); }

    public boolean chatReadNeedsRetry(int id) {
        ReadRetry retry = readRetries.get(id);
        return retry != null && retry.failures >= MAX_CHAT_READ_FAILURES;
    }

    public boolean loadingChatHistory(int id) { return historyLoads.contains(id); }
    public boolean chatOwner(int id) { return chatThreads != null && chatThreads.ownerThreads.contains(id); }
    public Integer chatTransaction(int id) { return chatThreads == null ? null : chatThreads.transactionIds.get(id); }
    public boolean loadingChatRent(int id) { return chatRentRequests.contains(id); }
    public boolean sendingChat(int id) { return chatSends.contains(id); }
    public String acknowledgedMessage(int id) { return acknowledgedMessages.get(id); }
    public void loadMessages() { loadChatPage(false); }
    public void loadOlderMessages() { loadChatPage(true); }

    private void loadChatPage(boolean older) {
        if (data == null || auth == null || chatThreads == null || activeChat == 0) {
            if (!older) finishRefresh(chatMessageRefreshCallbacks, false);
            return;
        }
        SupabaseDataRepository source = data;
        int id = activeChat;
        String remote = chatThreads.ids.get(id), uid = sessionUid;
        if (remote == null) {
            if (!older) finishRefresh(chatMessageRefreshCallbacks, false);
            return;
        }
        ChatHistory previous = chatHistories.get(id);
        if (older && (previous == null || !previous.hasOlder || previous.messages.isEmpty())) return;
        if (!historyLoads.add(id)) {
            if (!older) historyDirty.add(id);
            return;
        }
        ChatMessage cursor = previous == null ? null : older ? previous.messages.get(0) : previous.latest();
        State state = stateSupplier.get();
        auth.loadRead(uid, token -> source.messages(token, uid, remote, cursor, !older && cursor != null), (value, error) -> {
            if (source != data) return;
            historyLoads.remove(id);
            boolean dirty = historyDirty.remove(id);
            if (id != activeChat) {
                finishRefresh(chatMessageRefreshCallbacks, false);
                return;
            }
            Conversation row = state.chats.get(id);
            if (error == null && row != null) {
                historyFailures.remove(id);
                ChatHistory history = previous == null || cursor == null ? value : previous.merge(value, older);
                chatHistories.put(id, history);
                for (ChatMessage message : history.messages) {
                    ImageSend sent = outbox.remove(message.id);
                    if (sent != null) {
                        sent.discard();
                        imageRevision++;
                    }
                }
                row.messages.clear();
                for (ChatMessage message : history.messages) row.messages.add(message.bubble);
                markChatRead(source, uid, id, remote, history);
            } else if (error != null) {
                int message = chatError(error, R.string.sb_chat_history_failed);
                historyFailures.put(id, message);
                if (message == R.string.sb_chat_not_allowed) {
                    chatHistories.remove(id);
                    if (row != null) row.messages.clear();
                }
            }
            onStateChanged.run();
            if (dirty && id == activeChat) loadMessages();
            else finishRefresh(chatMessageRefreshCallbacks, error == null && row != null);
        });
    }

    public void startLiveChat(int productId, IntConsumer opened) {
        Catalog catalog = catalogSupplier.get();
        String remote = catalog == null ? null : catalog.productIds.get(productId);
        if (data == null || auth == null) { feedback.setValue(R.string.sb_chat_sign_in); return; }
        if (remote == null) { feedback.setValue(R.string.sb_chat_listing_unavailable); return; }
        if (!chatOpens.add(productId)) return;
        SupabaseDataRepository source = data;
        String uid = sessionUid;
        State state = stateSupplier.get();
        auth.loadData(uid, token -> source.openChat(token, uid, remote), (created, error) -> {
            if (source != data) return;
            chatOpens.remove(productId);
            if (error != null) { feedback.setValue(chatError(error, R.string.sb_chat_open_failed)); return; }
            Conversation thread = created.conversations.values().iterator().next();
            if (chatThreads == null) chatThreads = created;
            else {
                chatThreads.ids.putAll(created.ids);
                chatThreads.transactionIds.putAll(created.transactionIds);
                chatThreads.ownerThreads.addAll(created.ownerThreads);
                chatThreads.readTimes.putIfAbsent(thread.id, created.readTimes.get(thread.id));
            }
            state.chats.putIfAbsent(thread.id, thread);
            opened.accept(thread.id);
            reloadChats();
        });
    }

    public boolean sendLiveChat(int id, String messageId, String text) {
        return sendChat(id, messageId, R.string.sb_chat_send_failed,
                (source, token, uid, remote) -> source.sendChatText(token, uid, remote, messageId, text));
    }

    private boolean mayWrite(int id){
        var thread=stateSupplier.get().chats.get(id);
        return thread!=null && !thread.blocked() && !chatInboxWrites.contains(id) && !chatsFailed;
    }

    private SupabaseDataRepository.Rental checkedRental;
    private boolean returning;

    public int quickReplies(int id) {
        if (chatThreads == null || !chatThreads.ids.containsKey(id) || !mayWrite(id)) return 0;
        Integer linked = chatTransaction(id);
        if (linked == null) return replySet(chatOwner(id), "NONE", false, false);
        var rental = liveRentals.get(linked);
        if (rental == null) return 0;
        boolean unpaid = rental.obligations.stream().anyMatch(o -> "PENDING".equals(o.status)
                && ("RENTAL_FEE".equals(o.type) || "DEPOSIT".equals(o.type)));
        if ("IN_PROGRESS".equals(rental.status) && checkedRental != rental && activeChat == id && auth != null) {
            // An early return can already be awaiting the other party's confirmation.
            checkedRental = rental;
            returning = false;
            SupabaseDataRepository source = data;
            String uid = sessionUid;
            auth.loadData(uid, token -> source.rentalProgress(token,rental.remoteId,uid), (progress,error) -> {
                if (data != source || checkedRental != rental || error != null || progress == null) return;
                returning = progress.ownerReturn || progress.requesterReturn;
                if (returning && activeChat == id) onStateChanged.run();
            });
        }
        boolean due = !rental.end.isAfter(LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")));
        return replySet(rental.owner,rental.status,unpaid,due || (checkedRental == rental && returning));
    }

    static int replySet(boolean owner, String status, boolean unpaid, boolean returning) {
        switch (status) {
            case "NONE":
                return owner ? R.array.sb_reply_owner_new : R.array.sb_reply_guest_new;
            case "PENDING":
                return owner ? R.array.sb_reply_owner_pending : R.array.sb_reply_guest_pending;
            case "ACCEPTED":
                if (unpaid) return owner ? R.array.sb_reply_owner_unpaid : R.array.sb_reply_guest_unpaid;
                return owner ? R.array.sb_reply_owner_handover : R.array.sb_reply_guest_handover;
            case "IN_PROGRESS":
                if (!returning) return owner ? R.array.sb_reply_owner_active : R.array.sb_reply_guest_active;
                return owner ? R.array.sb_reply_owner_return : R.array.sb_reply_guest_return;
            case "OVERDUE":
                return owner ? R.array.sb_reply_owner_return : R.array.sb_reply_guest_return;
            case "COMPLETED":
                return owner ? R.array.sb_reply_owner_done : R.array.sb_reply_guest_done;
            default: return R.array.sb_reply_neutral;
        }
    }

    public boolean canRequestRent(int id) {
        if (chatThreads == null || !chatThreads.ids.containsKey(id) || !mayWrite(id) || chatOwner(id))
            return false;
        Integer linked = chatTransaction(id);
        if (linked == null) return true;
        var previous = liveRentals.get(linked);
        return previous != null && previous.allowsNextRequest();
    }

    // A product request must not open, close or subscribe to a chat screen.
    public void requestProductRent(int productId, LocalDate start, LocalDate end, IntConsumer done) {
        Catalog catalog = catalogSupplier.get();
        String remote = catalog == null ? null : catalog.productIds.get(productId);
        if (data == null || auth == null) { done.accept(R.string.sb_chat_sign_in); return; }
        if (remote == null) { done.accept(R.string.sb_chat_listing_unavailable); return; }
        if (!chatOpens.add(productId)) { done.accept(R.string.sb_detail_rent_busy); return; }
        SupabaseDataRepository source = data;
        String uid = sessionUid;
        auth.loadData(uid, token -> source.requestProductRent(token, uid, remote, start, end), (rental, error) -> {
            if (source != data) return;
            chatOpens.remove(productId);
            if (error == null) liveRentals.put(rental.id, rental);
            reloadChats();
            onStateChanged.run();
            done.accept(error == null ? 0 : chatError(error, R.string.sb_chat_rent_failed));
        });
    }

    public void requestRent(int id, LocalDate start, LocalDate end, IntConsumer opened) {
        if (!canRequestRent(id)) return;
        runRentRequest(id, (source, token, uid, thread) -> source.requestRent(token, uid, thread, start, end), rental -> {
            liveRentals.put(rental.id, rental);
            if (chatThreads != null) chatThreads.transactionIds.put(id, rental.id);
            reloadChats();
            if (activeChat == id) opened.accept(rental.id);
        });
    }

    @FunctionalInterface
    private interface RentRequest<T> {
        T run(SupabaseDataRepository source, String token, String uid, String thread) throws Exception;
    }

    private <T> void runRentRequest(int id, RentRequest<T> request, Consumer<T> done) {
        String thread = chatThreads == null ? null : chatThreads.ids.get(id);
        if (data == null || auth == null || thread == null || !chatRentRequests.add(id)) return;
        SupabaseDataRepository source = data;
        String uid = sessionUid;
        onStateChanged.run();
        auth.loadData(uid, token -> request.run(source, token, uid, thread), (result, error) -> {
            if (source != data) return;
            chatRentRequests.remove(id);
            if (error != null) {
                feedback.setValue(chatError(error, R.string.sb_chat_rent_failed));
                reloadChats();
            } else {
                done.accept(result);
            }
            onStateChanged.run();
        });
    }

    // Outgoing previews belong to the session, never to a Fragment or a server history cursor.
    private final Map<String, ImageSend> outbox = new java.util.LinkedHashMap<>();
    private static final java.util.concurrent.ExecutorService MEDIA =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private int imageRevision;

    public static final class ImageSend {
        public final String messageId, caption;
        private final String remote, type;
        private final List<ChatImageSource> images;
        public boolean failed, sent;
        private boolean expired;
        private volatile boolean discarded;

        ImageSend(String remote, String messageId, String type, String caption, List<ChatImageSource> images) {
            this.remote = remote;
            this.messageId = messageId;
            this.type = type;
            this.caption = caption;
            this.images = new ArrayList<>(images);
        }

        public List<String> previews() {
            List<String> result = new ArrayList<>();
            for (ChatImageSource image : images) result.add(image.previewUri());
            return result;
        }

        private void discard() {
            discarded = true;
            images.get(0).discard();
        }
    }

    public int imageRevision() { return imageRevision; }

    public List<ImageSend> pendingImages(int id) {
        List<ImageSend> result = new ArrayList<>();
        if (chatThreads != null) for (ImageSend send : outbox.values())
            if (send.remote.equals(chatThreads.ids.get(id))) result.add(send);
        return result;
    }

    public boolean sendChatImages(int id, String messageId, String type, String caption, List<ChatImageSource> images) {
        String remote = chatThreads == null ? null : chatThreads.ids.get(id);
        if (remote == null || !mayWrite(id) || auth == null || data == null || images.isEmpty()
                || outbox.containsKey(messageId)) return false;
        ImageSend send = new ImageSend(remote, messageId, type, caption, images);
        outbox.put(messageId, send);
        upload(send, null);
        return true;
    }

    public void retryImages(int id, ImageSend send) {
        if (!send.failed || !mayWrite(id) || !pendingImages(id).contains(send)) return;
        if (send.expired) {
            outbox.remove(send.messageId);
            sendChatImages(id, java.util.UUID.randomUUID().toString(), send.type, send.caption, send.images);
        } else upload(send, null);
        onStateChanged.run();
    }

    private void upload(ImageSend send, ApiFailure unauthorized) {
        send.failed = false;
        imageRevision++;
        SupabaseDataRepository source = data;
        String uid = sessionUid;
        // Keep token refresh serialized on the auth worker. Never block text sends on image I/O.
        // Re-deliver a single 401 to the standard authenticated retry path, never loop.
        java.util.concurrent.atomic.AtomicBoolean refresh =
                new java.util.concurrent.atomic.AtomicBoolean(unauthorized != null);
        auth.<String>loadData(uid, token -> {
            if (refresh.getAndSet(false)) throw unauthorized;
            return token;
        }, (token, error) -> {
            if (source != data || send.discarded) return;
            if (error != null) {
                finishImage(send, error);
                return;
            }
            MEDIA.execute(() -> {
                if (send.discarded) return;
                Exception failure = null;
                try {
                    source.sendChatImages(token, uid, send.remote, send.messageId, send.type,
                            send.caption, send.images, count -> {});
                } catch (Exception e) { failure = e; }
                Exception result = failure;
                ui.post(() -> {
                    if (source != data || send.discarded) return;
                    if (unauthorized == null && result instanceof ApiFailure && ((ApiFailure)result).status == 401)
                        upload(send, (ApiFailure)result);
                    else finishImage(send, result);
                });
            });
        });
    }

    private void finishImage(ImageSend send, Exception error) {
        send.failed = error != null;
        send.sent = error == null;
        send.expired = error instanceof ApiFailure && "chat_reservation_expired".equals(((ApiFailure)error).code);
        imageRevision++;
        if (error == null) {
            reloadChats();
            if (chatThreads != null && send.remote.equals(chatThreads.ids.get(activeChat))) loadMessages();
        } else {
            feedback.setValue(chatError(error, R.string.sb_chat_upload_failed));
            if (error instanceof ApiFailure && ((ApiFailure)error).status == 403) reloadChats();
        }
        onStateChanged.run();
    }

    @FunctionalInterface
    private interface ChatWrite {
        void send(SupabaseDataRepository source, String token, String uid, String remote) throws Exception;
    }

    private boolean sendChat(int id, String messageId, int fallback, ChatWrite write) {
        String remote = chatThreads == null ? null : chatThreads.ids.get(id);
        if (data == null || auth == null || remote == null || !mayWrite(id) || !chatSends.add(id)) return false;
        SupabaseDataRepository source = data;
        String uid = sessionUid;
        auth.loadData(uid, token -> { write.send(source, token, uid, remote); return null; }, (ignored, error) -> {
            if (source != data) return;
            chatSends.remove(id);
            if (error != null) {
                feedback.setValue(chatError(error, fallback));
                if(error instanceof ApiFailure && ((ApiFailure)error).status==403)reloadChats();
            } else {
                acknowledgedMessages.put(id, messageId);
                reloadChats();
                loadMessages();
            }
            onStateChanged.run();
        });
        return true;
    }

    public void reconcileDiscardedDraft(int id, String messageId, Runnable cleared) {
        String remote = chatThreads == null ? null : chatThreads.ids.get(id);
        if (data == null || auth == null || remote == null || !chatSends.add(id)) return;
        SupabaseDataRepository source = data;
        onStateChanged.run();
        auth.loadData(sessionUid, token -> source.chatDraftPublished(token, remote, messageId), (published, error) -> {
            if (source != data) return;
            chatSends.remove(id);
            if (error == null) {
                cleared.run();
                if (Boolean.TRUE.equals(published)) loadMessages();
            } else {
                feedback.setValue(chatError(error, R.string.sb_chat_upload_failed));
            }
            onStateChanged.run();
        });
    }

    public <T> void loadChatImage(int id, ChatMessage message, int position, Function<byte[], T> decode, BiConsumer<T, Integer> done) {
        String remote = chatThreads == null ? null : chatThreads.ids.get(id);
        boolean legacy = message.hasLegacyImage() && position == 0 && remote != null && message.path.startsWith(remote + "/");
        if (data == null || auth == null || id != activeChat || remote == null || (!legacy && !message.imagePositions.contains(position))) {
            done.accept(null, R.string.sb_chat_image_unavailable);
            return;
        }
        SupabaseDataRepository source = data;
        auth.loadRead(sessionUid, token -> decode.apply(legacy ? StorageApi.downloadLegacyChatImage(token, message.id)
                : StorageApi.downloadChatImage(token, message.id, position)), (image, error) -> {
            if (source != data || id != activeChat) return;
            done.accept(image, error == null ? 0 : chatError(error, R.string.sb_chat_image_unavailable));
        });
    }

    private static final class ReadRetry {
        final String message;
        int failures;
        long retryAt;

        ReadRetry(String message) { this.message = message; }
    }

    private void markChatRead(SupabaseDataRepository source, String uid, int id, String remote, ChatHistory history) {
        ChatMessage latest = history.latest();
        if (latest == null || !latest.createdAt.isAfter(chatThreads.readTimes.getOrDefault(id, Instant.EPOCH))) return;
        ReadRetry previous = readRetries.get(id);
        if (previous != null && latest.id.equals(previous.message) &&
                (previous.failures >= MAX_CHAT_READ_FAILURES || previous.retryAt > SystemClock.elapsedRealtime())) return;
        if (!chatReads.add(id)) return;
        auth.loadData(uid, token -> { source.readChat(token, uid, remote, latest); return null; }, (ignored, error) -> {
            if (source != data) return;
            chatReads.remove(id);
            if (chatThreads == null || !chatThreads.ids.containsKey(id)) return;
            if (error != null) {
                scheduleReadRetry(source, uid, id, remote, latest, error);
                return;
            }
            boolean retryWasVisible = chatReadNeedsRetry(id);
            readRetries.remove(id);
            chatThreads.readTimes.merge(id, latest.createdAt, (current, seen) -> current.isAfter(seen) ? current : seen);
            Conversation row = chatThreads.conversations.get(id);
            if (row != null && !chatThreads.latestTimes.getOrDefault(id, Instant.EPOCH).isAfter(latest.createdAt)) {
                retryWasVisible |= row.unread != 0;
                row.unread = 0;
            }
            if (retryWasVisible) onStateChanged.run();
            if (id == activeChat && chatHistories.get(id) != null && chatHistories.get(id).latest() != latest) {
                markChatRead(source, uid, id, remote, chatHistories.get(id));
            }
        });
    }

    private void scheduleReadRetry(SupabaseDataRepository source, String uid, int id, String remote,
                                   ChatMessage message, Exception error) {
        if (activeChat != id) return;
        ReadRetry current = readRetries.get(id);
        ReadRetry retry = current != null && message.id.equals(current.message) ? current : new ReadRetry(message.id);
        readRetries.put(id, retry);
        boolean temporary = isTemporaryReadFailure(error);
        retry.failures = temporary ? retry.failures + 1 : MAX_CHAT_READ_FAILURES;
        if (retry.failures >= MAX_CHAT_READ_FAILURES) {
            onStateChanged.run();
            return;
        }
        long delay = retry.failures == 1 ? 2000L : 6000L;
        if (error instanceof ApiFailure) delay = Math.max(delay, ((ApiFailure) error).retryAfterSeconds * 1000L);
        retry.retryAt = SystemClock.elapsedRealtime() + delay;
        long scope = chatScope;
        ui.postDelayed(() -> {
            ChatHistory history = chatHistories.get(id);
            if (data == source && chatScope == scope && activeChat == id && readRetries.get(id) == retry && history != null) {
                markChatRead(source, uid, id, remote, history);
            }
        }, delay);
    }

    private static boolean isTemporaryReadFailure(Exception error) {
        if (!(error instanceof ApiFailure)) return error instanceof IOException;
        int status = ((ApiFailure) error).status;
        return status == 408 || status == 429 || status >= 500;
    }

    private static void finishRefresh(List<Consumer<Boolean>> callbacks, boolean success) {
        List<Consumer<Boolean>> completed = new ArrayList<>(callbacks);
        callbacks.clear();
        for (Consumer<Boolean> done : completed) done.accept(success);
    }

    private int chatError(Exception error, int fallback) {
        if (error instanceof ApiFailure) {
            ApiFailure failure = (ApiFailure) error;
            if ("PGRST202".equals(failure.code)) return R.string.sb_live_operation_unavailable;
            if ("chat_listing_unavailable".equals(failure.code)) return R.string.sb_chat_listing_unavailable;
            if ("chat_self_not_allowed".equals(failure.code)) return R.string.sb_chat_own_listing;
            if ("chat_owner_unavailable".equals(failure.code)) return R.string.sb_chat_owner_unavailable;
            if ("rental_write_not_enabled".equals(failure.code)) return R.string.sb_rental_write_unavailable;
            if ("chat_not_allowed".equals(failure.code) || failure.status == 403) return R.string.sb_chat_not_allowed;
            if ("chat_invalid_image".equals(failure.code)) return R.string.sb_chat_invalid_image;
            if ("chat_reservation_expired".equals(failure.code)) return R.string.sb_chat_reservation_expired;
            if ("chat_upload_quota".equals(failure.code)) return R.string.sb_chat_upload_quota;
            if ("chat_upload_busy".equals(failure.code)) return R.string.sb_chat_upload_busy;
            if ("chat_media_unavailable".equals(failure.code)) return R.string.sb_chat_media_unavailable;
            if ("chat_rent_dates".equals(failure.code)) return R.string.sb_chat_rent_dates;
            if ("chat_rent_unavailable".equals(failure.code)) return R.string.sb_chat_rent_unavailable;
            if ("chat_rent_link_conflict".equals(failure.code)) return R.string.sb_chat_rent_link_conflict;
        } else if (error instanceof IOException) {
            return R.string.sb_chat_network;
        }
        return fallback;
    }
}