package com.example.shareboxapp.data.supabase.api;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import okhttp3.RequestBody;
import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.Header;
import retrofit2.http.POST;

public final class ArbitrationApi {
    private ArbitrationApi() {}

    interface Routes {
        @POST("rest/v1/rpc/admin_list_disputes")
        Call<ResponseBody> list(@Header("Authorization") String auth, @Body RequestBody body);
        @POST("rest/v1/rpc/resolve_dispute_by_admin")
        Call<ResponseBody> rule(@Header("Authorization") String auth, @Body RequestBody body);
    }
    private static final Routes ROUTES = SupabaseClient.REST.create(Routes.class);

    public static final class Case {
        public final JSONObject data;
        public final String id;
        public final long deposit;
        public final boolean open;

        Case(JSONObject row) throws Exception {
            data = row;
            id = row.getString("id");
            deposit = new BigDecimal(row.getString("deposit_amount")).longValueExact();
            String status = row.getString("status");
            open = "OPEN".equals(status) || "UNDER_REVIEW".equals(status);
        }
    }

    public static List<Case> list(String auth) throws Exception {
        JSONArray result = new JSONArray(ApiResponse.execute(ROUTES.list(auth, ApiResponse.body())));
        List<Case> rows = new ArrayList<>();
        for (int i=0; i<result.length(); i++) {
            JSONObject row = result.getJSONObject(i);
            if (!"REJECTED".equals(row.getString("status"))) rows.add(new Case(row));
        }
        return rows;
    }

    public static boolean resolve(String auth, Case item, long refund, String note) throws Exception {
        JSONObject result = ApiResponse.object(ROUTES.rule(auth, ApiResponse.body(
                "p_dispute_id",item.id,"p_refund_amount",refund,
                "p_deduction_amount",item.deposit-refund,"p_resolution_note",note)));
        return item.id.equals(result.getString("id")) && "RESOLVED".equals(result.getString("status"));
    }

    public static Bitmap image(String auth,String path) throws IOException {
        if (!path.matches("[a-f0-9-]{36}/[a-f0-9-]{36}/[A-Za-z0-9_-]{1,100}[.](jpg|jpeg|png|webp)"))
            throw new IOException();
        byte[] bytes = ChatApi.downloadEvidence(auth,path);
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes,0,bytes.length,opts);
        if (opts.outWidth < 1 || opts.outHeight < 1) throw new IOException();
        opts.inSampleSize = 1;
        while (Math.max(opts.outWidth,opts.outHeight)/opts.inSampleSize > 1600) opts.inSampleSize *= 2;
        opts.inJustDecodeBounds = false;
        return BitmapFactory.decodeByteArray(bytes,0,bytes.length,opts);
    }
}
