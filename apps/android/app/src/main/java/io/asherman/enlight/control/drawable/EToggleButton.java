package io.asherman.enlight.control.drawable;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import androidx.core.content.ContextCompat;

import io.asherman.enlight.R;

/**
 * Created by Alex Sherman on 2/25/2017.
 */

public class EToggleButton extends EButton {
    private boolean value;
    private int activeFillColor;
    private int activePressedFillColor;
    private int inactiveFillColor;
    private int brightGreenColor;
    private Paint activePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Paint inactivePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    CheckChangeListener listener;

    public EToggleButton(Context context) {
        this(context, null);
    }

    public EToggleButton(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public EToggleButton(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        TypedArray a = context.obtainStyledAttributes(attrs, R.styleable.EToggleButton, defStyleAttr, 0);
        activeFillColor = a.getColor(R.styleable.EToggleButton_colorToggleActive,
                ContextCompat.getColor(context, R.color.green_active_fill));
        inactiveFillColor = a.getColor(R.styleable.EToggleButton_colorToggleInactive,
                ContextCompat.getColor(context, R.color.bg_card));
        a.recycle();

        activePressedFillColor = ContextCompat.getColor(context, R.color.green_primary);
        brightGreenColor = ContextCompat.getColor(context, R.color.green_bright);

        activePaint.setStyle(Paint.Style.FILL);
        activePaint.setColor(activeFillColor);
        activePaint.setShadowLayer(8f * density, 0, 0, 0x660cce61);

        inactivePaint.setStyle(Paint.Style.FILL);
        inactivePaint.setColor(inactiveFillColor);
        inactivePaint.setShadowLayer(6f * density, 0, 3f * density, 0x55000000);

        setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View view) {
                setChecked(!isChecked());
            }
        });
        updateVisualState();
    }

    public boolean isChecked() {
        return value;
    }

    @Override
    protected void updateVisualState() {
        if (activePaint == null || inactivePaint == null) return;
        if (value) {
            activePaint.setColor(isPressed() ? activePressedFillColor : activeFillColor);
            paint = activePaint;
            borderPaint.setColor(brightGreenColor);
            borderPaint.setStrokeWidth(1.5f * density);
            accentBarPaint.setColor(brightGreenColor);
            textPaint.setColor(Color.WHITE);
            subtitlePaint.setColor(brightGreenColor);
        } else {
            inactivePaint.setColor(isPressed() ? pressedFillColor : inactiveFillColor);
            paint = inactivePaint;
            borderPaint.setColor(defaultBorderColor);
            borderPaint.setStrokeWidth(1f * density);
            accentBarPaint.setColor(defaultAccentColor);
            textPaint.setColor(defaultTextColor);
            subtitlePaint.setColor(mutedTextColor);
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
