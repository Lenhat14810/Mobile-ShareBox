package com.example.shareboxapp.data;

import org.json.JSONArray;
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
import static com.example.shareboxapp.data.SupabaseSessionRepository.body;
import static com.example.shareboxapp.data.SupabaseSessionRepository.execute;

/** PostgREST operations covered by the existing authenticated grants and RLS. */
public final class SupabaseDataRepository {
    private static final int PAGE_SIZE = 100;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private final Api api = SupabaseClient.REST.create(Api.class);
    private final Map<String,Integer> ids = new HashMap<>();

    interface Api {
        @GET("rest/v1/{table}") Call<ResponseBody> rows(@Path("table") String table,
                @Header("Authorization") String authorization, @QueryMap Map<String,String> query);
        @POST("rest/v1/{table}") Call<ResponseBody> insert(@Path("table") String table,
                @Header("Authorization") String authorization, @Header("Prefer") String prefer,
                @QueryMap Map<String,String> query, @Body RequestBody body);
        @PATCH("rest/v1/{table}") Call<ResponseBody> update(@Path("table") String table,
                @Header("Authorization") String authorization, @Header("Prefer") String prefer,
                @QueryMap Map<String,String> query, @Body RequestBody body);
        @DELETE("rest/v1/{table}") Call<ResponseBody> delete(@Path("table") String table,
                @Header("Authorization") String authorization, @QueryMap Map<String,String> query);
    }

    public static final class Catalog {
        public final List<Product> products = new ArrayList<>();
        public final Map<Integer,String> productIds = new HashMap<>();
        public final Map<String,String> categories = new LinkedHashMap<>();
        public final Set<Integer> favorites = new LinkedHashSet<>();
    }

    public static final class Inbox {
        public final List<Notice> notices = new ArrayList<>();
        public final Map<Integer,String> noticeIds = new HashMap<>();
    }

