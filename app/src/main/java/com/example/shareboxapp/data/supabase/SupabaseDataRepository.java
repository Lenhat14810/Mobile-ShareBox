package com.example.shareboxapp.data.supabase;

import com.example.shareboxapp.data.ListingFilters;
import com.example.shareboxapp.data.supabase.api.AccountActivityApi;
import com.example.shareboxapp.data.supabase.api.ApiFailure;
import com.example.shareboxapp.data.supabase.api.CatalogApi;
import com.example.shareboxapp.data.supabase.api.ChatApi;
import com.example.shareboxapp.data.supabase.api.ProfileApi;
import com.example.shareboxapp.data.supabase.api.RecommendationsApi;
import com.example.shareboxapp.data.supabase.api.StorageApi;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.IntConsumer;

import static com.example.shareboxapp.data.Models.*;

/** Coordinates Supabase data reads and writes and maps them to ShareBox models. */
public final class SupabaseDataRepository {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    public static final int MAX_MESSAGE_LENGTH = 2000;
    private final Map<String,Integer> ids = Collections.synchronizedMap(new HashMap<>());

    public static final class ProductReview {
        public final int stars;
        public final String name, avatarUrl, comment, time;

        ProductReview(JSONObject row) throws Exception {
            stars = row.getInt("score");
            name = value(row, "reviewer_name").trim();
            avatarUrl = value(row, "reviewer_avatar_url");
            comment = value(row, "comment").trim();
            time = date(row, "created_at").format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy · HH:mm"));
        }
    }

    public static final class ProductFeedback {
        public static final int RECENT_LIMIT = 5;
        public final List<ProductReview> reviews = new ArrayList<>();
        public final double averageScore;
        public final long totalCount;
        private final long loadedAt = android.os.SystemClock.elapsedRealtime();
        public UserRating ownerRating;

        ProductFeedback(JSONArray rows) throws Exception {
            // Every returned row carries the same full-history aggregates.
            JSONObject first = rows.length() == 0 ? null : rows.getJSONObject(0);
            averageScore = first == null ? 0 : first.getDouble("average_score");
            totalCount = first == null ? 0 : first.getLong("total_count");
            if (first != null && (!Double.isFinite(averageScore) || averageScore < 1 || averageScore > 5
                    || totalCount < rows.length())) {
                throw new JSONException("Invalid product review aggregates");
            }
            for (int i = 0; i < Math.min(rows.length(), RECENT_LIMIT); i++) {
                reviews.add(new ProductReview(rows.getJSONObject(i)));
            }
        }
    }

    private final android.util.LruCache<String, ProductFeedback> feedbackCache =
            new android.util.LruCache<>(32);

    public void invalidateFeedback() { feedbackCache.evictAll(); }

    public ProductFeedback feedback(String auth, String product, String owner) throws Exception {
        ProductFeedback cached = feedbackCache.get(product);
        if (cached != null && android.os.SystemClock.elapsedRealtime() - cached.loadedAt < 30000L)
            return cached;
        ProductFeedback result = new ProductFeedback(CatalogApi.publicReviews(auth, product));
        if (result.reviews.isEmpty()) {
            try {
                JSONObject p = ProfileApi.chatProfiles(auth, Collections.singletonList(owner)).get(owner);
                if (p != null && p.optInt("rating_count") > 0)
                    result.ownerRating = new UserRating(p.getDouble("rating_average"), p.getInt("rating_count"));
            } catch (IOException | org.json.JSONException unavailable) {
                if (unavailable instanceof ApiFailure && ((ApiFailure) unavailable).status == 401) throw unavailable;
                return result;
            }
        }
        feedbackCache.put(product, result);
        return result;
    }

    public static final class Catalog {
        public final Set<String> missingMedia = new HashSet<>();
        public final Map<String,String> ownerIds = new HashMap<>();
        public final List<Product> products = new ArrayList<>();
        public final Map<Integer,String> productIds = new HashMap<>();
        public final Set<Integer> favorites = new LinkedHashSet<>();
    }

    public static final class Recommendation {
        public final String remoteId, reason;
        public final Product product;

        public enum Availability { FREE, BUSY, UNKNOWN }
        public final Availability availability;
        public final LocalDate checkedDay, from, through;

        Recommendation(String remoteId,String reason,Product product,Availability availability,LocalDate checkedDay,
                       LocalDate from, LocalDate through){
            this.from = from;
            this.through = through;
            this.availability = availability;
            this.checkedDay = checkedDay;
            this.remoteId=remoteId;
            this.reason=reason;
            this.product=product;
        }
    }

    public static final class Recommendations {
        public final String status, reply;
        public final JSONObject criteria;
        public final List<Recommendation> matches;

        Recommendations(String status,String reply,JSONObject criteria,List<Recommendation> matches){
            this.reply=reply;
            this.status=status;
            this.criteria=criteria;
            this.matches=matches;
        }
    }

    public static final class Inbox {
        public final List<Notice> notices = new ArrayList<>();
        public final Map<Integer,String> noticeIds = new HashMap<>();
    }

    public static final class ChatThreads {
        public final Map<Integer,Conversation> conversations=new LinkedHashMap<>();
        public final Map<Integer,String> ids=new HashMap<>();
        public final Map<Integer,Integer> transactionIds=new HashMap<>();
        public final Set<Integer> ownerThreads=new HashSet<>();
        public final Map<Integer,Instant> readTimes=new HashMap<>();
        public final Map<Integer,Instant> latestTimes=new HashMap<>();
    }

    public enum ChatInboxAction { READ, DELETE, BLOCK, UNBLOCK }
    
    public static final class ChatMessage {
        public final String id, type, path;
        public final Instant createdAt;
        public final Message bubble;
        public final List<Integer> imagePositions;

        ChatMessage(String id,String type,String path,Instant createdAt,Message bubble,List<Integer> imagePositions){
            this.id=id;this.type=type;this.path=path;this.createdAt=createdAt;this.bubble=bubble;
            this.imagePositions=Collections.unmodifiableList(new ArrayList<>(imagePositions));
        }

        public boolean hasLegacyImage(){
            return imagePositions.isEmpty()&&!path.isEmpty()&&!path.startsWith("box-chat-images-v2/")
                    &&("IMAGE".equals(type)||"QR".equals(type));
        }
    }

