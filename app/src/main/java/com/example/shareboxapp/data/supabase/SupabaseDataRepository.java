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

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

import static com.example.shareboxapp.data.Models.*;

/** Coordinates Supabase data reads and writes and maps them to ShareBox models. */
public final class SupabaseDataRepository {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    public static final int MAX_MESSAGE_LENGTH = 2000;
    private final Map<String,Integer> ids = new HashMap<>();

    public static final class Catalog {
        public final List<Product> products = new ArrayList<>();
        public final Map<Integer,String> productIds = new HashMap<>();
        public final Set<Integer> favorites = new LinkedHashSet<>();
    }

    public static final class Recommendation {
        public final String remoteId, reason;
        public final Product product;

        Recommendation(String remoteId,String reason,Product product){
            this.remoteId=remoteId;
            this.reason=reason;
            this.product=product;
        }
    }

    public static final class Recommendations {
        public final String status;
        public final JSONObject criteria;
        public final List<Recommendation> matches;

        Recommendations(String status,JSONObject criteria,List<Recommendation> matches){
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
        public final Map<Integer,Instant> readTimes=new HashMap<>();
    }

    public static final class ChatHistory {
        public final List<Message> messages=new ArrayList<>();
        public String latestId;
        public Instant latestTime;
    }

    public static final class Rental {
        public final int id, productId;
        public final LocalDate start, end;
        public final long fee, deposit;
        public final boolean owner;
        public final String status;
        public final List<Obligation> obligations=new ArrayList<>();

        Rental(int id,int productId,JSONObject row,String uid) throws Exception {
            this.id=id;this.productId=productId;
            start=LocalDate.parse(row.getString("start_date"));
            end=LocalDate.parse(row.getString("end_date"));
            fee=amount(row,"rental_fee");
            deposit=amount(row,"deposit_amount");
            owner=uid.equals(row.getString("owner_id"));
            status=row.getString("status");
        }
    }

    public static final class Obligation {
        public final String type, status;
        public final long amount;
        public final boolean payable;

