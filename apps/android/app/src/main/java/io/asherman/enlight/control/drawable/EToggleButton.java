package io.asherman.enlight.control.drawable;

import android.content.Context;
import android.graphics.Canvas;
import android.util.AttributeSet;

import androidx.core.content.ContextCompat;

import io.asherman.enlight.R;

/**
 * Sculpted Filament toggle cell: Warm Tungsten bloom for lights, Sage bloom for locks,
 * quiet dormant OLED dark state when off/unlocked.
 */
public class EToggleButton extends EButton {
    private boolean value;
    private boolean lockMode;

    private final int warmFilament;
    private final int warmName;
    private final int warmState;

    private final int sageFilament;
    private final int sageName;
    private final int sageState;

    private final int dormantFilament;
    private final int dormantName;
    private final int dormantState;

    private CheckChangeListener listener;

    public EToggleButton(Context context) {
        this(context, null);
    }

    public EToggleButton(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public EToggleButton(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);

        warmFilament = ContextCompat.getColor(context, R.color.filament_warm);
        warmName = ContextCompat.getColor(context, R.color.filament_warm_text);
        warmState = ContextCompat.getColor(context, R.color.filament_warm_label);

        sageFilament = ContextCompat.getColor(context, R.color.lock_sage);
        sageName = ContextCompat.getColor(context, R.color.lock_sage_text);
        sageState = ContextCompat.getColor(context, R.color.lock_sage_label);

        dormantFilament = ContextCompat.getColor(context, R.color.filament_dormant);
        dormantName = ContextCompat.getColor(context, R.color.text_dormant);
        dormantState = ContextCompat.getColor(context, R.color.text_state_off);

        setOnClickListener(view -> setChecked(!isChecked()));
        updateVisualState();
    }

    @Override
    protected boolean isMomentaryButton() {
        return false;
    }

    public boolean isChecked() {
        return value;
    }

    public void setLockMode(boolean isLock) {
        if (this.lockMode != isLock) {
            this.lockMode = isLock;
            updateVisualState();
            invalidate();
        }
    }

    public boolean isLockMode() {
        return lockMode;
    }

    @Override
    protected void updateVisualState() {
        if (value) {
            if (lockMode) {
                nameColor = sageName;
                stateColor = sageState;
                setSubtitle("Locked");
            } else {
                nameColor = warmName;
                stateColor = warmState;
                setSubtitle("On");
            }
        } else {
            nameColor = warmName;
            stateColor = dormantState;
            setSubtitle(lockMode ? "Unlocked" : "Off");
        }
    }

    @Override
    protected int getEffectiveNameColor() {
        return nameColor;
    }

    @Override
    protected int getEffectiveStateColor() {
        return stateColor;
    }

    @Override
    protected void drawBackgroundAndFilament(Canvas canvas) {
        float fx = getFilamentX();
        float fy = getFilamentY();

        if (value) {
            float bloomRadius = Math.max(getWidth(), getHeight()) * (lockMode ? 0.68f : 0.80f);
            if (lockMode) {
                // Sage pinpoint corner bloom: rgba(100,224,158,0.26) -> rgba(72,190,126,0.05) -> transparent
                drawRadialBloom(canvas, fx, fy, 0x4264E09E, 0x0D48BE7E, bloomRadius);
                drawFilamentGlow(canvas, fx, fy, sageFilament, 0x776EE7A8, 0x1E48BE7E);
            } else {
                // Warm tungsten corner bloom: rgba(255,198,108,0.32) -> rgba(255,160,54,0.06) -> transparent
                drawRadialBloom(canvas, fx, fy, 0x52FFC66C, 0x0FFFA036, bloomRadius);
                drawFilamentGlow(canvas, fx, fy, warmFilament, 0x88FFD48A, 0x24FFA036);
            }
        } else {
            filamentPaint.setColor(dormantFilament);
            canvas.drawCircle(fx, fy, filamentRadius, filamentPaint);
        }
    }

    public void setChecked(boolean value) {
        this.value = value;
        updateVisualState();
        invalidate();
        if (listener != null) {
            listener.onCheckedChanged(this, this.value);
        }
    }

    public interface CheckChangeListener {
        void onCheckedChanged(EToggleButton buttonView, boolean isChecked);
    }

    public void setOnCheckedChangeListener(CheckChangeListener listener) {
        this.listener = listener;
    }
}