    public static final class ChatHistory {
        public final List<ChatMessage> messages;
        public final boolean hasOlder;

        ChatHistory(Collection<ChatMessage> messages,boolean hasOlder){
            List<ChatMessage> sorted=new ArrayList<>(messages);
            sorted.sort(Comparator.comparing((ChatMessage message)->message.createdAt).thenComparing(message->message.id));
            this.messages=Collections.unmodifiableList(sorted);
            this.hasOlder=hasOlder;
        }

        public ChatMessage latest(){return messages.isEmpty()?null:messages.get(messages.size()-1);}

        public ChatHistory merge(ChatHistory page,boolean older){
            Map<String,ChatMessage> combined=new LinkedHashMap<>();
            for(ChatMessage message:messages)combined.put(message.id,message);
            for(ChatMessage message:page.messages)combined.put(message.id,message);
            boolean more=older?page.hasOlder:hasOlder;
            if(combined.size()==messages.size()&&more==hasOlder)return this;
            return new ChatHistory(combined.values(),more);
        }
    }

    public static final class Rental {
        public final int id, productId;
        public final String remoteId;
        public final String ownerId, requesterId;
        public final LocalDate start, end;
        public final long fee, deposit;
        public final boolean owner;
        public final String status;
        private final Instant responseDeadline;

        public boolean allowsNextRequest() {
            return "CANCELLED".equals(status) || "REJECTED".equals(status)
                    || "EXPIRED".equals(status) || "COMPLETED".equals(status)
                    || ("PENDING".equals(status) && responseDeadline != null
                        && !Instant.now().isBefore(responseDeadline));
        }

        public final List<Obligation> obligations=new ArrayList<>();

        Rental(int id,int productId,JSONObject row,String uid) throws Exception {
            this.id=id;this.productId=productId;
            remoteId=row.getString("id");
            ownerId=row.getString("owner_id");   
            requesterId=row.getString("requester_id");
            start=LocalDate.parse(row.getString("start_date"));
            end=LocalDate.parse(row.getString("end_date"));
            fee=amount(row,"rental_fee");
            deposit=amount(row,"deposit_amount");
            owner=uid.equals(ownerId);
            status=row.getString("status");
            JSONObject terms = row.optJSONObject("terms_snapshot");
            boolean needsResponse = row.optBoolean("owner_response_required",
                    terms != null && terms.optBoolean("owner_response_required"));
            responseDeadline = needsResponse && !row.isNull("request_deadline_at")
                    ? OffsetDateTime.parse(row.getString("request_deadline_at")).toInstant() : null;
        }
    }

    public enum RentalPhase { HANDOVER, RETURN }
    public enum RentalDecision { APPROVE, DECLINE, EXPIRE }

    public enum CaseAction { CANCEL, APPROVE, DECLINE, DISPUTE, EVIDENCE }

    public static final class Evidence {
        public final String path, description, author, date;
        Evidence(JSONObject row) {
            path = value(row, "storage_path");
            description = value(row, "description");
            author = value(row, "submitted_by");
            date = OffsetDateTime.parse(value(row, "created_at")).atZoneSameInstant(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("dd/MM/uuuu HH:mm", Locale.getDefault()));
        }
    }

    public static final class CaseDetail {
        public final String reason, description, disputeId, status;
        public final OffsetDateTime deadline;
        public final boolean canRespond;
        public final List<Evidence> evidence = new ArrayList<>();

        CaseDetail(JSONObject row) throws JSONException {
            JSONObject dispute = row.optJSONObject("dispute");
            reason = dispute == null ? row.optString("cancel_reason", "") : dispute.getString("reason");
            description = dispute == null ? "" : dispute.getString("description");
            disputeId = dispute == null ? "" : dispute.getString("id");
            status = dispute == null ? "" : dispute.getString("status");
            deadline = row.isNull("cancel_deadline_at") ? null : OffsetDateTime.parse(row.getString("cancel_deadline_at"));
            canRespond = row.optBoolean("can_respond");
            JSONArray rows = row.getJSONArray("evidence");
            for (int i = 0; i < rows.length(); i++) evidence.add(new Evidence(rows.getJSONObject(i)));
        }
    }

    public interface EvidenceSource {
        java.io.InputStream open() throws IOException;
    }

    public static final class Attachment {
        public final String mime, suffix;
        private final EvidenceSource source;
        private final String name = UUID.randomUUID().toString();
        private boolean uploaded;

        public Attachment(String mime, EvidenceSource source) {
            this.mime = mime;
            this.source = source;
            switch (mime) {
                case "image/jpeg": suffix = ".jpg"; break;
                case "image/png": suffix = ".png"; break;
                case "image/webp": suffix = ".webp"; break;
                case "application/pdf": suffix = ".pdf"; break;
                default: throw new IllegalArgumentException();
            }
        }

        String upload(String auth, String disputeId, String uid) throws IOException {
            String path = disputeId + "/" + uid + "/" + name + suffix;
            if (uploaded) return path;
            try (var stream = source.open(); var bytes = new java.io.ByteArrayOutputStream()) {
                if (stream == null) throw new IOException();
                byte[] buffer = new byte[8192];
                int count;
                while ((count = stream.read(buffer)) != -1) {
                    if (bytes.size() + count > 10 * 1024 * 1024) throw new ApiFailure(413, "case_file_failed");
                    bytes.write(buffer, 0, count);
                }
                if (bytes.size() == 0) throw new ApiFailure(400, "case_file_failed");
                ChatApi.uploadEvidence(auth, path, mime, bytes.toByteArray());
                uploaded = true;
                return path;
            }
        }
    }

    public void updateCase(String auth, String uid, String tx, int version, CaseAction action, String reason,
                           String description, String disputeId, Attachment attachment) throws Exception {
        switch (action) {
            case CANCEL: ChatApi.requestCancellation(auth, tx, version, reason); break;
            case APPROVE:
            case DECLINE: ChatApi.respondCancellation(auth, tx, version, action.name()); break;
            case DISPUTE: ChatApi.openDispute(auth, tx, version, reason, description); break;
            case EVIDENCE:
                String path = attachment == null ? "" : attachment.upload(auth, disputeId, uid);
                ChatApi.submitEvidence(auth, disputeId, path, description);
                break;
        }
    }

