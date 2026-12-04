package io.asherman.enlight.wear;

import android.content.Context;
import android.util.Log;

import io.asherman.enlight.EnlightApp;
import io.asherman.enlight.control.ControlItem;
import io.asherman.enlight.control.ControlSwitchDAO;
import com.google.android.gms.wearable.PutDataMapRequest;
import com.google.android.gms.wearable.PutDataRequest;
import com.google.android.gms.wearable.Wearable;

import java.util.List;

/**
 * Pushes the phone's configured control layout to the Wear OS Data Layer so paired watches
 * automatically stay synchronized.
 */
public final class WearSyncManager {
    private static final String TAG = "WearSyncManager";

    private WearSyncManager() { }

    public static String syncControls(Context context) {
        if (context == null) return "[]";
        List<ControlItem> controls = ControlSwitchDAO.getControls(context);
        String json = EnlightApp.Gson().toJson(controls);
        syncControls(context, json);
        return json;
    }

    public static void syncControls(Context context, String controlsJson) {
        if (context == null || controlsJson == null) return;
        Context appContext = context.getApplicationContext();

        PutDataMapRequest putDataMapReq = PutDataMapRequest.create(WearConstants.PATH_CONTROLS);
        putDataMapReq.getDataMap().putString(WearConstants.KEY_CONTROLS_JSON, controlsJson);
        putDataMapReq.getDataMap().putLong(WearConstants.KEY_UPDATED_AT, System.currentTimeMillis());
        putDataMapReq.setUrgent();

        PutDataRequest putDataReq = putDataMapReq.asPutDataRequest();
        Wearable.getDataClient(appContext)
                .putDataItem(putDataReq)
                .addOnSuccessListener(dataItem -> Log.d(TAG, "Synced controls to " + dataItem.getUri()))
                .addOnFailureListener(e -> Log.w(TAG, "Failed to sync controls to Wear Data Layer", e));
    }
}
