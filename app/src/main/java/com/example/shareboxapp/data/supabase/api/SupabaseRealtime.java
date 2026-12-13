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

    public void authenticate(String authorization,String conversationId){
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
                        }else if(TOPIC.equals(topic)){
                            if("phx_error".equals(kind)||"phx_close".equals(kind)){failed(active);return;}
                            if("phx_reply".equals(kind)){
                                if(!"ok".equals(data.getJSONObject("payload").optString("status"))){failed(active);return;}
                                if(!joined&&replyRef.equals(joinRef)){
                                    joined=true;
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
                                if ("notifications".equals(table) && !"INSERT".equals(change.optString("type"))) {
                                    main.removeCallbacks(reconcileNotifications);
                                    main.postDelayed(reconcileNotifications, 150);
                                } else {
                                    invalidated.run();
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

    private void updateToken(){
        try{
            if(!socket.send(event(TOPIC,"access_token",new JSONObject().put("access_token",jwt),nextRef())))failed(socket);
        }catch(JSONException impossible){failed(socket);}
    }

    private String nextRef(){return Integer.toString(++ref);}

    private String event(String topic,String kind,JSONObject payload,String eventRef){
        try{
            JSONObject message=new JSONObject().put("topic",topic).put("event",kind)
                    .put("payload",payload).put("ref",eventRef);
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
