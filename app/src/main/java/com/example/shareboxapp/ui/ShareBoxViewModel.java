package com.example.shareboxapp.ui;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import com.example.shareboxapp.R;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.ChatHistory;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.Recommendation;
import com.example.shareboxapp.data.supabase.api.SupabaseRealtime;
import com.example.shareboxapp.data.supabase.SupabaseSessionRepository.Account;
import com.example.shareboxapp.data.supabase.api.ApiFailure;
import static com.example.shareboxapp.data.Models.*;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.IOException;
import java.time.Instant;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.IntConsumer;

public final class ShareBoxViewModel extends ViewModel {
    public static final int MAX_ASSISTANT_MESSAGE_LENGTH=500;
    public State state = new State();
    private String sessionUid;
    private SupabaseSessionViewModel auth;
    private SupabaseDataRepository data;
    private SupabaseDataRepository.Catalog catalog;
    private SupabaseDataRepository.Inbox inbox;
    public final Map<Integer,SupabaseDataRepository.Rental> liveRentals=new LinkedHashMap<>();
    private SupabaseDataRepository.ChatThreads chatThreads;
    private final SupabaseRealtime realtime=new SupabaseRealtime(this::reloadChats,this::connectRealtime);
    private boolean chatLoading;
    private boolean chatDirty;
    private int activeChat;
    private boolean realtimeAuthLoading;
    private final Map<Integer,ChatHistory> chatHistories=new HashMap<>();
    private final Set<Integer> historyLoads=new HashSet<>();
    private final Set<Integer> historyFailures=new HashSet<>();
    private final Set<Integer> chatOpens=new HashSet<>();
    private final Set<Integer> chatSends=new HashSet<>();
    private final Map<Integer,String> acknowledgedMessages=new HashMap<>();
    private final Set<Integer> chatReads=new HashSet<>();
    private final Set<Integer> favoriteWrites = new HashSet<>();
    private final MutableLiveData<State> live = new MutableLiveData<>(state);
    private final MutableLiveData<Integer> cloud = new MutableLiveData<>(0);
    private final MutableLiveData<Integer> feedback = new MutableLiveData<>();
    private final MutableLiveData<Integer> assistantUpdates=new MutableLiveData<>(0);
    private final Map<Message,List<Recommendation>> recommendations=new HashMap<>();
    private JSONObject assistantCriteria=new JSONObject();
    private String assistantRetry;
    private int assistantError;
    private boolean openingRecommendation;
    private boolean loading;
    private boolean loadFailed;
    private boolean catalogLoading;
    private boolean catalogLoadFailed;
    private boolean listingCategoriesLoading;
    private final MutableLiveData<ListingCategories> listingCategories=new MutableLiveData<>();
    public LiveData<State> changes(){ return live; }
    public void changed(){ live.setValue(state); }
    public void attach(SupabaseSessionViewModel auth){this.auth=auth;}
    public LiveData<Integer> cloudChanges(){return cloud;}
    public LiveData<Integer> cloudFeedback(){return feedback;}
    public void clearFeedback(){feedback.setValue(null);}
    public boolean loading(){return loading;}
    public boolean loadFailed(){return loadFailed||catalogLoadFailed;}
    private void cloudChanged(){changed();cloud.setValue(cloud.getValue()+1);}
    private void connectRealtime(){
        if(data==null||realtimeAuthLoading)return;
        realtimeAuthLoading=true;
        SupabaseDataRepository source=data;
        auth.loadData(sessionUid,token->token,(token,error)->{
            if(source!=data)return;
            realtimeAuthLoading=false;
            if(error==null)realtime.authenticate(token);
            else realtime.retryLater();
        });
    }
    public void reloadChats(){
        if(data==null)return;
        if(chatLoading){chatDirty=true;return;}
        SupabaseDataRepository source=data;
        String uid=sessionUid;
        chatLoading=true;
        auth.loadData(uid,token->source.threads(token,uid),(value,error)->{
            if(source!=data)return;
            chatLoading=false;
            if(error==null){
                chatThreads=value;
                for(Conversation next:value.conversations.values()){
                    Conversation previous=state.chats.get(next.id);
                    if(previous!=null)next.messages.addAll(previous.messages);
                }
                state.chats.clear();
                state.chats.putAll(value.conversations);
                cloudChanged();
                loadMessages();
            }else{
                loadFailed=true;
                cloudChanged();
            }
            if(chatDirty){chatDirty=false;reloadChats();}
        });
    }
    public void openLiveChat(int id){activeChat=id;loadMessages();}
    public void closeLiveChat(int id){if(activeChat==id)activeChat=0;}
    public ChatHistory chatHistory(int id){return chatHistories.get(id);}
    public boolean chatHistoryFailed(int id){return historyFailures.contains(id);}
    public boolean sendingChat(int id){return chatSends.contains(id);}
    public String acknowledgedMessage(int id){return acknowledgedMessages.get(id);}
    public void loadMessages(){
        if(data==null||chatThreads==null||activeChat==0)return;
        SupabaseDataRepository source=data;
        int id=activeChat;
        String remote=chatThreads.ids.get(id),uid=sessionUid;
        if(remote==null||!historyLoads.add(id))return;
        auth.loadData(uid,token->source.messages(token,uid,remote),(value,error)->{
            if(source!=data)return;
            historyLoads.remove(id);
            if(id!=activeChat)return;
            Conversation row=state.chats.get(id);
            if(error==null&&row!=null){
                historyFailures.remove(id);
                chatHistories.put(id,value);
                row.messages.clear();
                row.messages.addAll(value.messages);
                markChatRead(source,uid,id,remote,value);
            }else if(error!=null)historyFailures.add(id);
            cloudChanged();
        });
    }

