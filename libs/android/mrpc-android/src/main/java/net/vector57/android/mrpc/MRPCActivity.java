package net.vector57.android.mrpc;

import android.Manifest;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.RouteInfo;
import android.net.wifi.SupplicantState;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.preference.PreferenceManager;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.View;
import android.view.WindowManager;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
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
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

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
    public static String home_wifi_fingerprint_key = "MRPC_home_wifi_fingerprint";
    private static final int REQUEST_LOCATION_PERMISSION = 1001;
    private static boolean locationPermissionRequested = false;
    private static WifiManager.MulticastLock wifilock = null;
    private boolean mrpcAcquired = false;

    /**
     * Ensures an already-acquired MRPC instance matches the current Wi-Fi / HTTP proxy state
     * without changing the reference count.
     */
    public static synchronized AndroidMRPC refreshTransport(Context context) {
        if (open_mrpcs <= 0) {
            return null;
        }
        return ensureTransport(context.getApplicationContext());
    }

    /**
     * Acquires a reference-counted shared AndroidMRPC instance safe for use from both
     * activities and background services (such as WearableListenerService) without
     * opening duplicate UDP sockets on port 50123.
     */
    public static synchronized AndroidMRPC acquire(Context context) {
        AndroidMRPC instance = ensureTransport(context.getApplicationContext());
        if (instance == null) {
            return null;
        }
        open_mrpcs++;
        return instance;
    }

    private static String getWifiLinkFingerprint(Context appContext) {
        ConnectivityManager cm = (ConnectivityManager) appContext.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) {
            return null;
        }
        Network active = cm.getActiveNetwork();
        if (active == null) {
            return null;
        }
        NetworkCapabilities caps = cm.getNetworkCapabilities(active);
        if (caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
            return null;
        }
        LinkProperties lp = cm.getLinkProperties(active);
        if (lp == null) {
            return null;
        }

        TreeSet<String> gateways = new TreeSet<>();
        for (RouteInfo route : lp.getRoutes()) {
            if (!route.isDefaultRoute()) {
                continue;
            }
            InetAddress gw = route.getGateway();
            if (gw instanceof Inet4Address || (gw instanceof Inet6Address && gw.isLinkLocalAddress())) {
                String host = gw.getHostAddress();
                if (host != null) {
                    int pct = host.indexOf('%');
                    gateways.add(pct >= 0 ? host.substring(0, pct) : host);
                }
            }
        }
        TreeSet<String> dns4 = new TreeSet<>();
        for (InetAddress dns : lp.getDnsServers()) {
            if (dns instanceof Inet4Address && dns.getHostAddress() != null) {
                dns4.add(dns.getHostAddress());
            }
        }
        String domains = lp.getDomains() != null ? lp.getDomains().trim() : "";
        if (gateways.isEmpty() && dns4.isEmpty() && domains.isEmpty()) {
            return null;
        }
        return "gw=" + TextUtils.join(",", gateways)
                + "|dns=" + TextUtils.join(",", dns4)
                + "|dom=" + domains;
    }

    private static AndroidMRPC ensureTransport(Context appContext) {
        SharedPreferences sharedPref = PreferenceManager.getDefaultSharedPreferences(appContext);
        String proxyUrl = sharedPref.getString(proxy_url_preference_key, "");
        String apiKey = sharedPref.getString(proxy_url_api_key_key, "");
        String homeWiFiSSID = sharedPref.getString(home_wifi_ssid, "");
        boolean isHTTPS = sharedPref.getBoolean(proxy_url_is_https_key, false);

        WifiManager wifiMgr = (WifiManager) appContext.getSystemService(Context.WIFI_SERVICE);
        WifiInfo wifiInfo = wifiMgr != null ? wifiMgr.getConnectionInfo() : null;
        String ssid = wifiInfo != null ? wifiInfo.getSSID() : "";
        boolean wifiCompleted = wifiInfo != null && wifiInfo.getSupplicantState() == SupplicantState.COMPLETED;
        boolean ssidMatches = !homeWiFiSSID.isEmpty() && ("\"" + homeWiFiSSID + "\"").equals(ssid);
        String currentFingerprint = wifiCompleted ? getWifiLinkFingerprint(appContext) : null;
        if (ssidMatches && currentFingerprint != null) {
            if (!currentFingerprint.equals(sharedPref.getString(home_wifi_fingerprint_key, ""))) {
                sharedPref.edit().putString(home_wifi_fingerprint_key, currentFingerprint).apply();
            }
        }
        boolean fingerprintMatches = "<unknown ssid>".equals(ssid)
                && currentFingerprint != null
                && !homeWiFiSSID.isEmpty()
                && currentFingerprint.equals(sharedPref.getString(home_wifi_fingerprint_key, ""));
        boolean homeMatches = homeWiFiSSID.isEmpty()
                || ssidMatches
                || fingerprintMatches
                || (TextUtils.isEmpty(proxyUrl) && "<unknown ssid>".equals(ssid));
        boolean wantLocalUdp = homeMatches && wifiCompleted;
        Log.d("AndroidMRPC", "ensureTransport: ssid=" + ssid + " home=" + homeWiFiSSID
                + " wifiCompleted=" + wifiCompleted + " fpMatch=" + fingerprintMatches
                + " wantLocalUdp=" + wantLocalUdp);

        String wsUrl = !TextUtils.isEmpty(proxyUrl)
                ? "ws" + (isHTTPS ? "s" : "") + "://" + proxyUrl + "/api/ws"
                : "";

        // If Wi-Fi <-> proxy mode or proxy config changed while an instance is alive, recreate.
        boolean transportChanged = _mrpc != null
                && (_mrpc.isHttpProxy() == wantLocalUdp
                || (!wantLocalUdp && !_mrpc.matchesProxy(wsUrl, apiKey)));
        if (transportChanged) {
            if (_mrpc.mrpc != null) {
                sharedPref.edit().putString(path_cache_preference_key, MRPC.gson().toJson(_mrpc.mrpc.getPathCache())).apply();
            }
            _mrpc.close();
            _mrpc = null;
        }

        if (_mrpc == null) {
            if (wantLocalUdp) {
                if (wifilock == null && wifiMgr != null) {
                    wifilock = wifiMgr.createMulticastLock("just some tag text");
                }
                if (wifilock != null && !wifilock.isHeld()) {
                    wifilock.acquire();
                }

                Type t = new TypeToken<Map<String, List<PathCacheEntry.UUIDEntry>>>() {}.getType();
                String pathCacheJSON = sharedPref.getString(path_cache_preference_key, "{}");
                Map<String, List<PathCacheEntry.UUIDEntry>> pathCache;
                try {
                    pathCache = MRPC.gson().fromJson(pathCacheJSON, t);
                } catch (JsonSyntaxException e) {
                    pathCache = new HashMap<>();
                }
                try {
                    InetAddress broadcast = Util.getBroadcastAddress(appContext);
                    if (broadcast == null) {
                        broadcast = InetAddress.getByName("255.255.255.255");
                    }
                    _mrpc = new AndroidMRPC(appContext, broadcast, pathCache);
                } catch (IOException e) {
                    Log.e("AndroidMRPC", "Failed to bind local MRPC socket", e);
                    if (wifilock != null && wifilock.isHeld()) {
                        wifilock.release();
                    }
                    return null;
                }
            } else if (!TextUtils.isEmpty(wsUrl)) {
                if (wifilock != null && wifilock.isHeld()) {
                    wifilock.release();
                }
                _mrpc = new AndroidMRPC(appContext, wsUrl, apiKey);
            } else {
                if (wifilock != null && wifilock.isHeld()) {
                    wifilock.release();
                }
                return null;
            }
        }
        return _mrpc;
    }

    /**
     * Releases a reference acquired via {@link #acquire(Context)}, persisting the path cache
     * and closing the underlying socket when the last caller releases.
     */
    public static synchronized void release(Context context) {
        if (open_mrpcs <= 0) {
            return;
        }
        open_mrpcs--;
        if (open_mrpcs == 0) {
            if (wifilock != null && wifilock.isHeld()) {
                wifilock.release();
            }
            if (_mrpc != null) {
                Context appContext = context.getApplicationContext();
                SharedPreferences sharedPref = PreferenceManager.getDefaultSharedPreferences(appContext);
                if (_mrpc.mrpc != null) {
                    sharedPref.edit().putString(path_cache_preference_key, MRPC.gson().toJson(_mrpc.mrpc.getPathCache())).apply();
                }
                _mrpc.close();
                _mrpc = null;
            }
        }
    }

    private AndroidMRPC allocateMRPC() {
        AndroidMRPC instance = acquire(this);
        mrpcAcquired = instance != null;
        return instance;
    }

    private void deallocateMRPC() {
        if (mrpcAcquired) {
            mrpcAcquired = false;
            release(this);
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

    private void requestLocationPermissionIfNeeded() {
        SharedPreferences sharedPref = PreferenceManager.getDefaultSharedPreferences(this);
        String homeWiFiSSID = sharedPref.getString(home_wifi_ssid, "");
        if (TextUtils.isEmpty(homeWiFiSSID) || locationPermissionRequested) {
            return;
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            locationPermissionRequested = true;
            ActivityCompat.requestPermissions(
                    this,
                    new String[]{
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                    },
                    REQUEST_LOCATION_PERMISSION
            );
        }
    }

    protected void onTransportReady() {
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_LOCATION_PERMISSION
                && ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED) {
            if (mrpcAcquired) {
                refreshTransport(this);
            } else {
                allocateMRPC();
            }
            onTransportReady();
        }
    }

    @Override
    protected void onStart() {
        allocateMRPC();
        requestLocationPermissionIfNeeded();
        super.onStart();
    }

    @Override
    protected void onStop() {
        deallocateMRPC();
        super.onStop();
    }
}
