package net.vector57.android.mrpc;

import android.content.Context;
import android.os.Handler;
import android.util.Log;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import net.vector57.mrpc.MRPC;
import net.vector57.mrpc.Result;

import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

/**
 * WebSocket proxy MRPC transport backed by OkHttp. Streams every underlying LAN UDP response
 * frame individually as it arrives, matching local UDP MRPC semantics.
 */
public class HttpMRPC {
    private static final long QUERY_WINDOW_MS = 2200L;
    private static final long WRITE_WINDOW_MS = 4000L;

    private static OkHttpClient sharedClient;

    private final Handler mainHandler;
    private final String wsUrl;
    private final String bearerToken;
    private final AtomicInteger nextId = new AtomicInteger(0);
    private final ConcurrentHashMap<Integer, PendingCall> pending = new ConcurrentHashMap<>();
    private final Object socketLock = new Object();

    private WebSocket webSocket;
    private volatile boolean socketOpen = false;
    private volatile boolean closed = false;

    private static final class PendingCall {
        final int id;
        final boolean isQuery;
        final long windowMs;
        final Result.Callback callback;
        final Runnable timeoutRunnable;
        volatile boolean timeoutScheduled = false;
        volatile boolean gotResponse = false;

        PendingCall(int id, boolean isQuery, long windowMs, Result.Callback callback, Runnable timeoutRunnable) {
            this.id = id;
            this.isQuery = isQuery;
            this.windowMs = windowMs;
            this.callback = callback;
            this.timeoutRunnable = timeoutRunnable;
        }
    }

    private static synchronized OkHttpClient getClient() {
        if (sharedClient == null) {
            sharedClient = new OkHttpClient.Builder()
                    .connectTimeout(5, TimeUnit.SECONDS)
                    .readTimeout(0, TimeUnit.MILLISECONDS)
                    .writeTimeout(5, TimeUnit.SECONDS)
                    .pingInterval(20, TimeUnit.SECONDS)
                    .build();
        }
        return sharedClient;
    }

    public HttpMRPC(Context ctx, String wsUrl) {
        this(ctx, wsUrl, null);
    }

    public HttpMRPC(Context ctx, String wsUrl, String bearerToken) {
        this.wsUrl = wsUrl;
        this.bearerToken = bearerToken;
        this.mainHandler = new Handler(ctx.getApplicationContext().getMainLooper());
        ensureConnected();
    }

    private WebSocket ensureConnected() {
        synchronized (socketLock) {
            if (closed) {
                return null;
            }
            if (webSocket != null) {
                return webSocket;
            }
            Request.Builder reqBuilder = new Request.Builder().url(wsUrl);
            if (bearerToken != null && !bearerToken.isEmpty()) {
                reqBuilder.header("Authorization", "Bearer " + bearerToken);
            }
            Request request = reqBuilder.build();
            webSocket = getClient().newWebSocket(request, new WebSocketListener() {
                @Override
                public void onOpen(WebSocket ws, Response response) {
                    synchronized (socketLock) {
                        if (webSocket == ws) {
                            socketOpen = true;
                        }
                    }
                    startPendingTimeouts();
                }

                @Override
                public void onMessage(WebSocket ws, String text) {
                    handleMessage(text);
                }

                @Override
                public void onClosing(WebSocket ws, int code, String reason) {
                    ws.close(1000, null);
                    clearSocket(ws);
                }

                @Override
                public void onClosed(WebSocket ws, int code, String reason) {
                    clearSocket(ws);
                }

                @Override
                public void onFailure(WebSocket ws, Throwable t, Response response) {
                    clearSocket(ws);
                    final String msg = (t != null && t.getMessage() != null)
                            ? t.getMessage()
                            : "Proxy WebSocket connection failed";
                    Log.w("HttpMRPC", "WebSocket failure: " + msg, t);
                    failPendingUnanswered(msg);
                }
            });
            return webSocket;
        }
    }

    private void clearSocket(WebSocket ws) {
        synchronized (socketLock) {
            if (webSocket == ws) {
                webSocket = null;
                socketOpen = false;
            }
        }
    }