    public void startLiveChat(int productId,IntConsumer opened){
        String remote=catalog==null?null:catalog.productIds.get(productId);
        if(data==null||remote==null||!chatOpens.add(productId))return;
        SupabaseDataRepository source=data;
        String uid=sessionUid;
        auth.loadData(uid,token->source.openChat(token,uid,remote),(created,error)->{
            if(source!=data)return;
            chatOpens.remove(productId);
            if(error!=null){feedback.setValue(chatError(error,R.string.sb_chat_open_failed));return;}
            Conversation thread=created.conversations.values().iterator().next();
            if(chatThreads==null)chatThreads=created;
            else{
                chatThreads.ids.putAll(created.ids);
                chatThreads.readTimes.putIfAbsent(thread.id,created.readTimes.get(thread.id));
            }
            state.chats.putIfAbsent(thread.id,thread);
            opened.accept(thread.id);
            reloadChats();
        });
    }

    public boolean sendLiveChat(int id,String messageId,String text){
        String remote=chatThreads==null?null:chatThreads.ids.get(id);
        if(data==null||remote==null||!chatSends.add(id))return false;
        SupabaseDataRepository source=data;
        String uid=sessionUid;
        auth.loadData(uid,token->{source.sendChatText(token,uid,remote,messageId,text);return null;},(ignored,error)->{
            if(source!=data)return;
            chatSends.remove(id);
            if(error!=null)feedback.setValue(chatError(error,R.string.sb_chat_send_failed));
            else{
                acknowledgedMessages.put(id,messageId);
                reloadChats();
                loadMessages();
            }
            cloudChanged();
        });
        return true;
    }

    private void markChatRead(SupabaseDataRepository source,String uid,int id,String remote,ChatHistory history){
        if(history.latestTime==null||!history.latestTime.isAfter(chatThreads.readTimes.getOrDefault(id,Instant.EPOCH))
                ||!chatReads.add(id))return;
        auth.loadData(uid,token->{source.readChat(token,remote,history.latestId);return null;},(ignored,error)->{
            if(source!=data)return;
            chatReads.remove(id);
            if(error!=null||chatThreads==null||!chatThreads.ids.containsKey(id))return;
            chatThreads.readTimes.merge(id,history.latestTime,(current,seen)->current.isAfter(seen)?current:seen);
            reloadChats();
        });
    }

    private int chatError(Exception error,int fallback){
        if(error instanceof ApiFailure){
            ApiFailure failure=(ApiFailure)error;
            if("PGRST202".equals(failure.code))return R.string.sb_live_operation_unavailable;
            if("chat_not_allowed".equals(failure.code))return R.string.sb_chat_not_allowed;
        }
        return fallback;
    }

