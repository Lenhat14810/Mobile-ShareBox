package com.example.shareboxapp.data.supabase.api;

import org.json.JSONException;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.time.Instant;

import okhttp3.RequestBody;
import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.GET;
import retrofit2.http.Header;
import retrofit2.http.POST;
import retrofit2.http.Query;

import static com.example.shareboxapp.data.supabase.api.ApiResponse.body;
import static com.example.shareboxapp.data.supabase.api.ApiResponse.execute;
import static com.example.shareboxapp.data.supabase.api.PostgrestApi.rows;

public final class ChatApi {
    public static final int PAGE_SIZE = 30;
    private static final String MESSAGE_COLUMNS =
            "id,sender_id,message_type,content,attachment_path,created_at,box_chat_images(position)";
    private static final Routes ROUTES = SupabaseClient.REST.create(Routes.class);
    private static final List<String> ERROR_MESSAGES = Arrays.asList(
            "chat_listing_unavailable", "chat_self_not_allowed", "chat_owner_unavailable",
            "chat_not_allowed", "chat_invalid_image", "chat_reservation_expired",
            "chat_upload_quota", "chat_upload_busy", "chat_media_unavailable",
            "chat_rent_dates", "chat_rent_unavailable", "chat_rent_offer_expired", "chat_rent_link_conflict",
            "chat_invalid_inbox_action",
            "rental_progress_unavailable", "rental_progress_conflict", "rental_progress_invalid",
            "rental_progress_frozen", "rental_write_not_enabled", "rental_response_not_due");

    interface Routes {
        @POST("rest/v1/rpc/open_box_chat") Call<ResponseBody> openChat(
                @Header("Authorization") String authorization, @Body RequestBody body);
        @POST("rest/v1/rpc/send_box_chat_text") Call<ResponseBody> sendChatText(
                @Header("Authorization") String authorization, @Body RequestBody body);
        @POST("rest/v1/rpc/read_box_chat") Call<ResponseBody> readChat(
                @Header("Authorization") String authorization, @Body RequestBody body);
        @GET("rest/v1/rpc/box_chat_inbox") Call<ResponseBody> inbox(
                @Header("Authorization") String authorization, @Query("order") String order,
                @Query("limit") int limit, @Query("offset") int offset);
        @POST("rest/v1/rpc/update_box_chat_inbox") Call<ResponseBody> updateInbox(
                @Header("Authorization") String authorization, @Body RequestBody body);
        @POST("rest/v1/rpc/publish_box_chat_images") Call<ResponseBody> publishImages(
                @Header("Authorization") String authorization, @Body RequestBody body);
        @POST("rest/v1/rpc/reserve_box_chat_images") Call<ResponseBody> reserveImages(
                @Header("Authorization") String authorization, @Body RequestBody body);
        @POST("rest/v1/rpc/box_chat_image_status") Call<ResponseBody> imageStatus(
                @Header("Authorization") String authorization, @Body RequestBody body);
        @POST("rest/v1/rpc/box_chat_rent_offer") Call<ResponseBody> rentOffer(
                @Header("Authorization") String authorization, @Body RequestBody body);
        @POST("rest/v1/rpc/offer_box_chat_rent") Call<ResponseBody> offerRent(
                @Header("Authorization") String authorization, @Body RequestBody body);
        @POST("rest/v1/rpc/create_box_chat_rent") Call<ResponseBody> createRent(
                @Header("Authorization") String authorization, @Body RequestBody body);
        @POST("rest/v1/rpc/box_chat_rental_progress") Call<ResponseBody> rentalProgress(
                @Header("Authorization") String authorization, @Body RequestBody body);
        @POST("rest/v1/rpc/confirm_box_chat_rental_progress") Call<ResponseBody> confirmRentalProgress(
                @Header("Authorization") String authorization, @Body RequestBody body);
        @POST("rest/v1/rpc/resolve_box_chat_rent") Call<ResponseBody> resolveRent(
                @Header("Authorization") String authorization, @Body RequestBody body);
    }

    private ChatApi() {}

    public static List<JSONObject> readMarkers(String auth, String uid) throws IOException, JSONException {
        return rows(auth, "conversation_reads", "conversation_id,last_read_at", "conversation_id.asc",
                Collections.singletonMap("user_id", "eq." + uid));
    }

    public static List<JSONObject> threads(String auth) throws IOException, JSONException {
        return rows(auth, "conversations", "id,product_id,owner_id,requester_id,transaction_id,last_message_at,last_message_preview",
                "last_message_at.desc.nullslast,id.asc", Collections.emptyMap());
    }

    public static List<JSONObject> inbox(String auth) throws IOException, JSONException {
        List<JSONObject> result = new ArrayList<>();
        int pageSize = 100;
        for (int offset = 0; ; offset += pageSize) {
            JSONArray page = new JSONArray(execute(ROUTES.inbox(auth,
                    "last_message_at.desc.nullslast,id.asc", pageSize, offset), ERROR_MESSAGES));
            for (int i = 0; i < page.length(); i++) result.add(page.getJSONObject(i));
            if (page.length() < pageSize) return result;
        }
    }

