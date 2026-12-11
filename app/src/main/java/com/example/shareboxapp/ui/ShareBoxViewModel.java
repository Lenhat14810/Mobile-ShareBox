package com.example.shareboxapp.ui;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import com.example.shareboxapp.R;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.ChatHistory;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.ChatImageSource;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.ChatInboxAction;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.ChatMessage;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.Recommendation;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.RentOffer;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.RentalDecision;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.RentalPhase;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.RentalProgress;
import com.example.shareboxapp.data.supabase.api.SupabaseRealtime;
import com.example.shareboxapp.data.supabase.SupabaseSessionRepository.Account;
import com.example.shareboxapp.data.supabase.api.ApiFailure;
import com.example.shareboxapp.data.supabase.api.StorageApi;
import static com.example.shareboxapp.data.Models.*;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.IOException;
import java.time.Instant;
import java.time.LocalTime;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.IntConsumer;
import java.util.function.Consumer;
import java.util.function.BiConsumer;
import java.util.function.Function;

public final class ShareBoxViewModel extends ViewModel {
    public static final int MAX_ASSISTANT_MESSAGE_LENGTH=500;
    private static final int MAX_CHAT_READ_FAILURES=3;
    public State state = new State();
    private String sessionUid;
    private SupabaseSessionViewModel auth;
    private SupabaseDataRepository data;
    private SupabaseDataRepository.Catalog catalog;
    private SupabaseDataRepository.Inbox inbox;
    public final Map<Integer,SupabaseDataRepository.Rental> liveRentals=new LinkedHashMap<>();
    private SupabaseDataRepository.ChatThreads chatThreads;
    private final SupabaseRealtime realtime=new SupabaseRealtime(this::loadMessages,this::connectRealtime,
            this::onChatConnection);
    private final SupabaseRealtime rentalRealtime=new SupabaseRealtime(
            this::loadRentalProgress,this::connectRentalRealtime,connected->{});
    private int activeRental;
    private long rentalScope;
    private boolean rentalProgressLoading, rentalProgressDirty, rentalRealtimeAuthLoading;
    private boolean rentalExpiryAttempted;
    private int rentalProgressReadError, rentalProgressWriteError;
    private RentalProgress rentalProgress;
    private boolean chatLoading;
    private boolean chatDirty;
    private final List<Consumer<Boolean>> chatRefreshCallbacks=new ArrayList<>();
    private final List<Consumer<Boolean>> chatMessageRefreshCallbacks=new ArrayList<>();
    private int activeChat;
    private boolean realtimeAuthLoading;
    private boolean realtimeFailed;
    private long chatScope;
    private final Map<Integer,ChatHistory> chatHistories=new HashMap<>();
    private final Set<Integer> historyLoads=new HashSet<>();
    private final Map<Integer,Integer> historyFailures=new HashMap<>();
    private final Set<Integer> historyDirty=new HashSet<>();
    private boolean chatsFailed;
    private final Set<Integer> chatOpens=new HashSet<>();
    private final Set<Integer> chatSends=new HashSet<>();
    private final Set<Integer> chatRentRequests=new HashSet<>();
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final Map<Integer,Integer> uploadedImages=new HashMap<>();
    private final Map<Integer,String> expiredUploads=new HashMap<>();
    private final Map<Integer,String> acknowledgedMessages=new HashMap<>();
    private final Set<Integer> chatReads=new HashSet<>();
    private final Set<Integer> chatInboxWrites=new HashSet<>();
    private final Map<Integer,ReadRetry> readRetries=new HashMap<>();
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
    private final List<Consumer<Boolean>> catalogRefreshCallbacks=new ArrayList<>();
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
    private void onChatConnection(boolean connected){
        realtimeFailed=!connected;
        if(connected)readRetries.remove(activeChat);
        cloudChanged();
    }
    private void connectRealtime(){
        String remote=chatThreads==null?null:chatThreads.ids.get(activeChat);
        if(data==null||remote==null||realtimeAuthLoading)return;
        realtimeAuthLoading=true;
        SupabaseDataRepository source=data;
        long scope=chatScope;
        auth.loadData(sessionUid,token->token,(token,error)->{
            if(source!=data||scope!=chatScope)return;
            realtimeAuthLoading=false;
            if(error==null)realtime.authenticate(token,remote);
            else{
                realtimeFailed=true;
                cloudChanged();
                realtime.retryLater();
            }
        });
    }
    public void reloadChats(){reloadChats(null);}

