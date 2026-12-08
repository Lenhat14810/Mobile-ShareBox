package com.example.shareboxapp.data.supabase.api;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

import okhttp3.RequestBody;
import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.Header;
import retrofit2.http.POST;

import static com.example.shareboxapp.data.supabase.api.ApiResponse.body;
import static com.example.shareboxapp.data.supabase.api.ApiResponse.execute;
import static com.example.shareboxapp.data.supabase.api.ApiResponse.object;
import static com.example.shareboxapp.data.supabase.api.PostgrestApi.rows;

public final class ChatApi {
    private static final String MESSAGE_COLUMNS = "id,sender_id,message_type,content,created_at";
    private static final Routes ROUTES = SupabaseClient.REST.create(Routes.class);

    interface Routes {
        @POST("rest/v1/rpc/open_box_chat") Call<ResponseBody> openChat(
                @Header("Authorization") String authorization, @Body RequestBody body);
        @POST("rest/v1/rpc/send_box_chat_text") Call<ResponseBody> sendChatText(
                @Header("Authorization") String authorization, @Body RequestBody body);
        @POST("rest/v1/rpc/read_box_chat") Call<ResponseBody> readChat(
                @Header("Authorization") String authorization, @Body RequestBody body);
    }

    private ChatApi() {}

    public static List<JSONObject> readMarkers(String auth, String uid) throws IOException, JSONException {
        return rows(auth, "conversation_reads", "conversation_id,last_read_at", "conversation_id.asc",
                Collections.singletonMap("user_id", "eq." + uid));
    }

    public static List<JSONObject> threads(String auth) throws IOException, JSONException {
        return rows(auth, "conversations", "id,product_id,owner_id,requester_id,last_message_at,last_message_preview",
                "last_message_at.desc.nullslast,id.asc", Collections.emptyMap());
    }

    public static List<JSONObject> messages(String auth, String conversationId) throws IOException, JSONException {
        return rows(auth, "messages", MESSAGE_COLUMNS, "created_at.asc,id.asc",
                Collections.singletonMap("conversation_id", "eq." + conversationId));
    }

    public static JSONObject openChat(String auth, String productId) throws IOException, JSONException {
        return object(ROUTES.openChat(auth, body("p_product_id", productId)));
    }

    public static JSONObject sendText(String auth, String conversationId, String messageId, String text)
            throws IOException, JSONException {
        return object(ROUTES.sendChatText(auth,
                body("p_conversation_id", conversationId, "p_message_id", messageId, "p_content", text)));
    }

    public static void readChat(String auth, String conversationId, String messageId) throws IOException, JSONException {
        execute(ROUTES.readChat(auth, body("p_conversation_id", conversationId, "p_message_id", messageId)));
    }
}
