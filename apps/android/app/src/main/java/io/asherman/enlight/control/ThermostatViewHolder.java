package io.asherman.enlight.control;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.preference.PreferenceManager;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.vector57.android.mrpc.AndroidMRPC;
import net.vector57.android.mrpc.MRPCActivity;

import java.util.Locale;

import io.asherman.enlight.R;
import io.asherman.enlight.control.drawable.ThermostatBarView;

public class ThermostatViewHolder extends ControlListAdapter.ControlViewHolder {
    private static final String PREF_USE_CELSIUS = "enlight_thermostat_use_celsius";
    private static final long STEPPER_SEND_DELAY_MS = 350L;
    private static final float MIN_SETPOINT_C = 10f;
    private static final float MAX_SETPOINT_C = 32f;
    private static final float AUTO_DEADBAND_C = 1.5f;

    private final TextView modeBadge;
    private final TextView unitToggle;
    private final TextView ambientView;
    private final TextView statusView;
    private final LinearLayout stepperGroup;
    private final TextView minusBtn;
    private final TextView plusBtn;
    private final LinearLayout targetBox;
    private final TextView targetView;
    private final TextView targetLabel;
    private final ThermostatBarView barView;
    private final TextView modeOffBtn;
    private final TextView modeHeatBtn;
    private final TextView modeCoolBtn;
    private final TextView modeAutoBtn;

    private final float density;
    private final int colorWarm;
    private final int colorCool;
    private final int colorSage;
    private final int colorHeading;
    private final int colorMuted;
    private final int colorDormant;
    private final int colorPillBg;
    private final int colorPillBorder;
    private final int colorHeatFill;
    private final int colorCoolFill;
    private final int colorAutoFill;
    private final int colorOffFill;

    private final Handler sendHandler = new Handler(Looper.getMainLooper());
    private Runnable pendingSend;

    private int systemMode = ThermostatBarView.MODE_OFF;
    private float ambientC = Float.NaN;
    private float heatC = 20f;
    private float coolC = 24f;
    private boolean hasState = false;
    private boolean useCelsius;
    private boolean autoEditingCool = false;
    private boolean interactive = true;

    public ThermostatViewHolder(View v) {
        super(v);
        Context ctx = v.getContext();
        density = ctx.getResources().getDisplayMetrics().density;

        modeBadge = v.findViewById(R.id.thermo_mode_badge);
        unitToggle = v.findViewById(R.id.thermo_unit_toggle);
        ambientView = v.findViewById(R.id.thermo_ambient);
        statusView = v.findViewById(R.id.thermo_status);
        stepperGroup = v.findViewById(R.id.thermo_stepper_group);
        minusBtn = v.findViewById(R.id.thermo_minus);
        plusBtn = v.findViewById(R.id.thermo_plus);
        targetBox = v.findViewById(R.id.thermo_target_box);
        targetView = v.findViewById(R.id.thermo_target);
        targetLabel = v.findViewById(R.id.thermo_target_label);
        barView = v.findViewById(R.id.thermo_bar);
        modeOffBtn = v.findViewById(R.id.thermo_mode_off);
        modeHeatBtn = v.findViewById(R.id.thermo_mode_heat);
        modeCoolBtn = v.findViewById(R.id.thermo_mode_cool);
        modeAutoBtn = v.findViewById(R.id.thermo_mode_auto);

        colorWarm = ContextCompat.getColor(ctx, R.color.filament_warm);
        colorCool = ContextCompat.getColor(ctx, R.color.thermo_cool);
        colorSage = ContextCompat.getColor(ctx, R.color.lock_sage);
        colorHeading = ContextCompat.getColor(ctx, R.color.text_heading);
        colorMuted = ContextCompat.getColor(ctx, R.color.text_muted);
        colorDormant = ContextCompat.getColor(ctx, R.color.text_state_off);
        colorPillBg = ContextCompat.getColor(ctx, R.color.thermo_pill_bg);
        colorPillBorder = ContextCompat.getColor(ctx, R.color.thermo_pill_border);
        colorHeatFill = ContextCompat.getColor(ctx, R.color.thermo_heat_fill);
        colorCoolFill = ContextCompat.getColor(ctx, R.color.thermo_cool_fill);
        colorAutoFill = ContextCompat.getColor(ctx, R.color.thermo_auto_fill);
        colorOffFill = ContextCompat.getColor(ctx, R.color.thermo_off_fill);

        useCelsius = PreferenceManager.getDefaultSharedPreferences(ctx)
                .getBoolean(PREF_USE_CELSIUS, false);

        stylePill(unitToggle, colorPillBg, colorPillBorder, 999f);
        stylePill(minusBtn, colorPillBg, colorPillBorder, 20f);
        stylePill(plusBtn, colorPillBg, colorPillBorder, 20f);

        unitToggle.setOnClickListener(view -> {
            if (!interactive) {
                return;
            }
            useCelsius = !useCelsius;
            PreferenceManager.getDefaultSharedPreferences(view.getContext())
                    .edit()
                    .putBoolean(PREF_USE_CELSIUS, useCelsius)
                    .apply();
            render();
        });

        targetBox.setOnClickListener(view -> {
            if (!interactive || systemMode != ThermostatBarView.MODE_AUTO) {
                return;
            }
            autoEditingCool = !autoEditingCool;
            render();
        });

        minusBtn.setOnClickListener(view -> stepSetpoint(-1));
        plusBtn.setOnClickListener(view -> stepSetpoint(1));

        modeOffBtn.setOnClickListener(view -> selectMode(ThermostatBarView.MODE_OFF));
        modeHeatBtn.setOnClickListener(view -> selectMode(ThermostatBarView.MODE_HEAT));
        modeCoolBtn.setOnClickListener(view -> selectMode(ThermostatBarView.MODE_COOL));
        modeAutoBtn.setOnClickListener(view -> selectMode(ThermostatBarView.MODE_AUTO));
    }

