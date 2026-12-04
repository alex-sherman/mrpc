package io.asherman.enlight.wear;

import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;

import io.asherman.enlight.EnlightApp;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.TaskCompletionSource;
import com.google.android.gms.tasks.Tasks;
import com.google.android.gms.wearable.MessageEvent;
import com.google.android.gms.wearable.Wearable;
import com.google.android.gms.wearable.WearableListenerService;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import net.vector57.android.mrpc.AndroidMRPC;
import net.vector57.android.mrpc.MRPCActivity;
import net.vector57.mrpc.Result;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Receives RPC requests and sync triggers from the paired Wear OS companion over Bluetooth,
 * executes MRPC UDP calls on the local network, and returns the resulting state.
 */
public class EnlightWearListenerService extends WearableListenerService {
    private static final String TAG = "EnlightWearListener";
    private static final long RPC_TIMEOUT_MS = 1150L;
    private static final long QUERY_SETTLE_MS = 160L;
    private static final long IDLE_RELEASE_MS = 3000L;

    private final Object mrpcLock = new Object();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private int activeRequests = 0;
    private boolean holdingMrpcLease = false;
    private final Runnable releaseRunnable = this::releaseIdleLease;

    private static class RpcRequest {
        String path;
        JsonElement value;
        Boolean resend;
    }

    private static class StatesRequest {
        List<String> paths;
    }

    @Override
    public Task<byte[]> onRequest(String nodeId, String path, byte[] request) {
        if (WearConstants.PATH_RPC.equals(path)) {
            return handleRpcRequest(decodeUtf8(request));
        }
        if (WearConstants.PATH_STATES.equals(path)) {
            return handleStatesRequest(decodeUtf8(request));
        }
        if (WearConstants.PATH_SYNC.equals(path)) {
            return handleSyncRequest();
        }
        return super.onRequest(nodeId, path, request);
    }

    @Override
    public void onMessageReceived(MessageEvent messageEvent) {
        String path = messageEvent.getPath();
        if (WearConstants.PATH_SYNC.equals(path)) {
            WearSyncManager.syncControls(this);
            return;
        }
        if (WearConstants.PATH_RPC.equals(path)) {
            handleRpcRequest(decodeUtf8(messageEvent.getData()))
                    .addOnSuccessListener(replyBytes ->
                            Wearable.getMessageClient(getApplicationContext())
                                    .sendMessage(messageEvent.getSourceNodeId(), WearConstants.PATH_RPC_REPLY, replyBytes));
            return;
        }
        super.onMessageReceived(messageEvent);
    }

    @Override
    public void onDestroy() {
        mainHandler.removeCallbacksAndMessages(null);
        synchronized (mrpcLock) {
            if (holdingMrpcLease) {
                holdingMrpcLease = false;
                activeRequests = 0;
                MRPCActivity.release(getApplicationContext());
            }
        }
        super.onDestroy();
    }

    private AndroidMRPC retainMrpc() {
        synchronized (mrpcLock) {
            mainHandler.removeCallbacks(releaseRunnable);
            if (!holdingMrpcLease) {
                AndroidMRPC acquired = MRPCActivity.acquire(getApplicationContext());
                if (acquired == null) {
                    return null;
                }
                holdingMrpcLease = true;
            }
            AndroidMRPC current = MRPCActivity.mrpc();
            if (current == null) {
                holdingMrpcLease = false;
                return null;
            }
            activeRequests++;
            return current;
        }
    }

    private void releaseMrpc() {
        synchronized (mrpcLock) {
            if (activeRequests > 0) {
                activeRequests--;
            }
            if (activeRequests == 0 && holdingMrpcLease) {
                mainHandler.removeCallbacks(releaseRunnable);
                mainHandler.postDelayed(releaseRunnable, IDLE_RELEASE_MS);
            }
        }
    }

    private void releaseIdleLease() {
        synchronized (mrpcLock) {
            if (activeRequests == 0 && holdingMrpcLease) {
                holdingMrpcLease = false;
                MRPCActivity.release(getApplicationContext());
            }
        }
    }

    private Task<byte[]> handleSyncRequest() {
        String controlsJson = WearSyncManager.syncControls(this);
        JsonObject response = new JsonObject();
        response.addProperty("ok", true);
        response.add("controls", EnlightApp.Gson().fromJson(controlsJson, JsonElement.class));
        return Tasks.forResult(toJsonBytes(response));
    }

