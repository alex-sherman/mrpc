package io.asherman.enlight.wear.data

import android.content.Context
import android.net.Uri
import android.util.Log
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Node
import com.google.android.gms.wearable.Wearable
import com.google.gson.JsonElement
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import java.nio.charset.StandardCharsets

sealed interface RefreshOutcome {
    data class Sent(val phoneName: String?) : RefreshOutcome
    data object PhoneDisconnected : RefreshOutcome
    data class Failure(val message: String) : RefreshOutcome
}

sealed interface RpcOutcome {
    data class Success(val path: String, val state: JsonElement?, val version: Long = 0L) : RpcOutcome
    data object PhoneDisconnected : RpcOutcome
    data class Failure(val message: String, val timeout: Boolean = false) : RpcOutcome
}

data class DataLayerSnapshot(
    val controls: List<ControlItem>?,
    val states: Map<String, JsonElement>?,
    val stateVersion: Long = 0L
)

/**
 * Wear Data Layer repository observing `/enlight/controls` and `/enlight/states` from the phone's
 * shared ControlStateStore, sending fire-and-forget `/enlight/refresh` pings, and dispatching
 * user actions over `/enlight/rpc`.
 */
class WearControlRepository(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val dataClient = Wearable.getDataClient(appContext)
    private val messageClient = Wearable.getMessageClient(appContext)
    private val nodeClient = Wearable.getNodeClient(appContext)
    private val capabilityClient = Wearable.getCapabilityClient(appContext)

    private var dataListener: DataClient.OnDataChangedListener? = null
    @Volatile
    private var cachedPhoneNode: Node? = null

    fun loadCachedControls(): List<ControlItem> =
        WearJson.parseControls(prefs.getString(KEY_CACHED_CONTROLS, null))

    fun saveCachedControlsJson(json: String) {
        prefs.edit().putString(KEY_CACHED_CONTROLS, json).apply()
    }

    fun startListening(
        onControlsUpdated: (List<ControlItem>) -> Unit,
        onStatesUpdated: (Map<String, JsonElement>, Long) -> Unit
    ) {
        if (dataListener != null) return
        val listener = DataClient.OnDataChangedListener { dataEvents ->
            var latestControlsJson: String? = null
            var latestStatesJson: String? = null
            var latestStatesVersion = 0L
            for (event in dataEvents) {
                if (event.type != DataEvent.TYPE_CHANGED) continue
                when (event.dataItem.uri.path) {
                    WearConstants.PATH_CONTROLS -> {
                        val json = DataMapItem.fromDataItem(event.dataItem)
                            .dataMap
                            .getString(WearConstants.KEY_CONTROLS_JSON)
                        if (json != null) {
                            latestControlsJson = json
                        }
                    }
                    WearConstants.PATH_STATES -> {
                        val dataMap = DataMapItem.fromDataItem(event.dataItem).dataMap
                        val json = dataMap.getString(WearConstants.KEY_STATES_JSON)
                        val version = dataMap.getLong(WearConstants.KEY_STATE_VERSION, 0L)
                        if (json != null && version >= latestStatesVersion) {
                            latestStatesJson = json
                            latestStatesVersion = version
                        }
                    }
                }
            }
            if (latestControlsJson != null) {
                saveCachedControlsJson(latestControlsJson)
                onControlsUpdated(WearJson.parseControls(latestControlsJson))
            }
            if (latestStatesJson != null) {
                onStatesUpdated(WearJson.parseStates(latestStatesJson), latestStatesVersion)
            }
        }
        dataListener = listener
        dataClient.addListener(listener)
    }

    fun stopListening() {
        dataListener?.let {
            dataClient.removeListener(it)
            dataListener = null
        }
    }

    suspend fun readSnapshotFromDataLayer(): DataLayerSnapshot {
        return try {
            val buffer = dataClient.getDataItems(Uri.parse("wear://*/enlight"), DataClient.FILTER_PREFIX).await()
            try {
                var controlsJson: String? = null
                var statesJson: String? = null
                var statesVersion = 0L
                for (item in buffer) {
                    when (item.uri.path) {
                        WearConstants.PATH_CONTROLS -> {
                            controlsJson = DataMapItem.fromDataItem(item)
                                .dataMap
                                .getString(WearConstants.KEY_CONTROLS_JSON)
                        }
                        WearConstants.PATH_STATES -> {
                            val dataMap = DataMapItem.fromDataItem(item).dataMap
                            val json = dataMap.getString(WearConstants.KEY_STATES_JSON)
                            val version = dataMap.getLong(WearConstants.KEY_STATE_VERSION, 0L)
                            if (json != null && version >= statesVersion) {
                                statesJson = json
                                statesVersion = version
                            }
                        }
                    }
                }
                val controls = controlsJson?.let {
                    saveCachedControlsJson(it)
                    WearJson.parseControls(it)
                }
                val states = statesJson?.let { WearJson.parseStates(it) }
                DataLayerSnapshot(controls = controls, states = states, stateVersion = statesVersion)
            } finally {
                buffer.release()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Unable to read DataItems", e)
            DataLayerSnapshot(controls = null, states = null)
        }
    }

    suspend fun resolvePhoneNode(forceRefresh: Boolean = false): Node? {
        if (!forceRefresh) {
            cachedPhoneNode?.let { return it }
        }
        try {
            val capInfo = capabilityClient
                .getCapability(WearConstants.CAPABILITY_PHONE, CapabilityClient.FILTER_REACHABLE)
                .await()
            val capable = capInfo.nodes.sortedByDescending { it.isNearby }.firstOrNull()
            if (capable != null) {
                cachedPhoneNode = capable
                return capable
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "Capability lookup fallback to connectedNodes", e)
        }

        return try {
            val nodes = nodeClient.connectedNodes.await()
            nodes.sortedByDescending { it.isNearby }.firstOrNull().also { cachedPhoneNode = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to query connected nodes", e)
            cachedPhoneNode = null
            null
        }
    }

    /**
     * Triggers a non-blocking refresh on the phone's shared ControlStateStore. Updated controls
     * and live states stream back automatically through DataClient (/enlight/controls, /enlight/states).
     */
    suspend fun requestRefresh(): RefreshOutcome {
        val node = resolvePhoneNode(forceRefresh = true) ?: return RefreshOutcome.PhoneDisconnected
        return try {
            withTimeout(REQUEST_TIMEOUT_MS) {
                messageClient.sendMessage(node.id, WearConstants.PATH_REFRESH, ByteArray(0)).await()
            }
            RefreshOutcome.Sent(node.displayName)
        } catch (e: TimeoutCancellationException) {
            RefreshOutcome.Failure("Phone unreachable")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            cachedPhoneNode = null
            Log.w(TAG, "Refresh ping failed", e)
            RefreshOutcome.Failure(e.message ?: "Phone unreachable")
        }
    }

    suspend fun sendRpc(
        path: String,
        value: JsonElement?,
        resend: Boolean = true
    ): RpcOutcome {
        val hadCached = cachedPhoneNode != null
        val node = resolvePhoneNode() ?: return RpcOutcome.PhoneDisconnected
        val reqBytes = WearJson.gson.toJson(RpcRequest(path = path, value = value, resend = resend))
            .toByteArray(StandardCharsets.UTF_8)
        return try {
            sendRpcToNode(node.id, path, reqBytes)
        } catch (e: TimeoutCancellationException) {
            RpcOutcome.Failure("Request timed out", timeout = true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            cachedPhoneNode = null
            if (hadCached) {
                val refreshed = resolvePhoneNode(forceRefresh = true) ?: return RpcOutcome.PhoneDisconnected
                return try {
                    sendRpcToNode(refreshed.id, path, reqBytes)
                } catch (retryEx: TimeoutCancellationException) {
                    RpcOutcome.Failure("Request timed out", timeout = true)
                } catch (retryEx: CancellationException) {
                    throw retryEx
                } catch (retryEx: Exception) {
                    cachedPhoneNode = null
                    Log.w(TAG, "RPC $path retry failed", retryEx)
                    RpcOutcome.Failure(retryEx.message ?: "Bluetooth RPC failed")
                }
            }
            Log.w(TAG, "RPC $path failed", e)
            RpcOutcome.Failure(e.message ?: "Bluetooth RPC failed")
        }
    }

    private suspend fun sendRpcToNode(nodeId: String, path: String, reqBytes: ByteArray): RpcOutcome {
        val respBytes = withTimeout(REQUEST_TIMEOUT_MS) {
            messageClient.sendRequest(nodeId, WearConstants.PATH_RPC, reqBytes).await()
        }
        val respStr = String(respBytes, StandardCharsets.UTF_8)
        val resp = WearJson.gson.fromJson(respStr, RpcResponse::class.java)
        return if (resp != null && resp.ok) {
            RpcOutcome.Success(resp.path ?: path, resp.state, resp.version)
        } else {
            val msg = WearJson.formatError(resp?.error)
                ?: if (resp?.timeout == true) "Device did not respond" else "RPC failed"
            RpcOutcome.Failure(msg, timeout = resp?.timeout == true)
        }
    }

    companion object {
        private const val TAG = "WearControlRepo"
        private const val PREFS_NAME = "enlight_wear_prefs"
        private const val KEY_CACHED_CONTROLS = "cached_controls_json"
        private const val REQUEST_TIMEOUT_MS = 5000L
    }
}
