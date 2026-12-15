package net.vector57.android.mrpc;

import android.content.Context;
import android.os.Handler;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import net.vector57.mrpc.MRPC;
import net.vector57.mrpc.Result;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.Dispatcher;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * HTTP proxy MRPC transport backed by OkHttp with high per-host concurrency, HTTP/2 multiplexing,
 * hard per-call timeouts, and real socket cancellation for stale state queries.
 */
public class HttpMRPC {
    public static final String TAG_STATE_QUERY = "mrpc_state_query";
    private static final MediaType JSON_MEDIA_TYPE = MediaType.get("application/json; charset=utf-8");

    private static OkHttpClient sharedClient;
    private static OkHttpClient queryClient;

    private final Handler mainHandler;

    private static synchronized void ensureClients() {
        if (sharedClient == null) {
            Dispatcher dispatcher = new Dispatcher();
            dispatcher.setMaxRequests(64);
            dispatcher.setMaxRequestsPerHost(32);

            sharedClient = new OkHttpClient.Builder()
                    .dispatcher(dispatcher)
                    .connectTimeout(3, TimeUnit.SECONDS)
                    .readTimeout(4, TimeUnit.SECONDS)
                    .writeTimeout(3, TimeUnit.SECONDS)
                    .callTimeout(4, TimeUnit.SECONDS)
                    .build();

            queryClient = sharedClient.newBuilder()
                    .callTimeout(2200, TimeUnit.MILLISECONDS)
                    .build();
        }
    }

    public HttpMRPC(Context ctx) {
        ensureClients();
        mainHandler = new Handler(ctx.getApplicationContext().getMainLooper());
    }

    public void cancelStateQueries() {
        ensureClients();
        final Dispatcher dispatcher = sharedClient.dispatcher();
        dispatcher.executorService().execute(() -> {
            for (Call call : dispatcher.queuedCalls()) {
                if (TAG_STATE_QUERY.equals(call.request().tag())) {
                    call.cancel();
                }
            }
            for (Call call : dispatcher.runningCalls()) {
                if (TAG_STATE_QUERY.equals(call.request().tag())) {
                    call.cancel();
                }
            }
        });
    }

    public void rpc(String url, final String path, final Object value, final Result.Callback callback) {
        final boolean isQuery = (value == null);

        JsonObject args = new JsonObject();
        args.add("path", MRPC.gson().toJsonTree(path));
        args.add("value", MRPC.gson().toJsonTree(value));
        String jsonBody = MRPC.gson().toJson(args);

        Request.Builder builder = new Request.Builder()
                .url(url)
                .post(RequestBody.create(jsonBody, JSON_MEDIA_TYPE));
        if (isQuery) {
            builder.tag(TAG_STATE_QUERY);
        }

        OkHttpClient client = isQuery ? queryClient : sharedClient;
        client.newCall(builder.build()).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                if (callback == null || call.isCanceled()) {
                    return;
                }
                final String msg = e.getMessage() != null ? e.getMessage() : "HTTP proxy request failed";
                mainHandler.post(() -> callback.onFailure(new JsonPrimitive(msg)));
            }

            @Override
            public void onResponse(Call call, Response response) {
                try (Response res = response) {
                    if (callback == null) {
                        return;
                    }
                    ResponseBody body = res.body();
                    String bodyStr = body != null ? body.string() : "";
                    if (!res.isSuccessful()) {
                        final String err = "HTTP " + res.code() + (bodyStr.isEmpty() ? "" : ": " + bodyStr);
                        mainHandler.post(() -> callback.onFailure(new JsonPrimitive(err)));
                        return;
                    }
                    final JsonElement parsed = MRPC.gson().fromJson(bodyStr, JsonElement.class);
                    mainHandler.post(() -> callback.onSuccess(parsed));
                } catch (Exception e) {
                    if (callback != null && !call.isCanceled()) {
                        final String msg = e.getMessage() != null ? e.getMessage() : "Invalid HTTP proxy response";
                        mainHandler.post(() -> callback.onFailure(new JsonPrimitive(msg)));
                    }
                }
            }
        });
    }
}
