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
import android.view.MotionEvent;
import android.view.View;

/**
 * Sculpted Filament dimmer slider: 8dp pill track with warm tungsten gradient fill and
 * a 16dp borderless glowing orb handle with outer ambient halo.
 */
public class DimmerSeekBar extends View {
    public interface OnProgressChangeListener {
        void onProgressChanged(DimmerSeekBar seekBar, int progress, boolean fromUser);
        void onStopTrackingTouch(DimmerSeekBar seekBar, int progress);
    }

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

    private final RectF trackRect = new RectF();
    private final Path trackClipPath = new Path();

    private int max = 100;
    private int progress = 0;
    private boolean dragging = false;
    private OnProgressChangeListener listener;

    public DimmerSeekBar(Context context) {
        this(context, null);
    }

    public DimmerSeekBar(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public DimmerSeekBar(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        density = context.getResources().getDisplayMetrics().density;
        trackHeight = 8f * density;
        orbRadius = 8f * density; // 16dp diameter
        haloRadius = 20f * density;
        desiredHeight = 40f * density;

        trackBgPaint.setStyle(Paint.Style.FILL);
        trackBgPaint.setColor(0xFF161514);

        trackRimPaint.setStyle(Paint.Style.STROKE);
        trackRimPaint.setStrokeWidth(1f * density);
        trackRimPaint.setColor(0x10FFFFFF);

        fillPaint.setStyle(Paint.Style.FILL);
        haloPaint.setStyle(Paint.Style.FILL);
        orbPaint.setStyle(Paint.Style.FILL);
    }

    public void setMax(int max) {
        this.max = Math.max(1, max);
        if (progress > this.max) {
            progress = this.max;
        }
        invalidate();
    }

    public int getMax() {
        return max;
    }

    public void setProgress(int progress) {
        int clamped = Math.max(0, Math.min(max, progress));
        if (this.progress != clamped) {
            this.progress = clamped;
            invalidate();
        }
    }

    public int getProgress() {
        return progress;
    }

    public void setOnProgressChangeListener(OnProgressChangeListener listener) {
        this.listener = listener;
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

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (trackRect.width() <= 0f) {
            return;
        }

        float radius = trackHeight / 2f;
        float fraction = (float) progress / (float) max;
        float thumbX = trackRect.left + fraction * trackRect.width();
        float thumbY = trackRect.centerY();

        // Base dark pill track
        canvas.drawRoundRect(trackRect, radius, radius, trackBgPaint);

        // Warm tungsten gradient fill clipped to pill track
        if (fraction > 0.001f) {
            float fillEnd = Math.max(trackRect.left + trackHeight, thumbX);
            fillPaint.setShader(new LinearGradient(
                    trackRect.left, 0f, fillEnd, 0f,
                    0x5CFFAC3E, 0xFFFFD48A,
                    Shader.TileMode.CLAMP
            ));
            canvas.save();
            canvas.clipPath(trackClipPath);
            canvas.drawRect(trackRect.left, trackRect.top, thumbX, trackRect.bottom, fillPaint);
            canvas.restore();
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

        // Soft outer ambient glow halo
        float glowScale = 0.35f + 0.65f * fraction;
        int haloInner = Color.argb(Math.round(92 * glowScale), 255, 196, 102);
        int haloMid = Color.argb(Math.round(28 * glowScale), 255, 160, 54);
        haloPaint.setShader(new RadialGradient(
                thumbX, thumbY, haloRadius,
                new int[]{haloInner, haloMid, Color.TRANSPARENT},
                new float[]{0f, 0.45f, 1f},
                Shader.TileMode.CLAMP
        ));
        canvas.drawCircle(thumbX, thumbY, haloRadius, haloPaint);

        // 16dp borderless glowing orb core (#fffcf5 -> #ffe0a3 -> #ffb852)
        int coreInner = fraction > 0.001f ? 0xFFFFFCF5 : 0xFF8B8478;
        int coreMid = fraction > 0.001f ? 0xFFFFE0A3 : 0xFF5D5850;
        int coreOuter = fraction > 0.001f ? 0xFFFFB852 : 0xFF393632;
        orbPaint.setShader(new RadialGradient(
                thumbX, thumbY, orbRadius,
                new int[]{coreInner, coreMid, coreOuter},
                new float[]{0f, 0.58f, 1f},
                Shader.TileMode.CLAMP
        ));
        canvas.drawCircle(thumbX, thumbY, orbRadius, orbPaint);
    }

    private void updateFromX(float x) {
        if (trackRect.width() <= 0f) {
            return;
        }
        float fraction = (x - trackRect.left) / trackRect.width();
        int next = Math.round(Math.max(0f, Math.min(1f, fraction)) * max);
        if (next != progress) {
            progress = next;
            invalidate();
            if (listener != null) {
                listener.onProgressChanged(this, progress, true);
            }
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled()) {
            return false;
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragging = true;
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                updateFromX(event.getX());
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragging) {
                    updateFromX(event.getX());
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (dragging) {
                    dragging = false;
                    if (listener != null) {
                        listener.onStopTrackingTouch(this, progress);
                    }
                }
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }
}
