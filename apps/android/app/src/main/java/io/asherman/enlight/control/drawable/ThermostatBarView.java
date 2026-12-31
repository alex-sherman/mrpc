package io.asherman.enlight.control.drawable;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

/**
 * Sculpted Filament thermostat range bar showing ambient temperature relative to target setpoint(s).
 */
public class ThermostatBarView extends View {
    public static final int MODE_OFF = 0;
    public static final int MODE_AUTO = 1;
    public static final int MODE_COOL = 3;
    public static final int MODE_HEAT = 4;

    private static final float MIN_C = 10f;
    private static final float MAX_C = 32f;

    private final float density;
    private final float trackHeight;
    private final float orbRadius;
    private final float haloRadius;
    private final float desiredHeight;

    private final Paint trackBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint orbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ambientPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF trackRect = new RectF();
    private final Path trackClipPath = new Path();

    private int mode = MODE_OFF;
    private float ambientC = Float.NaN;
    private float heatC = Float.NaN;
    private float coolC = Float.NaN;

    public ThermostatBarView(Context context) {
        this(context, null);
    }

    public ThermostatBarView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public ThermostatBarView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        density = context.getResources().getDisplayMetrics().density;
        trackHeight = 6f * density;
        orbRadius = 6.5f * density;
        haloRadius = 15f * density;
        desiredHeight = 24f * density;

        trackBgPaint.setStyle(Paint.Style.FILL);
        trackBgPaint.setColor(0xFF161514);

        trackRimPaint.setStyle(Paint.Style.STROKE);
        trackRimPaint.setStrokeWidth(1f * density);
        trackRimPaint.setColor(0x10FFFFFF);

        fillPaint.setStyle(Paint.Style.FILL);
        haloPaint.setStyle(Paint.Style.FILL);
        orbPaint.setStyle(Paint.Style.FILL);

