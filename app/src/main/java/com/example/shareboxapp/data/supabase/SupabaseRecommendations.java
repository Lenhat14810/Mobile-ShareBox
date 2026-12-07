package com.example.shareboxapp.data.supabase;

import com.example.shareboxapp.data.Models;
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

import static com.example.shareboxapp.data.supabase.SupabaseSessionRepository.body;
import static com.example.shareboxapp.data.supabase.SupabaseSessionRepository.execute;

final class SupabaseRecommendations {
    private static final Pattern UUID = Pattern.compile("[a-fA-F0-9]{8}(-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}");
    private static final Api API = new Retrofit.Builder().baseUrl(SupabaseClient.URL)
            .client(SupabaseClient.HTTP.newBuilder().callTimeout(25,TimeUnit.SECONDS)
                    .readTimeout(22,TimeUnit.SECONDS).build())
            .build().create(Api.class);

    interface Api {
        @POST("functions/v1/sharebox-recommendations")
        Call<ResponseBody> recommend(@Header("Authorization") String authorization,@Body RequestBody request);
    }

    static final class Response {
        final String status;
        final JSONObject criteria;
        final Map<String,Match> matches;

        Response(String status,JSONObject criteria,Map<String,Match> matches){
            this.status=status;
            this.criteria=criteria;
            this.matches=matches;
        }
    }

    static final class Match {
        final String title,region,reason;
        final long rate;

        Match(JSONObject match) throws Exception {
            title=match.getString("title");
            region=match.getString("region");
            reason=match.getString("reason");
            rate=match.getLong("daily_rate");
        }

        boolean stillMatches(Models.Product product){
            return product!=null&&title.equals(product.name)&&region.equals(product.location)&&rate==product.rate;
        }
    }

    private SupabaseRecommendations(){}

    static Response recommend(String auth,String message,JSONObject criteria) throws Exception {
        JSONObject result=new JSONObject(execute(API.recommend(auth,body("message",message,"criteria",criteria))));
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
        return new Response(result.getString("status"),result.getJSONObject("criteria"),results);
    }
}
