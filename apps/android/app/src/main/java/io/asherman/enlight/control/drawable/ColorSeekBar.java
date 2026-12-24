package io.asherman.enlight.control.drawable;

import android.content.Context;
import android.content.res.TypedArray;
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

import io.asherman.enlight.R;

/**
 * Sculpted Filament color spectrum slider: 8dp pill spectrum track at ~84% opacity with
 * subtle 1dp rim and a 16dp borderless active-hue glowing orb handle.
 */
public class ColorSeekBar extends View {
    private int[] colorSeeds = new int[]{
            0xFFFF4B4B, 0xFFFF9A3C, 0xFFFFD48A, 0xFFFFF6E6,
            0xFF6EE7A8, 0xFF47D7FF, 0xFF5E7BFF, 0xFFB96BFF, 0xFFFF5DA8
    };

    private final float density;
    private final float trackHeight;
    private final float orbRadius;
    private final float haloRadius;
    private final float desiredHeight;

    private final Paint trackBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint spectrumPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint orbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF trackRect = new RectF();
    private final Path trackClipPath = new Path();

    private int maxPosition = 100;
    private int colorBarPosition = 25;
    private boolean dragging = false;
    private OnColorChangeListener listener;

    public interface OnColorChangeListener {
        void onColorChangeListener(int colorBarPosition, int color, boolean finalCommit);
    }

    public ColorSeekBar(Context context) {
        this(context, null);
    }

    public ColorSeekBar(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public ColorSeekBar(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        density = context.getResources().getDisplayMetrics().density;
        trackHeight = 8f * density;
        orbRadius = 8f * density; // 16dp diameter
        haloRadius = 20f * density;
        desiredHeight = 40f * density;

        TypedArray a = context.obtainStyledAttributes(attrs, R.styleable.ColorSeekBar, defStyleAttr, 0);
        int colorsId = a.getResourceId(R.styleable.ColorSeekBar_colorSeeds, 0);
        maxPosition = Math.max(1, a.getInteger(R.styleable.ColorSeekBar_maxPosition, 100));
        colorBarPosition = a.getInteger(R.styleable.ColorSeekBar_colorBarPosition, 25);
        a.recycle();

        if (colorsId != 0) {
            int[] loaded = getColorsById(context, colorsId);
            if (loaded.length >= 2) {
                colorSeeds = loaded;
            }
        }

        trackBgPaint.setStyle(Paint.Style.FILL);
        trackBgPaint.setColor(0xFF161514);

        spectrumPaint.setStyle(Paint.Style.FILL);
        spectrumPaint.setAlpha(214); // ~84% opacity

        trackRimPaint.setStyle(Paint.Style.STROKE);
        trackRimPaint.setStrokeWidth(1f * density);
        trackRimPaint.setColor(0x10FFFFFF);

        haloPaint.setStyle(Paint.Style.FILL);
        orbPaint.setStyle(Paint.Style.FILL);
    }

    private int[] getColorsById(Context context, int id) {
        TypedArray typedArray = context.getResources().obtainTypedArray(id);
        int[] colors = new int[typedArray.length()];
        for (int j = 0; j < typedArray.length(); j++) {
            colors[j] = typedArray.getColor(j, Color.WHITE);
        }
        typedArray.recycle();
        return colors;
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

        spectrumPaint.setShader(new LinearGradient(
                trackRect.left, 0f, trackRect.right, 0f,
                colorSeeds, null, Shader.TileMode.CLAMP
        ));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (trackRect.width() <= 0f) {
            return;
        }

        float radius = trackHeight / 2f;
        float fraction = (float) colorBarPosition / (float) maxPosition;
        float thumbX = trackRect.left + fraction * trackRect.width();
        float thumbY = trackRect.centerY();

        // Dark base + spectrum track at ~84% opacity
        canvas.drawRoundRect(trackRect, radius, radius, trackBgPaint);
        canvas.save();
        canvas.clipPath(trackClipPath);
        canvas.drawRect(trackRect, spectrumPaint);
        canvas.restore();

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

        int activeColor = getColor();
        int r = Color.red(activeColor);
        int g = Color.green(activeColor);
        int b = Color.blue(activeColor);

        // Soft outer ambient glow halo in active hue
        haloPaint.setShader(new RadialGradient(
                thumbX, thumbY, haloRadius,
                new int[]{
                        Color.argb(110, r, g, b),
                        Color.argb(30, r, g, b),
                        Color.TRANSPARENT
                },
                new float[]{0f, 0.45f, 1f},
                Shader.TileMode.CLAMP
        ));
        canvas.drawCircle(thumbX, thumbY, haloRadius, haloPaint);

        // 16dp borderless glowing orb with active-hue radial core
        int brightCenter = Color.rgb(
                r + Math.round((255 - r) * 0.65f),
                g + Math.round((255 - g) * 0.65f),
                b + Math.round((255 - b) * 0.65f)
        );
        int deeperEdge = Color.rgb(
                Math.round(r * 0.82f),
                Math.round(g * 0.82f),
                Math.round(b * 0.82f)
        );
        orbPaint.setShader(new RadialGradient(
                thumbX, thumbY, orbRadius,
                new int[]{brightCenter, activeColor, deeperEdge},
                new float[]{0f, 0.6f, 1f},
                Shader.TileMode.CLAMP
        ));
        canvas.drawCircle(thumbX, thumbY, orbRadius, orbPaint);
    }

    private void updateFromX(float x) {
        if (trackRect.width() <= 0f) {
            return;
        }
        float fraction = (x - trackRect.left) / trackRect.width();
        int next = Math.round(Math.max(0f, Math.min(1f, fraction)) * maxPosition);
        if (next != colorBarPosition) {
            colorBarPosition = next;
            invalidate();
            if (listener != null) {
                listener.onColorChangeListener(colorBarPosition, getColor(), false);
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
                        listener.onColorChangeListener(colorBarPosition, getColor(), true);
                    }
                }
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    public int getColor() {
        return pickColor((float) colorBarPosition / (float) maxPosition);
    }

    private int pickColor(float unit) {
        if (unit <= 0f) {
            return colorSeeds[0];
        }
        if (unit >= 1f) {
            return colorSeeds[colorSeeds.length - 1];
        }
        float pos = unit * (colorSeeds.length - 1);
        int i = (int) pos;
        float t = pos - i;
        int c0 = colorSeeds[i];
        int c1 = colorSeeds[i + 1];
        int r = Math.round(Color.red(c0) + t * (Color.red(c1) - Color.red(c0)));
        int g = Math.round(Color.green(c0) + t * (Color.green(c1) - Color.green(c0)));
        int b = Math.round(Color.blue(c0) + t * (Color.blue(c1) - Color.blue(c0)));
        return Color.rgb(r, g, b);
    }

    public void setColorQuiet(int targetColor) {
        int tr = Color.red(targetColor);
        int tg = Color.green(targetColor);
        int tb = Color.blue(targetColor);
        int bestPos = colorBarPosition;
        int bestDist = Integer.MAX_VALUE;
        for (int p = 0; p <= maxPosition; p++) {
            int c = pickColor((float) p / (float) maxPosition);
            int dr = Color.red(c) - tr;
            int dg = Color.green(c) - tg;
            int db = Color.blue(c) - tb;
            int dist = dr * dr + dg * dg + db * db;
            if (dist < bestDist) {
                bestDist = dist;
                bestPos = p;
            }
        }
        colorBarPosition = bestPos;
        invalidate();
    }

    public void setOnColorChangeListener(OnColorChangeListener listener) {
        this.listener = listener;
    }
}