        ambientPaint.setStyle(Paint.Style.FILL);
        ambientPaint.setColor(0xFFF7F4EE);
    }

    public void setThermostatState(int mode, float ambientC, float heatC, float coolC) {
        this.mode = mode;
        this.ambientC = ambientC;
        this.heatC = heatC;
        this.coolC = coolC;
        invalidate();
    }

    private float tempToX(float tempC) {
        float fraction = (tempC - MIN_C) / (MAX_C - MIN_C);
        float clamped = Math.max(0f, Math.min(1f, fraction));
        return trackRect.left + clamped * trackRect.width();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height = resolveSize(Math.round(desiredHeight), heightMeasureSpec);
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        float inset = orbRadius;
        float left = getPaddingLeft() + inset;
        float right = Math.max(left + 1f, w - getPaddingRight() - inset);
        float cy = h / 2f;
        trackRect.set(left, cy - trackHeight / 2f, right, cy + trackHeight / 2f);
        trackClipPath.reset();
        trackClipPath.addRoundRect(trackRect, trackHeight / 2f, trackHeight / 2f, Path.Direction.CW);
    }

    private void drawOrb(Canvas canvas, float cx, float cy, int r, int g, int b, int coreInner, int coreMid, int coreOuter) {
        haloPaint.setShader(new RadialGradient(
                cx, cy, haloRadius,
                new int[]{Color.argb(84, r, g, b), Color.argb(24, r, g, b), Color.TRANSPARENT},
                new float[]{0f, 0.45f, 1f},
                Shader.TileMode.CLAMP
        ));
        canvas.drawCircle(cx, cy, haloRadius, haloPaint);

        orbPaint.setShader(new RadialGradient(
                cx, cy, orbRadius,
                new int[]{coreInner, coreMid, coreOuter},
                new float[]{0f, 0.58f, 1f},
                Shader.TileMode.CLAMP
        ));
        canvas.drawCircle(cx, cy, orbRadius, orbPaint);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (trackRect.width() <= 0f) {
            return;
        }

        float radius = trackHeight / 2f;
        float cy = trackRect.centerY();

        // Base dark pill track
        canvas.drawRoundRect(trackRect, radius, radius, trackBgPaint);

        // Mode-specific band fill
        if (mode == MODE_HEAT && !Float.isNaN(heatC)) {
            float targetX = tempToX(heatC);
            float startX = Float.isNaN(ambientC) ? trackRect.left : Math.min(tempToX(ambientC), targetX);
            float endX = Float.isNaN(ambientC) ? targetX : Math.max(tempToX(ambientC), targetX);
            if (endX - startX > 1f) {
                fillPaint.setShader(new LinearGradient(
                        startX, 0f, endX, 0f,
                        0x5CFFAC3E, 0xFFFFD48A,
                        Shader.TileMode.CLAMP
                ));
                canvas.save();
                canvas.clipPath(trackClipPath);
                canvas.drawRect(startX, trackRect.top, endX, trackRect.bottom, fillPaint);
                canvas.restore();
            }
        } else if (mode == MODE_COOL && !Float.isNaN(coolC)) {
            float targetX = tempToX(coolC);
            float startX = Float.isNaN(ambientC) ? targetX : Math.min(tempToX(ambientC), targetX);
            float endX = Float.isNaN(ambientC) ? trackRect.right : Math.max(tempToX(ambientC), targetX);
            if (endX - startX > 1f) {
                fillPaint.setShader(new LinearGradient(
                        startX, 0f, endX, 0f,
                        0xFF6EC6FF, 0x5C3EA8FF,
                        Shader.TileMode.CLAMP
                ));
                canvas.save();
                canvas.clipPath(trackClipPath);
                canvas.drawRect(startX, trackRect.top, endX, trackRect.bottom, fillPaint);
                canvas.restore();
            }
        } else if (mode == MODE_AUTO && !Float.isNaN(heatC) && !Float.isNaN(coolC)) {
            float leftX = Math.min(tempToX(heatC), tempToX(coolC));
            float rightX = Math.max(tempToX(heatC), tempToX(coolC));
            if (rightX - leftX > 1f) {
                fillPaint.setShader(new LinearGradient(
                        leftX, 0f, rightX, 0f,
                        0x99FFD48A, 0x996EC6FF,
                        Shader.TileMode.CLAMP
                ));
                canvas.save();
                canvas.clipPath(trackClipPath);
                canvas.drawRect(leftX, trackRect.top, rightX, trackRect.bottom, fillPaint);
                canvas.restore();
            }
        }

        // Subtle 1dp rim
        float halfStroke = trackRimPaint.getStrokeWidth() / 2f;
        canvas.drawRoundRect(
                trackRect.left + halfStroke,
                trackRect.top + halfStroke,
                trackRect.right - halfStroke,
                trackRect.bottom - halfStroke,
                radius - halfStroke,
                radius - halfStroke,
                trackRimPaint
        );

        // Ambient tick marker
        if (!Float.isNaN(ambientC)) {
            float ax = tempToX(ambientC);
            float tickW = 2f * density;
            float tickH = 12f * density;
            ambientPaint.setAlpha(mode == MODE_OFF ? 140 : 230);
            canvas.drawRoundRect(
                    ax - tickW / 2f,
                    cy - tickH / 2f,
                    ax + tickW / 2f,
                    cy + tickH / 2f,
                    tickW / 2f,
                    tickW / 2f,
                    ambientPaint
            );
        }

        // Glowing target orb(s)
        if (mode == MODE_HEAT && !Float.isNaN(heatC)) {
            drawOrb(canvas, tempToX(heatC), cy, 255, 196, 102, 0xFFFFFCF5, 0xFFFFE0A3, 0xFFFFB852);
        } else if (mode == MODE_COOL && !Float.isNaN(coolC)) {
            drawOrb(canvas, tempToX(coolC), cy, 110, 198, 255, 0xFFF2FAFF, 0xFF9EDBFF, 0xFF4AA8F0);
        } else if (mode == MODE_AUTO) {
            if (!Float.isNaN(heatC)) {
                drawOrb(canvas, tempToX(heatC), cy, 255, 196, 102, 0xFFFFFCF5, 0xFFFFE0A3, 0xFFFFB852);
            }
            if (!Float.isNaN(coolC)) {
                drawOrb(canvas, tempToX(coolC), cy, 110, 198, 255, 0xFFF2FAFF, 0xFF9EDBFF, 0xFF4AA8F0);
            }
        }
    }
}