    public void reloadChats(Consumer<Boolean> done){
        if(data==null){
            if(done!=null)done.accept(false);
            return;
        }
        if(done!=null)chatRefreshCallbacks.add(done);
        if(chatLoading){chatDirty=true;return;}
        SupabaseDataRepository source=data;
        String uid=sessionUid;
        chatLoading=true;
        auth.loadData(uid,token->source.threads(token,uid),(value,error)->{
            if(source!=data)return;
            chatLoading=false;
            chatsFailed=error!=null;
            if(error==null){
                if(chatThreads!=null){
                    value.conversations.forEach((id,thread)->{
                        Instant previous=chatThreads.readTimes.get(id),latest=value.latestTimes.get(id);
                        if(previous!=null){
                            value.readTimes.merge(id,previous,(a,b)->a.isAfter(b)?a:b);
                            thread.unread=latest!=null&&latest.isAfter(value.readTimes.get(id))?1:0;
                        }
                    });
                }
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
                cloudChanged();
                loadMessages();
            }
            if(chatDirty){
                chatDirty=false;
                reloadChats();
            }else finishRefresh(chatRefreshCallbacks,error==null);
        });
    }
    
    public void updateChatInbox(int id,ChatInboxAction action,int successMessage){
        String remote=chatThreads==null?null:chatThreads.ids.get(id);
        if(data==null||remote==null){feedback.setValue(R.string.sb_chat_action_failed);return;}
        if(!chatInboxWrites.add(id)){feedback.setValue(R.string.sb_chat_action_busy);return;}
        SupabaseDataRepository source=data;
        auth.loadData(sessionUid,token->{source.updateChatInbox(token,remote,action);return null;},(ignored,error)->{
            if(source!=data)return;
            if(error!=null){
                chatInboxWrites.remove(id);
                feedback.setValue(chatError(error,R.string.sb_chat_action_failed));
                return;
            }
            reloadChats(success->{
                chatInboxWrites.remove(id);
                feedback.setValue(success?successMessage:R.string.sb_refresh_failed);
            });
        });
    }

    public void openLiveChat(int id){
        if(activeChat!=id){
            resetRealtime();
            activeChat=id;
            readRetries.remove(id);
        }
        reloadChats();
        connectRealtime();
    }
    public void closeLiveChat(int id){
        if(activeChat==id){
            activeChat=0;
            resetRealtime();
        }
    }
    private void resetRealtime(){
        chatScope++;
        realtime.close();
        realtimeAuthLoading=false;
        realtimeFailed=false;
    }
    public void retryLiveChat(){readRetries.remove(activeChat);reloadChats();connectRealtime();}
    public void refreshLiveChat(int id,Consumer<Boolean> done){
        if(data==null||id!=activeChat){done.accept(false);return;}
        readRetries.remove(id);
        if(realtimeFailed)connectRealtime();
        reloadChats(chatsOk->{
            if(!chatsOk||data==null||id!=activeChat||chatThreads==null||!chatThreads.ids.containsKey(id)){
                done.accept(false);
                return;
            }
            chatMessageRefreshCallbacks.add(done);
            if(!historyLoads.contains(id))loadMessages();
        });
    }
    public boolean realtimeFailed(){return realtimeFailed;}
    public boolean chatsFailed(){return chatsFailed;}
    public boolean loadingChats(){return chatLoading;}
    public ChatHistory chatHistory(int id){return chatHistories.get(id);}
    public int chatHistoryError(int id){return historyFailures.getOrDefault(id,0);}
    public boolean chatReadNeedsRetry(int id){
        ReadRetry retry=readRetries.get(id);
        return retry!=null&&retry.failures>=MAX_CHAT_READ_FAILURES;
    }
    public boolean loadingChatHistory(int id){return historyLoads.contains(id);}
    public boolean chatOwner(int id){return chatThreads!=null&&chatThreads.ownerThreads.contains(id);}
    public Integer chatTransaction(int id){return chatThreads==null?null:chatThreads.transactionIds.get(id);}
    public boolean loadingChatRent(int id){return chatRentRequests.contains(id);}
    public boolean sendingChat(int id){return chatSends.contains(id);}
    public String acknowledgedMessage(int id){return acknowledgedMessages.get(id);}
    public void loadMessages(){loadChatPage(false);}
    public void loadOlderMessages(){loadChatPage(true);}

