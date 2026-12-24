package com.example.shareboxapp.data.supabase.api;

import android.os.Handler;
import android.os.Looper;

import com.example.shareboxapp.BuildConfig;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.function.Consumer;

import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

/** A single authenticated Realtime subscription. Events invalidate the REST chat view. */
public final class SupabaseRealtime {
    private static final String TOPIC="realtime:sharebox-box-chat";
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Runnable invalidated;
    private final Runnable reconcileNotifications;
    private final Runnable refreshAuthorization;
    private final Consumer<Boolean> connectionChanged;
    private WebSocket socket;
    private String jwt;
    private String typingTopic, typingJoinRef;
    private boolean typingJoined, owner, composing;
    private Consumer<Boolean> typingListener;
    private static final long TYPING_PULSE_MS = 2_000;
    private static final long TYPING_IDLE_MS = 2_300;
    private static final long PEER_TIMEOUT_MS = 3_000;
    private String localSender;
    private boolean pulsePending;
    private long nextPulseAt;
    private final Runnable idle = () -> composing(false);
    private final Runnable pulse = this::pulseTyping;
    private final Runnable retryTyping = () -> {
        if (socket == null || !this.joined || typingJoined || typingTopic == null) return;
        try { joinTyping(); } catch (JSONException ignored) { /* Reconnect will rejoin. */ }
    };
    private final Runnable expire = () -> {
        if (typingListener != null) typingListener.accept(false);
    };
    private String joinRef;
    private String heartbeatRef;
    private boolean joined;
    private boolean subscribed;
    private int ref;
    private final Runnable timeout=()->{if(socket!=null)failed(socket);};
    private final Runnable heartbeat=new Runnable(){
        @Override public void run(){
            if(socket==null)return;
            heartbeatRef=nextRef();
            if(!socket.send(event("phoenix","heartbeat",new JSONObject(),heartbeatRef))){
                failed(socket);
                return;
            }
            main.postDelayed(timeout,10_000);
            refreshAuthorization.run();
            main.postDelayed(this,25_000);
        }
    };

    public SupabaseRealtime(Runnable invalidated,Runnable refreshAuthorization,Consumer<Boolean> connectionChanged){
        this(invalidated, refreshAuthorization, connectionChanged, invalidated);
    }

    public SupabaseRealtime(Runnable invalidated, Runnable refreshAuthorization,
                            Consumer<Boolean> connectionChanged, Runnable reconcileNotifications) {
        this.reconcileNotifications = reconcileNotifications;
        this.invalidated=invalidated;
        this.refreshAuthorization=refreshAuthorization;
        this.connectionChanged=connectionChanged;
    }

    public void authenticate(String authorization,String conversationId,String uid,boolean isOwner,Consumer<Boolean> listener){
        localSender=uid;
        owner=isOwner;
        typingListener=listener;
        typingTopic="realtime:sharebox-typing:"+conversationId;
        authenticate(authorization,"INSERT","messages","conversation_id=eq."+conversationId);
    }

    public void authenticateRental(String authorization,String transactionId){
        authenticate(authorization,"UPDATE","transactions","id=eq."+transactionId);
    }

    public void authenticateEvidence(String authorization, String disputeId) {
        authenticate(authorization, "INSERT", "dispute_evidences", "dispute_id=eq." + disputeId);
    }

    public void authenticateNotifications(String authorization,String userId){
        authenticate(authorization,"INSERT","notifications","user_id=eq."+userId);
    }

    private void authenticate(String authorization,String eventType,String table,String filter){
        main.removeCallbacks(refreshAuthorization);
        String token=authorization.substring("Bearer ".length());
        if(socket==null)connect(token,eventType,table,filter);
        else if(!token.equals(jwt)){
            jwt=token;
            if(joined)updateToken();
        }
    }