    private Task<byte[]> handleRpcRequest(String payloadJson) {
        RpcRequest req;
        try {
            req = EnlightApp.Gson().fromJson(payloadJson, RpcRequest.class);
        } catch (Exception e) {
            Log.w(TAG, "Malformed RPC payload: " + payloadJson, e);
            return Tasks.forResult(errorResponseBytes(null, "Malformed RPC payload"));
        }

        if (req == null || TextUtils.isEmpty(req.path)) {
            return Tasks.forResult(errorResponseBytes(null, "Missing MRPC path"));
        }

        final String rpcPath = req.path;
        final boolean isQuery = req.value == null || req.value.isJsonNull();
        final boolean resend = req.resend == null || req.resend;
        final Object rpcValue = isQuery ? null : req.value;

        AndroidMRPC mrpc = retainMrpc();
        if (mrpc == null) {
            return Tasks.forResult(errorResponseBytes(rpcPath, "Phone not on home Wi-Fi"));
        }

        if (!isQuery && !resend) {
            mrpc.RPC(rpcPath, rpcValue, null, false);
            releaseMrpc();
            return Tasks.forResult(okResponseBytes(rpcPath, req.value));
        }

        final TaskCompletionSource<byte[]> tcs = new TaskCompletionSource<>();
        final Object stateLock = new Object();
        final boolean[] finished = {false};
        final boolean[] gotSuccess = {false};
        final boolean[] settleScheduled = {false};
        final JsonElement[] aggregatedState = {null};
        final JsonElement[] lastError = {null};

        final Runnable[] timeoutHolder = new Runnable[1];
        final Runnable[] settleHolder = new Runnable[1];

        final class Completer {
            void finish(byte[] bytes) {
                synchronized (stateLock) {
                    if (finished[0]) return;
                    finished[0] = true;
                }
                if (timeoutHolder[0] != null) mainHandler.removeCallbacks(timeoutHolder[0]);
                if (settleHolder[0] != null) mainHandler.removeCallbacks(settleHolder[0]);
                releaseMrpc();
                tcs.trySetResult(bytes);
            }
        }
        final Completer completer = new Completer();

        timeoutHolder[0] = () -> {
            byte[] bytes;
            synchronized (stateLock) {
                if (finished[0]) return;
                if (gotSuccess[0]) {
                    bytes = okResponseBytes(rpcPath, aggregatedState[0]);
                } else if (lastError[0] != null) {
                    bytes = errorResponseBytes(rpcPath, lastError[0]);
                } else {
                    bytes = timeoutResponseBytes(rpcPath);
                }
            }
            completer.finish(bytes);
        };

        settleHolder[0] = () -> {
            byte[] bytes;
            synchronized (stateLock) {
                if (finished[0]) return;
                bytes = okResponseBytes(rpcPath, aggregatedState[0]);
            }
            completer.finish(bytes);
        };

        mainHandler.postDelayed(timeoutHolder[0], RPC_TIMEOUT_MS);

        mrpc.RPC(rpcPath, rpcValue, new Result.Callback() {
            @Override
            public void onSuccess(JsonElement value) {
                if (!isQuery) {
                    JsonElement effectiveState = (value != null && !value.isJsonNull()) ? value : req.value;
                    completer.finish(okResponseBytes(rpcPath, effectiveState));
                    return;
                }
                synchronized (stateLock) {
                    if (finished[0]) return;
                    gotSuccess[0] = true;
                    aggregatedState[0] = mergeStateValue(aggregatedState[0], value);
                    if (!settleScheduled[0]) {
                        settleScheduled[0] = true;
                        mainHandler.postDelayed(settleHolder[0], QUERY_SETTLE_MS);
                    }
                }
            }

            @Override
            public void onFailure(JsonElement error) {
                if (!isQuery) {
                    completer.finish(errorResponseBytes(rpcPath, error));
                    return;
                }
                synchronized (stateLock) {
                    lastError[0] = error;
                }
            }
        }, resend);

        return tcs.getTask();
    }

