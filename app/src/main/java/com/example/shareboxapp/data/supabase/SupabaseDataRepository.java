package com.example.shareboxapp.data.supabase;

import com.example.shareboxapp.data.ListingFilters;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

import okhttp3.RequestBody;
import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.http.*;

import static com.example.shareboxapp.data.Models.*;
import static com.example.shareboxapp.data.supabase.SupabaseSessionRepository.body;
import static com.example.shareboxapp.data.supabase.SupabaseSessionRepository.execute;

/** PostgREST operations covered by the existing authenticated grants and RLS. */
public final class SupabaseDataRepository {
    private static final int PAGE_SIZE = 100;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final String MESSAGE_COLUMNS = "id,sender_id,message_type,content,created_at";
    public static final int MAX_MESSAGE_LENGTH = 2000;
    private static final String PRODUCT_COLUMNS =
            "id,owner_id,category_id,title,description,condition,daily_rate,deposit_amount,region,status,created_at";
    private final Api api;
    private final Map<String,Integer> ids = new HashMap<>();

    public SupabaseDataRepository() {
        this(SupabaseClient.REST.create(Api.class));
    }

    SupabaseDataRepository(Api api) {
        this.api = api;
    }

    interface Api {
        @GET("rest/v1/{table}") Call<ResponseBody> rows(@Path("table") String table,
                @Header("Authorization") String authorization, @QueryMap Map<String,String> query);
        @POST("rest/v1/{table}") Call<ResponseBody> insert(@Path("table") String table,
                @Header("Authorization") String authorization, @Header("Prefer") String prefer,
                @QueryMap Map<String,String> query, @Body RequestBody body);
        @PATCH("rest/v1/{table}") Call<ResponseBody> update(@Path("table") String table,
                @Header("Authorization") String authorization, @Header("Prefer") String prefer,
                @QueryMap Map<String,String> query, @Body RequestBody body);
        @POST("rest/v1/rpc/soft_remove_owned_product") Call<ResponseBody> removeListing(
                @Header("Authorization") String authorization, @Body RequestBody body);
        @POST("rest/v1/rpc/open_box_chat") Call<ResponseBody> openChat(
                @Header("Authorization") String authorization, @Body RequestBody body);
        @POST("rest/v1/rpc/send_box_chat_text") Call<ResponseBody> sendChatText(
                @Header("Authorization") String authorization, @Body RequestBody body);
        @POST("rest/v1/rpc/read_box_chat") Call<ResponseBody> readChat(
                @Header("Authorization") String authorization, @Body RequestBody body);
        @DELETE("rest/v1/{table}") Call<ResponseBody> delete(@Path("table") String table,
                @Header("Authorization") String authorization, @QueryMap Map<String,String> query);
    }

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
        for(JSONObject row:rows(auth,"transactions",
                "id,product_id,owner_id,start_date,end_date,rental_fee,deposit_amount,status",
                "created_at.desc,id.asc",Collections.emptyMap())){
            int id=id(row.getString("id"));
            result.put(id,new Rental(id,id(row.getString("product_id")),row,uid));
        }
        for(JSONObject row:rows(auth,"payment_obligations",
                "id,transaction_id,payer_id,obligation_type,status,amount",
                "created_at.asc,id.asc",Collections.emptyMap())){
            Rental rental=result.get(ids.get(row.getString("transaction_id")));
            if(rental!=null)rental.obligations.add(new Obligation(row,uid));
        }
        return result;
    }

    public ChatThreads threads(String auth,String uid) throws Exception {
        ChatThreads result=new ChatThreads();
        Map<String,Instant> readTimes=new HashMap<>();
        for(JSONObject row:rows(auth,"conversation_reads","conversation_id,last_read_at","conversation_id.asc",
                Collections.singletonMap("user_id","eq."+uid))){
            readTimes.put(row.getString("conversation_id"),date(row,"last_read_at").toInstant());
        }
        List<JSONObject> threads=rows(auth,"conversations","id,product_id,owner_id,requester_id,last_message_at,last_message_preview",
                "last_message_at.desc.nullslast,id.asc",Collections.emptyMap());
        Set<String> participants=new LinkedHashSet<>();
        for(JSONObject row:threads)participants.add(otherParticipant(row,uid));
        Map<String,String> users=profileNames(auth,new ArrayList<>(participants));
        for(JSONObject row:threads){
            String remote=row.getString("id");
            Instant readTime=readTimes.getOrDefault(remote,Instant.EPOCH);
            addChat(result,row,users.get(otherParticipant(row,uid)),readTime);
        }
        return result;
    }

    public ChatThreads openChat(String auth,String uid,String productId) throws Exception {
        JSONObject row=new JSONObject(execute(api.openChat(auth,body("p_product_id",productId))));
        if(!productId.equals(row.getString("product_id"))||!uid.equals(row.getString("requester_id"))){
            throw new SupabaseSessionRepository.Failure(0,"chat_response_mismatch");
        }
        String peer=otherParticipant(row,uid);
        ChatThreads result=new ChatThreads();
        addChat(result,row,profileNames(auth,Collections.singletonList(peer)).get(peer),Instant.EPOCH);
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
        for(JSONObject row:rows(auth,"messages",MESSAGE_COLUMNS,
                "created_at.asc,id.asc",Collections.singletonMap("conversation_id","eq."+conversationId))){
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
        JSONObject sent=new JSONObject(execute(api.sendChatText(auth,
                body("p_conversation_id",conversationId,"p_message_id",messageId,"p_content",text))));
        if(!messageId.equals(sent.getString("id"))||!conversationId.equals(sent.getString("conversation_id"))
                ||!uid.equals(sent.getString("sender_id"))||!"TEXT".equals(sent.getString("message_type"))
                ||!text.equals(sent.getString("content"))){
            throw new SupabaseSessionRepository.Failure(0,"chat_response_mismatch");
        }
    }

    public void readChat(String auth,String conversationId,String messageId) throws Exception {
        execute(api.readChat(auth,body("p_conversation_id",conversationId,"p_message_id",messageId)));
    }

    private static String otherParticipant(JSONObject row,String uid) throws Exception {
        String owner=row.getString("owner_id");
        return owner.equals(uid)?row.getString("requester_id"):owner;
    }

    private Map<String,String> profileNames(String auth,List<String> ids) throws Exception {
        Map<String,String> names=new HashMap<>();
        for(int offset=0;offset<ids.size();offset+=PAGE_SIZE){
            List<String> batch=ids.subList(offset,Math.min(offset+PAGE_SIZE,ids.size()));
            for(JSONObject row:rows(auth,"profiles","id,display_name","id.asc",
                    Collections.singletonMap("id","in.("+String.join(",",batch)+")"))){
                names.put(row.getString("id"),value(row,"display_name"));
            }
        }
        return names;
    }

    public Catalog catalog(String auth, String uid) throws Exception {
        Catalog result = new Catalog();
        Map<String,String> categoryNames=activeCategories(auth);
        List<JSONObject> products = rows(auth,"products",PRODUCT_COLUMNS,
                "created_at.desc,id.asc",Collections.emptyMap());
        for(var entry:readProducts(auth,uid,products,categoryNames,Collections.emptyMap()).entrySet()){
            Product product=entry.getValue();
            result.products.add(product);
            result.productIds.put(product.id,entry.getKey());
        }
        for(JSONObject row : rows(auth,"favorites","product_id","product_id.asc",Collections.singletonMap("user_id","eq."+uid))){
            String productId=row.getString("product_id");
            Integer localId=ids.get(productId);
            if(localId!=null && result.productIds.containsKey(localId))result.favorites.add(localId);
        }
        return result;
    }

    public Map<String,String> activeCategories(String auth) throws Exception {
        Map<String,String> result=new LinkedHashMap<>();
        for(JSONObject row:rows(auth,"categories","id,name","name.asc,id.asc",
                Collections.singletonMap("is_active","eq.true"))){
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
        var response=SupabaseRecommendations.recommend(auth,question,context);
        List<Recommendation> matches=new ArrayList<>();
        if(!response.matches.isEmpty()){
            var products=publishedProducts(auth,uid,response.matches.keySet());
            for(var match:response.matches.entrySet()){
                Product product=products.get(match.getKey());
                if(match.getValue().stillMatches(product)){
                    matches.add(new Recommendation(match.getKey(),match.getValue().reason,product));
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
        String filter="in.("+String.join(",",ids)+")";
        Map<String,String> filters=new LinkedHashMap<>();
        filters.put("status","eq.PUBLISHED");
        filters.put("owner_id","neq."+uid);
        filters.put("id",filter);
        List<JSONObject> products=rows(auth,"products",PRODUCT_COLUMNS+",categories(name,is_active)","id.asc",filters);
        Map<String,String> categories=new HashMap<>();
        for(JSONObject row:products){
            JSONObject category=row.optJSONObject("categories");
            if(category!=null&&category.optBoolean("is_active")){
                categories.put(value(row,"category_id"),category.getString("name"));
            }
        }
        return readProducts(auth,uid,products,categories,Collections.singletonMap("product_id",filter));
    }

    private Map<String,Product> readProducts(String auth,String uid,List<JSONObject> products,
            Map<String,String> categoryNames,Map<String,String> mediaFilters) throws Exception {
        List<String> ownerIds=new ArrayList<>(products.stream().map(p->p.optString("owner_id"))
                .filter(s->!s.isEmpty()).collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new)));
        Map<String,String> owners=profileNames(auth,ownerIds);
        Map<String,List<String>> images=new HashMap<>();
        for(JSONObject row:rows(auth,"product_media","id,product_id,storage_path,is_primary,display_order",
                "is_primary.desc,display_order.asc,id.asc",mediaFilters)){
            String productId=row.getString("product_id"), path=row.getString("storage_path");
            if(!path.startsWith(productId+"/"))continue;
            String url=SupabaseClient.publicObject("product-media",path);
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
            execute(api.insert("favorites",auth,"resolution=ignore-duplicates,return=minimal",
                    Collections.singletonMap("on_conflict","user_id,product_id"),body("user_id",uid,"product_id",productId)));
        }else{
            execute(api.delete("favorites",auth,filters("user_id",uid,"product_id",productId)));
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
        RequestBody payload=RequestBody.create(okhttp3.MediaType.get("application/json"),fields.toString());
        JSONObject row;
        if(creating){
            Map<String,String> query=new LinkedHashMap<>();
            query.put("on_conflict","id");
            query.put("select",PRODUCT_COLUMNS);
            JSONArray result=new JSONArray(execute(api.insert("products",auth,"resolution=ignore-duplicates,return=representation",
                    query,payload)));
            if(result.length()==0){
                List<JSONObject> existing=rows(auth,"products",PRODUCT_COLUMNS,"id.asc",filters("owner_id",uid,"id",productId));
                if(existing.size()!=1)throw new java.io.IOException("No owned listing was found after create");
                row=existing.get(0);
                if(!"PUBLISHED".equals(value(row,"status"))||!p.name.equals(value(row,"title"))
                        ||!p.description.equals(value(row,"description"))||!categoryId.equals(value(row,"category_id"))
                        ||!storedCondition.equals(value(row,"condition"))||!p.location.equals(value(row,"region"))
                        ||p.rate!=amount(row,"daily_rate")||p.deposit!=amount(row,"deposit_amount")){
                    throw new SupabaseSessionRepository.Failure(409,"listing_exists_with_other_values");
                }
            }else{
                row=oneListing(result);
            }
        }else{
            row=updateListing(auth,uid,productId,PRODUCT_COLUMNS,payload);
        }
        if(!productId.equals(row.getString("id"))||!uid.equals(row.getString("owner_id"))){
            throw new java.io.IOException("Unexpected listing in write response");
        }
        return readProduct(row,uid,p.category,p.owner,p.images);
    }

    public void listingStatus(String auth,String uid,String productId,Status status) throws Exception {
        JSONObject row=status==Status.REMOVED
                ?oneListing(new JSONArray(execute(api.removeListing(auth,body("p_product_id",productId)))))
                :updateListing(auth,uid,productId,"id,status",body("status",status(status)));
        if(!productId.equals(row.getString("id"))||!status(status).equals(row.getString("status"))){
            throw new java.io.IOException("Unexpected listing status response");
        }
    }

    private JSONObject updateListing(String auth,String uid,String id,String select,RequestBody payload) throws Exception {
        Map<String,String> query=filters("owner_id",uid,"id",id);
        query.put("status","neq.DELETED");
        query.put("select",select);
        return oneListing(new JSONArray(execute(api.update("products",auth,"return=representation",query,payload))));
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
        for(JSONObject row : rows(auth,"notifications","id,title,body,notification_type,reference_id,is_read,created_at",
                "created_at.desc,id.asc",Collections.singletonMap("user_id","eq."+uid))){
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
        Map<String,String> filters=new LinkedHashMap<>();
        filters.put("user_id","eq."+uid);
        filters.put("is_read","eq.false");
        if(noticeId!=null)filters.put("id","eq."+noticeId);
        execute(api.update("notifications",auth,"return=minimal",filters,body("is_read",true,"read_at",Instant.now().toString())));
    }

    public List<Entry> finance(String auth,String uid) throws Exception {
        List<Entry> result=new ArrayList<>();
        for(JSONObject row : rows(auth,"finance_entries","id,entry_type,direction,amount,description,created_at",
                "created_at.desc,id.asc",Collections.singletonMap("user_id","eq."+uid))){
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

    private List<JSONObject> rows(String auth,String table,String select,String order,Map<String,String> filters) throws Exception {
        List<JSONObject> result=new ArrayList<>();
        Map<String,String> query=new LinkedHashMap<>(filters);
        query.put("select",select);
        query.put("order",order);
        query.put("limit",Integer.toString(PAGE_SIZE));
        for(int offset=0;;offset+=PAGE_SIZE){
            query.put("offset",Integer.toString(offset));
            JSONArray page=new JSONArray(execute(api.rows(table,auth,query)));
            for(int i=0;i<page.length();i++)result.add(page.getJSONObject(i));
            if(page.length()<PAGE_SIZE)return result;
        }
    }

    private static Map<String,String> filters(String first,String a,String second,String b){
        Map<String,String> query=new LinkedHashMap<>();
        query.put(first,"eq."+a);
        query.put(second,"eq."+b);
        return query;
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