    private void connect(String token,String eventType,String table,String filter){
        jwt=token;
        var url=SupabaseClient.URL.newBuilder().addPathSegments("realtime/v1/websocket")
                .addQueryParameter("apikey",BuildConfig.SUPABASE_PUBLISHABLE_KEY).addQueryParameter("vsn","1.0.0").build();
        socket=SupabaseClient.HTTP.newWebSocket(new Request.Builder().url(url).build(),new WebSocketListener(){
            @Override public void onOpen(WebSocket opened,Response response){
                main.post(()->{
                    if(socket!=opened)return;
                    try{
                        JSONArray changes=new JSONArray()
                                .put(new JSONObject().put("event",eventType).put("schema","public").put("table",table)
                                        .put("filter",filter));
                        if ("transactions".equals(table)) {
                            String paymentFilter = filter.replaceFirst("^id=", "transaction_id=");
                            for (String operation : new String[]{"INSERT", "UPDATE"}) {
                                changes.put(new JSONObject().put("event", operation).put("schema", "public")
                                        .put("table", "payment_obligations").put("filter", paymentFilter));
                                changes.put(new JSONObject().put("event", operation).put("schema", "public")
                                        .put("table", "disputes").put("filter", paymentFilter));
                            }
                        }
                        if ("notifications".equals(table)) {
                            changes.put(new JSONObject().put("event", "UPDATE").put("schema", "public")
                                    .put("table", table).put("filter", filter));
                            // DELETE can carry only the primary key. Use it solely to invalidate
                            // the local view, then fetch the signed-in user's rows through RLS.
                            changes.put(new JSONObject().put("event", "DELETE").put("schema", "public")
                                    .put("table", table));
                        }
                        JSONObject config=new JSONObject().put("postgres_changes",changes);
                        JSONObject payload=new JSONObject().put("config",config).put("access_token",jwt);
                        joinRef=nextRef();
                        if(!opened.send(event(TOPIC,"phx_join",payload,joinRef)))failed(opened);
                    }catch(JSONException impossible){failed(opened);}
                });
            }
            @Override public void onMessage(WebSocket active,String message){
                main.post(()->{
                    if(socket!=active)return;
                    try{
                        JSONObject data=new JSONObject(message);
                        String kind=data.optString("event"),topic=data.optString("topic"),replyRef=data.optString("ref");
                        if("phoenix".equals(topic)&&"phx_reply".equals(kind)&&replyRef.equals(heartbeatRef)){
                            heartbeatRef=null;
                            main.removeCallbacks(timeout);
                        }else if(topic.equals(typingTopic)){
                            typingEvent(kind,replyRef,data.getJSONObject("payload"));
                        }else if(TOPIC.equals(topic)){
                            if("phx_error".equals(kind)||"phx_close".equals(kind)){failed(active);return;}
                            if("phx_reply".equals(kind)){
                                if(!"ok".equals(data.getJSONObject("payload").optString("status"))){failed(active);return;}
                                if(!joined&&replyRef.equals(joinRef)){
                                    joined=true;
                                    joinTyping();
                                    main.postDelayed(heartbeat,25_000);
                                    if(!subscribed){
                                        main.removeCallbacks(timeout);
                                        main.postDelayed(timeout,12_000);
                                    }
                                }
                            }else if("system".equals(kind)){
                                JSONObject status=data.getJSONObject("payload");
                                if(!"postgres_changes".equals(status.optString("extension")))return;
                                String state=status.optString("status");
                                if("error".equals(state)||"timeout".equals(state)){failed(active);return;}
                                if(!subscribed&&"ok".equals(state)){
                                    subscribed=true;
                                    main.removeCallbacks(timeout);
                                    connectionChanged.accept(true);
                                    invalidated.run(); // Reconcile messages missed while disconnected.
                                }
                            } else if (subscribed && "postgres_changes".equals(kind)) {
                                JSONObject change = data.getJSONObject("payload").getJSONObject("data");
                                if ("messages".equals(table) && "INSERT".equals(change.optString("type"))) {
                                    onMessageInserted(change.optJSONObject("record"));
                                }
                                if ("notifications".equals(table) && !"INSERT".equals(change.optString("type"))) {
                                    main.removeCallbacks(reconcileNotifications);
                                    main.postDelayed(reconcileNotifications, 150);
                                } else {
                                    main.removeCallbacks(invalidated);
                                    main.postDelayed(invalidated, 120);
                                }
                            }
                        }
                    }catch(JSONException ignored){ /* Ignore malformed frames. */ }
                });
            }
            @Override public void onFailure(WebSocket failed,Throwable error,Response response){
                main.post(()->failed(failed));
            }
            @Override public void onClosed(WebSocket closed,int code,String reason){
                main.post(()->failed(closed));
            }
            @Override public void onClosing(WebSocket closed,int code,String reason){
                main.post(()->failed(closed));
            }
        });
        main.postDelayed(timeout,15_000);
    }

    // Separate private join on the existing socket. Failure must not interrupt Postgres changes.
    private void joinTyping() throws JSONException {
        if(typingTopic==null)return;
        main.removeCallbacks(retryTyping);
        typingJoinRef=nextRef();
        JSONObject config=new JSONObject().put("private",true)
                .put("broadcast",new JSONObject().put("self",false).put("ack",false))
                .put("presence",new JSONObject().put("enabled",false));
        socket.send(event(typingTopic,"phx_join",new JSONObject().put("config",config)
                .put("access_token",jwt),typingJoinRef));
    }

