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
import kotlinx.coroutines.tasks.await
import java.nio.charset.StandardCharsets

sealed interface SyncOutcome {
    data class Success(
        val controls: List<ControlItem>,
        val phoneName: String?
    ) : SyncOutcome

    data object PhoneDisconnected : SyncOutcome
    data class Failure(val message: String) : SyncOutcome
}

sealed interface RpcOutcome {
    data class Success(val path: String, val state: JsonElement?) : RpcOutcome
    data object PhoneDisconnected : RpcOutcome
    data class Failure(val message: String, val timeout: Boolean = false) : RpcOutcome
}

sealed interface StatesOutcome {
    data class Success(val states: Map<String, JsonElement>) : StatesOutcome
    data object PhoneDisconnected : StatesOutcome
    data class Failure(val message: String) : StatesOutcome
}

/**
 * Wear Data Layer repository handling `/enlight/controls` DataClient sync and Bluetooth
 * MessageClient RPC calls (`/enlight/rpc`, `/enlight/states`, `/enlight/sync`) to `:app`.
 */
class WearControlRepository(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val dataClient = Wearable.getDataClient(appContext)
    private val messageClient = Wearable.getMessageClient(appContext)
    private val nodeClient = Wearable.getNodeClient(appContext)
    private val capabilityClient = Wearable.getCapabilityClient(appContext)

    private var dataListener: DataClient.OnDataChangedListener? = null

    fun loadCachedControls(): List<ControlItem> =
        WearJson.parseControls(prefs.getString(KEY_CACHED_CONTROLS, null))

    fun saveCachedControlsJson(json: String) {
        prefs.edit().putString(KEY_CACHED_CONTROLS, json).apply()
    }

    fun startListening(onControlsUpdated: (List<ControlItem>) -> Unit) {
        if (dataListener != null) return
        val listener = DataClient.OnDataChangedListener { dataEvents ->
            var latestJson: String? = null
            for (event in dataEvents) {
                if (event.type == DataEvent.TYPE_CHANGED &&
                    event.dataItem.uri.path == WearConstants.PATH_CONTROLS
                ) {
                    val json = DataMapItem.fromDataItem(event.dataItem)
                        .dataMap
                        .getString(WearConstants.KEY_CONTROLS_JSON)
                    if (json != null) {
                        latestJson = json
                    }
                }
            }
            if (latestJson != null) {
                saveCachedControlsJson(latestJson)
                onControlsUpdated(WearJson.parseControls(latestJson))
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

    suspend fun readControlsFromDataLayer(): List<ControlItem>? {
        return try {
            val buffer = dataClient.getDataItems(Uri.parse("wear://*${WearConstants.PATH_CONTROLS}")).await()
            try {
                var json: String? = null
                for (item in buffer) {
                    if (item.uri.path == WearConstants.PATH_CONTROLS) {
                        json = DataMapItem.fromDataItem(item)
                            .dataMap
                            .getString(WearConstants.KEY_CONTROLS_JSON)
                    }
                }
                if (json != null) {
                    saveCachedControlsJson(json)
                    WearJson.parseControls(json)
                } else {
                    null
                }
            } finally {
                buffer.release()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Unable to read DataItems", e)
            null
        }
    }

    suspend fun resolvePhoneNode(): Node? {
        try {
            val capInfo = capabilityClient
                .getCapability(WearConstants.CAPABILITY_PHONE, CapabilityClient.FILTER_REACHABLE)
                .await()
            val capable = capInfo.nodes.sortedByDescending { it.isNearby }.firstOrNull()
            if (capable != null) return capable
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "Capability lookup fallback to connectedNodes", e)
        }

        return try {
            val nodes = nodeClient.connectedNodes.await()
            nodes.sortedByDescending { it.isNearby }.firstOrNull()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to query connected nodes", e)
            null
        }
    }

    suspend fun requestSync(): SyncOutcome {
        val node = resolvePhoneNode() ?: return SyncOutcome.PhoneDisconnected
        return try {
            val bytes = messageClient.sendRequest(node.id, WearConstants.PATH_SYNC, ByteArray(0)).await()
            val payload = String(bytes, StandardCharsets.UTF_8)
            val resp = WearJson.gson.fromJson(payload, SyncResponse::class.java)
            if (resp != null && resp.ok) {
                val valid = WearJson.filterValidControls(resp.controls)
                saveCachedControlsJson(WearJson.gson.toJson(valid))
                SyncOutcome.Success(valid, node.displayName)
            } else {
                SyncOutcome.Failure("Sync rejected by phone")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Sync request failed", e)
            SyncOutcome.Failure(e.message ?: "Phone unreachable")
        }
    }

    suspend fun sendRpc(
        path: String,
        value: JsonElement?,
        resend: Boolean = true
    ): RpcOutcome {
        val node = resolvePhoneNode() ?: return RpcOutcome.PhoneDisconnected
        return try {
            val reqBytes = WearJson.gson.toJson(RpcRequest(path = path, value = value, resend = resend))
                .toByteArray(StandardCharsets.UTF_8)
            val respBytes = messageClient.sendRequest(node.id, WearConstants.PATH_RPC, reqBytes).await()
            val respStr = String(respBytes, StandardCharsets.UTF_8)
            val resp = WearJson.gson.fromJson(respStr, RpcResponse::class.java)
            if (resp != null && resp.ok) {
                RpcOutcome.Success(resp.path ?: path, resp.state)
            } else {
                val msg = WearJson.formatError(resp?.error)
                    ?: if (resp?.timeout == true) "Device did not respond" else "RPC failed"
                RpcOutcome.Failure(msg, timeout = resp?.timeout == true)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "RPC $path failed", e)
            RpcOutcome.Failure(e.message ?: "Bluetooth RPC failed")
        }
    }

    suspend fun queryStates(paths: List<String>): StatesOutcome {
        val distinct = paths.filter { it.isNotBlank() }.distinct()
        if (distinct.isEmpty()) return StatesOutcome.Success(emptyMap())
        val node = resolvePhoneNode() ?: return StatesOutcome.PhoneDisconnected
        return try {
            val reqBytes = WearJson.gson.toJson(StatesRequest(distinct)).toByteArray(StandardCharsets.UTF_8)
            val respBytes = messageClient.sendRequest(node.id, WearConstants.PATH_STATES, reqBytes).await()
            val respStr = String(respBytes, StandardCharsets.UTF_8)
            val resp = WearJson.gson.fromJson(respStr, StatesResponse::class.java)
            if (resp != null && resp.ok) {
                StatesOutcome.Success(resp.states ?: emptyMap())
            } else {
                StatesOutcome.Failure(WearJson.formatError(resp?.error) ?: "Failed to refresh states")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Batch states query failed", e)
            StatesOutcome.Failure(e.message ?: "State refresh failed")
        }
    }

    companion object {
        private const val TAG = "WearControlRepo"
        private const val PREFS_NAME = "enlight_wear_prefs"
        private const val KEY_CACHED_CONTROLS = "cached_controls_json"
    }
}
