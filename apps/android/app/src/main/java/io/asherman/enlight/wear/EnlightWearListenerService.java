package io.asherman.enlight.wear;

import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;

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

import io.asherman.enlight.EnlightApp;
import io.asherman.enlight.MainActivity;
import io.asherman.enlight.control.ControlStateStore;

/**
 * Receives refresh pings and RPC commands from the paired Wear OS companion over Bluetooth,
 * delegating all MRPC execution and state tracking to the shared {@link ControlStateStore}.
 */
public class EnlightWearListenerService extends WearableListenerService {
    private static final String TAG = "EnlightWearListener";
    private static final long RPC_TIMEOUT_MS = 1150L;
    private static final long PROXY_RPC_TIMEOUT_MS = 4000L;
    private static final long QUERY_SETTLE_MS = 160L;
    private static final long IDLE_RELEASE_MS = 4000L;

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

    @Override
    public Task<byte[]> onRequest(String nodeId, String path, byte[] request) {
        if (WearConstants.PATH_RPC.equals(path)) {
            return handleRpcRequest(decodeUtf8(request));
        }
        return super.onRequest(nodeId, path, request);
    }

    @Override
    public void onMessageReceived(MessageEvent messageEvent) {
        String path = messageEvent.getPath();
        if (WearConstants.PATH_REFRESH.equals(path)) {
            handleRefreshPing();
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
                activeRequests++;
                return acquired;
            }
            AndroidMRPC current = MRPCActivity.refreshTransport(getApplicationContext());
            if (current == null) {
                holdingMrpcLease = false;
                MRPCActivity.release(getApplicationContext());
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

    private void handleRefreshPing() {
        WearSyncManager.syncControls(this, true);
        ControlStateStore.pushSnapshotNow(this);

        AndroidMRPC mrpc = retainMrpc();
        if (mrpc == null) {
            return;
        }
        ControlStateStore.refreshAll(this, mrpc, true);
        releaseMrpc();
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

        if (!isQuery && mrpc.isHttpProxy()) {
            // Abort lingering background state queries so user taps never contend with dead devices.
            mrpc.cancelStateQueries();
        }

        if (!isQuery && !resend) {
            mrpc.RPC(rpcPath, rpcValue, null, false);
            long version = ControlStateStore.recordWrite(getApplicationContext(), rpcPath, req.value);
            MainActivity.notifyDataSetChanged();
            releaseMrpc();
            return Tasks.forResult(okResponseBytes(rpcPath, req.value, version));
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
                tcs.trySetResult(bytes);
                releaseMrpc();
            }
        }
        final Completer completer = new Completer();

        timeoutHolder[0] = () -> {
            byte[] bytes;
            synchronized (stateLock) {
                if (finished[0]) return;
                if (gotSuccess[0]) {
                    bytes = okResponseBytes(rpcPath, aggregatedState[0], ControlStateStore.getVersion());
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
                bytes = okResponseBytes(rpcPath, aggregatedState[0], ControlStateStore.getVersion());
            }
            completer.finish(bytes);
        };

        long timeoutMs = mrpc.isHttpProxy() ? PROXY_RPC_TIMEOUT_MS : RPC_TIMEOUT_MS;
        mainHandler.postDelayed(timeoutHolder[0], timeoutMs);

        mrpc.RPC(rpcPath, rpcValue, new Result.Callback() {
            @Override
            public void onSuccess(JsonElement value) {
                if (!isQuery) {
                    long version = ControlStateStore.recordWrite(getApplicationContext(), rpcPath, req.value);
                    MainActivity.notifyDataSetChanged();
                    completer.finish(okResponseBytes(rpcPath, req.value, version));
                    return;
                }
                synchronized (stateLock) {
                    if (finished[0]) return;
                    boolean mergeOr = gotSuccess[0];
                    gotSuccess[0] = true;
                    aggregatedState[0] = ControlStateStore.recordQueryResult(
                            getApplicationContext(), rpcPath, value, mergeOr);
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

    private static byte[] okResponseBytes(String path, JsonElement state, long version) {
        JsonObject obj = new JsonObject();
        obj.addProperty("ok", true);
        if (path != null) obj.addProperty("path", path);
        obj.add("state", state == null ? JsonNull.INSTANCE : state);
        obj.addProperty("version", version);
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

    private static byte[] toJsonBytes(JsonElement element) {
        return EnlightApp.Gson().toJson(element).getBytes(StandardCharsets.UTF_8);
    }

    private static String decodeUtf8(byte[] data) {
        return data == null ? "" : new String(data, StandardCharsets.UTF_8);
    }
}
