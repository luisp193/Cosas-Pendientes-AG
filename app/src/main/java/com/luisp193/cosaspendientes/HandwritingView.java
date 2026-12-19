package com.luisp193.cosaspendientes;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Custom canvas optimized for Samsung S Pen handwriting and sketching.
 * Supports four drawing tools (ballpoint pen, pencil, fountain pen, brush),
 * basic ink colors, stylus pressure sensitivity, eraser tool, optional palm rejection,
 * undo, clear, and exporting to a crisp white-background Bitmap.
 */
public class HandwritingView extends View {

    public enum ToolType {
        PEN,       // Boli
        PENCIL,    // Lápiz
        FOUNTAIN,  // Pluma
        BRUSH      // Pincel
    }

    private static class Stroke {
        final Path path;
        final float strokeWidth;
        final int color;
        final int alpha;
        final boolean softBrush;

        Stroke(Path path, float strokeWidth, int color, int alpha, boolean softBrush) {
            this.path = path;
            this.strokeWidth = strokeWidth;
            this.color = color;
            this.alpha = alpha;
            this.softBrush = softBrush;
        }
    }

    private final List<Stroke> strokes = new ArrayList<>();
    private Path currentPath;
    private float lastX;
    private float lastY;
    private int inkColor = Color.parseColor("#0F172A");
    private ToolType currentTool = ToolType.PEN;
    private boolean stylusOnly = false;
    private boolean activePointerIsStylus = false;

    private final Paint drawPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint guidePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private BlurMaskFilter brushFilter;

    public HandwritingView(Context context) {
        super(context);
        init();
    }

    public HandwritingView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public HandwritingView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        // Software layer ensures BlurMaskFilter for brush renders consistently across devices
        setLayerType(LAYER_TYPE_SOFTWARE, null);

        drawPaint.setStyle(Paint.Style.STROKE);
        drawPaint.setStrokeJoin(Paint.Join.ROUND);
        drawPaint.setStrokeCap(Paint.Cap.ROUND);
        drawPaint.setColor(inkColor);

        guidePaint.setColor(Color.parseColor("#E2E8F0"));
        guidePaint.setStrokeWidth(2f);

        float blurRadius = 1.6f * getResources().getDisplayMetrics().density;
        brushFilter = new BlurMaskFilter(blurRadius, BlurMaskFilter.Blur.NORMAL);
    }

    public void setStylusOnly(boolean stylusOnly) {
        this.stylusOnly = stylusOnly;
    }

    public void setInkColor(int color) {
        this.inkColor = color;
    }

    public void setToolType(ToolType toolType) {
        this.currentTool = toolType;
    }

    public boolean hasContent() {
        return !strokes.isEmpty();
    }

    public void undo() {
        if (!strokes.isEmpty()) {
            strokes.remove(strokes.size() - 1);
            invalidate();
        }
    }

    public void clear() {
        strokes.clear();
        currentPath = null;
        invalidate();
    }

    public Bitmap exportToBitmap() {
        int w = Math.max(getWidth(), 1);
        int h = Math.max(getHeight(), 1);
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(Color.WHITE);
        renderGuides(canvas, w, h);
        renderStrokes(canvas);
        return bitmap;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawColor(Color.WHITE);
        renderGuides(canvas, getWidth(), getHeight());
        renderStrokes(canvas);
    }

    private void renderGuides(Canvas canvas, int width, int height) {
        float spacing = 42f * getResources().getDisplayMetrics().density;
        for (float y = spacing; y < height; y += spacing) {
            canvas.drawLine(0f, y, width, y, guidePaint);
        }
    }

    private void renderStrokes(Canvas canvas) {
        for (Stroke stroke : strokes) {
            drawPaint.setColor(stroke.color);
            drawPaint.setAlpha(stroke.alpha);
            drawPaint.setStrokeWidth(stroke.strokeWidth);
            drawPaint.setMaskFilter(stroke.softBrush ? brushFilter : null);
            canvas.drawPath(stroke.path, drawPaint);
        }
        drawPaint.setMaskFilter(null);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int toolType = event.getToolType(0);
        boolean isStylus = toolType == MotionEvent.TOOL_TYPE_STYLUS;
        boolean isEraser = toolType == MotionEvent.TOOL_TYPE_ERASER;

        if (stylusOnly && !isStylus && !isEraser) {
            return false;
        }

        // Prevent accidental palm touches while a stylus stroke is in progress
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            activePointerIsStylus = isStylus || isEraser;
        } else if (activePointerIsStylus && !isStylus && !isEraser) {
            return false;
        }

        float x = event.getX();
        float y = event.getY();
        float density = getResources().getDisplayMetrics().density;
        float pressure = isStylus ? Math.max(0.2f, Math.min(1.8f, event.getPressure())) : 0.7f;

        float strokeWidth;
        int alpha;
        boolean softBrush = false;
        int activeColor = inkColor;

        if (isEraser) {
            strokeWidth = 14f * density;
            alpha = 255;
            activeColor = Color.WHITE;
        } else {
            switch (currentTool) {
                case PENCIL:
                    strokeWidth = 1.6f * density * (0.75f + pressure * 0.45f);
                    alpha = 165;
                    break;
                case FOUNTAIN:
                    strokeWidth = 2.4f * density * (0.35f + pressure * 1.45f);
                    alpha = 255;
                    break;
                case BRUSH:
                    strokeWidth = 7.5f * density * (0.45f + pressure * 1.15f);
                    alpha = 225;
                    softBrush = true;
                    break;
                case PEN:
                default:
                    strokeWidth = 2.6f * density * (0.8f + pressure * 0.35f);
                    alpha = 255;
                    break;
            }
        }

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                currentPath = new Path();
                currentPath.moveTo(x, y);
                currentPath.lineTo(x + 0.1f, y + 0.1f);
                lastX = x;
                lastY = y;
                strokes.add(new Stroke(currentPath, strokeWidth, activeColor, alpha, softBrush));
                invalidate();
                return true;

            case MotionEvent.ACTION_MOVE:
                if (currentPath != null) {
                    float midX = (x + lastX) / 2f;
                    float midY = (y + lastY) / 2f;
                    currentPath.quadTo(lastX, lastY, midX, midY);
                    lastX = x;
                    lastY = y;
                    invalidate();
                }
                return true;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (currentPath != null) {
                    currentPath.lineTo(x, y);
                    currentPath = null;
                }
                activePointerIsStylus = false;
                getParent().requestDisallowInterceptTouchEvent(false);
                invalidate();
                return true;

            default:
                return super.onTouchEvent(event);
        }
    }
}
