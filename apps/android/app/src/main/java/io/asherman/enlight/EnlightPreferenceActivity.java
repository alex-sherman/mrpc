package io.asherman.enlight;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.preference.CheckBoxPreference;
import android.preference.EditTextPreference;
import android.preference.Preference;
import android.preference.PreferenceActivity;
import android.preference.PreferenceFragment;
import android.preference.PreferenceManager;
import android.view.View;
import android.widget.Toast;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.zxing.integration.android.IntentIntegrator;
import com.google.zxing.integration.android.IntentResult;

import net.vector57.android.mrpc.MRPCActivity;

/**
 * Created by Alex Sherman on 7/15/2017.
 */

public class EnlightPreferenceActivity extends PreferenceActivity {

    private static final String SCAN_PROXY_QR_KEY = "MRPC_scan_proxy_qr";
    private MyPreferenceFragment preferenceFragment;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        preferenceFragment = new MyPreferenceFragment();
        getFragmentManager().beginTransaction().replace(android.R.id.content, preferenceFragment).commit();
        View content = findViewById(android.R.id.content);
        if (content != null) {
            ViewCompat.setOnApplyWindowInsetsListener(content, (v, windowInsets) -> {
                Insets bars = windowInsets.getInsets(
                        WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return WindowInsetsCompat.CONSUMED;
            });
        }
        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (controller != null) {
            controller.setAppearanceLightStatusBars(false);
            controller.setAppearanceLightNavigationBars(false);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        IntentResult result = IntentIntegrator.parseActivityResult(requestCode, resultCode, data);
        if (result == null) {
            super.onActivityResult(requestCode, resultCode, data);
            return;
        }
        String contents = result.getContents();
        if (contents == null) {
            return;
        }
        applyProxyQrPayload(contents);
    }

    private void applyProxyQrPayload(String contents) {
        try {
            JsonElement parsed = EnlightApp.Gson().fromJson(contents, JsonElement.class);
            if (parsed == null || !parsed.isJsonObject()) {
                Toast.makeText(this, "Invalid proxy QR code", Toast.LENGTH_LONG).show();
                return;
            }
            JsonObject obj = parsed.getAsJsonObject();
            boolean hasToken = obj.has("token") && obj.get("token").isJsonPrimitive();
            boolean hasUrl = obj.has("proxy_url") && obj.get("proxy_url").isJsonPrimitive();
            boolean hasHttps = obj.has("https") && obj.get("https").isJsonPrimitive();
            if (!hasToken && !hasUrl) {
                Toast.makeText(this, "QR code missing proxy token or URL", Toast.LENGTH_LONG).show();
                return;
            }

            SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
            SharedPreferences.Editor editor = prefs.edit();
            if (hasUrl) {
                String proxyUrl = obj.get("proxy_url").getAsString().trim();
                editor.putString(MRPCActivity.proxy_url_preference_key, proxyUrl);
                if (preferenceFragment != null) {
                    EditTextPreference p = (EditTextPreference) preferenceFragment.findPreference(MRPCActivity.proxy_url_preference_key);
                    if (p != null) p.setText(proxyUrl);
                }
            }
            if (hasHttps) {
                boolean isHttps = obj.get("https").getAsBoolean();
                editor.putBoolean(MRPCActivity.proxy_url_is_https_key, isHttps);
                if (preferenceFragment != null) {
                    CheckBoxPreference p = (CheckBoxPreference) preferenceFragment.findPreference(MRPCActivity.proxy_url_is_https_key);
                    if (p != null) p.setChecked(isHttps);
                }
            }
            if (hasToken) {
                String token = obj.get("token").getAsString().trim();
                editor.putString(MRPCActivity.proxy_url_api_key_key, token);
                if (preferenceFragment != null) {
                    EditTextPreference p = (EditTextPreference) preferenceFragment.findPreference(MRPCActivity.proxy_url_api_key_key);
                    if (p != null) p.setText(token);
                }
            }
            editor.apply();
            Toast.makeText(this, "Proxy settings updated", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "Invalid proxy QR code", Toast.LENGTH_LONG).show();
        }
    }

    public static class MyPreferenceFragment extends PreferenceFragment {
        @Override
        public void onCreate(final Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            addPreferencesFromResource(R.xml.preferences);
            Preference scanPref = findPreference(SCAN_PROXY_QR_KEY);
            if (scanPref != null) {
                scanPref.setOnPreferenceClickListener(preference -> {
                    IntentIntegrator integrator = new IntentIntegrator(getActivity());
                    integrator.setDesiredBarcodeFormats(IntentIntegrator.QR_CODE);
                    integrator.setPrompt("Scan MRPC Proxy QR");
                    integrator.setBeepEnabled(false);
                    integrator.setBarcodeImageEnabled(false);
                    integrator.initiateScan();
                    return true;
                });
            }
        }
    }
}
