package com.example.shareboxapp.data.supabase.api;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import okhttp3.RequestBody;
import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.GET;
import retrofit2.http.Header;
import retrofit2.http.Headers;
import retrofit2.http.PATCH;
import retrofit2.http.Query;

import static com.example.shareboxapp.data.supabase.api.ApiResponse.body;
import static com.example.shareboxapp.data.supabase.api.ApiResponse.execute;

public final class ProfileApi {
    private static final String PROFILE_COLUMNS = "id,display_name,avatar_url,region,bio,rating_average,rating_count,is_admin";
    private static final int PROFILE_BATCH_SIZE = 100;
    private static final Routes ROUTES = SupabaseClient.REST.create(Routes.class);

    interface Routes {
        @GET("rest/v1/profiles") Call<ResponseBody> profile(@Header("Authorization") String authorization,
                @Query("id") String id, @Query("select") String select);
        @Headers("Prefer: return=representation")
        @PATCH("rest/v1/profiles") Call<ResponseBody> updateProfile(@Header("Authorization") String authorization,
                @Query("id") String id, @Query("select") String select, @Body RequestBody body);
    }

    private ProfileApi() {}

    public static JSONArray profile(String auth, String uid) throws IOException, JSONException {
        return new JSONArray(execute(ROUTES.profile(auth, "eq." + uid, PROFILE_COLUMNS)));
    }

    public static JSONArray update(String auth, String uid, JSONObject changes) throws IOException, JSONException {
        return new JSONArray(execute(ROUTES.updateProfile(auth, "eq." + uid, PROFILE_COLUMNS, body(changes))));
    }

    public static Map<String,JSONObject> chatProfiles(String auth,List<String> ids) throws IOException,JSONException {
        Map<String,JSONObject> result=new HashMap<>();
        for(int offset=0;offset<ids.size();offset+=PROFILE_BATCH_SIZE){
            List<String> batch=ids.subList(offset,Math.min(offset+PROFILE_BATCH_SIZE,ids.size()));
            for(JSONObject row:PostgrestApi.rows(auth,"profiles","id,display_name,avatar_url,rating_average,rating_count","id.asc",
                    Collections.singletonMap("id","in.("+String.join(",",batch)+")"))){
                result.put(row.getString("id"),row);
            }
        }
        return result;
    }

    public static Map<String,String> displayNames(String auth, List<String> ids) throws IOException, JSONException {
        Map<String,String> names = new HashMap<>();
        for (int offset = 0; offset < ids.size(); offset += PROFILE_BATCH_SIZE) {
            List<String> batch = ids.subList(offset, Math.min(offset + PROFILE_BATCH_SIZE, ids.size()));
            for (JSONObject row : PostgrestApi.rows(auth, "profiles", "id,display_name", "id.asc",
                    Collections.singletonMap("id", "in.(" + String.join(",", batch) + ")"))) {
                names.put(row.getString("id"), row.isNull("display_name") ? "" : row.optString("display_name"));
            }
        }
        return names;
    }
}
