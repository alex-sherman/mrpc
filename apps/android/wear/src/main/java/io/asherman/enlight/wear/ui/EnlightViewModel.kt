package io.asherman.enlight.wear.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.asherman.enlight.wear.data.ColorPreset
import io.asherman.enlight.wear.data.ControlItem
import io.asherman.enlight.wear.data.RefreshOutcome
import io.asherman.enlight.wear.data.RpcOutcome
import io.asherman.enlight.wear.data.WearControlRepository
import io.asherman.enlight.wear.data.WearJson
import com.google.gson.JsonElement
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class EnlightWatchUiState(
    val controls: List<ControlItem> = emptyList(),
    val states: Map<String, JsonElement> = emptyMap(),
    val pendingPaths: Set<String> = emptySet(),
    val phoneConnected: Boolean = false,
    val phoneName: String? = null,
    val isSyncing: Boolean = false,
    val statusMessage: String? = null
)

class EnlightViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = WearControlRepository(application)

    private val _uiState = MutableStateFlow(
        EnlightWatchUiState(controls = repository.loadCachedControls())
    )
    val uiState: StateFlow<EnlightWatchUiState> = _uiState.asStateFlow()

    private val sliderFlushJobs = mutableMapOf<String, Job>()
    private var statusDismissJob: Job? = null
    private var lastLiveSliderSendMs = 0L
    @Volatile
    private var lastAppliedVersion = 0L

    private fun applyIncomingStates(
        updatedStates: Map<String, JsonElement>,
        version: Long,
        clearSyncing: Boolean
    ) {
        if (version > 0L && version < lastAppliedVersion) {
            return
        }
        if (version > lastAppliedVersion) {
            lastAppliedVersion = version
        }
        _uiState.update { current ->
            val filtered = if (current.pendingPaths.isEmpty()) {
                updatedStates
            } else {
                updatedStates.filterKeys { it !in current.pendingPaths }
            }
            current.copy(
                states = current.states + filtered,
                phoneConnected = if (clearSyncing) true else current.phoneConnected,
                isSyncing = if (clearSyncing) false else current.isSyncing
            )
        }
    }

    fun startListening() {
        repository.startListening(
            onControlsUpdated = { updated ->
                _uiState.update { it.copy(controls = updated, phoneConnected = true) }
            },
            onStatesUpdated = { updatedStates, version ->
                applyIncomingStates(updatedStates, version, clearSyncing = true)
            }
        )
        viewModelScope.launch {
            val snapshot = repository.readSnapshotFromDataLayer()
            snapshot.controls?.let { controls ->
                _uiState.update { it.copy(controls = controls) }
            }
            snapshot.states?.let { states ->
                applyIncomingStates(states, snapshot.stateVersion, clearSyncing = false)
            }
            syncAndRefresh()
        }
    }

    fun stopListening() {
        repository.stopListening()
    }

    override fun onCleared() {
        repository.stopListening()
        super.onCleared()
    }

    fun syncAndRefresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isSyncing = true) }
            when (val outcome = repository.requestRefresh()) {
                is RefreshOutcome.Sent -> {
                    _uiState.update {
                        it.copy(
                            phoneConnected = true,
                            phoneName = outcome.phoneName
                        )
                    }
                    // Clear the syncing indicator shortly even if no device states changed.
                    delay(1200L)
                    _uiState.update { it.copy(isSyncing = false) }
                }
                is RefreshOutcome.PhoneDisconnected -> {
                    _uiState.update {
                        it.copy(
                            phoneConnected = false,
                            phoneName = null,
                            isSyncing = false
                        )
                    }
                    showStatus("Phone disconnected")
                }
                is RefreshOutcome.Failure -> {
                    _uiState.update { it.copy(isSyncing = false) }
                    showStatus(outcome.message)
                }
            }
        }
    }

    fun toggleControl(item: ControlItem) {
        val currentChecked = WearJson.asBooleanState(_uiState.value.states[item.path]) ?: false
        val target = !currentChecked
        val previous = _uiState.value.states[item.path]

        _uiState.update { state ->
            state.copy(
                states = state.states + (item.path to WearJson.toBooleanJson(target)),
                pendingPaths = state.pendingPaths + item.path
            )
        }

        viewModelScope.launch {
            when (val outcome = repository.sendRpc(item.path, WearJson.toBooleanJson(target), resend = true)) {
                is RpcOutcome.Success -> {
                    if (outcome.version > lastAppliedVersion) {
                        lastAppliedVersion = outcome.version
                    }
                    _uiState.update { state ->
                        val nextVal = outcome.state?.takeUnless { it.isJsonNull }
                            ?: WearJson.toBooleanJson(target)
                        state.copy(
                            states = state.states + (item.path to nextVal),
                            pendingPaths = state.pendingPaths - item.path,
                            phoneConnected = true
                        )
                    }
                }
                is RpcOutcome.PhoneDisconnected -> {
                    revertState(item.path, previous, disconnected = true)
                    showStatus("Phone disconnected")
                }
                is RpcOutcome.Failure -> {
                    revertState(item.path, previous, disconnected = false)
                    showStatus(outcome.message)
                }
            }
        }
    }

    fun triggerButton(item: ControlItem) {
        _uiState.update { it.copy(pendingPaths = it.pendingPaths + item.path) }
        viewModelScope.launch {
            when (val outcome = repository.sendRpc(item.path, item.argument, resend = true)) {
                is RpcOutcome.Success -> {
                    _uiState.update {
                        it.copy(
                            pendingPaths = it.pendingPaths - item.path,
                            phoneConnected = true
                        )
                    }
                    showStatus("${item.name} sent")
                }
                is RpcOutcome.PhoneDisconnected -> {
                    _uiState.update {
                        it.copy(
                            pendingPaths = it.pendingPaths - item.path,
                            phoneConnected = false,
                            phoneName = null
                        )
                    }
                    showStatus("Phone disconnected")
                }
                is RpcOutcome.Failure -> {
                    _uiState.update { it.copy(pendingPaths = it.pendingPaths - item.path) }
                    showStatus(outcome.message)
                }
            }
        }
    }

    fun updateSlider(item: ControlItem, rawValue: Float, finalUpdate: Boolean) {
        val clamped = rawValue.coerceIn(0f, 1f)
        val jsonVal = WearJson.toFloatJson(clamped)
        _uiState.update { state ->
            state.copy(states = state.states + (item.path to jsonVal))
        }

        sliderFlushJobs[item.path]?.cancel()

        if (finalUpdate) {
            sendFinalSlider(item.path, jsonVal)
            return
        }

        val now = System.currentTimeMillis()
        if (now - lastLiveSliderSendMs >= SLIDER_LIVE_THROTTLE_MS) {
            lastLiveSliderSendMs = now
            viewModelScope.launch {
                val outcome = repository.sendRpc(item.path, jsonVal, resend = false)
                if (outcome is RpcOutcome.PhoneDisconnected) {
                    _uiState.update { it.copy(phoneConnected = false, phoneName = null) }
                }
            }
        }

        // Guarantee a reliable resend=true commit once crown/slider motion settles.
        sliderFlushJobs[item.path] = viewModelScope.launch {
            delay(SLIDER_SETTLE_DELAY_MS)
            sendFinalSlider(item.path, jsonVal)
        }
    }

    private fun sendFinalSlider(path: String, jsonVal: JsonElement) {
        viewModelScope.launch {
            _uiState.update { it.copy(pendingPaths = it.pendingPaths + path) }
            when (val outcome = repository.sendRpc(path, jsonVal, resend = true)) {
                is RpcOutcome.Success -> {
                    if (outcome.version > lastAppliedVersion) {
                        lastAppliedVersion = outcome.version
                    }
                    _uiState.update { state ->
                        val next = outcome.state?.takeUnless { it.isJsonNull } ?: jsonVal
                        state.copy(
                            states = state.states + (path to next),
                            pendingPaths = state.pendingPaths - path,
                            phoneConnected = true
                        )
                    }
                }
                is RpcOutcome.PhoneDisconnected -> {
                    _uiState.update {
                        it.copy(
                            pendingPaths = it.pendingPaths - path,
                            phoneConnected = false,
                            phoneName = null
                        )
                    }
                    showStatus("Phone disconnected")
                }
                is RpcOutcome.Failure -> {
                    _uiState.update { it.copy(pendingPaths = it.pendingPaths - path) }
                    showStatus(outcome.message)
                }
            }
        }
    }

    fun setColor(item: ControlItem, preset: ColorPreset) {
        val jsonVal = WearJson.toRgbJson(preset.rgb)
        _uiState.update { state ->
            state.copy(
                states = state.states + (item.path to jsonVal),
                pendingPaths = state.pendingPaths + item.path
            )
        }

        viewModelScope.launch {
            when (val outcome = repository.sendRpc(item.path, jsonVal, resend = true)) {
                is RpcOutcome.Success -> {
                    if (outcome.version > lastAppliedVersion) {
                        lastAppliedVersion = outcome.version
                    }
                    _uiState.update {
                        it.copy(
                            pendingPaths = it.pendingPaths - item.path,
                            phoneConnected = true
                        )
                    }
                }
                is RpcOutcome.PhoneDisconnected -> {
                    _uiState.update {
                        it.copy(
                            pendingPaths = it.pendingPaths - item.path,
                            phoneConnected = false,
                            phoneName = null
                        )
                    }
                    showStatus("Phone disconnected")
                }
                is RpcOutcome.Failure -> {
                    _uiState.update { it.copy(pendingPaths = it.pendingPaths - item.path) }
                    showStatus(outcome.message)
                }
            }
        }
    }

    fun dismissStatus() {
        statusDismissJob?.cancel()
        _uiState.update { it.copy(statusMessage = null) }
    }

    private fun revertState(path: String, previous: JsonElement?, disconnected: Boolean) {
        _uiState.update { state ->
            val updatedStates = if (previous == null) {
                state.states - path
            } else {
                state.states + (path to previous)
            }
            state.copy(
                states = updatedStates,
                pendingPaths = state.pendingPaths - path,
                phoneConnected = if (disconnected) false else state.phoneConnected,
                phoneName = if (disconnected) null else state.phoneName
            )
        }
    }

    private fun showStatus(message: String) {
        statusDismissJob?.cancel()
        _uiState.update { it.copy(statusMessage = message) }
        statusDismissJob = viewModelScope.launch {
            delay(2400L)
            _uiState.update { it.copy(statusMessage = null) }
        }
    }

    companion object {
        private const val SLIDER_LIVE_THROTTLE_MS = 90L
        private const val SLIDER_SETTLE_DELAY_MS = 220L

        val COLOR_PRESETS = listOf(
            ColorPreset("Warm White", floatArrayOf(1.0f, 0.82f, 0.55f), 0xFFFFD18C),
            ColorPreset("Cool White", floatArrayOf(0.88f, 0.94f, 1.0f), 0xFFE0F0FF),
            ColorPreset("Neon Green", floatArrayOf(0.05f, 0.81f, 0.38f), 0xFF0CCE61),
            ColorPreset("Forest", floatArrayOf(0.25f, 0.54f, 0.27f), 0xFF3F8946),
            ColorPreset("Amber", floatArrayOf(1.0f, 0.55f, 0.0f), 0xFFFF8C00),
            ColorPreset("Crimson", floatArrayOf(1.0f, 0.12f, 0.12f), 0xFFFF1F1F),
            ColorPreset("Cyan", floatArrayOf(0.0f, 0.85f, 0.95f), 0xFF00D9F2),
            ColorPreset("Royal Blue", floatArrayOf(0.15f, 0.35f, 1.0f), 0xFF2659FF),
            ColorPreset("Violet", floatArrayOf(0.65f, 0.20f, 1.0f), 0xFFA633FF),
            ColorPreset("Off", floatArrayOf(0f, 0f, 0f), 0xFF161819)
        )
    }
}