    public byte[] downloadEvidence(String auth, String path) throws IOException {
        if (!path.matches("[0-9a-f-]{36}/[0-9a-f-]{36}/[a-zA-Z0-9_-]{1,100}[.](jpg|jpeg|png|webp|pdf)")) {
            throw new ApiFailure(400, "case_file_failed");
        }
        return ChatApi.downloadEvidence(auth, path);
    }

    public static final class RentalProgress {
        public CaseDetail detail;
        public final String status;
        public final int version;
        public final boolean ownerHandover, requesterHandover, ownerReturn, requesterReturn, frozen;
        public final boolean ownerResponseRequired, responseOverdue, writeAllowed;
        public final OffsetDateTime responseDeadline;
        public final List<Obligation> payments = new ArrayList<>();

        RentalProgress(String transactionId, JSONObject row) throws IOException, JSONException {
            if(!transactionId.equals(row.getString("transaction_id"))) {
                throw new ApiFailure(0,"chat_response_mismatch");
            }
            status=row.getString("status");
            version=row.getInt("version");
            ownerHandover=row.getBoolean("owner_handover");
            requesterHandover=row.getBoolean("requester_handover");
            ownerReturn=row.getBoolean("owner_return");
            requesterReturn=row.getBoolean("requester_return");
            frozen=row.getBoolean("frozen");
            ownerResponseRequired=row.optBoolean("owner_response_required");
            responseOverdue=row.optBoolean("response_overdue");
            writeAllowed=row.optBoolean("rental_write_allowed");
            responseDeadline=row.isNull("request_deadline_at")?null:
                    OffsetDateTime.parse(row.getString("request_deadline_at"));
        }

        public boolean canConfirm(RentalPhase phase, boolean owner) {
            if(frozen||!writeAllowed) return false;
            if(phase==RentalPhase.HANDOVER) {
                return "ACCEPTED".equals(status) && !(owner ? ownerHandover : requesterHandover);
            }
            return ("IN_PROGRESS".equals(status) || "OVERDUE".equals(status)) && ownerHandover
                    && requesterHandover && !(owner ? ownerReturn : requesterReturn);
        }

        public boolean awaitingOwnerResponse(){
            return ownerResponseRequired&&"PENDING".equals(status);
        }

        public boolean canDecide(RentalDecision decision,boolean owner){
            if(!writeAllowed||!awaitingOwnerResponse())return false;
            if(decision==RentalDecision.EXPIRE)return responseOverdue;
            return owner&&!responseOverdue&&!frozen;
        }
    }

    public RentalProgress rentalProgress(String auth, String transactionId, String uid) throws Exception {
        RentalProgress progress = new RentalProgress(transactionId, ChatApi.rentalProgress(auth, transactionId));
        if (progress.writeAllowed) {
            if ("CANCEL_PENDING".equals(progress.status) || progress.frozen) {
                JSONObject detail = ChatApi.caseDetail(auth, transactionId);
                if (!transactionId.equals(detail.getString("transaction_id")) || detail.getInt("version") != progress.version)
                    throw new ApiFailure(409, "rental_progress_conflict");
                progress.detail = new CaseDetail(detail);
            }
            JSONObject result = ChatApi.payments(auth, transactionId);
            if (!transactionId.equals(result.getString("transaction_id"))) throw new ApiFailure(0,"chat_response_mismatch");
            var rows = result.getJSONArray("obligations");
            for (int i = 0; i < rows.length(); i++) progress.payments.add(new Obligation(rows.getJSONObject(i), uid));
        }
        return progress;
    }

    public void confirmPayment(String auth, String transactionId, String obligation, String method, String note)
            throws Exception {
        JSONObject result = ChatApi.confirmPayment(auth, obligation, method, note);
        if (!transactionId.equals(result.getString("transaction_id"))) throw new ApiFailure(0,"chat_response_mismatch");
    }

    public void settleDeposit(String auth, String transactionId, long refund, long deduction, String note)
            throws Exception {
        JSONObject result = ChatApi.settleDeposit(auth, transactionId, refund, deduction, note);
        if (!transactionId.equals(result.getString("transaction_id"))) throw new ApiFailure(0,"chat_response_mismatch");
    }

    public RentalProgress confirmRentalProgress(String auth, String transactionId, RentalPhase phase, int version)
            throws Exception {
        return new RentalProgress(transactionId,ChatApi.confirmRentalProgress(auth,transactionId,phase.name(),version));
    }

    public RentalProgress resolveRentalRequest(String auth, String transactionId, RentalDecision decision, int version)
            throws Exception {
        return new RentalProgress(transactionId,ChatApi.resolveRent(auth,transactionId,decision.name(),version));
    }

    public static final class Obligation {
        public final String type, status;
        public final long amount;
        public final boolean payable;
        public final String remoteId, payeeId, method, note;

        Obligation(JSONObject row,String uid) throws Exception {
            type=row.getString("obligation_type");
            status=row.getString("status");
            amount=amount(row,"amount");
            payable=uid.equals(row.getString("payer_id"));
            remoteId=row.getString("id");
            payeeId=row.getString("payee_id");
            method=value(row,"payment_method");
            note=value(row,"note");
        }
    }

    public Map<Integer,Rental> rentals(String auth,String uid) throws Exception {
        Map<Integer,Rental> result=new LinkedHashMap<>();
        for(JSONObject row:AccountActivityApi.transactions(auth)){
            int id=id(row.getString("id"));
            result.put(id,new Rental(id,id(row.getString("product_id")),row,uid));
        }
        for(JSONObject row:AccountActivityApi.paymentObligations(auth)){
            Rental rental=result.get(ids.get(row.getString("transaction_id")));
            if(rental!=null)rental.obligations.add(new Obligation(row,uid));
        }
        return result;
    }

    public static final class TransactionRating {
        public final String reviewerId, revieweeId, comment;
        public final int score;

        TransactionRating(JSONObject row) throws JSONException {
            reviewerId = row.getString("reviewer_id");
            revieweeId = row.getString("reviewee_id");
            score = row.getInt("score");
            comment = row.isNull("comment") ? "" : row.optString("comment");
        }
    }

