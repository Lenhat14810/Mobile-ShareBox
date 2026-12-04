package com.example.shareboxapp.ui;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import android.os.Handler;
import android.os.Looper;
import com.example.shareboxapp.BuildConfig;
import com.example.shareboxapp.R;
import com.example.shareboxapp.data.MockShareBoxRepository;
import com.example.shareboxapp.data.ShareBoxRepository;
import com.example.shareboxapp.data.SupabaseDataRepository;
import com.example.shareboxapp.data.SupabaseRealtime;
import com.example.shareboxapp.data.SupabaseSessionRepository.Account;
import static com.example.shareboxapp.data.Models.*;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;

public final class ShareBoxViewModel extends ViewModel {
    private final ShareBoxRepository repository = new MockShareBoxRepository();
    public State state = initialState();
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
    private final Set<Integer> favoriteWrites = new HashSet<>();
    private final MutableLiveData<State> live = new MutableLiveData<>(state);
    private final MutableLiveData<Integer> cloud = new MutableLiveData<>(0);
    private final MutableLiveData<Integer> feedback = new MutableLiveData<>();
    private boolean loading;
    private boolean loadFailed;
    private final ScheduledExecutorService worker=Executors.newSingleThreadScheduledExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    public LiveData<State> changes(){ return live; }
    public void changed(){ live.setValue(state); }
    public static boolean demo(){return BuildConfig.SHAREBOX_DEMO_MODE;}
    private State initialState(){return demo()?repository.demoState():new State();}
    public void attach(SupabaseSessionViewModel auth){this.auth=auth;}
    public LiveData<Integer> cloudChanges(){return cloud;}
    public LiveData<Integer> cloudFeedback(){return feedback;}
    public void clearFeedback(){feedback.setValue(null);}
    public boolean loading(){return loading;}
    public boolean loadFailed(){return loadFailed;}
    private void cloudChanged(){changed();cloud.setValue(cloud.getValue()+1);}
    private void connectRealtime(){
        if(data==null)return;
        SupabaseDataRepository source=data;
        auth.loadData(sessionUid,token->token,(token,error)->{
            if(source==data&&error==null)realtime.connect(token);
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
    private void loadMessages(){
        if(data==null||chatThreads==null||activeChat==0)return;
        SupabaseDataRepository source=data;
        int id=activeChat;
        String remote=chatThreads.ids.get(id),uid=sessionUid;
        if(remote==null)return;
        auth.loadData(uid,token->source.messages(token,uid,remote),(value,error)->{
            if(source!=data||id!=activeChat)return;
            Conversation row=state.chats.get(id);
            if(row!=null&&error==null){row.messages.clear();row.messages.addAll(value);}
            else if(error!=null)loadFailed=true;
            cloudChanged();
        });
    }

    public void reload(){
        if(demo()||sessionUid==null||loading)return;
        String uid=sessionUid;
        SupabaseDataRepository source=data;
        loading=true;
        loadFailed=false;
        cloudChanged();
        auth.loadData(uid,token->source.catalog(token,uid),(value,error)->{
            if(source!=data)return;
            if(error==null){
                catalog=value;
                state.products.clear();state.products.addAll(value.products);
                state.favorites.clear();state.favorites.addAll(value.favorites);
            }else loadFailed=true;
            cloudChanged();
        });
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
        state = initialState();
        data = account==null||demo()?null:new SupabaseDataRepository();
        catalog=null;
        inbox=null;
        liveRentals.clear();
        chatThreads=null;
        activeChat=0;
        chatLoading=false;
        chatDirty=false;
        favoriteWrites.clear();
        loading=false;
        loadFailed=false;
        clearFeedback();
        state.dark = dark;
        if (account != null) {
            state.signedIn = true;
            state.profile = account.profile;
        }
        changed();
        if(data!=null){reload();connectRealtime();}
        return true;
    }
    public void ask(String input){
        String question=input.trim();
        if(question.isEmpty() || state.assistantBusy)return;
        State requestState=state;
        state.assistant.add(Message.text(question,true,clock()));
        state.assistantBusy=true;changed();
        worker.schedule(()->{
            String answer=repository.answer(question);
            main.post(()->{
                if(state!=requestState)return;
                state.assistantBusy=false;
                state.assistant.add(Message.text(answer,false,clock()));
                changed();
            });
        },1400,TimeUnit.MILLISECONDS);
    }
    public boolean blocked(Product p){return state.blocked.contains(p.owner);}
    public Conversation chat(Product p){
        Conversation chat=state.chats.get(p.id);
        if(chat==null){
            chat=new Conversation(p.id,p.owner,initials(p.owner),0);
            state.chats.put(p.id,chat);
        }
        return chat;
    }
    public boolean send(Product p,Message m){
        if(blocked(p) || (m.text.trim().isEmpty()&&m.uri==null&&m.art==null&&!m.qr))return false;
        chat(p).messages.add(m);
        changed();
        return true;
    }
    public void favorite(int id){
        if(!demo()){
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
            return;
        }
        if(!state.favorites.remove(id))state.favorites.add(id);
        changed();
    }
    public void listing(Product p){
        for(int i=0;i<state.products.size();i++){
            if(state.products.get(i).id==p.id){state.products.set(i,p);changed();return;}
        }
        state.products.add(0,p);changed();
    }
    public int nextProduct(){return state.products.stream().mapToInt(p->p.id).max().orElse(0)+1;}
    public String[] liveCategories(){
        return catalog==null?new String[0]:catalog.categories.keySet().toArray(new String[0]);
    }
    public void saveLiveListing(Product p,boolean creating,boolean statusOnly,java.util.function.IntConsumer done){
        if(sessionUid==null || catalog==null){done.accept(R.string.sb_live_category_unavailable);return;}
        String uid=sessionUid, remote=creating?null:catalog.productIds.get(p.id);
        String category=catalog.categories.get(p.category);
        if (!creating && remote==null){done.accept(R.string.sb_live_operation_failed);return;}
        if (!statusOnly && category==null){done.accept(R.string.sb_live_category_unavailable);return;}
        Product original=state.product(p.id);
        if(!statusOnly && !p.images.equals(creating?Collections.emptyList():original.images)){
            done.accept(R.string.sb_live_media_unavailable);return;
        }
        SupabaseDataRepository source=data;
        auth.loadData(uid,token->{
            if(statusOnly)source.listingStatus(token,uid,remote,p.status);
            else source.saveListing(token,uid,remote,category,p);
            return null;
        },(ignored,error)->{
            if(source!=data)return;
            if(error==null)reload();
            done.accept(error==null?0:R.string.sb_live_operation_failed);
        });
    }
    public void markNotifications(Notice notice){
        if(demo()){
            if(notice==null)state.notices.forEach(n->n.read=true);
            else notice.read=true;
            changed();
            return;
        }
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
    public Transaction request(Product p,LocalDate start,int days,boolean deposit){
        if(!demo())return null;
        if(blocked(p)||!state.available(p.id,start,days))return null;
        int id=state.transactions.stream().mapToInt(t->t.id).max().orElse(0)+1;
        long rate=p.id==1?220000:p.rate;
        Transaction t=new Transaction(id,p.id,p.owner,Role.RENTER,start,days,rate,
                p.usage()==Usage.RENT||deposit?p.deposit:0);
        state.transactions.add(0,t);
        chat(p).messages.add(Message.text("Đã gửi yêu cầu "+(p.usage()==Usage.RENT?"thuê":"mượn")+" "+days+" ngày.",true,clock()));
        notice(NoticeType.REQUEST,"Đã gửi yêu cầu",p.name,t.id);
        changed();return t;
    }
    public boolean confirm(Transaction t,Step step,Role role) {
        if(!demo())return false;
        if(step==Step.ACCEPT&&!state.available(t.productId,t.start,t.days))return false;
        if(!t.confirm(step,role))return false;
        Product p=state.product(t.productId);
        String name=p==null?"Giao dịch":p.name;
        if(step==Step.RECEIVED_MONEY){
            boolean owner=t.myRole==Role.OWNER;
            if(t.fee()>0)state.entries.add(0,new Entry(name,owner?t.fee():-t.fee(),owner?EntryType.INCOME:EntryType.EXPENSE,DEMO));
            if(t.deposit>0)state.entries.add(0,new Entry("Cọc · "+name,t.deposit,EntryType.HELD,DEMO));
            notice(NoticeType.PAYMENT,"Đã xác nhận thanh toán",name,t.id);
        }
        if(t.stage()==Stage.COMPLETE){
            if(t.deposit>0) {
                state.entries.add(0,new Entry("Giải phóng cọc · "+name,-t.deposit,EntryType.HELD,DEMO));
                if(t.refund()>0)state.entries.add(0,new Entry("Hoàn cọc · "+name,-t.refund(),EntryType.REFUND,DEMO));
                if(t.deduction>0)state.entries.add(0,new Entry("Khấu trừ · "+name,-t.deduction,EntryType.DEDUCTION,DEMO));
            }
            notice(NoticeType.STATUS,"Giao dịch hoàn tất",name,t.id);
        }
        changed();return true;
    }
    private void notice(NoticeType kind,String title,String description,int target) {
        int id=state.notices.stream().mapToInt(n->n.id).max().orElse(0)+1;
        state.notices.add(0,new Notice(id,kind,title,description,clock(),target,false));
    }
    public static String clock(){return LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"));}
    @Override protected void onCleared(){realtime.close();worker.shutdownNow();main.removeCallbacksAndMessages(null);}
}