    private void loadChatPage(boolean older){
        if(data==null||chatThreads==null||activeChat==0){
            if(!older)finishRefresh(chatMessageRefreshCallbacks,false);
            return;
        }
        SupabaseDataRepository source=data;
        int id=activeChat;
        String remote=chatThreads.ids.get(id),uid=sessionUid;
        if(remote==null){
            if(!older)finishRefresh(chatMessageRefreshCallbacks,false);
            return;
        }
        ChatHistory previous=chatHistories.get(id);
        if(older&&(previous==null||!previous.hasOlder||previous.messages.isEmpty()))return;
        if(!historyLoads.add(id)){
            if(!older)historyDirty.add(id);
            return;
        }
        ChatMessage cursor=previous==null?null:older?previous.messages.get(0):previous.latest();
        auth.loadData(uid,token->source.messages(token,uid,remote,cursor,!older&&cursor!=null),(value,error)->{
            if(source!=data)return;
            historyLoads.remove(id);
            boolean dirty=historyDirty.remove(id);
            if(id!=activeChat){
                finishRefresh(chatMessageRefreshCallbacks,false);
                return;
            }
            Conversation row=state.chats.get(id);
            if(error==null&&row!=null){
                historyFailures.remove(id);
                ChatHistory history=previous==null||cursor==null?value:previous.merge(value,older);
                chatHistories.put(id,history);
                row.messages.clear();
                for(ChatMessage message:history.messages)row.messages.add(message.bubble);
                markChatRead(source,uid,id,remote,history);
            }else if(error!=null){
                int message=chatError(error,R.string.sb_chat_history_failed);
                historyFailures.put(id,message);
                if(message==R.string.sb_chat_not_allowed){
                    chatHistories.remove(id);
                    if(row!=null)row.messages.clear();
                }
            }
            cloudChanged();
            if(dirty&&id==activeChat)loadMessages();
            else finishRefresh(chatMessageRefreshCallbacks,error==null&&row!=null);
        });
    }