    public static final class RatingState {
        public final List<TransactionRating> rows=new ArrayList<>();
        public final long deadline;
        public double average;
        public int count;
        RatingState(long deadline){this.deadline=deadline;}
    }

    public RatingState transactionRatings(String auth, Rental rental) throws Exception {
        String transactionId=rental.remoteId;
        RatingState result = new RatingState(CatalogApi.deadline(auth,transactionId));
        for (JSONObject row : AccountActivityApi.transactionRatings(auth, transactionId)) {
            result.rows.add(new TransactionRating(row));
        }
        if(!result.rows.isEmpty()){
            try {
                JSONObject profile=ProfileApi.profile(auth,rental.owner?rental.requesterId:rental.ownerId).optJSONObject(0);
                if(profile!=null){
                    result.average=profile.optDouble("rating_average",0);
                    result.count=profile.optInt("rating_count");
                }
            } catch(java.io.IOException | JSONException ignored){
                // A secondary profile read must not turn a submitted rating into a failed write.
            }
        }
        return result;
    }

    public void submitRating(String auth, String uid, Rental rental, int score, String comment) throws Exception {
        if (!uid.equals(rental.owner ? rental.ownerId : rental.requesterId)) throw new ApiFailure(403,"rating_denied");
        if (score < 1 || score > 5) throw new IllegalArgumentException("Invalid rating score");
        AccountActivityApi.submitRating(auth, rental.remoteId, uid, rental.owner ? rental.requesterId : rental.ownerId, score, comment);
    }

    public ChatThreads threads(String auth,String uid) throws Exception {
        ChatThreads result=new ChatThreads();
        List<JSONObject> threads=ChatApi.inbox(auth);
        Set<String> participants=new LinkedHashSet<>();
        for(JSONObject row:threads)participants.add(otherParticipant(row,uid));
        Map<String,JSONObject> users=ProfileApi.chatProfiles(auth,new ArrayList<>(participants));
        for(JSONObject row:threads){
            Instant readTime=row.isNull("last_read_at")?Instant.EPOCH:
                    date(row,"last_read_at").toInstant();
            addChat(result,row,uid,users.get(otherParticipant(row,uid)),readTime);
        }
        return result;
    }

    private JSONObject openThread(String auth,String uid,String productId) throws Exception {
        JSONObject row=ChatApi.openChat(auth,productId);
        if(!productId.equals(row.getString("product_id"))||!uid.equals(row.getString("requester_id"))){
            throw new ApiFailure(0,"chat_response_mismatch");
        }
        return row;
    }

    public Rental requestProductRent(String auth, String uid, String productId, LocalDate start, LocalDate end)
            throws Exception {
        JSONObject thread = openThread(auth, uid, productId);
        return requestRent(auth, uid, thread.getString("id"), start, end);
    }

    public ChatThreads openChat(String auth,String uid,String productId) throws Exception {
        JSONObject row = openThread(auth, uid, productId);
        String peer=otherParticipant(row,uid);
        ChatThreads result=new ChatThreads();
        addChat(result,row,uid,ProfileApi.chatProfiles(auth,Collections.singletonList(peer)).get(peer),Instant.EPOCH);
        return result;
    }

    private void addChat(ChatThreads result,JSONObject row,String uid,JSONObject profile,Instant readTime) throws Exception {
        String name=profile==null?null:value(profile,"display_name");
        int count=profile==null?0:profile.optInt("rating_count");
        UserRating reputation=count>0?new UserRating(profile.getDouble("rating_average"),count):null;
        String remote=row.getString("id");
        int local=id(remote);
        var last=row.isNull("last_message_at")?null:date(row,"last_message_at");
        Message preview=last==null?null:Message.text(value(row,"last_message_preview"),false,last.format(TIME));
        int unread=last!=null&&last.toInstant().isAfter(readTime)?1:0;
        String label=name==null||name.isEmpty()?"Người dùng ShareBox":name;
        result.conversations.put(local,new Conversation(local,id(row.getString("product_id")),label,initials(label),unread,preview,
                row.optBoolean("hidden_in_inbox"),row.optBoolean("blocked_by_me"),
                row.optBoolean("blocked_by_other"),reputation,
                profile==null || profile.isNull("avatar_url") ? null : profile.getString("avatar_url")));
        result.ids.put(local,remote);
        String transaction=value(row,"transaction_id");
        if(!transaction.isEmpty())result.transactionIds.put(local,id(transaction));
        if(uid.equals(row.getString("owner_id")))result.ownerThreads.add(local);
        result.readTimes.put(local,readTime);
        if(last!=null)result.latestTimes.put(local,last.toInstant());
    }

    public ChatHistory messages(String auth,String uid,String conversationId,ChatMessage cursor,boolean newer)
            throws Exception {
        List<ChatMessage> result=new ArrayList<>();
        JSONArray rows;
        do{
            rows=ChatApi.messages(auth,conversationId,cursor==null?null:cursor.createdAt,
                    cursor==null?null:cursor.id,newer);
            for(int i=0;i<rows.length();i++){
                JSONObject row=rows.getJSONObject(i);
                String type=row.getString("message_type"),content=value(row,"content");
                if(!"TEXT".equals(type)&&content.isEmpty()){
                    switch(type){
                        case "QR": content="Mã QR thanh toán"; break;
                        case "IMAGE": content="Hình ảnh"; break;
                        case "RECEIPT": content="Biên nhận thanh toán"; break;
                        default: content="Tệp đính kèm";
                    }
                }
                var timestamp=date(row,"created_at");
                List<Integer> positions=new ArrayList<>();
                JSONArray images=row.getJSONArray("box_chat_images");
                if(images.length()>3)throw new JSONException("Too many image attachments");
                for(int image=0;image<images.length();image++){
                    int position=images.getJSONObject(image).getInt("position");
                    if(position<0||position>2||positions.contains(position)){
                        throw new JSONException("Invalid image position");
                    }
                    positions.add(position);
                }
                Collections.sort(positions);
                cursor=new ChatMessage(UUID.fromString(row.getString("id")).toString(),type,value(row,"attachment_path"),
                        timestamp.toInstant(),Message.text(content,uid.equals(row.getString("sender_id")),timestamp.format(TIME)),
                        positions);
                result.add(cursor);
            }
        }while(newer&&rows.length()==ChatApi.PAGE_SIZE);
        if(result.isEmpty()&&!ChatApi.canReadThread(auth,conversationId)){
            throw new ApiFailure(403,"chat_not_allowed");
        }
        return new ChatHistory(result,!newer&&rows.length()==ChatApi.PAGE_SIZE);
    }