    public void refreshCatalog(){
        if(data==null||catalogLoading)return;
        String uid=sessionUid;
        SupabaseDataRepository source=data;
        catalogLoading=true;
        auth.loadData(uid,token->source.catalog(token,uid),(value,error)->{
            if(source!=data)return;
            catalogLoading=false;
            catalogLoadFailed=error!=null;
            if(!catalogLoadFailed){
                catalog=value;
                state.products.clear();state.products.addAll(value.products);
                state.favorites.clear();state.favorites.addAll(value.favorites);
            }
            cloudChanged();
        });
    }

    public void reload(){
        if(sessionUid==null||loading)return;
        String uid=sessionUid;
        SupabaseDataRepository source=data;
        loading=true;
        loadFailed=false;
        cloudChanged();
        refreshCatalog();
        auth.loadData(uid,token->source.notifications(token,uid),(value,error)->{
            if(source!=data)return;
            if(error==null){
                inbox=value;
                state.notices.clear();state.notices.addAll(value.notices);
            }else loadFailed=true;
            cloudChanged();
        });
        auth.loadData(uid,token->source.finance(token,uid),(value,error)->{
            if(source!=data)return;
            if(error==null){state.entries.clear();state.entries.addAll(value);}
            else loadFailed=true;
            cloudChanged();
        });
        auth.loadData(uid,token->source.rentals(token,uid),(value,error)->{
            if(source!=data)return;
            if(error==null){liveRentals.clear();liveRentals.putAll(value);}
            else loadFailed=true;
            loading=false;
            cloudChanged();
        });
        reloadChats();
    }
    public boolean setSessionIdentity(Account account) {
        String uid = account == null ? null : account.id;
        if (Objects.equals(sessionUid, uid)) {
            if (account != null && state.profile != account.profile) {
                state.profile = account.profile;
                changed();
            }
            return false;
        }
        sessionUid = uid;
        realtime.close();
        boolean dark = state.dark;
        state = new State();
        data = account==null?null:new SupabaseDataRepository();
        catalog=null;
        inbox=null;
        liveRentals.clear();
        chatThreads=null;
        activeChat=0;
        chatLoading=false;
        chatDirty=false;
        realtimeAuthLoading=false;
        chatHistories.clear();
        historyLoads.clear();
        historyFailures.clear();
        chatOpens.clear();
        chatSends.clear();
        acknowledgedMessages.clear();
        chatReads.clear();
        favoriteWrites.clear();
        recommendations.clear();
        assistantCriteria=new JSONObject();
        assistantRetry=null;
        assistantError=0;
        openingRecommendation=false;
        loading=false;
        loadFailed=false;
        catalogLoading=false;
        catalogLoadFailed=false;
        listingCategoriesLoading=false;
        listingCategories.setValue(null);
        clearFeedback();
        state.dark = dark;
        if (account != null) {
            state.profile = account.profile;
        }
        changed();
        assistantChanged();
        if(data!=null){reload();connectRealtime();}
        return true;
    }
    public LiveData<Integer> assistantUpdates(){return assistantUpdates;}
    public List<Recommendation> recommendations(Message reply){
        return recommendations.getOrDefault(reply,Collections.emptyList());
    }
    public boolean canRetryAssistant(){return assistantRetry!=null&&!state.assistantBusy;}
    public int assistantError(){return assistantError;}

    private void assistantChanged(){assistantUpdates.setValue(assistantUpdates.getValue()+1);}

    public boolean ask(String input){
        String question=input.trim();
        if(question.isEmpty()||state.assistantBusy
                ||question.codePointCount(0,question.length())>MAX_ASSISTANT_MESSAGE_LENGTH)return false;
        if(data==null)return false;
        if(!question.equals(assistantRetry))state.assistant.add(Message.text(question,true,clock()));
        requestRecommendations(question);
        return true;
    }

    public void retryAssistant(){
        if(data!=null&&canRetryAssistant())requestRecommendations(assistantRetry);
    }