    private void typingEvent(String kind,String replyRef,JSONObject payload){
        if("phx_reply".equals(kind)&&replyRef.equals(typingJoinRef)){
            typingJoined="ok".equals(payload.optString("status"));
            if(typingJoined && composing) { main.removeCallbacks(pulse); pulseTyping(); }
        }else if("phx_error".equals(kind)||"phx_close".equals(kind)){
            typingJoined=false;
            hidePeerTyping();
            main.removeCallbacks(retryTyping);
            main.postDelayed(retryTyping, 2_000);
        }else if(typingJoined&&"broadcast".equals(kind)&&"typing".equals(payload.optString("event"))){
            JSONObject body=payload.optJSONObject("payload");
            if(body==null||!Boolean.valueOf(!owner).equals(body.opt("owner")))return;
            boolean active=Boolean.TRUE.equals(body.opt("active"));
            main.removeCallbacks(expire);
            typingListener.accept(active);
            if(active)main.postDelayed(expire,PEER_TIMEOUT_MS);
        }
    }

    private void onMessageInserted(JSONObject record) {
        if (record == null) return;
        String sender = record.optString("sender_id", "");
        if (!sender.isEmpty() && !sender.equals(localSender) && !"SYSTEM".equals(record.optString("message_type"))) {
            hidePeerTyping();
        }
    }

    private void hidePeerTyping() {
        main.removeCallbacks(expire);
        expire.run();
    }

    public void composing(boolean active) {
        main.removeCallbacks(idle);
        if (!active) {
            main.removeCallbacks(pulse);
            pulsePending = false;
            if (composing) sendTyping(false);
            composing = false;
            return;
        }
        // Keystrokes reset only the idle deadline, never postpone the heartbeat.
        long delay = nextPulseAt - android.os.SystemClock.uptimeMillis();
        if (!composing || delay <= 0) {
            composing = true;
            main.removeCallbacks(pulse);
            pulseTyping();
        } else if (!pulsePending) {
            pulsePending = true;
            main.postDelayed(pulse, delay);
        }
        main.postDelayed(idle, TYPING_IDLE_MS);
    }

    private void pulseTyping() {
        pulsePending = false;
        if (!composing) return;
        nextPulseAt = android.os.SystemClock.uptimeMillis() + TYPING_PULSE_MS;
        sendTyping(true);
    }

    private void sendTyping(boolean active){
        if(!typingJoined||socket==null)return;
        try{
            JSONObject body=new JSONObject().put("owner",owner).put("active",active);
            JSONObject payload=new JSONObject().put("type","broadcast").put("event","typing").put("payload",body);
            socket.send(event(typingTopic,"broadcast",payload,nextRef()));
        }catch(JSONException ignored){ /* Peer expiry clears a missed stop. */ }
    }

    private void updateToken(){
        try{
            if(typingJoined)socket.send(event(typingTopic,"access_token",new JSONObject().put("access_token",jwt),nextRef()));
            else joinTyping();
            if(!socket.send(event(TOPIC,"access_token",new JSONObject().put("access_token",jwt),nextRef())))failed(socket);
        }catch(JSONException impossible){failed(socket);}
    }

    private String nextRef(){return Integer.toString(++ref);}

    private String event(String topic,String kind,JSONObject payload,String eventRef){
        try{
            JSONObject message=new JSONObject().put("topic",topic).put("event",kind)
                    .put("payload",payload).put("ref",eventRef);
            if(topic.equals(typingTopic))message.put("join_ref",typingJoinRef);
            if(TOPIC.equals(topic))message.put("join_ref",joinRef);
            return message.toString();
        }catch(JSONException error){throw new IllegalStateException(error);}
    }

    private void failed(WebSocket old){
        if(socket!=old)return;
        close();
        connectionChanged.accept(false);
        retryLater();
    }

    public void retryLater(){
        main.removeCallbacks(refreshAuthorization);
        main.postDelayed(refreshAuthorization,5_000);
    }

    public void close(){
        composing(false);
        hidePeerTyping();
        main.removeCallbacks(retryTyping);
        localSender=null;
        typingJoined=false;
        typingTopic=null;
        typingListener=null;
        typingJoinRef=null;
        main.removeCallbacks(invalidated);
        main.removeCallbacks(reconcileNotifications);
        main.removeCallbacks(heartbeat);
        main.removeCallbacks(timeout);
        main.removeCallbacks(refreshAuthorization);
        WebSocket old=socket;
        socket=null;
        jwt=null;
        joinRef=null;
        heartbeatRef=null;
        joined=false;
        subscribed=false;
        if(old!=null)old.cancel();
    }
}