    public void sendChatText(String auth,String uid,String conversationId,String messageId,String text) throws Exception {
        JSONObject sent=ChatApi.sendText(auth,conversationId,messageId,text);
        if(!messageId.equals(sent.getString("id"))||!conversationId.equals(sent.getString("conversation_id"))
                ||!uid.equals(sent.getString("sender_id"))||!"TEXT".equals(sent.getString("message_type"))
                ||!text.equals(sent.getString("content"))){
            throw new ApiFailure(0,"chat_response_mismatch");
        }
    }

    public void readChat(String auth, String uid, String conversationId, ChatMessage latest) throws Exception {
        ChatApi.readChat(auth, conversationId, latest.id);
        AccountActivityApi.markChatNotificationsRead(auth, uid, conversationId,
                latest.createdAt.toString(), Instant.now().toString());
    }

    public void updateChatInbox(String auth,String conversationId,ChatInboxAction action) throws Exception {
        ChatApi.updateInbox(auth,conversationId,action.name());
    }

    public Rental requestRent(String auth, String uid, String thread, LocalDate start, LocalDate end) throws Exception {
        JSONObject row = ChatApi.requestRent(auth, thread, start.toString(), end.toString());
        if (!thread.equals(row.getString("conversation_id")) || !uid.equals(row.getString("requester_id"))
                || !start.toString().equals(row.getString("start_date"))
                || !end.toString().equals(row.getString("end_date")) || !"PENDING".equals(row.getString("status"))) {
            throw new ApiFailure(0, "chat_response_mismatch");
        }
        return new Rental(id(row.getString("id")), id(row.getString("product_id")), row, uid);
    }

    public interface ChatImageSource {
        void discard();
        String previewUri();
        int size() throws java.io.IOException;
        ChatImageUpload read() throws java.io.IOException;
    }

    public static final class ChatImageUpload {
        public final byte[] bytes;
        public final String mimeType, extension;

        public ChatImageUpload(byte[] bytes, String mimeType, String extension) {
            this.bytes = bytes;
            this.mimeType = mimeType;
            this.extension = extension;
        }
    }

    public void sendChatImages(String auth,String uid,String conversationId,String messageId,String kind,String caption,
                               List<ChatImageSource> sources,IntConsumer progress) throws Exception {
        if(sources.isEmpty()||sources.size()>3)throw new ApiFailure(400,"chat_invalid_image");
        JSONObject status=ChatApi.imageStatus(auth,conversationId,messageId);
        if(!status.optBoolean("published")){
            if(!status.optBoolean("accepting",true))throw new ApiFailure(503,"chat_media_unavailable");
            JSONArray sizes=status.optJSONArray("sizes");
            if(sizes==null){
                sizes=new JSONArray();
                for(ChatImageSource source:sources){
                    int size=source.size();
                    if(size<1||size>StorageApi.CHAT_IMAGE_LIMIT)throw new ApiFailure(400,"chat_invalid_image");
                    sizes.put(size);
                }
            }
            if(sizes.length()!=sources.size())throw new ApiFailure(0,"chat_response_mismatch");
            JSONObject reservation=ChatApi.reserveImages(auth,conversationId,messageId,kind,caption,sizes);
            if(!reservation.getBoolean("published")){
                uploadMissingChatImages(auth,conversationId,messageId,sources,progress,sizes,reservation);
            }
        }
        JSONObject sent=ChatApi.publishImages(auth,conversationId,messageId);
        if(!messageId.equals(sent.getString("id"))||!conversationId.equals(sent.getString("conversation_id"))
                ||!uid.equals(sent.getString("sender_id"))||!kind.equals(sent.getString("message_type"))
                ||!caption.equals(value(sent,"content"))
                ||!sent.getString("attachment_path").startsWith("box-chat-images-v2/normalized/")){
            throw new ApiFailure(0,"chat_response_mismatch");
        }
    }

    public boolean chatDraftPublished(String auth,String conversationId,String messageId) throws Exception {
        try{
            return ChatApi.imageStatus(auth,conversationId,messageId).optBoolean("published");
        }catch(ApiFailure failure){
            if("chat_reservation_expired".equals(failure.code))return false;
            throw failure;
        }
    }

    private void uploadMissingChatImages(String auth,String conversationId,String messageId,List<ChatImageSource> sources,
                                         IntConsumer progress,JSONArray sizes,JSONObject reservation) throws Exception {
        JSONArray ready=reservation.getJSONArray("ready");
        Set<Integer> completed=new HashSet<>();
        for(int i=0;i<ready.length();i++){
            int position=ready.getInt(i);
            if(position<0||position>=sources.size()||!completed.add(position)){
                throw new ApiFailure(0,"chat_response_mismatch");
            }
        }
        progress.accept(completed.size());
        for(int i=0;i<sources.size();i++){
            if(!completed.contains(i)){
                ChatImageUpload image=sources.get(i).read();
                if(image.bytes.length!=sizes.getInt(i))throw new ApiFailure(400,"chat_invalid_image");
                StorageApi.uploadChatImage(auth,conversationId,messageId,i,image.mimeType,image.extension,image.bytes);
                completed.add(i);
                progress.accept(completed.size());
            }
        }
    }

    private static String otherParticipant(JSONObject row,String uid) throws Exception {
        String owner=row.getString("owner_id");
        return owner.equals(uid)?row.getString("requester_id"):owner;
    }