    private void startPendingTimeouts() {
        for (PendingCall call : pending.values()) {
            scheduleTimeoutIfNeeded(call);
        }
    }

    private void scheduleTimeoutIfNeeded(PendingCall call) {
        synchronized (call) {
            if (!call.timeoutScheduled) {
                call.timeoutScheduled = true;
                mainHandler.postDelayed(call.timeoutRunnable, call.windowMs);
            }
        }
    }

    private void handleMessage(String text) {
        JsonObject obj;
        try {
            JsonElement parsed = MRPC.gson().fromJson(text, JsonElement.class);
            if (parsed == null || !parsed.isJsonObject()) {
                return;
            }
            obj = parsed.getAsJsonObject();
        } catch (Exception e) {
            return;
        }

        if (!obj.has("id") || obj.get("id").isJsonNull()) {
            return;
        }
        int id = obj.get("id").getAsInt();
        final PendingCall call = pending.get(id);
        if (call == null || call.callback == null) {
            return;
        }

        call.gotResponse = true;
        final boolean hasError = obj.has("error") && !obj.get("error").isJsonNull();
        final JsonElement payload = hasError ? obj.get("error") : obj.get("result");
        mainHandler.post(() -> {
            if (hasError) {
                call.callback.onFailure(payload);
            } else {
                call.callback.onSuccess(payload);
            }
        });
    }

    private void failPendingUnanswered(final String msg) {
        Iterator<Map.Entry<Integer, PendingCall>> it = pending.entrySet().iterator();
        while (it.hasNext()) {
            PendingCall call = it.next().getValue();
            it.remove();
            mainHandler.removeCallbacks(call.timeoutRunnable);
            if (!call.gotResponse && call.callback != null) {
                mainHandler.post(() -> call.callback.onFailure(new JsonPrimitive(msg)));
            }
        }
    }

    public void cancelStateQueries() {
        Iterator<Map.Entry<Integer, PendingCall>> it = pending.entrySet().iterator();
        while (it.hasNext()) {
            PendingCall call = it.next().getValue();
            if (call.isQuery) {
                it.remove();
                mainHandler.removeCallbacks(call.timeoutRunnable);
            }
        }
    }

    public void rpc(final String path, final Object value, final Result.Callback callback) {
        if (closed) {
            return;
        }
        final boolean isQuery = (value == null);
        final int id = nextId.incrementAndGet();

        JsonObject args = new JsonObject();
        args.addProperty("id", id);
        args.add("path", MRPC.gson().toJsonTree(path));
        args.add("value", MRPC.gson().toJsonTree(value));
        final String jsonBody = MRPC.gson().toJson(args);

        PendingCall call = null;
        if (callback != null) {
            final Runnable timeout = () -> {
                PendingCall removed = pending.remove(id);
                if (removed != null && !removed.gotResponse) {
                    removed.callback.onFailure(new JsonPrimitive("Proxy request timed out"));
                }
            };
            long windowMs = isQuery ? QUERY_WINDOW_MS : WRITE_WINDOW_MS;
            call = new PendingCall(id, isQuery, windowMs, callback, timeout);
            pending.put(id, call);
        }

        WebSocket ws = ensureConnected();
        if (call != null && socketOpen) {
            scheduleTimeoutIfNeeded(call);
        }
        boolean sent = (ws != null && ws.send(jsonBody));
        if (!sent && !closed) {
            clearSocket(ws);
            WebSocket retryWs = ensureConnected();
            sent = (retryWs != null && retryWs.send(jsonBody));
        }
        if (!sent && callback != null) {
            PendingCall removed = pending.remove(id);
            if (removed != null) {
                mainHandler.removeCallbacks(removed.timeoutRunnable);
                mainHandler.post(() -> removed.callback.onFailure(new JsonPrimitive("Failed to send over proxy WebSocket")));
            }
        }
    }

    public void close() {
        closed = true;
        synchronized (socketLock) {
            if (webSocket != null) {
                webSocket.close(1000, "closed");
                webSocket = null;
            }
        }
        for (PendingCall call : pending.values()) {
            mainHandler.removeCallbacks(call.timeoutRunnable);
        }
        pending.clear();
    }
}