    private Task<byte[]> handleStatesRequest(String payloadJson) {
        StatesRequest req;
        try {
            req = EnlightApp.Gson().fromJson(payloadJson, StatesRequest.class);
        } catch (Exception e) {
            return Tasks.forResult(errorResponseBytes(null, "Malformed states request"));
        }

        Set<String> uniquePaths = new LinkedHashSet<>();
        if (req != null && req.paths != null) {
            for (String p : req.paths) {
                if (!TextUtils.isEmpty(p)) {
                    uniquePaths.add(p);
                }
            }
        }
        if (uniquePaths.isEmpty()) {
            return Tasks.forResult(statesResponseBytes(new LinkedHashMap<>()));
        }

        AndroidMRPC mrpc = retainMrpc();
        if (mrpc == null) {
            return Tasks.forResult(errorResponseBytes(null, "Phone not on home Wi-Fi"));
        }

        final TaskCompletionSource<byte[]> tcs = new TaskCompletionSource<>();
        final Object stateLock = new Object();
        final boolean[] finished = {false};
        final boolean[] settleScheduled = {false};
        final Map<String, JsonElement> states = new LinkedHashMap<>();
        final Set<String> responded = new HashSet<>();
        final Runnable[] timeoutHolder = new Runnable[1];
        final Runnable[] settleHolder = new Runnable[1];

        Runnable finishBatch = () -> {
            byte[] bytes;
            synchronized (stateLock) {
                if (finished[0]) return;
                finished[0] = true;
                bytes = statesResponseBytes(states);
            }
            if (timeoutHolder[0] != null) mainHandler.removeCallbacks(timeoutHolder[0]);
            if (settleHolder[0] != null) mainHandler.removeCallbacks(settleHolder[0]);
            releaseMrpc();
            tcs.trySetResult(bytes);
        };

        timeoutHolder[0] = finishBatch;
        settleHolder[0] = finishBatch;
        mainHandler.postDelayed(timeoutHolder[0], RPC_TIMEOUT_MS);

        for (final String queryPath : uniquePaths) {
            mrpc.RPC(queryPath, null, new Result.Callback() {
                @Override
                public void onSuccess(JsonElement value) {
                    synchronized (stateLock) {
                        if (finished[0]) return;
                        states.put(queryPath, mergeStateValue(states.get(queryPath), value));
                        responded.add(queryPath);
                        if (responded.size() == uniquePaths.size() && !settleScheduled[0]) {
                            settleScheduled[0] = true;
                            mainHandler.postDelayed(settleHolder[0], QUERY_SETTLE_MS);
                        }
                    }
                }
            }, true);
        }

        return tcs.getTask();
    }

    /**
     * Combines multiple MRPC node responses for the same path. Matching phone-app toggle
     * semantics, boolean group paths resolve to true if any responding node is active.
     */
    private static JsonElement mergeStateValue(JsonElement existing, JsonElement incoming) {
        if (incoming == null || incoming.isJsonNull()) {
            return existing;
        }
        if (existing != null
                && existing.isJsonPrimitive() && existing.getAsJsonPrimitive().isBoolean()
                && incoming.isJsonPrimitive() && incoming.getAsJsonPrimitive().isBoolean()) {
            return new JsonPrimitive(existing.getAsBoolean() || incoming.getAsBoolean());
        }
        return incoming;
    }

    private static byte[] okResponseBytes(String path, JsonElement state) {
        JsonObject obj = new JsonObject();
        obj.addProperty("ok", true);
        if (path != null) obj.addProperty("path", path);
        obj.add("state", state == null ? JsonNull.INSTANCE : state);
        return toJsonBytes(obj);
    }

    private static byte[] timeoutResponseBytes(String path) {
        JsonObject obj = new JsonObject();
        obj.addProperty("ok", false);
        if (path != null) obj.addProperty("path", path);
        obj.addProperty("timeout", true);
        obj.addProperty("error", "No response from device");
        return toJsonBytes(obj);
    }

    private static byte[] errorResponseBytes(String path, String errorMessage) {
        return errorResponseBytes(path, new JsonPrimitive(errorMessage));
    }

    private static byte[] errorResponseBytes(String path, JsonElement error) {
        JsonObject obj = new JsonObject();
        obj.addProperty("ok", false);
        if (path != null) obj.addProperty("path", path);
        obj.add("error", error == null ? new JsonPrimitive("Unknown error") : error);
        return toJsonBytes(obj);
    }

    private static byte[] statesResponseBytes(Map<String, JsonElement> states) {
        JsonObject obj = new JsonObject();
        obj.addProperty("ok", true);
        JsonObject statesObj = new JsonObject();
        for (Map.Entry<String, JsonElement> entry : states.entrySet()) {
            statesObj.add(entry.getKey(), entry.getValue() == null ? JsonNull.INSTANCE : entry.getValue());
        }
        obj.add("states", statesObj);
        return toJsonBytes(obj);
    }

    private static byte[] toJsonBytes(JsonElement element) {
        return EnlightApp.Gson().toJson(element).getBytes(StandardCharsets.UTF_8);
    }

    private static String decodeUtf8(byte[] data) {
        return data == null ? "" : new String(data, StandardCharsets.UTF_8);
    }
}
