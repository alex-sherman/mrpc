package io.asherman.enlight.wear.data

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken

object WearConstants {
    const val PATH_CONTROLS = "/enlight/controls"
    const val PATH_STATES = "/enlight/states"
    const val PATH_RPC = "/enlight/rpc"
    const val PATH_REFRESH = "/enlight/refresh"

    const val KEY_CONTROLS_JSON = "controls"
    const val KEY_STATES_JSON = "states"
    const val KEY_STATE_VERSION = "version"
    const val KEY_UPDATED_AT = "updatedAt"

    const val CAPABILITY_PHONE = "enlight_phone"
}

enum class ControlType {
    toggle,
    slider,
    button,
    color
}

data class ControlItem(
    val path: String = "",
    val name: String = "",
    val type: ControlType? = null,
    val argument: JsonElement? = null
) {
    val isValid: Boolean
        get() = path.isNotBlank() && name.isNotBlank() && type != null

    val isLock: Boolean
        get() = path.endsWith(".lock")

    /**
     * Matches phone-app ButtonViewHolder formatting (`_` -> ` `).
     */
    fun formattedArgument(): String? {
        val arg = argument ?: return null
        if (arg.isJsonNull) return null
        if (arg.isJsonPrimitive) {
            val p = arg.asJsonPrimitive
            if (p.isString) {
                return p.asString.replace('_', ' ').trim().takeIf { it.isNotEmpty() }
            }
            if (p.isBoolean) {
                return if (isLock) {
                    if (p.asBoolean) "LOCKED" else "UNLOCKED"
                } else {
                    if (p.asBoolean) "ON" else "OFF"
                }
            }
            if (p.isNumber) {
                return p.asString
            }
        }
        return arg.toString()
    }
}

data class RpcRequest(
    val path: String,
    val value: JsonElement?,
    val resend: Boolean = true
)

data class RpcResponse(
    val ok: Boolean = false,
    val path: String? = null,
    val state: JsonElement? = null,
    val error: JsonElement? = null,
    val timeout: Boolean = false,
    val version: Long = 0L
)

data class StatesRequest(
    val paths: List<String>
)

data class StatesResponse(
    val ok: Boolean = false,
    val states: Map<String, JsonElement>? = null,
    val error: JsonElement? = null
)

data class SyncResponse(
    val ok: Boolean = false,
    val controls: List<ControlItem>? = null
)

data class ColorPreset(
    val label: String,
    val rgb: FloatArray,
    val argb: Long
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ColorPreset) return false
        return label == other.label && rgb.contentEquals(other.rgb) && argb == other.argb
    }

    override fun hashCode(): Int {
        var result = label.hashCode()
        result = 31 * result + rgb.contentHashCode()
        result = 31 * result + argb.hashCode()
        return result
    }
}

data class IndexedControl(
    val index: Int,
    val item: ControlItem
)

sealed interface WatchRow {
    val key: String

    data class PairRow(
        val left: IndexedControl,
        val right: IndexedControl?
    ) : WatchRow {
        override val key: String
            get() = "pair_${left.index}_${right?.index ?: -1}"
    }

    data class FullRow(
        val control: IndexedControl
    ) : WatchRow {
        override val key: String
            get() = "full_${control.index}"
    }
}

/**
 * Groups toggles, buttons, and color tiles into 2-column rows while keeping sliders full-width.
 */
fun buildWatchRows(controls: List<ControlItem>): List<WatchRow> {
    val rows = mutableListOf<WatchRow>()
    var pendingLeft: IndexedControl? = null

    controls.forEachIndexed { index, item ->
        val entry = IndexedControl(index, item)
        if (item.type == ControlType.slider) {
            pendingLeft?.let {
                rows.add(WatchRow.PairRow(it, null))
                pendingLeft = null
            }
            rows.add(WatchRow.FullRow(entry))
        } else {
            val left = pendingLeft
            if (left == null) {
                pendingLeft = entry
            } else {
                rows.add(WatchRow.PairRow(left, entry))
                pendingLeft = null
            }
        }
    }

    pendingLeft?.let { rows.add(WatchRow.PairRow(it, null)) }
    return rows
}

object WearJson {
    val gson: Gson = Gson()
    private val controlListType = object : TypeToken<List<ControlItem>>() {}.type
    private val stateMapType = object : TypeToken<Map<String, JsonElement>>() {}.type

    fun parseControls(json: String?): List<ControlItem> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val parsed: List<ControlItem>? = gson.fromJson(json, controlListType)
            parsed?.filterNotNull()?.filter { it.isValid } ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun parseStates(json: String?): Map<String, JsonElement> {
        if (json.isNullOrBlank()) return emptyMap()
        return try {
            gson.fromJson(json, stateMapType) ?: emptyMap()
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun filterValidControls(items: List<ControlItem>?): List<ControlItem> =
        items?.filter { it.isValid } ?: emptyList()

    fun asBooleanState(element: JsonElement?): Boolean? {
        if (element == null || element.isJsonNull || !element.isJsonPrimitive) return null
        val p = element.asJsonPrimitive
        return when {
            p.isBoolean -> p.asBoolean
            p.isNumber -> p.asDouble != 0.0
            else -> null
        }
    }

    fun asFloatState(element: JsonElement?): Float? {
        if (element == null || element.isJsonNull || !element.isJsonPrimitive) return null
        val p = element.asJsonPrimitive
        if (!p.isNumber) return null
        return p.asFloat.coerceIn(0f, 1f)
    }

    fun asRgbState(element: JsonElement?): FloatArray? {
        if (element == null || !element.isJsonArray) return null
        val arr = element.asJsonArray
        if (arr.size() < 3) return null
        return try {
            floatArrayOf(
                arr[0].asFloat.coerceIn(0f, 1f),
                arr[1].asFloat.coerceIn(0f, 1f),
                arr[2].asFloat.coerceIn(0f, 1f)
            )
        } catch (_: Exception) {
            null
        }
    }

    fun formatError(element: JsonElement?): String? {
        if (element == null || element.isJsonNull) return null
        return if (element.isJsonPrimitive) element.asString else element.toString()
    }

    fun toRgbJson(rgb: FloatArray): JsonElement =
        gson.toJsonTree(rgb)

    fun toFloatJson(value: Float): JsonElement =
        gson.toJsonTree(value)

    fun toBooleanJson(value: Boolean): JsonElement =
        gson.toJsonTree(value)

    fun parseElement(rawJson: String): JsonElement =
        JsonParser.parseString(rawJson)
}
