package io.asherman.enlight.wear;

import android.content.Context;
import android.util.Log;

import com.google.android.gms.wearable.PutDataMapRequest;
import com.google.android.gms.wearable.PutDataRequest;
import com.google.android.gms.wearable.Wearable;
import com.google.gson.JsonElement;

import java.util.List;
import java.util.Map;

import io.asherman.enlight.EnlightApp;
import io.asherman.enlight.control.ControlItem;
import io.asherman.enlight.control.ControlSwitchDAO;

/**
 * Pushes control layouts (/enlight/controls) and live states (/enlight/states) to the Wear OS
 * Data Layer so paired watches automatically stay synchronized with the phone app.
 */
public final class WearSyncManager {
    private static final String TAG = "WearSyncManager";

    private WearSyncManager() { }

    public static String syncControls(Context context) {
        return syncControls(context, false);
    }

    public static String syncControls(Context context, boolean urgent) {
        if (context == null) return "[]";
        List<ControlItem> controls = ControlSwitchDAO.getControls(context);
        String json = EnlightApp.Gson().toJson(controls);
        syncControls(context, json, urgent);
        return json;
    }

    public static void syncControls(Context context, String controlsJson) {
        syncControls(context, controlsJson, false);
    }

    public static void syncControls(Context context, String controlsJson, boolean urgent) {
        if (context == null || controlsJson == null) return;
        Context appContext = context.getApplicationContext();

        PutDataMapRequest putDataMapReq = PutDataMapRequest.create(WearConstants.PATH_CONTROLS);
        putDataMapReq.getDataMap().putString(WearConstants.KEY_CONTROLS_JSON, controlsJson);
        if (urgent) {
            putDataMapReq.setUrgent();
        }

        PutDataRequest putDataReq = putDataMapReq.asPutDataRequest();
        Wearable.getDataClient(appContext)
                .putDataItem(putDataReq)
                .addOnSuccessListener(dataItem -> Log.d(TAG, "Synced controls to " + dataItem.getUri()))
                .addOnFailureListener(e -> Log.w(TAG, "Failed to sync controls to Wear Data Layer", e));
    }

    public static void syncStates(Context context, Map<String, JsonElement> states, long version) {
        syncStates(context, states, version, false);
    }

    public static void syncStates(Context context, Map<String, JsonElement> states, long version, boolean urgent) {
        if (context == null || states == null) return;
        Context appContext = context.getApplicationContext();
        String json = EnlightApp.Gson().toJson(states);

        PutDataMapRequest putDataMapReq = PutDataMapRequest.create(WearConstants.PATH_STATES);
        putDataMapReq.getDataMap().putString(WearConstants.KEY_STATES_JSON, json);
        putDataMapReq.getDataMap().putLong(WearConstants.KEY_STATE_VERSION, version);
        if (urgent) {
            putDataMapReq.setUrgent();
        }

        PutDataRequest putDataReq = putDataMapReq.asPutDataRequest();
        Wearable.getDataClient(appContext)
                .putDataItem(putDataReq)
                .addOnSuccessListener(dataItem -> Log.d(TAG, "Synced states to " + dataItem.getUri()))
                .addOnFailureListener(e -> Log.w(TAG, "Failed to sync states to Wear Data Layer", e));
    }
}