        Obligation(JSONObject row,String uid) throws Exception {
            type=row.getString("obligation_type");
            status=row.getString("status");
            amount=amount(row,"amount");
            payable=uid.equals(row.getString("payer_id"));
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

    public ChatThreads threads(String auth,String uid) throws Exception {
        ChatThreads result=new ChatThreads();
        Map<String,Instant> readTimes=new HashMap<>();
        for(JSONObject row:ChatApi.readMarkers(auth,uid)){
            readTimes.put(row.getString("conversation_id"),date(row,"last_read_at").toInstant());
        }
        List<JSONObject> threads=ChatApi.threads(auth);
        Set<String> participants=new LinkedHashSet<>();
        for(JSONObject row:threads)participants.add(otherParticipant(row,uid));
        Map<String,String> users=ProfileApi.displayNames(auth,new ArrayList<>(participants));
        for(JSONObject row:threads){
            String remote=row.getString("id");
            Instant readTime=readTimes.getOrDefault(remote,Instant.EPOCH);
            addChat(result,row,users.get(otherParticipant(row,uid)),readTime);
        }
        return result;
    }

    public ChatThreads openChat(String auth,String uid,String productId) throws Exception {
        JSONObject row=ChatApi.openChat(auth,productId);
        if(!productId.equals(row.getString("product_id"))||!uid.equals(row.getString("requester_id"))){
            throw new ApiFailure(0,"chat_response_mismatch");
        }
        String peer=otherParticipant(row,uid);
        ChatThreads result=new ChatThreads();
        addChat(result,row,ProfileApi.displayNames(auth,Collections.singletonList(peer)).get(peer),Instant.EPOCH);
        return result;
    }

    private void addChat(ChatThreads result,JSONObject row,String name,Instant readTime) throws Exception {
        String remote=row.getString("id");
        int local=id(remote);
        var last=row.isNull("last_message_at")?null:date(row,"last_message_at");
        Message preview=last==null?null:Message.text(value(row,"last_message_preview"),false,last.format(TIME));
        int unread=last!=null&&last.toInstant().isAfter(readTime)?1:0;
        String label=name==null||name.isEmpty()?"Người dùng ShareBox":name;
        result.conversations.put(local,new Conversation(local,id(row.getString("product_id")),label,initials(label),unread,preview));
        result.ids.put(local,remote);
        result.readTimes.put(local,readTime);
    }

    public ChatHistory messages(String auth,String uid,String conversationId) throws Exception {
        ChatHistory result=new ChatHistory();
        for(JSONObject row:ChatApi.messages(auth,conversationId)){
            String type=row.getString("message_type");
            String content=value(row,"content");
            if(!type.equals("TEXT")&&content.isEmpty())content=type.equals("QR")?"Mã QR":"Tệp đính kèm";
            var timestamp=date(row,"created_at");
            result.messages.add(Message.text(content,uid.equals(row.getString("sender_id")),timestamp.format(TIME)));
            result.latestId=row.getString("id");
            result.latestTime=timestamp.toInstant();
        }
        return result;
    }

    public void sendChatText(String auth,String uid,String conversationId,String messageId,String text) throws Exception {
        JSONObject sent=ChatApi.sendText(auth,conversationId,messageId,text);
        if(!messageId.equals(sent.getString("id"))||!conversationId.equals(sent.getString("conversation_id"))
                ||!uid.equals(sent.getString("sender_id"))||!"TEXT".equals(sent.getString("message_type"))
                ||!text.equals(sent.getString("content"))){
            throw new ApiFailure(0,"chat_response_mismatch");
        }
    }

    public void readChat(String auth,String conversationId,String messageId) throws Exception {
        ChatApi.readChat(auth,conversationId,messageId);
    }

    private static String otherParticipant(JSONObject row,String uid) throws Exception {
        String owner=row.getString("owner_id");
        return owner.equals(uid)?row.getString("requester_id"):owner;
    }

    public Catalog catalog(String auth, String uid) throws Exception {
        Catalog result = new Catalog();
        Map<String,String> categoryNames=activeCategories(auth);
        List<JSONObject> products = CatalogApi.products(auth);
        for(var entry:readProducts(auth,uid,products,categoryNames,Collections.emptySet()).entrySet()){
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

    public Recommendations recommend(String auth,String uid,String question,JSONObject context) throws Exception {
        var response=RecommendationsApi.recommend(auth,question,context);
        List<Recommendation> matches=new ArrayList<>();
        if(!response.matches.isEmpty()){
            var products=publishedProducts(auth,uid,response.matches.keySet());
            for(var match:response.matches.entrySet()){
                Product product=products.get(match.getKey());
                var candidate=match.getValue();
                if(product!=null&&candidate.title.equals(product.name)&&candidate.region.equals(product.location)
                        &&candidate.rate==product.rate){
                    matches.add(new Recommendation(match.getKey(),candidate.reason,product));
                }
            }
        }
        String status="matches".equals(response.status)&&matches.isEmpty()?"empty":response.status;
        return new Recommendations(status,response.criteria,matches);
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
        return readProducts(auth,uid,products,categories,ids);
    }

    private Map<String,Product> readProducts(String auth,String uid,List<JSONObject> products,
            Map<String,String> categoryNames,Collection<String> mediaProductIds) throws Exception {
        List<String> ownerIds=new ArrayList<>(products.stream().map(p->p.optString("owner_id"))
                .filter(s->!s.isEmpty()).collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new)));
        Map<String,String> owners=ProfileApi.displayNames(auth,ownerIds);
        Map<String,List<String>> images=new HashMap<>();
        for(JSONObject row:CatalogApi.productMedia(auth,mediaProductIds)){
            String productId=row.getString("product_id"), path=row.getString("storage_path");
            if(!path.startsWith(productId+"/"))continue;
            String url=StorageApi.publicObject("product-media",path);
            if(url!=null)images.computeIfAbsent(productId,k->new ArrayList<>()).add(url);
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
                               Product previous) throws Exception {
        boolean creating=previous==null;
        ListingFilters.Condition condition=ListingFilters.Condition.fromStored(p.condition);
        if(!p.own||p.status==Status.REMOVED||categoryId==null||condition==null||p.name.trim().isEmpty()
                ||p.description.trim().isEmpty()||p.rate<=0||p.deposit<0||p.quantity!=1){
            throw new IllegalArgumentException("Invalid paid rental listing");
        }
        if(!p.images.equals(creating?Collections.emptyList():previous.images)){
            throw new IllegalArgumentException("Unpublished listing media");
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
        return readProduct(row,uid,p.category,p.owner,p.images);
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

    public List<Entry> finance(String auth,String uid) throws Exception {
        List<Entry> result=new ArrayList<>();
        for(JSONObject row : AccountActivityApi.financeEntries(auth,uid)){
            String kind=row.getString("entry_type");
            boolean incoming=row.getString("direction").equals("IN");
            EntryType type;
            switch(kind){
                case "DEPOSIT_PAID":
                case "DEPOSIT_HELD": type=EntryType.HELD; break;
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

    private int id(String uuid){return ids.computeIfAbsent(uuid,key->ids.size()+1000);}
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
            case "HANDOVER":
            case "RETURN": return NoticeType.REMINDER;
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
