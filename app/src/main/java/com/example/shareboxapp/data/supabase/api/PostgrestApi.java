package com.example.shareboxapp.data.supabase.api;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import okhttp3.RequestBody;
import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.DELETE;
import retrofit2.http.GET;
import retrofit2.http.Header;
import retrofit2.http.PATCH;
import retrofit2.http.POST;
import retrofit2.http.Path;
import retrofit2.http.QueryMap;

import static com.example.shareboxapp.data.supabase.api.ApiResponse.body;
import static com.example.shareboxapp.data.supabase.api.ApiResponse.execute;

final class PostgrestApi {
    private static final int PAGE_SIZE = 100;
    private static final Routes ROUTES = SupabaseClient.REST.create(Routes.class);

    interface Routes {
        @GET("rest/v1/{table}") Call<ResponseBody> rows(@Path("table") String table,
                @Header("Authorization") String authorization, @QueryMap Map<String,String> query);
        @POST("rest/v1/{table}") Call<ResponseBody> insert(@Path("table") String table,
                @Header("Authorization") String authorization, @Header("Prefer") String prefer,
                @QueryMap Map<String,String> query, @Body RequestBody body);
        @PATCH("rest/v1/{table}") Call<ResponseBody> update(@Path("table") String table,
                @Header("Authorization") String authorization, @Header("Prefer") String prefer,
                @QueryMap Map<String,String> query, @Body RequestBody body);
        @DELETE("rest/v1/{table}") Call<ResponseBody> delete(@Path("table") String table,
                @Header("Authorization") String authorization, @QueryMap Map<String,String> query);
    }

    private PostgrestApi() {}

    static List<JSONObject> rows(String auth, String table, String select, String order, Map<String,String> filters)
            throws IOException, JSONException {
        List<JSONObject> result = new ArrayList<>();
        Map<String,String> query = new LinkedHashMap<>(filters);
        query.put("select", select);
        query.put("order", order);
        query.put("limit", Integer.toString(PAGE_SIZE));
        for (int offset = 0; ; offset += PAGE_SIZE) {
            query.put("offset", Integer.toString(offset));
            JSONArray page = new JSONArray(execute(ROUTES.rows(table, auth, query)));
            for (int i = 0; i < page.length(); i++) result.add(page.getJSONObject(i));
            if (page.length() < PAGE_SIZE) return result;
        }
    }

    static JSONArray page(String auth, String table, Map<String,String> query) throws IOException, JSONException {
        return new JSONArray(execute(ROUTES.rows(table, auth, query)));
    }

    static String insert(String auth, String table, String prefer, Map<String,String> query, JSONObject values)
            throws IOException {
        return execute(ROUTES.insert(table, auth, prefer, query, body(values)));
    }

    static String update(String auth, String table, String prefer, Map<String,String> query, JSONObject values)
            throws IOException {
        return execute(ROUTES.update(table, auth, prefer, query, body(values)));
    }

    static void delete(String auth, String table, Map<String,String> query) throws IOException {
        execute(ROUTES.delete(table, auth, query));
    }

    static Map<String,String> filters(String first, String a, String second, String b) {
        Map<String,String> query = new LinkedHashMap<>();
        query.put(first, "eq." + a);
        query.put(second, "eq." + b);
        return query;
    }
}
