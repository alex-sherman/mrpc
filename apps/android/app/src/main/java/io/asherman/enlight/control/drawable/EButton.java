package io.asherman.enlight.control.drawable;

import android.content.Context;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

import androidx.core.content.ContextCompat;

import io.asherman.enlight.R;

import java.util.ArrayList;

/**
 * Created by Alex Sherman on 2/25/2017.
 */

public class EButton extends View {
    protected RectF bounds;
    protected float density;
    protected float cornerRadius;
    protected float shadowPadding;
    protected float accentBarHeight;
    protected Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    protected Paint innerFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    protected Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    protected Paint accentBarPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    protected Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    protected Paint subtitlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    protected Path clipPath = new Path();
    protected RectF innerBounds;
    protected int defaultFillColor;
    protected int pressedFillColor;
    protected int defaultBorderColor;
    protected int defaultAccentColor;
    protected int defaultTextColor;
    protected int mutedTextColor;
    private float textSize;
    private String text;
    private String subtitle;

    public EButton(Context context) {
        this(context, null);
    }

    public EButton(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public EButton(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        density = Resources.getSystem().getDisplayMetrics().density;
        cornerRadius = 12f * density;
        shadowPadding = 8f * density;
        accentBarHeight = 3.5f * density;

        TypedArray a = context.obtainStyledAttributes(attrs, R.styleable.EButton, defStyleAttr, 0);
        defaultFillColor = a.getColor(R.styleable.EButton_colorButton,
                ContextCompat.getColor(context, R.color.bg_card));
        a.recycle();

        pressedFillColor = ContextCompat.getColor(context, R.color.bg_card_hover);
        defaultBorderColor = ContextCompat.getColor(context, R.color.border_subtle);
        defaultAccentColor = ContextCompat.getColor(context, R.color.green_primary);
        defaultTextColor = ContextCompat.getColor(context, R.color.text_main);
        mutedTextColor = ContextCompat.getColor(context, R.color.text_muted);

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(defaultFillColor);
        paint.setShadowLayer(6f * density, 0, 3f * density, 0x55000000);
        setLayerType(LAYER_TYPE_SOFTWARE, null);

        innerFillPaint.setStyle(Paint.Style.FILL);
        innerFillPaint.setColor(defaultFillColor);

        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(1f * density);
        borderPaint.setColor(defaultBorderColor);

        accentBarPaint.setStyle(Paint.Style.FILL);
        accentBarPaint.setColor(defaultAccentColor);

        textSize = 15f * density;
        textPaint.setColor(defaultTextColor);
        textPaint.setTextSize(textSize);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        textPaint.setLetterSpacing(0.04f);

        subtitlePaint.setColor(mutedTextColor);
        subtitlePaint.setTextSize(10.5f * density);
        subtitlePaint.setTextAlign(Paint.Align.CENTER);
        subtitlePaint.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        subtitlePaint.setLetterSpacing(0.06f);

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

    @Override
    protected void drawableStateChanged() {
        super.drawableStateChanged();
        updateVisualState();
        invalidate();
    }

    protected void updateVisualState() {
        paint.setColor(isPressed() ? pressedFillColor : defaultFillColor);
        borderPaint.setColor(defaultBorderColor);
        borderPaint.setStrokeWidth(1f * density);
        accentBarPaint.setColor(defaultAccentColor);
        textPaint.setColor(defaultTextColor);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        int speMode = MeasureSpec.getMode(heightMeasureSpec);
        if (speMode == MeasureSpec.AT_MOST || speMode == MeasureSpec.UNSPECIFIED) {
            setMeasuredDimension(widthMeasureSpec, widthMeasureSpec);
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        bounds = new RectF(shadowPadding, shadowPadding, w - shadowPadding, h - shadowPadding);
        innerBounds = new RectF(bounds.left, bounds.top + accentBarHeight, bounds.right, bounds.bottom);
        clipPath.reset();
        clipPath.addRoundRect(bounds, cornerRadius, cornerRadius, Path.Direction.CW);
    }

    protected void drawText(Canvas canvas, String text) {
        if (text == null || bounds == null) return;
        float maxWidth = Math.max(0f, bounds.width() - 20f * density);
        String remainingText = text.trim().toUpperCase();
        ArrayList<String> toDraw = new ArrayList<>();
        while (remainingText.length() > 0) {
            int numOfChars = textPaint.breakText(remainingText, true, maxWidth, null);
            if (numOfChars < remainingText.length()) {
                for (int i = numOfChars - 1; i >= 0; i--) {
                    if (remainingText.charAt(i) == ' ') {
                        numOfChars = i;
                        break;
                    }
                }
            }
            if (numOfChars == 0) {
                numOfChars = textPaint.breakText(remainingText, true, maxWidth, null);
                if (numOfChars == 0) break;
            }
            toDraw.add(remainingText.substring(0, numOfChars).trim());
            remainingText = remainingText.substring(numOfChars).trim();
        }
        if (toDraw.isEmpty()) return;

        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float lineHeight = (fm.descent - fm.ascent) * 1.15f;
        float totalHeight = lineHeight * toDraw.size();
        boolean hasSubtitle = subtitle != null && !subtitle.isEmpty();
        Paint.FontMetrics subFm = hasSubtitle ? subtitlePaint.getFontMetrics() : null;
        float subGap = hasSubtitle ? 4f * density : 0f;
        float subHeight = hasSubtitle ? (subFm.descent - subFm.ascent) : 0f;
        float combinedHeight = totalHeight + subGap + subHeight;
        float startY = bounds.centerY() - combinedHeight / 2f - fm.ascent + (accentBarHeight * 0.35f);
        for (int i = 0; i < toDraw.size(); i++) {
            canvas.drawText(toDraw.get(i), bounds.centerX(), startY + i * lineHeight, textPaint);
        }
        if (hasSubtitle) {
            float subY = bounds.centerY() - combinedHeight / 2f + totalHeight + subGap - subFm.ascent + (accentBarHeight * 0.35f);
            canvas.drawText(subtitle.toUpperCase(), bounds.centerX(), subY, subtitlePaint);
        }
    }

    @Override
    public void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (bounds == null || innerBounds == null) return;

        // Card fill with shadow
        canvas.drawRoundRect(bounds, cornerRadius, cornerRadius, paint);

        // Signature top accent bar wrapping smoothly around top corners (CSS border-top + border-radius)
        innerFillPaint.setColor(paint.getColor());
        canvas.save();
        canvas.clipPath(clipPath);
        canvas.drawRoundRect(bounds, cornerRadius, cornerRadius, accentBarPaint);
        canvas.drawRoundRect(innerBounds, cornerRadius, cornerRadius, innerFillPaint);
        canvas.restore();

        // Crisp hairline / active border
        canvas.drawRoundRect(bounds, cornerRadius, cornerRadius, borderPaint);

        drawText(canvas, getText());
    }
}