    private void requestRecommendations(String question){
        SupabaseDataRepository source=data;
        String uid=sessionUid;
        JSONObject criteria=assistantCriteria;
        assistantRetry=null;
        assistantError=0;
        state.assistantBusy=true;
        assistantChanged();
        auth.loadData(uid,token->source.recommend(token,uid,question,criteria),(result,error)->{
            if(source!=data)return;
            state.assistantBusy=false;
            if(error==null){
                assistantCriteria=result.criteria;
                Message reply=Message.text(auth.getApplication().getString(assistantResult(result.status)),false,clock());
                state.assistant.add(reply);
                recommendations.put(reply,result.matches);
            }else{
                assistantRetry=question;
                assistantError=assistantFailure(error);
            }
            assistantChanged();
        });
    }

    public void openRecommendation(Recommendation item,IntConsumer opened,Runnable unavailable){
        if(data==null||openingRecommendation)return;
        openingRecommendation=true;
        SupabaseDataRepository source=data;
        String uid=sessionUid;
        auth.loadData(uid,token->source.recommendedProduct(token,uid,item.remoteId),(product,error)->{
            if(source!=data)return;
            openingRecommendation=false;
            if(error!=null||product==null){unavailable.run();return;}
            int position=state.products.indexOf(state.product(product.id));
            if(position>=0)state.products.set(position,product);
            else state.products.add(product);
            if(catalog!=null)catalog.productIds.put(product.id,item.remoteId);
            opened.accept(product.id);
        });
    }

    private static int assistantResult(String status){
        switch(status){
            case "matches": return R.string.sb_ai_matches;
            case "empty": return R.string.sb_ai_no_matches;
            case "scan_limited": return R.string.sb_ai_scan_limited;
            case "clarify_product": return R.string.sb_ai_clarify_product;
            case "clarify_budget": return R.string.sb_ai_clarify_budget;
            case "unsupported_intent": return R.string.sb_ai_unsupported_intent;
            case "unsupported_request": return R.string.sb_ai_unsupported_request;
            default: return R.string.sb_ai_error;
        }
    }

    private static int assistantFailure(Exception error){
        if(error instanceof ApiFailure){
            ApiFailure failure=(ApiFailure)error;
            if(failure.rateLimited())return R.string.sb_ai_rate_limited;
            if(failure.status==404||"ai_not_configured".equals(failure.code))return R.string.sb_ai_unavailable;
            if(failure.status==504)return R.string.sb_ai_timeout;
        }
        if(error instanceof java.io.InterruptedIOException)return R.string.sb_ai_timeout;
        return R.string.sb_ai_error;
    }
    public void favorite(int id){
        String uid=sessionUid, remote=catalog==null?null:catalog.productIds.get(id);
        if(remote==null || !favoriteWrites.add(id))return;
        boolean selected=!state.favorites.contains(id);
        SupabaseDataRepository source=data;
        auth.loadData(uid,token->{source.favorite(token,uid,remote,selected);return null;},(ignored,error)->{
            if(source!=data)return;
            favoriteWrites.remove(id);
            if(error!=null){feedback.setValue(R.string.sb_live_operation_failed);return;}
            if(selected)state.favorites.add(id);else state.favorites.remove(id);
            cloudChanged();
        });
    }
    private void listing(Product p){
        for(int i=0;i<state.products.size();i++){
            if(state.products.get(i).id==p.id){state.products.set(i,p);cloudChanged();return;}
        }
        state.products.add(0,p);cloudChanged();
    }
    public int nextProduct(){return state.products.stream().mapToInt(p->p.id).max().orElse(0)+1;}
    public static final class ListingCategories {
        public final Map<String,String> names;
        public final int errorMessage;

        ListingCategories(Map<String,String> names,int errorMessage){
            this.names=names;
            this.errorMessage=errorMessage;
        }

        public int unavailableMessage(){
            if(errorMessage!=0)return errorMessage;
            return names.isEmpty()?R.string.sb_listing_categories_empty:R.string.sb_listing_category_required;
        }
    }

    public LiveData<ListingCategories> listingCategories(){return listingCategories;}

    public void refreshListingCategories(){
        if(listingCategoriesLoading)return;
        if(data==null){
            listingCategories.setValue(new ListingCategories(Collections.emptyMap(),R.string.sb_listing_categories_permission));
            return;
        }
        SupabaseDataRepository source=data;
        listingCategoriesLoading=true;
        listingCategories.setValue(null);
        auth.loadData(sessionUid,source::activeCategories,(names,error)->{
            if(source!=data)return;
            listingCategoriesLoading=false;
            listingCategories.setValue(error==null?new ListingCategories(names,0):
                    new ListingCategories(Collections.emptyMap(),categoryLoadError(error)));
        });
    }

