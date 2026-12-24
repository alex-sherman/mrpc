package io.asherman.enlight.control.drawable;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import androidx.core.content.ContextCompat;

import io.asherman.enlight.R;

import java.util.ArrayList;

/**
 * Sculpted Filament cardless crossgrid cell (base for momentary buttons and toggles).
 */
public class EButton extends View {
    protected float density;
    protected float scaledDensity;
    protected float padH;
    protected float padV;
    protected float filamentRadius;
    protected float cellHeightPx;

    protected final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    protected final Paint bloomPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    protected final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    protected final Paint filamentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    protected final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    protected final TextPaint namePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    protected final TextPaint statePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    protected int bgCanvasColor;
    protected int nameColor;
    protected int stateColor;

    private String text;
    private String subtitle = "Action";
    private float pulseAlpha = 0f;
    private ValueAnimator pulseAnimator;

    public EButton(Context context) {
        this(context, null);
    }

    public EButton(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public EButton(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        density = context.getResources().getDisplayMetrics().density;
        scaledDensity = context.getResources().getDisplayMetrics().scaledDensity;
        padH = 16f * density;
        padV = 14f * density;
        filamentRadius = 3.5f * density; // 7dp diameter
        cellHeightPx = 86f * density;

        bgCanvasColor = ContextCompat.getColor(context, R.color.bg_canvas);
        nameColor = ContextCompat.getColor(context, R.color.filament_warm_text);
        stateColor = ContextCompat.getColor(context, R.color.filament_warm_text);

        bgPaint.setStyle(Paint.Style.FILL);
        bgPaint.setColor(bgCanvasColor);

        bloomPaint.setStyle(Paint.Style.FILL);
        haloPaint.setStyle(Paint.Style.FILL);

        filamentPaint.setStyle(Paint.Style.FILL);

        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(1.5f * density);
        ringPaint.setColor(0xFF484642);

        Typeface mediumTypeface = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        namePaint.setColor(nameColor);
        namePaint.setTextSize(14f * scaledDensity);
        namePaint.setTypeface(mediumTypeface);
        namePaint.setLetterSpacing(-0.015f);
        namePaint.setTextAlign(Paint.Align.LEFT);

        statePaint.setColor(stateColor);
        statePaint.setTextSize(11f * scaledDensity);
        statePaint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        statePaint.setTextAlign(Paint.Align.LEFT);

        setClickable(true);
    }

    public void setText(String text) {
        this.text = text;
        invalidate();
    }

    public String getText() {
        return this.text;
    }

    public void setSubtitle(String subtitle) {
        this.subtitle = subtitle;
        invalidate();
    }

    public String getSubtitle() {
        return this.subtitle;
    }

    protected boolean isMomentaryButton() {
        return true;
    }

    @Override
    public boolean performClick() {
        if (isMomentaryButton()) {
            triggerPulse();
        }
        return super.performClick();
    }

    protected void triggerPulse() {
        if (pulseAnimator != null) {
            pulseAnimator.cancel();
        }
        pulseAnimator = ValueAnimator.ofFloat(1f, 0f);
        pulseAnimator.setDuration(380L);
        pulseAnimator.setInterpolator(new DecelerateInterpolator(1.6f));
        pulseAnimator.addUpdateListener(anim -> {
            pulseAlpha = (float) anim.getAnimatedValue();
            invalidate();
        });
        pulseAnimator.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (pulseAnimator != null) {
            pulseAnimator.cancel();
            pulseAnimator = null;
        }
    }

    @Override
    protected void drawableStateChanged() {
        super.drawableStateChanged();
        updateVisualState();
        invalidate();
    }

    protected void updateVisualState() {
        // Subclasses override for lit/dormant state styling.
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int desiredHeight = Math.round(cellHeightPx);
        int height = resolveSize(desiredHeight, heightMeasureSpec);
        setMeasuredDimension(width, height);
    }

    protected float getFilamentX() {
        return getWidth() - padH - filamentRadius;
    }

    protected float getFilamentY() {
        return padV + filamentRadius + 1.5f * density;
    }

    protected void drawRadialBloom(Canvas canvas, float cx, float cy, int innerColor, int midColor, float radius) {
        if (radius <= 0f) {
            return;
        }
        bloomPaint.setShader(new RadialGradient(
                cx, cy, radius,
                new int[]{innerColor, midColor, Color.TRANSPARENT},
                new float[]{0f, 0.44f, 1f},
                Shader.TileMode.CLAMP
        ));
        canvas.drawRect(0f, 0f, getWidth(), getHeight(), bloomPaint);
    }

    protected void drawFilamentGlow(Canvas canvas, float cx, float cy, int coreColor, int haloInner, int haloMid) {
        float haloRadius = 15f * density;
        haloPaint.setShader(new RadialGradient(
                cx, cy, haloRadius,
                new int[]{haloInner, haloMid, Color.TRANSPARENT},
                new float[]{0f, 0.45f, 1f},
                Shader.TileMode.CLAMP
        ));
        canvas.drawCircle(cx, cy, haloRadius, haloPaint);

        filamentPaint.setColor(coreColor);
        canvas.drawCircle(cx, cy, filamentRadius, filamentPaint);
    }

    protected void drawBackgroundAndFilament(Canvas canvas) {
        float fx = getFilamentX();
        float fy = getFilamentY();
        float effectivePulse = Math.max(pulseAlpha, isPressed() ? 0.65f : 0f);

        if (effectivePulse > 0.01f) {
            int inner = Color.argb(Math.round(56 * effectivePulse), 255, 255, 255);
            int mid = Color.argb(Math.round(12 * effectivePulse), 255, 255, 255);
            float bloomRadius = Math.max(getWidth(), getHeight()) * 0.78f;
            drawRadialBloom(canvas, fx, fy, inner, mid, bloomRadius);

            int haloInner = Color.argb(Math.round(150 * effectivePulse), 255, 255, 255);
            int haloMid = Color.argb(Math.round(40 * effectivePulse), 255, 255, 255);
            int core = Color.argb(Math.round(255 * effectivePulse), 255, 255, 255);
            drawFilamentGlow(canvas, fx, fy, core, haloInner, haloMid);
        }

        ringPaint.setColor(effectivePulse > 0.01f
                ? blendColor(0xFF484642, Color.WHITE, effectivePulse)
                : 0xFF484642);
        canvas.drawCircle(fx, fy, filamentRadius - 0.75f * density, ringPaint);
    }

    protected int getEffectiveNameColor() {
        float effectivePulse = Math.max(pulseAlpha, isPressed() ? 0.65f : 0f);
        if (effectivePulse > 0.01f) {
            return blendColor(nameColor, Color.WHITE, effectivePulse);
        }
        return nameColor;
    }

    protected int getEffectiveStateColor() {
        float effectivePulse = Math.max(pulseAlpha, isPressed() ? 0.65f : 0f);
        if (effectivePulse > 0.01f) {
            return blendColor(stateColor, 0xFFE5E2DC, effectivePulse);
        }
        return stateColor;
    }

    protected static int blendColor(int from, int to, float ratio) {
        float clamped = Math.max(0f, Math.min(1f, ratio));
        int a = Math.round(Color.alpha(from) + (Color.alpha(to) - Color.alpha(from)) * clamped);
        int r = Math.round(Color.red(from) + (Color.red(to) - Color.red(from)) * clamped);
        int g = Math.round(Color.green(from) + (Color.green(to) - Color.green(from)) * clamped);
        int b = Math.round(Color.blue(from) + (Color.blue(to) - Color.blue(from)) * clamped);
        return Color.argb(a, r, g, b);
    }

    protected void drawLabels(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) {
            return;
        }

        // Top-left sentence-case state label
        if (subtitle != null && !subtitle.isEmpty()) {
            statePaint.setColor(getEffectiveStateColor());
            Paint.FontMetrics sfm = statePaint.getFontMetrics();
            float stateBaseline = getFilamentY() - (sfm.ascent + sfm.descent) / 2f;
            canvas.drawText(subtitle, padH, stateBaseline, statePaint);
        }

        // Bottom-left sentence-case control name (up to 2 lines, ellipsized)
        if (text == null || text.trim().isEmpty()) {
            return;
        }
        namePaint.setColor(getEffectiveNameColor());
        float maxWidth = Math.max(0f, w - padH * 2f);
        String remaining = text.trim();
        ArrayList<String> lines = new ArrayList<>(2);
        while (!remaining.isEmpty() && lines.size() < 2) {
            int count = namePaint.breakText(remaining, true, maxWidth, null);
            if (count <= 0) {
                break;
            }
            if (count < remaining.length()) {
                if (lines.size() == 1) {
                    CharSequence ellipsized = TextUtils.ellipsize(
                            remaining, namePaint, maxWidth, TextUtils.TruncateAt.END);
                    lines.add(ellipsized.toString());
                    break;
                }
                int space = remaining.lastIndexOf(' ', count);
                if (space > 0) {
                    count = space;
                }
            }
            lines.add(remaining.substring(0, count).trim());
            remaining = remaining.substring(count).trim();
        }
        if (lines.isEmpty()) {
            return;
        }

        Paint.FontMetrics nfm = namePaint.getFontMetrics();
        float lineHeight = (nfm.descent - nfm.ascent) * 1.12f;
        float bottomBaseline = h - padV - nfm.descent;
        float firstBaseline = bottomBaseline - (lines.size() - 1) * lineHeight;
        for (int i = 0; i < lines.size(); i++) {
            canvas.drawText(lines.get(i), padH, firstBaseline + i * lineHeight, namePaint);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (getWidth() <= 0 || getHeight() <= 0) {
            return;
        }

        canvas.drawRect(0f, 0f, getWidth(), getHeight(), bgPaint);
        drawBackgroundAndFilament(canvas);

        if (isPressed()) {
            bgPaint.setColor(0x0AFFFFFF);
            canvas.drawRect(0f, 0f, getWidth(), getHeight(), bgPaint);
            bgPaint.setColor(bgCanvasColor);
        }

        drawLabels(canvas);
    }
}