    public Catalog catalog(String auth, String uid) throws Exception {
        Catalog result = new Catalog();
        Map<String,String> categoryNames=activeCategories(auth);
        List<JSONObject> products = CatalogApi.products(auth);
        for (JSONObject row : products) result.ownerIds.put(row.getString("id"), row.getString("owner_id"));
        for(var entry:readProducts(auth,uid,products,categoryNames,Collections.emptySet(),result.missingMedia).entrySet()){
            Product product=entry.getValue();
            result.products.add(product);
            result.productIds.put(product.id,entry.getKey());
        }
        for(JSONObject row : CatalogApi.favorites(auth,uid)){
            String productId=row.getString("product_id");
            Integer localId=ids.get(productId);
            if(localId!=null && result.productIds.containsKey(localId))result.favorites.add(localId);
        }
        return result;
    }

    public Map<String,String> activeCategories(String auth) throws Exception {
        Map<String,String> result=new LinkedHashMap<>();
        for(JSONObject row:CatalogApi.activeCategories(auth)){
            Object id=row.opt("id");
            Object name=row.opt("name");
            if(!(id instanceof String)||!(name instanceof String)||((String)name).trim().isEmpty()){
                throw new JSONException("Invalid category fields");
            }
            String categoryId;
            try{
                categoryId=UUID.fromString((String)id).toString();
            }catch(IllegalArgumentException error){
                throw new JSONException("Invalid category UUID");
            }
            if(!categoryId.equalsIgnoreCase((String)id)||result.putIfAbsent(categoryId,(String)name)!=null){
                throw new JSONException("Invalid or duplicate category UUID");
            }
        }
        return result;
    }

    // Spell out abbreviated spoken VND amounts for the recommendation service.
    private static String explicitBudget(String question) {
        var amount = java.util.regex.Pattern.compile(
                "(?iu)(?<![\\d.,])([0-9]{1,3}(?:[.,][0-9]{1,3})?)\\s*(triệu|nghìn|ngàn|k)\\b(?!\\s*(?:rưỡi|[0-9]))")
                .matcher(question);
        StringBuffer result = new StringBuffer();
        while (amount.find()) {
            int shift = amount.group(2).equalsIgnoreCase("triệu") ? 6 : 3;
            String digits = new java.math.BigDecimal(amount.group(1).replace(',', '.'))
                    .movePointRight(shift).toBigIntegerExact().toString();
            amount.appendReplacement(result, digits);
        }
        return amount.appendTail(result).toString();
    }

