package com.example.shareboxapp.data.supabase.api;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import okhttp3.RequestBody;
import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.Retrofit;
import retrofit2.http.Body;
import retrofit2.http.Header;
import retrofit2.http.POST;

import static com.example.shareboxapp.data.supabase.api.ApiResponse.body;
import static com.example.shareboxapp.data.supabase.api.ApiResponse.execute;

public final class RecommendationsApi {
    private static final Pattern UUID = Pattern.compile("[a-fA-F0-9]{8}(-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}");
    private static final Api API = new Retrofit.Builder().baseUrl(SupabaseClient.URL)
            .client(SupabaseClient.HTTP.newBuilder().callTimeout(25,TimeUnit.SECONDS)
                    .readTimeout(22,TimeUnit.SECONDS).build())
            .build().create(Api.class);

    interface Api {
        @POST("functions/v1/ai-classify-product")
        Call<ResponseBody> classify(@Header("Authorization") String authorization, @Body RequestBody request);

        @POST("functions/v1/sharebox-recommendations")
        Call<ResponseBody> recommend(@Header("Authorization") String authorization,@Body RequestBody request);
    }

    public static final class Response {
        public final String status, reply;
        public final JSONObject criteria;
        public final Map<String,Match> matches;

        Response(String status,String reply,JSONObject criteria,Map<String,Match> matches){
            this.status=status;
            this.reply=reply;
            this.criteria=criteria;
            this.matches=matches;
        }
    }

    public static final class Match {
        public final String title,region,reason;
        public final long rate;

        Match(JSONObject match) throws Exception {
            title=match.getString("title");
            region=match.getString("region");
            reason=match.getString("reason");
            rate=match.getLong("daily_rate");
        }
    }

    private RecommendationsApi(){}

    public static final class Suggestion {
        public final String name, category, description;

        private Suggestion(JSONObject result, java.util.List<String> categories) throws Exception {
            if (result.length() != 3 || !(result.opt("name") instanceof String)
                    || !(result.opt("category") instanceof String) || !(result.opt("description") instanceof String))
                throw new IOException("Invalid suggestion");
            name = result.getString("name").trim();
            category = result.getString("category");
            description = result.getString("description").trim();
            if (name.isEmpty() || name.codePointCount(0, name.length()) > 60 || !categories.contains(category)
                    || description.isEmpty() || description.length() > 600)
                throw new IOException("Invalid suggestion");
        }
    }

    public static Suggestion classify(String auth, byte[] jpeg, java.util.List<String> categories) throws Exception {
        String data = android.util.Base64.encodeToString(jpeg, android.util.Base64.NO_WRAP);
        RequestBody request = body("imageBase64", data, "mimeType", "image/jpeg",
                "categories", new JSONArray(categories));
        return new Suggestion(ApiResponse.object(API.classify(auth, request)), categories);
    }

    public static Response recommend(String auth,String message,JSONObject criteria,JSONArray history) throws Exception {
        JSONObject result=new JSONObject(execute(API.recommend(auth,body("message",message,"criteria",criteria,"history",history))));
        JSONArray matches=result.getJSONArray("recommendations");
        if(matches.length()>3)throw new IOException("Invalid recommendation count");
        Map<String,Match> results=new LinkedHashMap<>();
        for(int i=0;i<matches.length();i++){
            JSONObject match=matches.getJSONObject(i);
            String id=match.getString("id");
            Match item=new Match(match);
            if(!UUID.matcher(id).matches()||item.reason.trim().isEmpty()||item.reason.length()>320
                    ||item.rate<=0||results.put(id,item)!=null){
                throw new IOException("Invalid recommendation");
            }
        }
        return new Response(result.getString("status"),result.optString("reply","").trim(),result.getJSONObject("criteria"),results);
    }
}
