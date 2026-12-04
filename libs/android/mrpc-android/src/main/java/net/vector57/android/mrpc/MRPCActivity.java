package net.vector57.android.mrpc;

import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.wifi.SupplicantState;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.preference.PreferenceManager;
import android.util.Log;
import android.util.TypedValue;
import android.view.View;
import android.view.WindowManager;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import com.google.gson.reflect.TypeToken;


import net.vector57.mrpc.MRPC;
import net.vector57.mrpc.PathCacheEntry;
import net.vector57.mrpc.Result;

import java.io.IOException;
import java.lang.reflect.Type;
import java.net.InetAddress;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Created by Alex Sherman on 12/20/2016.
 */

public class MRPCActivity extends AppCompatActivity {
    private static int open_mrpcs = 0;
    private static AndroidMRPC _mrpc;
    public static AndroidMRPC mrpc() { return _mrpc; }
    public static void mrpc(String path, Object value) { mrpc(path, value, null, true); }
    public static void mrpc(String path, Object value, Result.Callback callback)
    { mrpc(path, value, callback, true); }
    public static void mrpc(String path, Object value, Result.Callback callback, boolean resend)
    { if(_mrpc != null) _mrpc.RPC(path, value, callback, resend); }
    public static String path_cache_preference_key = "MRPC_path_cache";
    public static String proxy_url_preference_key = "MRPC_proxy_url";
    public static String proxy_url_api_key_key = "MRPC_api_key";
    public static String proxy_url_is_https_key = "MRPC_url_is_https";
    public static String home_wifi_ssid = "MRPC_home_wifi_ssid";
    WifiManager.MulticastLock wifilock = null;


    private synchronized AndroidMRPC allocateMRPC() {
        if(open_mrpcs == 0) {
            WifiManager wifi;
            wifi = (WifiManager) getSystemService(Context.WIFI_SERVICE);
            wifilock = wifi.createMulticastLock("just some tag text");
            wifilock.acquire();
            if(BuildConfig.DEBUG && _mrpc != null)
                throw new AssertionError("Reference counting logic failure");

            Type t = new TypeToken<Map<String, List<PathCacheEntry.UUIDEntry>>>() {}.getType();
            SharedPreferences sharedPref = PreferenceManager.getDefaultSharedPreferences(this);
            String pathCacheJSON = sharedPref.getString(path_cache_preference_key, "{}");
            String proxyUrl = sharedPref.getString(proxy_url_preference_key, "");
            String apiKey = sharedPref.getString(proxy_url_api_key_key, "");
            String homeWiFiSSID = sharedPref.getString(home_wifi_ssid, "");
            Boolean isHTTPS = sharedPref.getBoolean(proxy_url_is_https_key, false);
            Map<String, List<PathCacheEntry.UUIDEntry>> pathCache;
            try {
                pathCache = MRPC.gson().fromJson(pathCacheJSON, t);
            }
            catch (JsonSyntaxException e) {
                pathCache = new HashMap<>();
            }
            WifiManager wifiMgr = (WifiManager)this.getSystemService(Context.WIFI_SERVICE);
            WifiInfo wifiInfo = wifiMgr.getConnectionInfo();
            String ssid = wifiInfo.getSSID();
            if ((homeWiFiSSID.equals("") || ("\"" + homeWiFiSSID + "\"").equals(ssid)) && wifiInfo.getSupplicantState() == SupplicantState.COMPLETED) {
                try {
                    _mrpc = new AndroidMRPC(this, Util.getBroadcastAddress(this), pathCache);
                } catch (IOException e) {
                    throw new AssertionError("I don't like checked exceptions");
                }
            }
            else
                _mrpc = new AndroidMRPC(this, "http" + (isHTTPS ? "s" : "") + "://"+proxyUrl+"/api/rpc?api_key="+apiKey);
        }
        open_mrpcs++;
        return _mrpc;
    }

    private synchronized void deallocateMRPC() {
        open_mrpcs--;
        if(open_mrpcs == 0) {
            if(wifilock != null)
                wifilock.release();
            SharedPreferences sharedPref = PreferenceManager.getDefaultSharedPreferences(this);
            if(_mrpc.mrpc != null)
                sharedPref.edit().putString(path_cache_preference_key, MRPC.gson().toJson(_mrpc.mrpc.getPathCache())).apply();
            _mrpc.close();
            _mrpc = null;
        }
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if(level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            Log.d("AndroidMRPC", "trimmed");
        }
    }

    @Override
    protected void onPostCreate(Bundle savedInstanceState) {
        super.onPostCreate(savedInstanceState);
        if (BuildConfig.DEBUG) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        View decorContent = findViewById(androidx.appcompat.R.id.decor_content_parent);
        View content = findViewById(android.R.id.content);
        View actionBarContainer = findViewById(androidx.appcompat.R.id.action_bar_container);
        if (decorContent != null && decorContent.getParent() instanceof View) {
            View root = (View) decorContent.getParent();
            TypedValue primaryDark = new TypedValue();
            if (getTheme().resolveAttribute(android.R.attr.colorPrimaryDark, primaryDark, true)) {
                root.setBackgroundColor(primaryDark.data);
            }
            boolean isLightBg = false;
            if (content != null) {
                TypedValue windowBg = new TypedValue();
                if (getTheme().resolveAttribute(android.R.attr.colorBackground, windowBg, true)) {
                    content.setBackgroundColor(windowBg.data);
                    isLightBg = ColorUtils.calculateLuminance(windowBg.data) > 0.5;
                }
            }
            final int[] bottomInset = {0};
            Runnable updateContentPadding = () -> {
                if (content == null) return;
                int topOverlap = 0;
                if (actionBarContainer != null && actionBarContainer.getVisibility() == View.VISIBLE) {
                    topOverlap = Math.max(0, actionBarContainer.getBottom() - content.getTop());
                }
                if (content.getPaddingTop() != topOverlap || content.getPaddingBottom() != bottomInset[0]) {
                    content.setPadding(0, topOverlap, 0, bottomInset[0]);
                }
            };
            if (actionBarContainer != null) {
                actionBarContainer.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> updateContentPadding.run());
            }
            ViewCompat.setOnApplyWindowInsetsListener(root, (v, windowInsets) -> {
                Insets bars = windowInsets.getInsets(
                        WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
                v.setPadding(bars.left, bars.top, bars.right, 0);
                bottomInset[0] = bars.bottom;
                updateContentPadding.run();
                return windowInsets.inset(bars.left, bars.top, bars.right, bars.bottom);
            });
            WindowInsetsControllerCompat controller =
                    WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
            if (controller != null) {
                controller.setAppearanceLightStatusBars(false);
                controller.setAppearanceLightNavigationBars(isLightBg);
            }
        }
    }

    @Override
    protected void onStart() {
        allocateMRPC();
        super.onStart();
    }

    @Override
    protected void onStop() {
        deallocateMRPC();
        super.onStop();
    }
}
