package com.example.shareboxapp.data;

import android.os.Handler;
import android.os.Looper;

import com.example.shareboxapp.BuildConfig;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

/** A single authenticated Realtime subscription. Events invalidate the REST chat view. */
public final class SupabaseRealtime {
    private static final String TOPIC="realtime:sharebox-box-chat";
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Runnable invalidated;
    private final Runnable retry;
    private WebSocket socket;
    private int ref;
    private final Runnable heartbeat=new Runnable(){
        @Override public void run(){
            if(socket==null)return;
            socket.send(event("phoenix","heartbeat",new JSONObject()));
            main.postDelayed(this,25_000);
        }
    };

    public SupabaseRealtime(Runnable invalidated,Runnable retry){
        this.invalidated=invalidated;
        this.retry=retry;
    }

    public void connect(String authorization){
        close();
        var url=SupabaseClient.URL.newBuilder().addPathSegments("realtime/v1/websocket")
                .addQueryParameter("apikey",BuildConfig.SUPABASE_PUBLISHABLE_KEY).addQueryParameter("vsn","1.0.0").build();
        String jwt=authorization.substring("Bearer ".length());
        socket=SupabaseClient.HTTP.newWebSocket(new Request.Builder().url(url).build(),new WebSocketListener(){
            @Override public void onOpen(WebSocket opened,Response response){
                main.post(()->{
                    if(socket!=opened)return;
                    try{
                        JSONArray changes=new JSONArray()
                                .put(new JSONObject().put("event","INSERT").put("schema","public").put("table","messages"))
                                .put(new JSONObject().put("event","*").put("schema","public").put("table","conversation_reads"));
                        JSONObject config=new JSONObject().put("postgres_changes",changes);
                        JSONObject payload=new JSONObject().put("config",config).put("access_token",jwt);
                        if(!opened.send(event(TOPIC,"phx_join",payload))) {failed(opened);return;}
                        main.postDelayed(heartbeat,25_000);
                    }catch(JSONException impossible){failed(opened);}
                });
            }
            @Override public void onMessage(WebSocket active,String message){
                main.post(()->{
                    if(socket!=active)return;
                    try{
                        JSONObject data=new JSONObject(message);
                        String kind=data.optString("event");
                        if("postgres_changes".equals(kind)&&TOPIC.equals(data.optString("topic")))invalidated.run();
                        else if("phx_error".equals(kind)||"phx_close".equals(kind)
                                ||("phx_reply".equals(kind)&&TOPIC.equals(data.optString("topic"))
                                &&"error".equals(data.getJSONObject("payload").optString("status"))))failed(active);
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
    }

    private String event(String topic,String kind,JSONObject payload){
        try{
            return new JSONObject().put("topic",topic).put("event",kind).put("payload",payload)
                    .put("ref",Integer.toString(++ref)).toString();
        }catch(JSONException error){throw new IllegalStateException(error);}
    }

    private void failed(WebSocket old){
        if(socket!=old)return;
        close();
        main.postDelayed(retry,5_000);
    }

    public void close(){
        main.removeCallbacks(heartbeat);
        main.removeCallbacks(retry);
        WebSocket old=socket;
        socket=null;
        if(old!=null)old.cancel();
    }
}
