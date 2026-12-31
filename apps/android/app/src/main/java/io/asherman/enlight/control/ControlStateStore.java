package io.asherman.enlight.control;

import android.content.Context;
import android.text.TextUtils;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

import net.vector57.android.mrpc.AndroidMRPC;
import net.vector57.mrpc.Result;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.asherman.enlight.MainActivity;
import io.asherman.enlight.wear.WearSyncManager;

/**
 * Single source of truth in :app for live MRPC control states, shared by both the phone UI
 * (ControlListAdapter) and the Wear OS companion bridge (EnlightWearListenerService).
 */
public final class ControlStateStore {
    private static final Object LOCK = new Object();
    private static final Map<String, JsonElement> STATES = new LinkedHashMap<>();
    private static final Map<String, Long> LAST_WRITE_VERSION = new LinkedHashMap<>();
    private static long stateVersion = 0L;

    private ControlStateStore() { }

    private static long bumpVersionLocked() {
        stateVersion = Math.max(stateVersion + 1L, System.currentTimeMillis());
        return stateVersion;
    }

    public static long getVersion() {
        synchronized (LOCK) {
            return stateVersion;
        }
    }

    public static JsonElement getState(String path) {
        if (TextUtils.isEmpty(path)) return null;
        synchronized (LOCK) {
            return STATES.get(path);
        }
    }

    public static Map<String, JsonElement> getSnapshot() {
        synchronized (LOCK) {
            return new LinkedHashMap<>(STATES);
        }
    }

    /**
     * Records a direct state update (e.g., from a user toggle/slider write on phone or watch)
     * and notifies both the phone UI and Wear OS immediately. Returns the new monotonic state version.
     */
    public static long recordWrite(Context context, String path, JsonElement value) {
        if (context == null || TextUtils.isEmpty(path) || value == null || value.isJsonNull()) {
            return getVersion();
        }
        Map<String, JsonElement> snapshot;
        long version;
        synchronized (LOCK) {
            STATES.put(path, value);
            updateCachedControlItems(context, path, value);
            version = bumpVersionLocked();
            LAST_WRITE_VERSION.put(path, version);
            snapshot = new LinkedHashMap<>(STATES);
        }
        notifyConsumers(context, snapshot, version, false);
        return version;
    }

    /**
     * Records an incoming MRPC query response. When {@code mergeBooleanOr} is true, subsequent
     * boolean responses from multiple nodes on a group path are ORed together.
     */
    public static JsonElement recordQueryResult(
            Context context,
            String path,
            JsonElement incoming,
            boolean mergeBooleanOr
    ) {
        return recordQueryResult(context, path, incoming, mergeBooleanOr, Long.MAX_VALUE, false);
    }

    public static JsonElement recordQueryResult(
            Context context,
            String path,
            JsonElement incoming,
            boolean mergeBooleanOr,
            long queryStartVersion
    ) {
        return recordQueryResult(context, path, incoming, mergeBooleanOr, queryStartVersion, false);
    }

    public static JsonElement recordQueryResult(
            Context context,
            String path,
            JsonElement incoming,
            boolean mergeBooleanOr,
            long queryStartVersion,
            boolean urgentWearSync
    ) {
        if (context == null || TextUtils.isEmpty(path) || incoming == null || incoming.isJsonNull()) {
            return getState(path);
        }
        JsonElement merged;
        Map<String, JsonElement> snapshot;
        long version;
        synchronized (LOCK) {
            Long lastWrite = LAST_WRITE_VERSION.get(path);
            if (lastWrite != null && lastWrite > queryStartVersion) {
                return STATES.get(path);
            }
            JsonElement existing = STATES.get(path);
            if (mergeBooleanOr && isBoolean(existing) && isBoolean(incoming)) {
                merged = new JsonPrimitive(existing.getAsBoolean() || incoming.getAsBoolean());
            } else {
                merged = incoming;
            }
            if (merged.equals(existing)) {
                return merged;
            }
            STATES.put(path, merged);
            updateCachedControlItems(context, path, merged);
            version = bumpVersionLocked();
            snapshot = new LinkedHashMap<>(STATES);
        }
        notifyConsumers(context, snapshot, version, urgentWearSync);
        return merged;
    }

    /**
     * Fires independent MRPC state queries for every toggle, slider, and color control in the
     * saved layout. Subsequent toggle responses in the same wave are ORed together.
     */
    public static void refreshAll(Context context, AndroidMRPC mrpc) {
        refreshAll(context, mrpc, false);
    }

    public static void refreshAll(Context context, AndroidMRPC mrpc, boolean urgentWearSync) {
        if (context == null || mrpc == null) return;
        final Context appContext = context.getApplicationContext();
        List<ControlItem> controls = ControlSwitchDAO.getControls(appContext);

        Set<String> queryPaths = new LinkedHashSet<>();
        Set<String> togglePaths = new LinkedHashSet<>();
        for (ControlItem item : controls) {
            if (item == null || !item.isValid()) continue;
            if (item.type == ControlItem.ControlType.toggle) {
                queryPaths.add(item.path);
                togglePaths.add(item.path);
            } else if (item.type == ControlItem.ControlType.slider
                    || item.type == ControlItem.ControlType.color
                    || item.type == ControlItem.ControlType.thermostat) {
                queryPaths.add(item.path);
            }
        }

        final long queryStartVersion = getVersion();
        for (final String path : queryPaths) {
            final boolean isToggle = togglePaths.contains(path);
            final boolean[] receivedFirst = {false};
            mrpc.RPC(path, null, new Result.Callback() {
                @Override
                public void onSuccess(JsonElement value) {
                    if (value == null || value.isJsonNull()) return;
                    boolean mergeOr = isToggle && receivedFirst[0];
                    receivedFirst[0] = true;
                    recordQueryResult(appContext, path, value, mergeOr, queryStartVersion, urgentWearSync);
                }
            }, true);
        }
    }

    public static void pushSnapshotNow(Context context) {
        if (context == null) return;
        Map<String, JsonElement> snapshot;
        long version;
        synchronized (LOCK) {
            if (STATES.isEmpty()) return;
            snapshot = new LinkedHashMap<>(STATES);
            version = stateVersion;
        }
        WearSyncManager.syncStates(context, snapshot, version, true);
    }

    private static void updateCachedControlItems(Context context, String path, JsonElement value) {
        List<ControlItem> controls = ControlSwitchDAO.getControls(context.getApplicationContext());
        for (ControlItem item : controls) {
            if (item != null && path.equals(item.path)) {
                item.state = value;
            }
        }
    }

    private static void notifyConsumers(
            Context context,
            Map<String, JsonElement> snapshot,
            long version,
            boolean urgentWearSync
    ) {
        MainActivity.notifyDataSetChanged();
        WearSyncManager.syncStates(context, snapshot, version, urgentWearSync);
    }

    private static boolean isBoolean(JsonElement element) {
        return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isBoolean();
    }
}