    public Recommendations recommend(String auth,String uid,String question,JSONObject context,JSONArray history) throws Exception {
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));
        String normalized = com.example.shareboxapp.data.Models.search(question);
        LocalDate from = null, through = null;
        if (normalized.contains("cuoi tuan")) {
            LocalDate sunday = today.with(java.time.temporal.TemporalAdjusters.nextOrSame(java.time.DayOfWeek.SUNDAY));
            through = normalized.contains("tuan sau") ? sunday.plusWeeks(1) : sunday;
            from = through.equals(today) ? today : through.minusDays(1);
        } else if (normalized.contains("ngay mai") || normalized.contains("hom nay")
                || normalized.contains("bay gio") || normalized.contains("hien tai")) {
            from = normalized.contains("hom nay") || !normalized.contains("ngay mai") ? today : today.plusDays(1);
            through = normalized.contains("ngay mai") ? today.plusDays(1) : from;
        }
        var response=RecommendationsApi.recommend(auth,explicitBudget(question),context,history);
        if(response.criteria.has("start_date")){
            from=response.criteria.isNull("start_date")?null:LocalDate.parse(response.criteria.getString("start_date"));
            through=from==null?null:LocalDate.parse(response.criteria.getString("end_date"));
        }
        List<Recommendation> matches=new ArrayList<>();
        if(!response.matches.isEmpty()){
            var products=publishedProducts(auth,uid,response.matches.keySet());
            for(var match:response.matches.entrySet()){
                Product product=products.get(match.getKey());
                var candidate=match.getValue();
                if(product!=null&&candidate.title.equals(product.name)&&candidate.region.equals(product.location)
                        &&candidate.rate==product.rate){
                    Recommendation item = withAvailability(auth,match.getKey(),candidate.reason,product,from,through);
                    if (from != null && item.availability == Recommendation.Availability.UNKNOWN)
                        throw new java.io.IOException("Availability unavailable");
                    if (from == null || item.availability == Recommendation.Availability.FREE) matches.add(item);
                }
            }
        }
        String status="matches".equals(response.status)&&matches.isEmpty()?"empty":response.status;
        String reply=response.reply;
        return new Recommendations(status,reply,response.criteria,matches);
    }

    private Recommendation withAvailability(String auth, String remote, String reason, Product product, LocalDate from, LocalDate through) throws Exception {
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));
        Recommendation.Availability availability;
        try {
            boolean busy = bookedRanges(auth, remote).stream().anyMatch(r -> r.overlaps(from == null ? today : from, through == null ? today.plusDays(1) : through));
            availability = busy ? Recommendation.Availability.BUSY : Recommendation.Availability.FREE;
        } catch (ApiFailure failure) {
            if (failure.status == 401) throw failure;
            availability = Recommendation.Availability.UNKNOWN;
        } catch (IOException | JSONException failure) {
            availability = Recommendation.Availability.UNKNOWN;
        }
        return new Recommendation(remote,reason,product,availability,today,from,through);
    }

    public List<Recommendation> availableNow(String auth, String uid, Set<String> candidates) throws Exception {
        List<Recommendation> result = new ArrayList<>();
        if (candidates.isEmpty()) return result;
        for (var item : publishedProducts(auth,uid,candidates).entrySet()) {
            Recommendation checked = withAvailability(auth,item.getKey(),null,item.getValue(),null,null);
            if (checked.availability == Recommendation.Availability.FREE) result.add(checked);
            if (result.size() == 3) break;
        }
        return result;
    }

    public Product recommendedProduct(String auth,String uid,String remoteId) throws Exception {
        return publishedProducts(auth,uid,Collections.singleton(remoteId)).get(remoteId);
    }

    private Map<String,Product> publishedProducts(String auth,String uid,Collection<String> ids) throws Exception {
        List<JSONObject> products=CatalogApi.publishedProducts(auth,uid,ids);
        Map<String,String> categories=new HashMap<>();
        for(JSONObject row:products){
            JSONObject category=row.optJSONObject("categories");
            if(category!=null&&category.optBoolean("is_active")){
                categories.put(value(row,"category_id"),category.getString("name"));
            }
        }
        return readProducts(auth,uid,products,categories,ids,new HashSet<>());
    }

    private Map<String,Product> readProducts(String auth,String uid,List<JSONObject> products,
            Map<String,String> categoryNames,Collection<String> mediaProductIds,Set<String> missingMedia) throws Exception {
        List<String> ownerIds=new ArrayList<>(products.stream().map(p->p.optString("owner_id"))
                .filter(s->!s.isEmpty()).collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new)));
        Map<String,String> owners=ProfileApi.displayNames(auth,ownerIds);
        Map<String,List<String>> images=new HashMap<>();
        List<String> paths=new ArrayList<>(), ids=new ArrayList<>();
        Map<String,String> prefixes=new HashMap<>();
        for(JSONObject product:products){
            String id=product.getString("id");
            prefixes.put(id,product.getString("owner_id")+"/"+id+"/");
        }
        for(JSONObject row:CatalogApi.productMedia(auth,mediaProductIds)){
            String id=row.getString("product_id"), path=row.getString("storage_path");
            if(prefixes.containsKey(id)&&path.startsWith(prefixes.get(id))){
                paths.add(path);
                ids.add(id);
            }
        }
        try {
            List<String> signed = StorageApi.signedGallery(auth, paths, true);
            for (int i = 0; i < signed.size(); i++) {
                if (signed.get(i) == null) missingMedia.add(ids.get(i));
                else images.computeIfAbsent(ids.get(i), k -> new ArrayList<>()).add(signed.get(i));
            }
        } catch (IOException | org.json.JSONException failure) {
            if (failure instanceof ApiFailure && ((ApiFailure) failure).status == 401) throw failure;
            missingMedia.addAll(ids);
        }
        Map<String,Product> result=new LinkedHashMap<>();
        for(JSONObject row:products){
            String id=row.getString("id");
            result.put(id,readProduct(row,uid,categoryNames.getOrDefault(value(row,"category_id"),""),
                    owners.getOrDefault(row.getString("owner_id"),""),images.getOrDefault(id,Collections.emptyList())));
        }
        return result;
    }

    public void favorite(String auth,String uid,String productId,boolean saved) throws Exception {
        if(saved){
            CatalogApi.addFavorite(auth,uid,productId);
        }else{
            CatalogApi.removeFavorite(auth,uid,productId);
        }
    }

    public Product saveListing(String auth,String uid,String productId,String categoryId,Product p,
                               Product previous, android.content.ContentResolver resolver) throws Exception {
        boolean creating=previous==null;
        ListingFilters.Condition condition=ListingFilters.Condition.fromStored(p.condition);
        if(!p.own||p.status==Status.REMOVED||categoryId==null||condition==null||p.name.trim().isEmpty()
                ||p.description.trim().isEmpty()||p.rate<=0||p.deposit<0||p.quantity!=1){
            throw new IllegalArgumentException("Invalid paid rental listing");
        }
        String storedCondition=condition==ListingFilters.Condition.NEW?"NEW":"GOOD";
        JSONObject fields=new JSONObject().put("title",p.name).put("description",p.description)
                .put("category_id",categoryId).put("daily_rate",p.rate)
                .put("deposit_amount",p.deposit).put("region",p.location);
        if(creating||!p.condition.equals(previous.condition))fields.put("condition",storedCondition);
        if(creating)fields.put("id",productId).put("owner_id",uid).put("status","PUBLISHED");
        JSONObject row;
        if(creating){
            JSONArray result=CatalogApi.createListing(auth,fields);
            if(result.length()==0){
                List<JSONObject> existing=CatalogApi.ownedListing(auth,uid,productId);
                if(existing.size()!=1)throw new java.io.IOException("No owned listing was found after create");
                row=existing.get(0);
                if(!"PUBLISHED".equals(value(row,"status"))||!p.name.equals(value(row,"title"))
                        ||!p.description.equals(value(row,"description"))||!categoryId.equals(value(row,"category_id"))
                        ||!storedCondition.equals(value(row,"condition"))||!p.location.equals(value(row,"region"))
                        ||p.rate!=amount(row,"daily_rate")||p.deposit!=amount(row,"deposit_amount")){
                    throw new ApiFailure(409,"listing_exists_with_other_values");
                }
            }else{
                row=oneListing(result);
            }
        }else{
            row=oneListing(CatalogApi.updateListing(auth,uid,productId,fields));
        }
        if(!productId.equals(row.getString("id"))||!uid.equals(row.getString("owner_id"))){
            throw new java.io.IOException("Unexpected listing in write response");
        }
        List<String> prior=creating?Collections.emptyList():previous.images;
        if(p.images.equals(prior))return readProduct(row,uid,p.category,p.owner,p.images);
        String folder=uid+"/"+productId+"/";
        List<String> old=new ArrayList<>(),paths=new ArrayList<>(),uploaded=new ArrayList<>();
        for(String url:prior){
            String prefix="/storage/v1/object/sign/product-media/";
            String path=android.net.Uri.parse(url).getPath();
            if(path==null||!path.startsWith(prefix+folder))throw new ApiFailure(409,"stale_gallery");
            old.add(path.substring(prefix.length()));
        }
        try {
            for(String image:p.images){
                int index=prior.indexOf(image);
                if(index>=0)paths.add(old.get(index));
                else{
                    String path=StorageApi.uploadProduct(auth,folder,resolver,image);
                    uploaded.add(path);
                    paths.add(path);
                }
            }
            CatalogApi.gallery(auth,productId,old,paths);
        } catch(Exception error){
            // Storage RLS also protects referenced objects on a lost RPC response.
            for(String path:uploaded){
                try { StorageApi.deleteProductImage(auth,path); }
                catch(java.io.IOException cleanup){ error.addSuppressed(cleanup); }
            }
            if(error instanceof ApiFailure && "invalid_image".equals(((ApiFailure)error).code))throw error;
            throw new ApiFailure(409,"gallery_failed");
        }
        for(String path:old)if(!paths.contains(path))StorageApi.deleteProductImage(auth,path);
        return readProduct(row,uid,p.category,p.owner,StorageApi.signedGallery(auth,paths));
    }

    public void listingStatus(String auth,String uid,String productId,Status status) throws Exception {
        JSONObject row=status==Status.REMOVED
                ?oneListing(CatalogApi.removeListing(auth,productId))
                :oneListing(CatalogApi.updateListingStatus(auth,uid,productId,status(status)));
        if(!productId.equals(row.getString("id"))||!status(status).equals(row.getString("status"))){
            throw new java.io.IOException("Unexpected listing status response");
        }
    }

    private static JSONObject oneListing(JSONArray rows) throws Exception {
        if(rows.length()!=1)throw new java.io.IOException("No authorized listing was written");
        return rows.getJSONObject(0);
    }

    private Product readProduct(JSONObject row,String uid,String category,String ownerName,List<String> images) throws Exception {
        Status status;
        switch(row.getString("status")) {
            case "PUBLISHED": status=Status.ACTIVE; break;
            case "DRAFT":
            case "HIDDEN": status=Status.HIDDEN; break;
            case "DELETED": status=Status.REMOVED; break;
            default: throw new java.io.IOException("Unknown listing status");
        }
        ListingFilters.Condition condition=ListingFilters.Condition.fromStored(row.getString("condition"));
        if(condition==null)throw new java.io.IOException("Unknown listing condition");
        return new Product(id(row.getString("id")),row.getString("title"),art(category),
                amount(row,"daily_rate"),amount(row,"deposit_amount"),value(row,"region"),1,
                ownerName.isEmpty()?"Chủ sản phẩm":ownerName,category,condition.label,value(row,"description"),
                uid.equals(row.getString("owner_id")),status,date(row,"created_at").toLocalDate(),0,0,images,"");
    }

    public Inbox notifications(String auth,String uid) throws Exception {
        Inbox result=new Inbox();
        for(JSONObject row : AccountActivityApi.notifications(auth,uid)){
            String remote=row.getString("id");
            int local=id(remote);
            String reference=value(row,"reference_id");
            result.notices.add(new Notice(local,noticeType(row.getString("notification_type")),row.getString("title"),
                    value(row,"body"),date(row,"created_at").format(TIME),reference.isEmpty()?0:id(reference),row.getBoolean("is_read")));
            result.noticeIds.put(local,remote);
        }
        return result;
    }

    public void markRead(String auth,String uid,String noticeId) throws Exception {
        AccountActivityApi.markNotificationRead(auth,uid,noticeId,Instant.now().toString());
    }

    public List<BookedRange> bookedRanges(String auth, String product) throws Exception {
        org.json.JSONArray rows = AccountActivityApi.bookedRanges(auth, product);
        List<BookedRange> ranges = new ArrayList<>();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.getJSONObject(i);
            ranges.add(new BookedRange(LocalDate.parse(row.getString("start_date")), LocalDate.parse(row.getString("end_date"))));
        }
        return ranges;
    }

    public FinanceSummary summary(String auth) throws Exception {
        JSONObject row = AccountActivityApi.financeSummary(auth);
        org.json.JSONArray recent = row.getJSONArray("entries");
        List<JSONObject> rows = new ArrayList<>();
        for (int i = 0; i < recent.length(); i++) rows.add(recent.getJSONObject(i));
        return new FinanceSummary(amount(row,"net_revenue"), amount(row,"held_deposits"),
                amount(row,"receivables"), amount(row,"pending_refunds"), entries(rows));
    }

    public List<Entry> finance(String auth,String uid) throws Exception {
        return entries(AccountActivityApi.financeEntries(auth,uid));
    }

    private List<Entry> entries(List<JSONObject> rows) throws Exception {
        List<Entry> result=new ArrayList<>();
        for(JSONObject row : rows){
            String kind=row.getString("entry_type");
            boolean incoming=row.getString("direction").equals("IN");
            EntryType type;
            switch(kind){
                case "DEPOSIT_PAID":
                case "DEPOSIT_HELD": type=EntryType.HELD; break;
                case "RENTAL_REFUND_PAID":
                case "RENTAL_REFUND_RECEIVED":
                case "DEPOSIT_REFUND_RECEIVED":
                case "DEPOSIT_REFUND_PAID": type=EntryType.REFUND; break;
                case "DEPOSIT_DEDUCTION_RECEIVED":
                case "DEPOSIT_DEDUCTION_PAID": type=EntryType.DEDUCTION; break;
                default: type=incoming?EntryType.INCOME:EntryType.EXPENSE; break;
            }
            String description=value(row,"description");
            result.add(new Entry(description.isEmpty()?kind:description,(incoming?1:-1)*amount(row,"amount"),
                    type,date(row,"created_at").toLocalDate(),kind));
        }
        return result;
    }

    private synchronized int id(String uuid){return ids.computeIfAbsent(uuid,key->ids.size()+1000);}
    private static long amount(JSONObject row,String key){return new java.math.BigDecimal(row.optString(key,"0")).longValueExact();}
    private static java.time.ZonedDateTime date(JSONObject row,String key) throws Exception {
        return OffsetDateTime.parse(row.getString(key)).atZoneSameInstant(ZoneId.systemDefault());
    }
    private static String value(JSONObject row,String key){return row.isNull(key)?"":row.optString(key);}
    private static String status(Status status){return status==Status.ACTIVE?"PUBLISHED":status==Status.HIDDEN?"HIDDEN":"DELETED";}
    private static NoticeType noticeType(String type){
        switch(type){
            case "CHAT_MESSAGE": return NoticeType.CHAT;
            case "RENTAL_REQUEST": return NoticeType.REQUEST;
            case "PAYMENT_UPDATE": return NoticeType.PAYMENT;
            case "HANDOVER": return NoticeType.HANDOVER;
            case "RETURN": return NoticeType.RETURN;
            case "RATING": return NoticeType.RATING;
            case "DISPUTE": return NoticeType.DISPUTE;
            default: return NoticeType.STATUS;
        }
    }
    private static Art art(String category){
        String name=search(category);
        if(name.contains("laptop")||name.contains("may tinh"))return Art.LAPTOP;
        if(name.contains("dung cu"))return Art.DRILL;
        if(name.contains("the thao"))return Art.BIKE;
        if(name.contains("gia dung"))return Art.CHAIR;
        return Art.CAMERA;
    }
}