    private void stylePill(View view, int fillColor, int strokeColor, float radiusDp) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(fillColor);
        bg.setCornerRadius(radiusDp * density);
        bg.setStroke(Math.max(1, Math.round(density)), strokeColor);
        view.setBackground(bg);
    }

    private float cToF(float c) {
        return c * 9f / 5f + 32f;
    }

    private float fToC(float f) {
        return (f - 32f) * 5f / 9f;
    }

    private String formatTemp(float c) {
        if (Float.isNaN(c)) {
            return "--°";
        }
        if (useCelsius) {
            float rounded = Math.round(c * 2f) / 2f;
            if (Math.abs(rounded - Math.round(rounded)) < 0.05f) {
                return String.format(Locale.US, "%d°", Math.round(rounded));
            } else {
                return String.format(Locale.US, "%.1f°", rounded);
            }
        } else {
            return String.format(Locale.US, "%d°", Math.round(cToF(c)));
        }
    }

    private boolean isEditingCool() {
        return systemMode == ThermostatBarView.MODE_COOL
                || (systemMode == ThermostatBarView.MODE_AUTO && autoEditingCool);
    }

    private void stepSetpoint(int deltaSteps) {
        if (!interactive || item == null || systemMode == ThermostatBarView.MODE_OFF) {
            return;
        }
        itemView.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        boolean editingCool = isEditingCool();
        float currentC = editingCool ? coolC : heatC;
        float nextC;
        if (useCelsius) {
            nextC = Math.round((currentC + deltaSteps * 0.5f) * 2f) / 2f;
        } else {
            int nextF = Math.round(cToF(currentC)) + deltaSteps;
            nextC = Math.round(fToC(nextF) * 100f) / 100f;
        }
        nextC = Math.max(MIN_SETPOINT_C, Math.min(MAX_SETPOINT_C, nextC));

        if (editingCool) {
            coolC = nextC;
            if (systemMode == ThermostatBarView.MODE_AUTO && heatC > coolC - AUTO_DEADBAND_C) {
                heatC = Math.max(MIN_SETPOINT_C, coolC - AUTO_DEADBAND_C);
            }
        } else {
            heatC = nextC;
            if (systemMode == ThermostatBarView.MODE_AUTO && coolC < heatC + AUTO_DEADBAND_C) {
                coolC = Math.min(MAX_SETPOINT_C, heatC + AUTO_DEADBAND_C);
            }
        }
        hasState = true;
        render();

        final JsonObject patch = new JsonObject();
        if (editingCool) {
            patch.addProperty("occupiedCoolingSetpointC", coolC);
            if (systemMode == ThermostatBarView.MODE_AUTO) {
                patch.addProperty("occupiedHeatingSetpointC", heatC);
            }
        } else {
            patch.addProperty("occupiedHeatingSetpointC", heatC);
            if (systemMode == ThermostatBarView.MODE_AUTO) {
                patch.addProperty("occupiedCoolingSetpointC", coolC);
            }
        }
        scheduleWrite(patch, STEPPER_SEND_DELAY_MS);
    }

    private void selectMode(int nextMode) {
        if (!interactive || item == null || systemMode == nextMode) {
            return;
        }
        itemView.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        systemMode = nextMode;
        hasState = true;
        render();

        JsonObject patch = new JsonObject();
        patch.addProperty("systemMode", nextMode);
        scheduleWrite(patch, 0L);
    }

    private JsonObject buildStateJson() {
        JsonObject obj = new JsonObject();
        if (!Float.isNaN(ambientC)) {
            obj.addProperty("localTemperatureC", ambientC);
        }
        obj.addProperty("occupiedHeatingSetpointC", heatC);
        obj.addProperty("occupiedCoolingSetpointC", coolC);
        obj.addProperty("systemMode", systemMode);
        return obj;
    }

    private void scheduleWrite(final JsonObject patch, long delayMs) {
        if (pendingSend != null) {
            sendHandler.removeCallbacks(pendingSend);
        }
        final String path = item.path;
        ControlStateStore.recordWrite(itemView.getContext(), path, buildStateJson());
        pendingSend = () -> {
            pendingSend = null;
            AndroidMRPC mrpc = MRPCActivity.mrpc();
            if (mrpc != null) {
                mrpc.RPC(path, patch, null, true);
            }
        };
        if (delayMs <= 0L) {
            pendingSend.run();
        } else {
            sendHandler.postDelayed(pendingSend, delayMs);
        }
    }

    private void renderModeButton(TextView btn, boolean active, int activeFill, int activeColor) {
        if (active) {
            stylePill(btn, activeFill, activeColor, 8f);
            btn.setTextColor(activeColor);
        } else {
            stylePill(btn, colorPillBg, colorPillBorder, 8f);
            btn.setTextColor(colorMuted);
        }
    }

    private void render() {
        unitToggle.setText(useCelsius ? "°C" : "°F");
        ambientView.setText(formatTemp(ambientC));

        boolean isOff = systemMode == ThermostatBarView.MODE_OFF;
        boolean isHeat = systemMode == ThermostatBarView.MODE_HEAT;
        boolean isCool = systemMode == ThermostatBarView.MODE_COOL;
        boolean isAuto = systemMode == ThermostatBarView.MODE_AUTO;

        if (isHeat) {
            modeBadge.setText("HEAT");
            modeBadge.setTextColor(colorWarm);
            stylePill(modeBadge, colorHeatFill, colorWarm, 999f);
        } else if (isCool) {
            modeBadge.setText("COOL");
            modeBadge.setTextColor(colorCool);
            stylePill(modeBadge, colorCoolFill, colorCool, 999f);
        } else if (isAuto) {
            modeBadge.setText("AUTO");
            modeBadge.setTextColor(colorSage);
            stylePill(modeBadge, colorAutoFill, colorSage, 999f);
        } else {
            modeBadge.setText("OFF");
            modeBadge.setTextColor(colorMuted);
            stylePill(modeBadge, colorOffFill, colorPillBorder, 999f);
        }

        if (!hasState) {
            statusView.setText("Waiting for thermostat...");
        } else if (isHeat) {
            statusView.setText("Target " + formatTemp(heatC) + " · Heating");
        } else if (isCool) {
            statusView.setText("Target " + formatTemp(coolC) + " · Cooling");
        } else if (isAuto) {
            statusView.setText("Heat " + formatTemp(heatC) + " · Cool " + formatTemp(coolC));
        } else {
            statusView.setText("System off");
        }

        stepperGroup.setAlpha(isOff ? 0.35f : 1.0f);
        minusBtn.setEnabled(interactive && !isOff);
        plusBtn.setEnabled(interactive && !isOff);

        if (isOff) {
            targetView.setText("--°");
            targetView.setTextColor(colorDormant);
            targetLabel.setText("OFF");
            targetLabel.setTextColor(colorDormant);
        } else if (isCool || (isAuto && autoEditingCool)) {
            targetView.setText(formatTemp(coolC));
            targetView.setTextColor(colorCool);
            targetLabel.setText(isAuto ? "COOL ▾" : "COOL");
            targetLabel.setTextColor(colorCool);
        } else {
            targetView.setText(formatTemp(heatC));
            targetView.setTextColor(colorWarm);
            targetLabel.setText(isAuto ? "HEAT ▾" : "HEAT");
            targetLabel.setTextColor(colorWarm);
        }

        renderModeButton(modeOffBtn, isOff, colorOffFill, colorHeading);
        renderModeButton(modeHeatBtn, isHeat, colorHeatFill, colorWarm);
        renderModeButton(modeCoolBtn, isCool, colorCoolFill, colorCool);
        renderModeButton(modeAutoBtn, isAuto, colorAutoFill, colorSage);

        barView.setThermostatState(systemMode, ambientC, heatC, coolC);
    }

    private float readFloat(JsonObject obj, String key, float fallback) {
        if (obj.has(key) && obj.get(key).isJsonPrimitive() && obj.get(key).getAsJsonPrimitive().isNumber()) {
            return obj.get(key).getAsFloat();
        }
        return fallback;
    }

    @Override
    protected void setControlItemValue(JsonElement value) {
        super.setControlItemValue(value);
        if (value != null && value.isJsonObject()) {
            JsonObject obj = value.getAsJsonObject();
            ambientC = readFloat(obj, "localTemperatureC", ambientC);
            heatC = readFloat(obj, "occupiedHeatingSetpointC", heatC);
            coolC = readFloat(obj, "occupiedCoolingSetpointC", coolC);
            if (obj.has("systemMode") && obj.get("systemMode").isJsonPrimitive()
                    && obj.get("systemMode").getAsJsonPrimitive().isNumber()) {
                systemMode = obj.get("systemMode").getAsInt();
            }
            hasState = true;
        }
        render();
    }

    @Override
    public void setReorderMode(boolean enabled) {
        super.setReorderMode(enabled);
        interactive = !enabled;
        render();
    }
}