    private static int categoryLoadError(Exception error){
        if(error instanceof ApiFailure){
            ApiFailure failure=(ApiFailure)error;
            if(failure.invalidSession()||failure.status==403||"42501".equals(failure.code)){
                return R.string.sb_listing_categories_permission;
            }
        }else if(error instanceof IOException){
            return R.string.sb_listing_categories_network;
        }else if(error instanceof JSONException){
            return R.string.sb_listing_categories_invalid_response;
        }
        return R.string.sb_listing_categories_failed;
    }

    public void saveLiveListing(Product p,String draftId,String categoryId,boolean statusOnly,IntConsumer done){
        if(data==null){done.accept(R.string.sb_live_operation_failed);return;}
        boolean creating=draftId!=null;
        String uid=sessionUid;
        String remote=creating?draftId:catalog==null?null:catalog.productIds.get(p.id);
        Product original=creating?null:state.product(p.id);
        if(!p.own||remote==null||(!creating&&(original==null||!original.own||original.status==Status.REMOVED))){
            done.accept(R.string.sb_live_operation_failed);
            return;
        }
        ListingCategories categories=listingCategories.getValue();
        if(!statusOnly&&(categories==null||categoryId==null||!p.category.equals(categories.names.get(categoryId)))){
            done.accept(R.string.sb_listing_category_required);
            return;
        }
        if(!statusOnly&&!p.images.equals(creating?Collections.emptyList():original.images)){
            done.accept(R.string.sb_live_media_unavailable);
            return;
        }
        SupabaseDataRepository source=data;
        auth.loadData(uid,token->{
            if(!statusOnly)return source.saveListing(token,uid,remote,categoryId,p,original);
            source.listingStatus(token,uid,remote,p.status);
            return p;
        },(saved,error)->{
            if(source!=data)return;
            if(error==null){
                if(catalog==null)catalog=new SupabaseDataRepository.Catalog();
                catalog.productIds.put(saved.id,remote);
                listing(saved);
                done.accept(0);
                return;
            }
            if(error instanceof ApiFailure){
                ApiFailure failure=(ApiFailure)error;
                if("listing_exists_with_other_values".equals(failure.code)){
                    refreshCatalog();
                    done.accept(R.string.sb_listing_already_saved);
                    return;
                }
                if(statusOnly&&p.status==Status.REMOVED){
                    if("PGRST202".equals(failure.code)){
                        done.accept(R.string.sb_listing_remove_unavailable);
                        return;
                    }
                    if("PT409".equals(failure.code)){
                        done.accept(R.string.sb_listing_remove_blocked);
                        return;
                    }
                }
                if(!statusOnly){
                    if("23503".equals(failure.code)){
                        refreshListingCategories();
                        done.accept(R.string.sb_listing_category_changed);
                        return;
                    }
                    if("42501".equals(failure.code)||failure.status==403){
                        done.accept(R.string.sb_listing_access_denied);
                        return;
                    }
                    if("23514".equals(failure.code)||"22003".equals(failure.code)){
                        done.accept(R.string.sb_listing_invalid_values);
                        return;
                    }
                }
            }
            done.accept(R.string.sb_live_operation_failed);
        });
    }
    public void markNotifications(Notice notice){
        if(inbox==null||sessionUid==null)return;
        if(notice!=null&&notice.read)return;
        String uid=sessionUid, remote=notice==null?null:inbox.noticeIds.get(notice.id);
        if(notice!=null&&remote==null)return;
        SupabaseDataRepository source=data;
        auth.loadData(uid,token->{source.markRead(token,uid,remote);return null;},(ignored,error)->{
            if(source!=data)return;
            if(error!=null){feedback.setValue(R.string.sb_live_operation_failed);return;}
            for(Notice row:state.notices)if(notice==null||row.id==notice.id)row.read=true;
            cloudChanged();
        });
    }
    public static String clock(){return LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"));}
    @Override protected void onCleared(){realtime.close();}
}
