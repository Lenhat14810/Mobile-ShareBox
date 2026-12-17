package com.example.shareboxapp.data.supabase.api;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import okhttp3.RequestBody;
import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.Header;
import retrofit2.http.POST;

import static com.example.shareboxapp.data.supabase.api.ApiResponse.body;
import static com.example.shareboxapp.data.supabase.api.ApiResponse.execute;
import static com.example.shareboxapp.data.supabase.api.PostgrestApi.filters;
import static com.example.shareboxapp.data.supabase.api.PostgrestApi.rows;

public final class CatalogApi {
    private static final String PRODUCT_COLUMNS =
            "id,owner_id,category_id,title,description,condition,daily_rate,deposit_amount,region,status,created_at";
    private static final Routes ROUTES = SupabaseClient.REST.create(Routes.class);

    interface Routes {
        @POST("rest/v1/rpc/get_product_public_reviews") Call<ResponseBody> publicReviews(
                @Header("Authorization") String auth, @Body RequestBody body);
        @POST("rest/v1/rpc/sync_product_gallery") Call<ResponseBody> gallery(
                @Header("Authorization") String auth, @Body RequestBody body);
        @POST("rest/v1/rpc/box_chat_rating_deadline") Call<ResponseBody> deadline(
                @Header("Authorization") String auth, @Body RequestBody body);
        @POST("rest/v1/rpc/soft_remove_owned_product") Call<ResponseBody> removeListing(
                @Header("Authorization") String authorization, @Body RequestBody body);
    }

    private CatalogApi() {}

    public static void gallery(String auth,String id,List<String> old,List<String> paths) throws IOException, JSONException {
        execute(ROUTES.gallery(auth,body("p_id",id,"p_previous",new JSONArray(old),"p_paths",new JSONArray(paths))));
    }

    public static long deadline(String auth,String id) throws IOException, JSONException {
        String result=execute(ROUTES.deadline(auth,body("p_transaction_id",id)));
        if(result.isEmpty() || "null".equals(result)) return 0;
        return java.time.OffsetDateTime.parse(new JSONArray("["+result+"]").getString(0)).toInstant().toEpochMilli();
    }

    public static List<JSONObject> activeCategories(String auth) throws IOException, JSONException {
        return rows(auth, "categories", "id,name", "name.asc,id.asc",
                Collections.singletonMap("is_active", "eq.true"));
    }

    public static JSONArray publicReviews(String auth, String product) throws IOException, JSONException {
        return new JSONArray(execute(ROUTES.publicReviews(auth, body("p_product_id", product))));
    }

    public static List<JSONObject> products(String auth) throws IOException, JSONException {
        return rows(auth, "products", PRODUCT_COLUMNS, "created_at.desc,id.asc", Collections.emptyMap());
    }

    public static List<JSONObject> publishedProducts(String auth, String uid, Collection<String> ids)
            throws IOException, JSONException {
        Map<String,String> filters = new LinkedHashMap<>();
        filters.put("status", "eq.PUBLISHED");
        filters.put("owner_id", "neq." + uid);
        filters.put("id", inFilter(ids));
        return rows(auth, "products", PRODUCT_COLUMNS + ",categories(name,is_active)", "id.asc", filters);
    }

    public static List<JSONObject> ownedListing(String auth, String uid, String productId)
            throws IOException, JSONException {
        return rows(auth, "products", PRODUCT_COLUMNS, "id.asc", filters("owner_id", uid, "id", productId));
    }

    public static List<JSONObject> productMedia(String auth, Collection<String> productIds)
            throws IOException, JSONException {
        Map<String,String> filters = productIds.isEmpty() ? Collections.emptyMap()
                : Collections.singletonMap("product_id", inFilter(productIds));
        return rows(auth, "product_media", "id,product_id,storage_path,is_primary,display_order",
                "is_primary.desc,display_order.asc,id.asc", filters);
    }

    public static List<JSONObject> favorites(String auth, String uid) throws IOException, JSONException {
        return rows(auth, "favorites", "product_id", "product_id.asc", Collections.singletonMap("user_id", "eq." + uid));
    }

    public static void addFavorite(String auth, String uid, String productId) throws IOException, JSONException {
        PostgrestApi.insert(auth, "favorites", "resolution=ignore-duplicates,return=minimal",
                Collections.singletonMap("on_conflict", "user_id,product_id"),
                new JSONObject().put("user_id", uid).put("product_id", productId));
    }

    public static void removeFavorite(String auth, String uid, String productId) throws IOException {
        PostgrestApi.delete(auth, "favorites", filters("user_id", uid, "product_id", productId));
    }

    public static JSONArray createListing(String auth, JSONObject values) throws IOException, JSONException {
        Map<String,String> query = new LinkedHashMap<>();
        query.put("on_conflict", "id");
        query.put("select", PRODUCT_COLUMNS);
        return new JSONArray(PostgrestApi.insert(auth, "products", "resolution=ignore-duplicates,return=representation",
                query, values));
    }

    public static JSONArray updateListing(String auth, String uid, String productId, JSONObject values)
            throws IOException, JSONException {
        return updateListing(auth, uid, productId, PRODUCT_COLUMNS, values);
    }

    public static JSONArray updateListingStatus(String auth, String uid, String productId, String status)
            throws IOException, JSONException {
        return updateListing(auth, uid, productId, "id,status", new JSONObject().put("status", status));
    }

    public static JSONArray removeListing(String auth, String productId) throws IOException, JSONException {
        return new JSONArray(execute(ROUTES.removeListing(auth, body("p_product_id", productId))));
    }

    private static JSONArray updateListing(String auth, String uid, String productId, String select, JSONObject values)
            throws IOException, JSONException {
        Map<String,String> query = filters("owner_id", uid, "id", productId);
        query.put("status", "neq.DELETED");
        query.put("select", select);
        return new JSONArray(PostgrestApi.update(auth, "products", "return=representation", query, values));
    }

    private static String inFilter(Collection<String> ids) {
        return "in.(" + String.join(",", ids) + ")";
    }
}
