package com.example.shareboxapp.data.supabase.api;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

import okhttp3.MediaType;
import okhttp3.RequestBody;
import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.Response;

final class ApiResponse {
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");

    private ApiResponse() {}

    static RequestBody body(Object... elements) throws JSONException {
        JSONObject json = new JSONObject();
        for (int index = 0; index < elements.length; index += 2) {
            json.put((String) elements[index], elements[index + 1]);
        }
        return body(json);
    }

    static RequestBody body(JSONObject json) {
        return RequestBody.create(JSON, json.toString());
    }

    static JSONObject object(Call<ResponseBody> call) throws IOException, JSONException {
        return new JSONObject(execute(call));
    }

    static String execute(Call<ResponseBody> call) throws IOException {
        return execute(call, Collections.emptyList());
    }

    static String execute(Call<ResponseBody> call, List<String> recognizedMessages) throws IOException {
        Response<ResponseBody> result = call.execute();
        if (result.isSuccessful()) {
            try (ResponseBody data = result.body()) {
                return data == null ? "" : data.string();
            }
        }
        String code = "request_failed";
        try (ResponseBody data = result.errorBody()) {
            if (data != null && data.contentLength() != 0) {
                JSONObject error = new JSONObject(data.string());
                code = error.optString("error_code", error.optString("code", code));
                String message = error.optString("message");
                if (code.matches("PT[45][0-9]{2}") && recognizedMessages.contains(message)) {
                    code = message;
                }
            }
        } catch (JSONException ignored) {
            // Non-JSON errors are mapped using the HTTP status.
        }
        int retryAfterSeconds = 0;
        String retryAfter = result.headers().get("Retry-After");
        if (retryAfter != null) {
            try {
                retryAfterSeconds = Math.max(0, Integer.parseInt(retryAfter));
            } catch (NumberFormatException ignored) {
                // A missing or unsupported delay uses the app's default wait.
            }
        }
        throw new ApiFailure(result.code(), code, retryAfterSeconds);
    }
}