    public static final class ChatThreads {
        public final Map<Integer,Conversation> conversations=new LinkedHashMap<>();
        public final Map<Integer,String> ids=new HashMap<>();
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
            int local=id(remote);
            java.time.ZonedDateTime last=row.isNull("last_message_at")?null:date(row,"last_message_at");
            // The inbox preview has no sender information or unread count in this schema.
            Message preview=last==null?null:Message.text(value(row,"last_message_preview"),false,last.format(TIME));
            boolean unread=last!=null&&last.toInstant().isAfter(readTimes.getOrDefault(remote,Instant.EPOCH));
            String name=users.getOrDefault(otherParticipant(row,uid),"");
            if(name.isEmpty())name="Người dùng ShareBox";
            result.conversations.put(local,new Conversation(local,id(row.getString("product_id")),name,initials(name),unread?1:0,preview));
            result.ids.put(local,remote);
        }
        return result;
    }

    public List<Message> messages(String auth,String uid,String conversationId) throws Exception {
        List<Message> result=new ArrayList<>();
        for(JSONObject row:rows(auth,"messages","id,sender_id,message_type,content,created_at",
                "created_at.asc,id.asc",Collections.singletonMap("conversation_id","eq."+conversationId))){
            String type=row.getString("message_type");
            String content=value(row,"content");
            if(!type.equals("TEXT")&&content.isEmpty())content=type.equals("QR")?"Mã QR":"Tệp đính kèm";
            result.add(Message.text(content,uid.equals(row.getString("sender_id")),date(row,"created_at").format(TIME)));
        }
        return result;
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
        Map<String,String> categoryNames = new HashMap<>();
        for (JSONObject row : rows(auth,"categories","id,name","name.asc,id.asc",Collections.singletonMap("is_active","eq.true"))) {
            result.categories.put(row.getString("name"),row.getString("id"));
            categoryNames.put(row.getString("id"),row.getString("name"));
        }
        List<JSONObject> products = rows(auth,"products",
                "id,owner_id,category_id,title,description,condition,daily_rate,deposit_amount,region,status,created_at",
                "created_at.desc,id.asc",Collections.emptyMap());
        List<String> ownerIds = new ArrayList<>(products.stream().map(p -> p.optString("owner_id"))
                .filter(s -> !s.isEmpty()).collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new)));
        Map<String,String> owners=profileNames(auth,ownerIds);
        Map<String,List<String>> images = new HashMap<>();
        for (JSONObject row : rows(auth,"product_media","id,product_id,storage_path,is_primary,display_order",
                "is_primary.desc,display_order.asc,id.asc",Collections.emptyMap())) {
            String productId=row.getString("product_id"), path=row.getString("storage_path");
            if (!path.startsWith(productId+"/")) continue;
            String url=SupabaseClient.publicObject("product-media",path);
            if(url!=null)images.computeIfAbsent(productId,k->new ArrayList<>()).add(url);
        }
        for (JSONObject row : products) {
            String id=row.getString("id"), owner=row.getString("owner_id");
            int localId=id(id);
            Status status;
            switch(row.getString("status")) {
                case "PUBLISHED": status=Status.ACTIVE; break;
                case "DRAFT":
                case "HIDDEN": status=Status.HIDDEN; break;
                case "DELETED": status=Status.REMOVED; break;
                default: throw new java.io.IOException("Unknown listing status");
            }
            String category=categoryNames.getOrDefault(row.getString("category_id"),"");
            ListingFilters.Condition condition=ListingFilters.Condition.valueOf(row.getString("condition"));
            String ownerName=owners.getOrDefault(owner,"");
            result.products.add(new Product(localId,row.getString("title"),art(category),
                    amount(row,"daily_rate"),amount(row,"deposit_amount"),value(row,"region"),1,
                    ownerName.isEmpty()?"Chủ sản phẩm":ownerName,category,condition.label,value(row,"description"),
                    uid.equals(owner),status,date(row,"created_at").toLocalDate(),0,0,
                    images.getOrDefault(id,Collections.emptyList()),""));
            result.productIds.put(localId,id);
        }
        for(JSONObject row : rows(auth,"favorites","product_id","product_id.asc",Collections.singletonMap("user_id","eq."+uid))){
            String productId=row.getString("product_id");
            Integer localId=ids.get(productId);
            if(localId!=null && result.productIds.containsKey(localId))result.favorites.add(localId);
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

    public void saveListing(String auth,String uid,String productId,String categoryId,Product p) throws Exception {
        ListingFilters.Condition condition=ListingFilters.Condition.fromStored(p.condition);
        if(categoryId==null||condition==null||p.rate<=0||p.deposit<0||p.quantity!=1)throw new IllegalArgumentException();
        JSONObject fields=new JSONObject().put("title",p.name).put("description",p.description)
                .put("category_id",categoryId).put("condition",condition.name()).put("daily_rate",p.rate)
                .put("deposit_amount",p.deposit).put("region",p.location);
        if(productId==null)fields.put("owner_id",uid).put("status","PUBLISHED");
        RequestBody payload=RequestBody.create(okhttp3.MediaType.get("application/json"),fields.toString());
        if(productId==null){
            execute(api.insert("products",auth,"return=minimal",Collections.emptyMap(),payload));
        }else{
            updated("products",auth,filters("owner_id",uid,"id",productId),payload);
        }
    }

    public void listingStatus(String auth,String uid,String productId,Status status) throws Exception {
        updated("products",auth,filters("owner_id",uid,"id",productId),body("status",status(status)));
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

    private void updated(String table,String auth,Map<String,String> filters,RequestBody payload) throws Exception {
        Map<String,String> query=new LinkedHashMap<>(filters);
        query.put("select","id");
        JSONArray result=new JSONArray(execute(api.update(table,auth,"return=representation",query,payload)));
        if(result.length()!=1)throw new java.io.IOException("No authorized row was updated");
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