    public void startLiveChat(int productId,IntConsumer opened){
        String remote=catalog==null?null:catalog.productIds.get(productId);
        if(data==null){feedback.setValue(R.string.sb_chat_sign_in);return;}
        if(remote==null){feedback.setValue(R.string.sb_chat_listing_unavailable);return;}
        if(!chatOpens.add(productId))return;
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
                chatThreads.transactionIds.putAll(created.transactionIds);
                chatThreads.ownerThreads.addAll(created.ownerThreads);
                chatThreads.readTimes.putIfAbsent(thread.id,created.readTimes.get(thread.id));
            }
            state.chats.putIfAbsent(thread.id,thread);
            opened.accept(thread.id);
            reloadChats();
        });
    }

    public boolean sendLiveChat(int id,String messageId,String text){
        return sendChat(id,messageId,R.string.sb_chat_send_failed,
                (source,auth,uid,remote)->source.sendChatText(auth,uid,remote,messageId,text));
    }

    public void loadRentOffer(int id,Consumer<RentOffer> done){
        runRentRequest(id,(source,token,uid,thread)->source.rentOffer(token,thread),done);
    }

    public void offerRent(int id,LocalDate start,LocalDate end,Consumer<RentOffer> done){
        runRentRequest(id,(source,token,uid,thread)->source.offerRent(token,thread,start,end),done);
    }

    public void createRent(int id,String offer,IntConsumer opened){
        runRentRequest(id,(source,token,uid,thread)->source.createRent(token,uid,thread,offer),rental->{
            liveRentals.put(rental.id,rental);
            if(chatThreads!=null)chatThreads.transactionIds.put(id,rental.id);
            reloadChats();
            if(activeChat==id)opened.accept(rental.id);
        });
    }

    public void openRentalProgress(int id){
        if(activeRental==id)return;
        resetRentalProgress();
        activeRental=id;
        if(liveRentals.containsKey(id))loadRentalProgress();
        else refreshRentals();
    }

    public void closeRentalProgress(int id){
        if(activeRental==id)resetRentalProgress();
    }

    private void resetRentalProgress(){
        rentalScope++;
        rentalRealtime.close();
        activeRental=0;
        rentalProgress=null;
        rentalProgressReadError=0;
        rentalProgressWriteError=0;
        rentalProgressLoading=false;
        rentalProgressDirty=false;
        rentalRealtimeAuthLoading=false;
        rentalExpiryAttempted=false;
    }

    public RentalProgress rentalProgress(){return rentalProgress;}
    public boolean rentalProgressLoading(){return rentalProgressLoading;}
    public int rentalProgressReadError(){return rentalProgressReadError;}
    public int rentalProgressWriteError(){return rentalProgressWriteError;}

    public void retryRentalProgress(){
        rentalProgressWriteError=0;
        loadRentalProgress();
    }

    private void connectRentalRealtime(){
        var rental=liveRentals.get(activeRental);
        if(data==null||rental==null||rentalProgress==null||rentalRealtimeAuthLoading)return;
        rentalRealtimeAuthLoading=true;
        long scope=rentalScope;
        auth.loadData(sessionUid,token->token,(token,error)->{
            if(scope!=rentalScope)return;
            rentalRealtimeAuthLoading=false;
            if(error==null)rentalRealtime.authenticateRental(token,rental.remoteId);
            else rentalRealtime.retryLater();
        });
    }

    private void loadRentalProgress(){
        var rental=liveRentals.get(activeRental);
        if(data==null||rental==null)return;
        if(rentalProgressLoading){
            rentalProgressDirty=true;
            return;
        }
        SupabaseDataRepository source=data;
        long scope=rentalScope;
        rentalProgressLoading=true;
        cloudChanged();
        auth.loadData(sessionUid,token->source.rentalProgress(token,rental.remoteId),(result,error)->{
            if(scope!=rentalScope)return;
            rentalProgressLoading=false;
            if(error==null){
                boolean first=rentalProgress==null;
                rentalProgress=result;
                rentalProgressReadError=0;
                if(first)connectRentalRealtime();
                if(result.canDecide(RentalDecision.EXPIRE,rental.owner)&&!rentalExpiryAttempted){
                    rentalExpiryAttempted=true;
                    resolveRentalRequest(rental.id,RentalDecision.EXPIRE,result.version);
                    return;
                }
            }else{
                rentalProgressReadError=rentalProgressError(error);
            }
            cloudChanged();
            if(rentalProgressDirty){
                rentalProgressDirty=false;
                loadRentalProgress();
            }
        });
    }

    public void confirmRentalProgress(int id,RentalPhase phase,int expectedVersion){
        var rental=liveRentals.get(id);
        if(rental==null||rentalProgress==null||!rentalProgress.canConfirm(phase,rental.owner))return;
        runRentalProgressWrite(id,expectedVersion,
                (source,token,remote,version)->source.confirmRentalProgress(token,remote,phase,version));
    }

    public void resolveRentalRequest(int id,RentalDecision decision,int expectedVersion){
        var rental=liveRentals.get(id);
        if(rental==null||rentalProgress==null||!rentalProgress.canDecide(decision,rental.owner))return;
        runRentalProgressWrite(id,expectedVersion,
                (source,token,remote,version)->source.resolveRentalRequest(token,remote,decision,version));
    }

    @FunctionalInterface
    private interface RentalProgressWrite {
        RentalProgress run(SupabaseDataRepository source,String token,String transactionId,int version)
                throws Exception;
    }

    private void runRentalProgressWrite(int id,int expectedVersion,RentalProgressWrite write){
        var rental=liveRentals.get(id);
        if(data==null||id!=activeRental||rental==null||rentalProgress==null
                ||rentalProgressLoading||rentalProgressReadError!=0)return;
        if(rentalProgress.version!=expectedVersion){
            rentalProgressWriteError=R.string.sb_rental_progress_changed;
            cloudChanged();
            return;
        }
        SupabaseDataRepository source=data;
        long scope=rentalScope;
        rentalProgressLoading=true;
        rentalProgressWriteError=0;
        cloudChanged();
        auth.loadData(sessionUid,token->write.run(source,token,rental.remoteId,expectedVersion),
                (result,error)->{
            if(scope!=rentalScope)return;
            rentalProgressLoading=false;
            rentalProgressDirty=false;
            if(error==null){
                rentalProgress=result;
                refreshRentals();
            }else{
                rentalProgressWriteError=rentalProgressError(error);
            }
            loadRentalProgress();
        });
    }

    private static int rentalProgressError(Exception error){
        if(error instanceof ApiFailure){
            String code=((ApiFailure)error).code;
            if("rental_progress_unavailable".equals(code)||"PGRST202".equals(code))
                return R.string.sb_rental_progress_unavailable;
            if("rental_progress_frozen".equals(code))return R.string.sb_rental_progress_frozen;
            if("rental_write_not_enabled".equals(code))return R.string.sb_rental_write_unavailable;
            if("chat_rent_unavailable".equals(code))return R.string.sb_chat_rent_unavailable;
            if("rental_progress_conflict".equals(code)||"rental_response_not_due".equals(code))
                return R.string.sb_rental_progress_changed;
        }
        return R.string.sb_rental_progress_failed;
    }

    public void refreshRentals(){
        SupabaseDataRepository source=data;
        if(source==null)return;
        String uid=sessionUid;
        auth.loadData(uid,token->source.rentals(token,uid),(value,error)->{
            if(source!=data||error!=null)return;
            liveRentals.clear();
            liveRentals.putAll(value);
            if(activeRental!=0&&rentalProgress==null)loadRentalProgress();
            cloudChanged();
        });
    }

    @FunctionalInterface
    private interface RentRequest<T> {
        T run(SupabaseDataRepository source,String token,String uid,String thread) throws Exception;
    }

    private <T> void runRentRequest(int id,RentRequest<T> request,Consumer<T> done){
        String thread=chatThreads==null?null:chatThreads.ids.get(id);
        if(data==null||thread==null||!chatRentRequests.add(id))return;
        SupabaseDataRepository source=data;
        String uid=sessionUid;
        cloudChanged();
        auth.loadData(uid,token->request.run(source,token,uid,thread),(result,error)->{
            if(source!=data)return;
            chatRentRequests.remove(id);
            if(error!=null){
                feedback.setValue(chatError(error,R.string.sb_chat_rent_failed));
                reloadChats();
            }else{
                done.accept(result);
            }
            cloudChanged();
        });
    }

    public boolean sendChatImages(int id,String messageId,String type,String caption,List<ChatImageSource> images){
        return sendChat(id,messageId,R.string.sb_chat_upload_failed,
                (source,auth,uid,remote)->source.sendChatImages(auth,uid,remote,messageId,type,caption,images,
                        count->ui.post(()->{
                            if(data==source&&chatSends.contains(id)){
                                uploadedImages.put(id,count);
                                cloudChanged();
                            }
                        })));
    }

    public int uploadedChatImages(int id){return uploadedImages.getOrDefault(id,0);}
    public boolean chatUploadExpired(int id,String messageId){return messageId.equals(expiredUploads.get(id));}

    @FunctionalInterface
    private interface ChatWrite {
        void send(SupabaseDataRepository source,String auth,String uid,String remote) throws Exception;
    }

    private boolean sendChat(int id,String messageId,int fallback,ChatWrite write){
        String remote=chatThreads==null?null:chatThreads.ids.get(id);
        if(data==null||remote==null||!chatSends.add(id))return false;
        uploadedImages.remove(id);
        expiredUploads.remove(id);
        SupabaseDataRepository source=data;
        String uid=sessionUid;
        auth.loadData(uid,token->{write.send(source,token,uid,remote);return null;},(ignored,error)->{
            if(source!=data)return;
            chatSends.remove(id);
            uploadedImages.remove(id);
            if(error!=null){
                if(error instanceof ApiFailure&&"chat_reservation_expired".equals(((ApiFailure)error).code)){
                    expiredUploads.put(id,messageId);
                }
                feedback.setValue(chatError(error,fallback));
            }else{
                acknowledgedMessages.put(id,messageId);
                reloadChats();
                loadMessages();
            }
            cloudChanged();
        });
        return true;
    }

    public void reconcileDiscardedDraft(int id,String messageId,Runnable cleared){
        String remote=chatThreads==null?null:chatThreads.ids.get(id);
        if(data==null||remote==null||!chatSends.add(id))return;
        SupabaseDataRepository source=data;
        cloudChanged();
        auth.loadData(sessionUid,token->source.chatDraftPublished(token,remote,messageId),(published,error)->{
            if(source!=data)return;
            chatSends.remove(id);
            if(error==null){
                cleared.run();
                if(Boolean.TRUE.equals(published))loadMessages();
            }else{
                feedback.setValue(chatError(error,R.string.sb_chat_upload_failed));
            }
            cloudChanged();
        });
    }

    public <T> void loadChatImage(int id,ChatMessage message,int position,Function<byte[],T> decode,BiConsumer<T,Integer> done){
        String remote=chatThreads==null?null:chatThreads.ids.get(id);
        boolean legacy=message.hasLegacyImage()&&position==0&&remote!=null&&message.path.startsWith(remote+"/");
        if(data==null||id!=activeChat||remote==null||(!legacy&&!message.imagePositions.contains(position))){
            done.accept(null,R.string.sb_chat_image_unavailable);
            return;
        }
        SupabaseDataRepository source=data;
        auth.loadData(sessionUid,token->decode.apply(legacy?StorageApi.downloadLegacyChatImage(token,message.id)
                :StorageApi.downloadChatImage(token,message.id,position)),(image,error)->{
            if(source!=data||id!=activeChat)return;
            done.accept(image,error==null?0:chatError(error,R.string.sb_chat_image_unavailable));
        });
    }

    private static final class ReadRetry {
        final String message;
        int failures;
        long retryAt;

        ReadRetry(String message){this.message=message;}
    }

    private void markChatRead(SupabaseDataRepository source,String uid,int id,String remote,ChatHistory history){
        ChatMessage latest=history.latest();
        if(latest==null||!latest.createdAt.isAfter(chatThreads.readTimes.getOrDefault(id,Instant.EPOCH)))return;
        ReadRetry previous=readRetries.get(id);
        if(previous!=null&&latest.id.equals(previous.message)&&
                (previous.failures>=MAX_CHAT_READ_FAILURES||previous.retryAt>SystemClock.elapsedRealtime()))return;
        if(!chatReads.add(id))return;
        auth.loadData(uid,token->{source.readChat(token,remote,latest.id);return null;},(ignored,error)->{
            if(source!=data)return;
            chatReads.remove(id);
            if(chatThreads==null||!chatThreads.ids.containsKey(id))return;
            if(error!=null){
                scheduleReadRetry(source,uid,id,remote,latest,error);
                return;
            }
            boolean retryWasVisible=chatReadNeedsRetry(id);
            readRetries.remove(id);
            chatThreads.readTimes.merge(id,latest.createdAt,(current,seen)->current.isAfter(seen)?current:seen);
            if(retryWasVisible)cloudChanged();
            if(id==activeChat&&chatHistories.get(id)!=null&&chatHistories.get(id).latest()!=latest){
                markChatRead(source,uid,id,remote,chatHistories.get(id));
            }
            reloadChats();
        });
    }

    private void scheduleReadRetry(SupabaseDataRepository source,String uid,int id,String remote,
                                   ChatMessage message,Exception error){
        if(activeChat!=id)return;
        ReadRetry current=readRetries.get(id);
        ReadRetry retry=current!=null&&message.id.equals(current.message)?current:new ReadRetry(message.id);
        readRetries.put(id,retry);
        boolean temporary=isTemporaryReadFailure(error);
        retry.failures=temporary?retry.failures+1:MAX_CHAT_READ_FAILURES;
        if(retry.failures>=MAX_CHAT_READ_FAILURES){
            cloudChanged();
            return;
        }
        long delay=retry.failures==1?2000L:6000L;
        if(error instanceof ApiFailure)delay=Math.max(delay,((ApiFailure)error).retryAfterSeconds*1000L);
        retry.retryAt=SystemClock.elapsedRealtime()+delay;
        long scope=chatScope;
        ui.postDelayed(()->{
            ChatHistory history=chatHistories.get(id);
            if(data==source&&chatScope==scope&&activeChat==id&&readRetries.get(id)==retry&&history!=null){
                markChatRead(source,uid,id,remote,history);
            }
        },delay);
    }

    private static boolean isTemporaryReadFailure(Exception error){
        if(!(error instanceof ApiFailure))return error instanceof IOException;
        int status=((ApiFailure)error).status;
        return status==408||status==429||status>=500;
    }

    private int chatError(Exception error,int fallback){
        if(error instanceof ApiFailure){
            ApiFailure failure=(ApiFailure)error;
            if("PGRST202".equals(failure.code))return R.string.sb_live_operation_unavailable;
            if("chat_listing_unavailable".equals(failure.code))return R.string.sb_chat_listing_unavailable;
            if("chat_self_not_allowed".equals(failure.code))return R.string.sb_chat_own_listing;
            if("chat_owner_unavailable".equals(failure.code))return R.string.sb_chat_owner_unavailable;
            if("rental_write_not_enabled".equals(failure.code))return R.string.sb_rental_write_unavailable;
            if("chat_not_allowed".equals(failure.code)||failure.status==403)return R.string.sb_chat_not_allowed;
            if("chat_invalid_image".equals(failure.code))return R.string.sb_chat_invalid_image;
            if("chat_reservation_expired".equals(failure.code))return R.string.sb_chat_reservation_expired;
            if("chat_upload_quota".equals(failure.code))return R.string.sb_chat_upload_quota;
            if("chat_upload_busy".equals(failure.code))return R.string.sb_chat_upload_busy;
            if("chat_media_unavailable".equals(failure.code))return R.string.sb_chat_media_unavailable;
            if("chat_rent_dates".equals(failure.code))return R.string.sb_chat_rent_dates;
            if("chat_rent_unavailable".equals(failure.code))return R.string.sb_chat_rent_unavailable;
            if("chat_rent_offer_expired".equals(failure.code))return R.string.sb_chat_rent_expired;
            if("chat_rent_link_conflict".equals(failure.code))return R.string.sb_chat_rent_link_conflict;
        }else if(error instanceof IOException){
            return R.string.sb_chat_network;
        }
        return fallback;
    }

    public void refreshCatalog(){refreshCatalog(null);}

    public void refreshCatalog(Consumer<Boolean> done){
        if(data==null){
            if(done!=null)done.accept(false);
            return;
        }
        if(done!=null)catalogRefreshCallbacks.add(done);
        if(catalogLoading)return;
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
            finishRefresh(catalogRefreshCallbacks,error==null);
        });
    }

    private static void finishRefresh(List<Consumer<Boolean>> callbacks,boolean success){
        List<Consumer<Boolean>> completed=new ArrayList<>(callbacks);
        callbacks.clear();
        for(Consumer<Boolean> done:completed)done.accept(success);
    }

    public void refreshHome(Consumer<Boolean> done){
        if(data==null){done.accept(false);return;}
        refreshCatalog(catalogUpdated->refreshNotifications(noticesUpdated->auth.refreshProfile(profileUpdated->{
            cloudChanged();
            done.accept(catalogUpdated&&noticesUpdated&&profileUpdated);
        })));
    }

    private void refreshNotifications(Consumer<Boolean> done){
        SupabaseDataRepository source=data;
        String uid=sessionUid;
        auth.loadData(uid,token->source.notifications(token,uid),(value,error)->{
            if(source!=data)return;
            if(error==null){
                inbox=value;
                state.notices.clear();state.notices.addAll(value.notices);
            }
            done.accept(error==null);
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
        refreshNotifications(success->{if(!success)loadFailed=true;});
        auth.loadData(uid,token->source.finance(token,uid),(value,error)->{
            if(source!=data)return;
            if(error==null){state.entries.clear();state.entries.addAll(value);}
            else loadFailed=true;
            cloudChanged();
        });
        auth.loadData(uid,token->source.rentals(token,uid),(value,error)->{
            if(source!=data)return;
            if(error==null){
                liveRentals.clear();
                liveRentals.putAll(value);
                if(activeRental!=0&&rentalProgress==null)loadRentalProgress();
            }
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
        resetRealtime();
        resetRentalProgress();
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
        chatRefreshCallbacks.clear();
        chatMessageRefreshCallbacks.clear();
        chatsFailed=false;
        chatHistories.clear();
        historyLoads.clear();
        historyFailures.clear();
        historyDirty.clear();
        chatOpens.clear();
        chatSends.clear();
        chatRentRequests.clear();
        uploadedImages.clear();
        expiredUploads.clear();
        acknowledgedMessages.clear();
        chatReads.clear();
        chatInboxWrites.clear();
        readRetries.clear();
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
        catalogRefreshCallbacks.clear();
        listingCategoriesLoading=false;
        listingCategories.setValue(null);
        clearFeedback();
        state.dark = dark;
        if (account != null) {
            state.profile = account.profile;
        }
        changed();
        assistantChanged();
        if(data!=null)reload();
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
    @Override protected void onCleared(){realtime.close();rentalRealtime.close();ui.removeCallbacksAndMessages(null);}
}
