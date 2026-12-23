package com.example.shareboxapp.data.supabase.api;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.example.shareboxapp.data.supabase.api.PostgrestApi.rows;

public final class AccountActivityApi {
    private AccountActivityApi() {}

    private interface Dashboard {
        @retrofit2.http.POST("rest/v1/rpc/get_product_booked_ranges")
        retrofit2.Call<okhttp3.ResponseBody> ranges(@retrofit2.http.Header("Authorization") String auth,
                                                   @retrofit2.http.Body okhttp3.RequestBody body);
        @retrofit2.http.POST("rest/v1/rpc/get_my_finance_summary")
        retrofit2.Call<okhttp3.ResponseBody> summary(@retrofit2.http.Header("Authorization") String auth,
                                                    @retrofit2.http.Body okhttp3.RequestBody body);
    }

    private static final Dashboard DASHBOARD = SupabaseClient.REST.create(Dashboard.class);

    public static org.json.JSONArray bookedRanges(String auth, String product) throws IOException, JSONException {
        return new org.json.JSONArray(ApiResponse.execute(DASHBOARD.ranges(auth, ApiResponse.body("p_product_id", product))));
    }

    public static JSONObject financeSummary(String auth) throws IOException, JSONException {
        return ApiResponse.object(DASHBOARD.summary(auth, ApiResponse.body()));
    }

    public static List<JSONObject> transactions(String auth) throws IOException, JSONException {
        return rows(auth, "transactions", "id,product_id,requester_id,owner_id,start_date,end_date,rental_fee,deposit_amount,status,request_deadline_at,owner_response_required:terms_snapshot->>owner_response_required",
                "created_at.desc,id.asc", Collections.emptyMap());
    }

    public static List<JSONObject> paymentObligations(String auth) throws IOException, JSONException {
        return rows(auth, "payment_obligations", "id,transaction_id,payer_id,payee_id,obligation_type,status,amount",
                "created_at.asc,id.asc", Collections.emptyMap());
    }

    public static List<JSONObject> notifications(String auth, String uid) throws IOException, JSONException {
        return rows(auth, "notifications", "id,title,body,notification_type,reference_id,is_read,created_at",
                "created_at.desc,id.asc", Collections.singletonMap("user_id", "eq." + uid));
    }

    public static void markNotificationRead(String auth, String uid, String noticeId, String readAt)
            throws IOException, JSONException {
        Map<String,String> filters = new LinkedHashMap<>();
        filters.put("user_id", "eq." + uid);
        filters.put("is_read", "eq.false");
        if (noticeId != null) filters.put("id", "eq." + noticeId);
        PostgrestApi.update(auth, "notifications", "return=minimal", filters,
                new JSONObject().put("is_read", true).put("read_at", readAt));
    }

    public static void markChatNotificationsRead(String auth, String uid, String conversationId,
                                                 String through, String readAt) throws IOException, JSONException {
        Map<String,String> filters = new LinkedHashMap<>();
        filters.put("user_id", "eq." + uid);
        filters.put("notification_type", "eq.CHAT_MESSAGE");
        filters.put("reference_id", "eq." + conversationId);
        filters.put("created_at", "lte." + through);
        filters.put("is_read", "eq.false");
        PostgrestApi.update(auth, "notifications", "return=minimal", filters,
                new JSONObject().put("is_read", true).put("read_at", readAt));
    }

    public static List<JSONObject> financeEntries(String auth, String uid) throws IOException, JSONException {
        return rows(auth, "finance_entries", "id,entry_type,direction,amount,description,created_at",
                "created_at.desc,id.asc", Collections.singletonMap("user_id", "eq." + uid));
    }

    public static List<JSONObject> transactionRatings(String auth, String transactionId)
            throws IOException, JSONException {
        return rows(auth, "ratings", "id,transaction_id,reviewer_id,reviewee_id,score,comment,created_at",
                "created_at.asc,id.asc", Collections.singletonMap("transaction_id", "eq." + transactionId));
    }

    public static void submitRating(String auth, String transactionId, String reviewerId, String revieweeId,
                                    int score, String comment) throws IOException, JSONException {
        JSONObject payload = new JSONObject()
                .put("transaction_id", transactionId)
                .put("reviewer_id", reviewerId)
                .put("reviewee_id", revieweeId)
                .put("score", score);
        if (comment != null && !comment.trim().isEmpty()) {
            payload.put("comment", comment.trim());
        }
        PostgrestApi.insert(auth, "ratings", "return=minimal", Collections.emptyMap(), payload);
    }
}