    public static void updateInbox(String auth, String conversationId, String action) throws IOException, JSONException {
        execute(ROUTES.updateInbox(auth, body("p_conversation_id", conversationId, "p_action", action)), ERROR_MESSAGES);
    }

    public static boolean canReadThread(String auth, String conversationId) throws IOException, JSONException {
        Map<String,String> query = new LinkedHashMap<>();
        query.put("id", "eq." + conversationId);
        query.put("select", "id");
        query.put("limit", "1");
        return PostgrestApi.page(auth, "conversations", query).length() == 1;
    }

    public static JSONArray messages(String auth, String conversationId, Instant cursorTime, String cursorId,
                                     boolean newer) throws IOException, JSONException {
        String direction = newer ? "asc" : "desc";
        Map<String,String> query = new LinkedHashMap<>();
        query.put("conversation_id", "eq." + conversationId);
        query.put("select", MESSAGE_COLUMNS);
        query.put("order", "created_at." + direction + ",id." + direction);
        query.put("limit", Integer.toString(PAGE_SIZE));
        if (cursorTime != null) {
            String comparison = newer ? "gt" : "lt";
            query.put("or", "(created_at." + comparison + "." + cursorTime
                    + ",and(created_at.eq." + cursorTime + ",id." + comparison + "." + cursorId + "))");
        }
        return PostgrestApi.page(auth, "messages", query);
    }

    public static JSONObject openChat(String auth, String productId) throws IOException, JSONException {
        return chatObject(ROUTES.openChat(auth, body("p_product_id", productId)));
    }

    public static JSONObject sendText(String auth, String conversationId, String messageId, String text)
            throws IOException, JSONException {
        return chatObject(ROUTES.sendChatText(auth,
                body("p_conversation_id", conversationId, "p_message_id", messageId, "p_content", text)));
    }

    public static void readChat(String auth, String conversationId, String messageId) throws IOException, JSONException {
        execute(ROUTES.readChat(auth, body("p_conversation_id", conversationId, "p_message_id", messageId)),
                ERROR_MESSAGES);
    }

    public static JSONObject publishImages(String auth, String conversationId, String messageId)
            throws IOException, JSONException {
        return chatObject(ROUTES.publishImages(auth, body("p_conversation_id", conversationId, "p_message_id", messageId)));
    }

    public static JSONObject reserveImages(String auth, String conversationId, String messageId, String kind,
                                           String caption, JSONArray sizes) throws IOException, JSONException {
        return chatObject(ROUTES.reserveImages(auth, body("p_conversation_id", conversationId, "p_message_id", messageId,
                "p_kind", kind, "p_caption", caption, "p_sizes", sizes)));
    }

    public static JSONObject imageStatus(String auth, String conversationId, String messageId)
            throws IOException, JSONException {
        return chatObject(ROUTES.imageStatus(auth, body("p_conversation_id", conversationId, "p_message_id", messageId)));
    }

    public static JSONObject rentOffer(String auth, String thread) throws IOException, JSONException {
        return chatObject(ROUTES.rentOffer(auth, body("p_thread", thread)));
    }

    public static JSONObject offerRent(String auth, String thread, String start, String end)
            throws IOException, JSONException {
        return chatObject(ROUTES.offerRent(auth, body("p_thread", thread, "p_start", start, "p_end", end)));
    }

    public static JSONObject createRent(String auth, String thread, String offer) throws IOException, JSONException {
        return chatObject(ROUTES.createRent(auth, body("p_thread", thread, "p_offer", offer)));
    }

    public static JSONObject rentalProgress(String auth, String transactionId) throws IOException, JSONException {
        return chatObject(ROUTES.rentalProgress(auth, body("p_transaction_id", transactionId)));
    }

    public static JSONObject confirmRentalProgress(String auth, String transactionId, String phase, int version)
            throws IOException, JSONException {
        return chatObject(ROUTES.confirmRentalProgress(auth,
                body("p_transaction_id", transactionId, "p_phase", phase, "p_expected_version", version)));
    }

    public static JSONObject resolveRent(String auth, String transactionId, String decision, int version)
            throws IOException, JSONException {
        return chatObject(ROUTES.resolveRent(auth,
                body("p_transaction_id", transactionId, "p_decision", decision, "p_expected_version", version)));
    }

    private static JSONObject chatObject(Call<ResponseBody> call) throws IOException, JSONException {
        String result = execute(call, ERROR_MESSAGES).trim();
        if (result.startsWith("[")) {
            JSONArray rows = new JSONArray(result);
            if (rows.length() == 1) return rows.getJSONObject(0);
            throw new JSONException("Expected one chat RPC result");
        }
        return new JSONObject(result);
    }
}
