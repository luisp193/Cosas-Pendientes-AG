package com.luisp193.cosaspendientes;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * High-fidelity S Pen handwriting canvas with native built-in vertical page scrolling (no ScrollView
 * touch-interception conflicts inside dialogs) and four clearly distinct writing instruments:
 * - PEN (Boli): crisp, uniform monoline ballpoint ink.
 * - PENCIL (Lápiz): clean graphite ribbon masked by fine paper grain; the tone changes inside the
 *   stroke with pressure (darker) and speed (lighter), split into PENCIL_BANDS intensity bands.
 * - FOUNTAIN (Pluma estilo Montblanc): ~28° oblique/stub calligraphy nib with liquid ink shading.
 * - BRUSH (Pincel): 9-bristle expressive painterly brush.
 *
 * Ways to scroll the page smoothly:
 * 1. Drag the built-in right-edge vertical scrollbar thumb directly with the S Pen (or finger).
 * 2. Toggle "Mover" mode to drag anywhere on the canvas with the S Pen or finger.
 * 3. Enable "Solo S Pen" so S Pen writes and 1 finger drags the page anywhere.
 * 4. Drag with 2 fingers anytime.
 * 5. Tap ↑ Subir / ↓ Bajar / + Más hoja buttons.
 */
public class HandwritingView extends View {

    public enum ToolType {
        PEN,       // Boli
        PENCIL,    // Lápiz (grafito limpio sobre papel fino)
        FOUNTAIN,  // Pluma (estilo Montblanc)
        BRUSH      // Pincel
    }

    public interface OnScrollStateListener {
        void onScrollChanged(float scrollY, int maxScrollY, int pageHeightPx);
    }

    private static class Sample {
        final float x;
        final float y;
        final float pressure;
        final float tilt;
        final float speed;

        Sample(float x, float y, float pressure, float tilt, float speed) {
            this.x = x;
            this.y = y;
            this.pressure = pressure;
            this.tilt = tilt;
            this.speed = speed;
        }
    }

    private static class StrokeRecord {
        final ToolType tool;
        final int color;
        final boolean eraser;
        final List<Sample> samples = new ArrayList<>();

        StrokeRecord(ToolType tool, int color, boolean eraser) {
            this.tool = tool;
            this.color = color;
            this.eraser = eraser;
        }
    }

    private static final float NIB_ANGLE_RAD = (float) Math.toRadians(-28.0);
    private static final float NIB_UX = (float) Math.cos(NIB_ANGLE_RAD);
    private static final float NIB_UY = (float) Math.sin(NIB_ANGLE_RAD);

    private static final int GRAIN_SIZE = 256;
    private static final int INITIAL_PAGE_HEIGHT_DP = 860;
    private static final int MAX_PAGE_HEIGHT_DP = 2600;
    private static final int AUTO_EXTEND_STEP_DP = 360;
    private static final float SCROLLBAR_HIT_WIDTH_DP = 32f;

    private static final int BRISTLE_COUNT = 9;
    private static final float[] BRISTLE_OFFSETS = {
            -0.92f, -0.70f, -0.48f, -0.24f, 0.0f, 0.24f, 0.48f, 0.70f, 0.92f
    };
    private static final float[] BRISTLE_WEIGHTS = {
            0.42f, 0.65f, 0.82f, 0.94f, 1.0f, 0.94f, 0.82f, 0.65f, 0.42f
    };

    private final List<StrokeRecord> strokes = new ArrayList<>();
    private StrokeRecord activeStroke;
    private long activeStrokeStartTime = 0L;

    private int inkColor = Color.parseColor("#0F172A");
    private ToolType currentTool = ToolType.PEN;
    private boolean stylusOnly = false;
    private boolean panMode = false;

    // Native vertical page scrolling state
    private int pageHeightPx = 0;
    private float scrollOffsetY = 0f;
    private boolean draggingScrollbar = false;
    private boolean draggingPage = false;
    private boolean twoFingerScrolling = false;
    private float panLastY = 0f;
    private float scrollbarGrabOffsetY = 0f;
    private ValueAnimator scrollAnimator;
    private OnScrollStateListener scrollStateListener;

    private boolean activePointerIsStylus = false;

    private Bitmap backingBitmap;
    private Canvas backingCanvas;
    private final Rect blitSrcRect = new Rect();
    private final Rect blitDstRect = new Rect();
    private final RectF trackRect = new RectF();
    private final RectF thumbRect = new RectF();

    // Seamless 256x256 ultra-fine notebook paper-tooth BitmapShaders
    // Lápiz por bandas de intensidad (V12): cada banda tiene su opacidad y su grano de papel.
    private static final int PENCIL_BANDS = 6;
    private final BitmapShader[] pencilCoreShaders = new BitmapShader[PENCIL_BANDS];
    private final BitmapShader[] pencilEdgeShaders = new BitmapShader[PENCIL_BANDS];
    private BitmapShader pencilShadeShader;

    private final Paint guidePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint penPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fountainFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fountainEdgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pencilFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint brushWashPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint brushBristlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint eraserPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint scrollTrackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint scrollThumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint scrollGripPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Path quadPath = new Path();

    /**
     * Trazo de lápiz partido en bandas de intensidad: cada tramo va a la banda que toca
     * según la presión y la velocidad, así el tono cambia dentro del mismo trazo.
     */
    private static final class PencilPaths {
        final Path[] edge = new Path[PENCIL_BANDS];
        final Path[] core = new Path[PENCIL_BANDS];
        final Path heavy = new Path();
        final Path shade = new Path();
        float pressureSum = 0f;
        int sampleCount = 0;
        int lastBand = -1;

        PencilPaths() {
            for (int i = 0; i < PENCIL_BANDS; i++) {
                edge[i] = new Path();
                core[i] = new Path();
            }
        }

        void reset() {
            for (int i = 0; i < PENCIL_BANDS; i++) {
                edge[i].reset();
                core[i].reset();
            }
            heavy.reset();
            shade.reset();
            pressureSum = 0f;
            sampleCount = 0;
            lastBand = -1;
        }
    }

    private final PencilPaths activePencil = new PencilPaths();
    private final PencilPaths replayPencil = new PencilPaths();

    private float density = 1f;
    private float lastRawX;
    private float lastRawY;
    private long lastEventTime;
    private float smoothedPressure = 0.5f;
    private float smoothedSpeed = 0.2f;

    private final float[] liveBristleX = new float[BRISTLE_COUNT];
    private final float[] liveBristleY = new float[BRISTLE_COUNT];
    private boolean liveBristlesInitialized = false;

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
        density = getResources().getDisplayMetrics().density;
        pageHeightPx = (int) (INITIAL_PAGE_HEIGHT_DP * density);
        initPaperToothShaders();

        guidePaint.setColor(Color.parseColor("#E2E8F0"));
        guidePaint.setStrokeWidth(Math.max(1.5f, 1.0f * density));

        penPaint.setStyle(Paint.Style.STROKE);
        penPaint.setStrokeCap(Paint.Cap.ROUND);
        penPaint.setStrokeJoin(Paint.Join.ROUND);

        fountainFillPaint.setStyle(Paint.Style.FILL);
        fountainEdgePaint.setStyle(Paint.Style.STROKE);
        fountainEdgePaint.setStrokeCap(Paint.Cap.ROUND);
        fountainEdgePaint.setStrokeJoin(Paint.Join.ROUND);

        pencilFillPaint.setStyle(Paint.Style.FILL);
        pencilFillPaint.setColor(Color.WHITE);
        pencilFillPaint.setAlpha(255);



        brushWashPaint.setStyle(Paint.Style.STROKE);
        brushWashPaint.setStrokeCap(Paint.Cap.ROUND);
        brushWashPaint.setStrokeJoin(Paint.Join.ROUND);

        brushBristlePaint.setStyle(Paint.Style.STROKE);
        brushBristlePaint.setStrokeCap(Paint.Cap.ROUND);
        brushBristlePaint.setStrokeJoin(Paint.Join.ROUND);

        eraserPaint.setStyle(Paint.Style.STROKE);
        eraserPaint.setStrokeCap(Paint.Cap.ROUND);
        eraserPaint.setStrokeJoin(Paint.Join.ROUND);
        eraserPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));

        scrollTrackPaint.setStyle(Paint.Style.FILL);
        scrollTrackPaint.setColor(Color.parseColor("#E8EEF7"));

        scrollThumbPaint.setStyle(Paint.Style.FILL);
        scrollThumbPaint.setColor(Color.parseColor("#64748B"));

        scrollGripPaint.setStyle(Paint.Style.STROKE);
        scrollGripPaint.setStrokeCap(Paint.Cap.ROUND);
        scrollGripPaint.setColor(Color.WHITE);
        scrollGripPaint.setStrokeWidth(1.6f * density);
    }

    private void initPaperToothShaders() {
        float[] heightfield = buildFineNotebookPaperHeightfield();

        for (int b = 0; b < PENCIL_BANDS; b++) {
            float d = (b + 0.5f) / PENCIL_BANDS;
            // Poca presión: el grafito solo toca las crestas del papel (más huecos blancos).
            // Mucha presión: rellena también los valles y el trazo sale más tapado.
            Bitmap core = buildToothBitmap(heightfield,
                    mix(0.20f, 0.03f, d), mix(0.74f, 0.58f, d), mix(0.20f, 0.60f, d));
            Bitmap edge = buildToothBitmap(heightfield,
                    mix(0.32f, 0.16f, d), mix(0.82f, 0.70f, d), mix(0.04f, 0.18f, d));
            pencilCoreShaders[b] = new BitmapShader(core, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
            pencilEdgeShaders[b] = new BitmapShader(edge, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        }
        Bitmap shade = buildToothBitmap(heightfield, 0.30f, 0.80f, 0.04f);
        pencilShadeShader = new BitmapShader(shade, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
    }

    private static float[] buildFineNotebookPaperHeightfield() {
        float[] gMed = makePeriodicNoise(64, 4919);
        float[] gFine = makePeriodicNoise(128, 9137);
        float[] gMicro = makePeriodicNoise(256, 31337);
        float[] gFiberH = makePeriodicNoise(64, 17389);

        float[] height = new float[GRAIN_SIZE * GRAIN_SIZE];
        for (int y = 0; y < GRAIN_SIZE; y++) {
            for (int x = 0; x < GRAIN_SIZE; x++) {
                float nMed = samplePeriodic(gMed, 64, x * 64f / GRAIN_SIZE, y * 64f / GRAIN_SIZE);
                float nFine = samplePeriodic(gFine, 128, x * 128f / GRAIN_SIZE, y * 128f / GRAIN_SIZE);
                float nMicro = samplePeriodic(gMicro, 256, x * 256f / GRAIN_SIZE, y * 256f / GRAIN_SIZE);
                float fH = samplePeriodic(gFiberH, 64, x * 64f / GRAIN_SIZE, y * 256f / GRAIN_SIZE);

                float val = nMed * 0.08f + nFine * 0.32f + nMicro * 0.44f + fH * 0.16f;
                height[y * GRAIN_SIZE + x] = clamp((val - 0.15f) / 0.70f, 0f, 1f);
            }
        }
        return height;
    }

    private static Bitmap buildToothBitmap(float[] heightfield, float lowCut, float highCut, float floorAlpha) {
        int[] pixels = new int[GRAIN_SIZE * GRAIN_SIZE];
        float span = Math.max(0.01f, highCut - lowCut);
        for (int i = 0; i < heightfield.length; i++) {
            float t = clamp((heightfield[i] - lowCut) / span, 0f, 1f);
            t = t * t * (3f - 2f * t);
            float a = floorAlpha + (1f - floorAlpha) * t;
            int alphaByte = clampInt((int) (a * 255f), 0, 255);
            pixels[i] = Color.argb(alphaByte, 255, 255, 255);
        }
        Bitmap bmp = Bitmap.createBitmap(GRAIN_SIZE, GRAIN_SIZE, Bitmap.Config.ARGB_8888);
        bmp.setPixels(pixels, 0, GRAIN_SIZE, 0, 0, GRAIN_SIZE, GRAIN_SIZE);
        return bmp;
    }

    private static float[] makePeriodicNoise(int gridSize, int seed) {
        float[] grid = new float[gridSize * gridSize];
        for (int i = 0; i < grid.length; i++) {
            grid[i] = hashFloat(i * 1597334677 ^ seed);
        }
        return grid;
    }

    private static float samplePeriodic(float[] grid, int gridSize, float x, float y) {
        float fx = x - (float) Math.floor(x);
        float fy = y - (float) Math.floor(y);
        float ux = fx * fx * (3f - 2f * fx);
        float uy = fy * fy * (3f - 2f * fy);

        int x0 = ((int) Math.floor(x)) & (gridSize - 1);
        int y0 = ((int) Math.floor(y)) & (gridSize - 1);
        int x1 = (x0 + 1) & (gridSize - 1);
        int y1 = (y0 + 1) & (gridSize - 1);

        float v00 = grid[y0 * gridSize + x0];
        float v10 = grid[y0 * gridSize + x1];
        float v01 = grid[y1 * gridSize + x0];
        float v11 = grid[y1 * gridSize + x1];

        float top = v00 + (v10 - v00) * ux;
        float bot = v01 + (v11 - v01) * ux;
        return top + (bot - top) * uy;
    }

    private static float hashFloat(int x) {
        x ^= (x << 13);
        x ^= (x >>> 17);
        x ^= (x << 5);
        return (x & 0x7fffffff) / (float) 0x7fffffff;
    }

    public void setStylusOnly(boolean stylusOnly) {
        this.stylusOnly = stylusOnly;
    }

    public void setPanMode(boolean panMode) {
        this.panMode = panMode;
        invalidate();
    }

    public boolean isPanMode() {
        return panMode;
    }

    public void setInkColor(int color) {
        this.inkColor = color;
    }

    public void setToolType(ToolType toolType) {
        this.currentTool = toolType;
    }

    public void setOnScrollStateListener(OnScrollStateListener listener) {
        this.scrollStateListener = listener;
        notifyScrollState();
    }

    public int getMaxScrollY() {
        return Math.max(0, pageHeightPx - getHeight());
    }

    public float getScrollOffsetY() {
        return scrollOffsetY;
    }

    public void setScrollOffsetY(float targetY) {
        float clamped = clamp(targetY, 0f, getMaxScrollY());
        if (Math.abs(clamped - scrollOffsetY) > 0.1f) {
            scrollOffsetY = clamped;
            notifyScrollState();
            invalidate();
        }
    }

    public void smoothScrollByDp(float deltaDp) {
        float deltaPx = deltaDp * density;
        if (deltaPx > 0 && scrollOffsetY + deltaPx > getMaxScrollY() - 36f * density) {
            expandPageByDp(AUTO_EXTEND_STEP_DP);
        }
        smoothScrollTo(clamp(scrollOffsetY + deltaPx, 0f, getMaxScrollY()));
    }

    private void smoothScrollTo(float targetY) {
        if (scrollAnimator != null && scrollAnimator.isRunning()) {
            scrollAnimator.cancel();
        }
        float startY = scrollOffsetY;
        float clampedTarget = clamp(targetY, 0f, getMaxScrollY());
        if (Math.abs(clampedTarget - startY) < 1f) {
            return;
        }
        scrollAnimator = ValueAnimator.ofFloat(startY, clampedTarget);
        scrollAnimator.setDuration(220L);
        scrollAnimator.setInterpolator(new DecelerateInterpolator());
        scrollAnimator.addUpdateListener(anim -> {
            scrollOffsetY = (float) anim.getAnimatedValue();
            notifyScrollState();
            invalidate();
        });
        scrollAnimator.start();
    }

    /**
     * Expands the internal virtual notebook page vertically without layout churn, preserving all strokes.
     */
    public boolean expandPageByDp(int extraDp) {
        int maxH = (int) (MAX_PAGE_HEIGHT_DP * density);
        if (pageHeightPx >= maxH) {
            return false;
        }
        int newH = Math.min(maxH, pageHeightPx + (int) (extraDp * density));
        if (newH <= pageHeightPx) {
            return false;
        }
        pageHeightPx = newH;
        allocateBackingBitmap(getWidth(), pageHeightPx);
        notifyScrollState();
        invalidate();
        return true;
    }

    private void notifyScrollState() {
        if (scrollStateListener != null) {
            scrollStateListener.onScrollChanged(scrollOffsetY, getMaxScrollY(), pageHeightPx);
        }
    }

    public boolean hasContent() {
        return !strokes.isEmpty();
    }

    public void undo() {
        if (!strokes.isEmpty()) {
            strokes.remove(strokes.size() - 1);
            redrawAllStrokes();
            invalidate();
        }
    }

    public void clear() {
        strokes.clear();
        activeStroke = null;
        resetActivePencilPaths();
        clearBackingBitmap();
        scrollOffsetY = 0f;
        notifyScrollState();
        invalidate();
    }

    /**
     * Exports the written content cleanly cropped to just below the lowest stroke
     * (never includes the scrollbar overlay).
     */
    public Bitmap exportToBitmap() {
        int w = Math.max(getWidth(), 1);
        int fullH = Math.max(pageHeightPx, Math.max(getHeight(), 1));

        float maxY = 0f;
        for (StrokeRecord record : strokes) {
            if (record.eraser) {
                continue;
            }
            for (Sample s : record.samples) {
                if (s.y > maxY) {
                    maxY = s.y;
                }
            }
        }

        int minCropH = Math.min(fullH, (int) (340f * density));
        int desiredH = (int) Math.ceil(maxY + 56f * density);
        int exportH = clampInt(Math.max(minCropH, desiredH), 1, fullH);

        Bitmap bitmap = Bitmap.createBitmap(w, exportH, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(Color.WHITE);
        renderGuides(canvas, w, 0f, exportH);
        if (backingBitmap != null) {
            Rect src = new Rect(0, 0, Math.min(w, backingBitmap.getWidth()), Math.min(exportH, backingBitmap.getHeight()));
            canvas.drawBitmap(backingBitmap, src, src, null);
        }
        return bitmap;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w > 0 && h > 0) {
            if (pageHeightPx < h) {
                pageHeightPx = Math.max(h, (int) (INITIAL_PAGE_HEIGHT_DP * density));
            }
            allocateBackingBitmap(w, pageHeightPx);
            scrollOffsetY = clamp(scrollOffsetY, 0f, getMaxScrollY());
            notifyScrollState();
        }
    }

    private void allocateBackingBitmap(int w, int h) {
        if (w <= 0 || h <= 0) {
            return;
        }
        if (backingBitmap != null) {
            backingBitmap.recycle();
            backingBitmap = null;
        }
        backingBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        backingCanvas = new Canvas(backingBitmap);
        redrawAllStrokes();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int vw = getWidth();
        int vh = getHeight();
        if (vw <= 0 || vh <= 0) {
            return;
        }

        canvas.drawColor(Color.WHITE);

        // 1. Page content translated by native scrollOffsetY
        canvas.save();
        canvas.translate(0f, -scrollOffsetY);
        renderGuides(canvas, vw, scrollOffsetY, scrollOffsetY + vh);

        if (backingBitmap != null) {
            int top = clampInt((int) Math.floor(scrollOffsetY), 0, Math.max(0, backingBitmap.getHeight() - 1));
            int bottom = clampInt((int) Math.ceil(scrollOffsetY + vh), top, backingBitmap.getHeight());
            if (bottom > top) {
                blitSrcRect.set(0, top, Math.min(vw, backingBitmap.getWidth()), bottom);
                blitDstRect.set(0, top, Math.min(vw, backingBitmap.getWidth()), bottom);
                canvas.drawBitmap(backingBitmap, blitSrcRect, blitDstRect, null);
            }
        }

        if (activeStroke != null && !activeStroke.eraser && activeStroke.tool == ToolType.PENCIL) {
            float avgP = activePencil.sampleCount > 0
                    ? activePencil.pressureSum / activePencil.sampleCount
                    : smoothedPressure;
            drawPencilPaths(canvas, activeStroke.color, avgP,
                    activePencil);
        }
        canvas.restore();

        // 2. Built-in draggable right-edge scrollbar (works directly with S Pen or finger!)
        drawDraggableScrollbar(canvas, vw, vh);
    }

    private void drawDraggableScrollbar(Canvas canvas, int vw, int vh) {
        int maxScroll = getMaxScrollY();
        if (maxScroll <= 0) {
            return;
        }
        float trackW = 14f * density;
        float marginEnd = 4f * density;
        float marginVert = 8f * density;
        float trackLeft = vw - marginEnd - trackW;
        float trackRight = vw - marginEnd;
        float trackTop = marginVert;
        float trackBottom = vh - marginVert;
        float trackH = Math.max(1f, trackBottom - trackTop);

        trackRect.set(trackLeft, trackTop, trackRight, trackBottom);
        canvas.drawRoundRect(trackRect, trackW * 0.5f, trackW * 0.5f, scrollTrackPaint);

        float visibleFraction = clamp(vh / (float) Math.max(pageHeightPx, vh), 0.16f, 0.85f);
        float thumbH = Math.max(46f * density, trackH * visibleFraction);
        float maxThumbTravel = Math.max(1f, trackH - thumbH);
        float progress = clamp(scrollOffsetY / (float) maxScroll, 0f, 1f);
        float thumbTop = trackTop + progress * maxThumbTravel;

        thumbRect.set(trackLeft + 1.5f * density, thumbTop, trackRight - 1.5f * density, thumbTop + thumbH);
        scrollThumbPaint.setColor(draggingScrollbar || panMode
                ? Color.parseColor("#3B5BDB")
                : Color.parseColor("#64748B"));
        canvas.drawRoundRect(thumbRect, trackW * 0.5f, trackW * 0.5f, scrollThumbPaint);

        // 3 tactile grip bars on the scrollbar thumb so it clearly invites S Pen dragging
        float cx = thumbRect.centerX();
        float cy = thumbRect.centerY();
        float halfBar = 2.6f * density;
        float gap = 4.2f * density;
        canvas.drawLine(cx - halfBar, cy - gap, cx + halfBar, cy - gap, scrollGripPaint);
        canvas.drawLine(cx - halfBar, cy, cx + halfBar, cy, scrollGripPaint);
        canvas.drawLine(cx - halfBar, cy + gap, cx + halfBar, cy + gap, scrollGripPaint);
    }

    private void renderGuides(Canvas canvas, int width, float topY, float bottomY) {
        float spacing = 42f * density;
        float startLine = Math.max(spacing, (float) Math.floor(topY / spacing) * spacing);
        for (float y = startLine; y <= bottomY; y += spacing) {
            canvas.drawLine(0f, y, width, y, guidePaint);
        }
    }

    private void clearBackingBitmap() {
        if (backingCanvas != null) {
            backingCanvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
        }
    }

    private void resetActivePencilPaths() {
        activePencil.reset();
    }

    private void redrawAllStrokes() {
        clearBackingBitmap();
        if (backingCanvas == null) {
            return;
        }
        for (StrokeRecord record : strokes) {
            renderFullStroke(backingCanvas, record);
        }
    }

    private void renderFullStroke(Canvas canvas, StrokeRecord record) {
        List<Sample> pts = record.samples;
        if (pts.isEmpty()) {
            return;
        }

        if (!record.eraser && record.tool == ToolType.PENCIL) {
            replayPencil.reset();
            float pSum = 0f;
            for (Sample s : pts) {
                pSum += s.pressure;
            }
            float avgP = pSum / pts.size();

            if (pts.size() == 1) {
                appendPencilDot(pts.get(0), replayPencil);
            } else {
                Sample p0 = pts.get(0);
                appendPencilDot(p0, replayPencil);
                for (int i = 1; i < pts.size(); i++) {
                    Sample p1 = pts.get(i);
                    if (i == 1) {
                        Sample mid = lerpSample(p0, p1, 0.5f);
                        appendPencilQuadCurve(p0, lerpSample(p0, mid, 0.5f), mid,
                                replayPencil);
                    } else {
                        Sample prev = pts.get(i - 2);
                        Sample ctrl = pts.get(i - 1);
                        Sample start = lerpSample(prev, ctrl, 0.5f);
                        Sample end = lerpSample(ctrl, p1, 0.5f);
                        appendPencilQuadCurve(start, ctrl, end,
                                replayPencil);
                    }
                }
                Sample penult = pts.get(pts.size() - 2);
                Sample last = pts.get(pts.size() - 1);
                Sample tailStart = lerpSample(penult, last, 0.5f);
                appendPencilQuadCurve(tailStart, lerpSample(tailStart, last, 0.5f), last,
                        replayPencil);
                appendPencilEndCap(last, replayPencil);
            }

            drawPencilPaths(canvas, record.color, avgP,
                    replayPencil);
            return;
        }

        float[] bx = new float[BRISTLE_COUNT];
        float[] by = new float[BRISTLE_COUNT];
        boolean[] bInit = new boolean[]{false};

        if (pts.size() == 1) {
            renderDot(canvas, record, pts.get(0));
            return;
        }

        Sample p0 = pts.get(0);
        for (int i = 1; i < pts.size(); i++) {
            Sample p1 = pts.get(i);
            if (i == 1) {
                Sample mid = lerpSample(p0, p1, 0.5f);
                renderQuadCurve(canvas, record, p0, lerpSample(p0, mid, 0.5f), mid, bx, by, bInit);
            } else {
                Sample prev = pts.get(i - 2);
                Sample ctrl = pts.get(i - 1);
                Sample start = lerpSample(prev, ctrl, 0.5f);
                Sample end = lerpSample(ctrl, p1, 0.5f);
                renderQuadCurve(canvas, record, start, ctrl, end, bx, by, bInit);
            }
        }
        Sample penult = pts.get(pts.size() - 2);
        Sample last = pts.get(pts.size() - 1);
        Sample tailStart = lerpSample(penult, last, 0.5f);
        renderQuadCurve(canvas, record, tailStart, lerpSample(tailStart, last, 0.5f), last, bx, by, bInit);
        renderStrokeEndCap(canvas, record, last);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        int toolType = event.getToolType(0);
        boolean isStylus = toolType == MotionEvent.TOOL_TYPE_STYLUS;
        boolean isEraser = toolType == MotionEvent.TOOL_TYPE_ERASER
                || (isStylus && (event.getButtonState() & MotionEvent.BUTTON_STYLUS_PRIMARY) != 0);

        if (getParent() != null) {
            getParent().requestDisallowInterceptTouchEvent(true);
        }

        // --- 1. Native 2-finger vertical scrolling anytime ---
        if (event.getPointerCount() >= 2 && !isStylus && !isEraser) {
            float avgY = (event.getY(0) + event.getY(1)) * 0.5f;
            if (!twoFingerScrolling) {
                twoFingerScrolling = true;
                draggingScrollbar = false;
                draggingPage = false;
                cancelRecentAccidentalStroke(event.getEventTime());
                panLastY = avgY;
            } else if (action == MotionEvent.ACTION_MOVE) {
                float dy = avgY - panLastY;
                panLastY = avgY;
                scrollByDrag(-dy);
            }
            return true;
        }
        if (twoFingerScrolling) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                twoFingerScrolling = false;
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(false);
                }
            }
            return true;
        }

        // --- 2. Right-edge draggable scrollbar (works directly with S Pen OR finger!) ---
        if (action == MotionEvent.ACTION_DOWN && getMaxScrollY() > 0) {
            float hitLeft = getWidth() - SCROLLBAR_HIT_WIDTH_DP * density;
            if (event.getX() >= hitLeft) {
                if (scrollAnimator != null && scrollAnimator.isRunning()) {
                    scrollAnimator.cancel();
                }
                draggingScrollbar = true;
                // Jump thumb smoothly if tapping track, or preserve offset if grabbing thumb
                if (event.getY() >= thumbRect.top && event.getY() <= thumbRect.bottom) {
                    scrollbarGrabOffsetY = event.getY() - thumbRect.top;
                } else {
                    scrollbarGrabOffsetY = thumbRect.height() * 0.5f;
                    updateScrollFromScrollbarY(event.getY());
                }
                invalidate();
                return true;
            }
        }
        if (draggingScrollbar) {
            if (action == MotionEvent.ACTION_MOVE) {
                updateScrollFromScrollbarY(event.getY());
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                draggingScrollbar = false;
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(false);
                }
                invalidate();
            }
            return true;
        }

        // --- 3. Pan/Move mode (S Pen or finger drags page) OR 1-finger drag when Solo S Pen is ON ---
        boolean shouldPanPage = panMode || (stylusOnly && !isStylus && !isEraser);
        if (shouldPanPage) {
            if (action == MotionEvent.ACTION_DOWN) {
                if (scrollAnimator != null && scrollAnimator.isRunning()) {
                    scrollAnimator.cancel();
                }
                draggingPage = true;
                panLastY = event.getY();
                return true;
            } else if (action == MotionEvent.ACTION_MOVE && draggingPage) {
                float dy = event.getY() - panLastY;
                panLastY = event.getY();
                scrollByDrag(-dy);
                return true;
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                draggingPage = false;
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(false);
                }
                return true;
            }
            return true;
        }

        // --- 4. Writing mode (prevent accidental palm touches while stylus is writing) ---
        if (action == MotionEvent.ACTION_DOWN) {
            activePointerIsStylus = isStylus || isEraser;
        } else if (activePointerIsStylus && !isStylus && !isEraser) {
            return true;
        }

        switch (action) {
            case MotionEvent.ACTION_DOWN: {
                if (scrollAnimator != null && scrollAnimator.isRunning()) {
                    scrollAnimator.cancel();
                }
                float x = event.getX();
                float y = event.getY() + scrollOffsetY;
                lastRawX = x;
                lastRawY = y;
                lastEventTime = event.getEventTime();
                activeStrokeStartTime = lastEventTime;
                smoothedSpeed = 0.15f;
                smoothedPressure = extractPressure(event.getPressure(), isStylus, 0.15f);
                float tilt = isStylus ? event.getAxisValue(MotionEvent.AXIS_TILT) : 0f;

                activeStroke = new StrokeRecord(currentTool, inkColor, isEraser);
                strokes.add(activeStroke);
                liveBristlesInitialized = false;

                Sample first = new Sample(x, y, smoothedPressure, tilt, smoothedSpeed);
                activeStroke.samples.add(first);

                if (!isEraser && currentTool == ToolType.PENCIL) {
                    resetActivePencilPaths();
                    activePencil.pressureSum = first.pressure;
                    activePencil.sampleCount = 1;
                    appendPencilDot(first, activePencil);
                } else if (backingCanvas != null) {
                    renderDot(backingCanvas, activeStroke, first);
                }
                invalidate();
                return true;
            }

            case MotionEvent.ACTION_MOVE: {
                if (activeStroke == null) {
                    return true;
                }
                int historySize = event.getHistorySize();
                for (int h = 0; h < historySize; h++) {
                    float hx = event.getHistoricalX(0, h);
                    float hy = event.getHistoricalY(0, h) + scrollOffsetY;
                    float hp = event.getHistoricalPressure(0, h);
                    float ht = isStylus ? event.getHistoricalAxisValue(MotionEvent.AXIS_TILT, 0, h) : 0f;
                    long hTime = event.getHistoricalEventTime(h);
                    addLiveSample(hx, hy, hp, ht, hTime, isStylus);
                }
                float x = event.getX();
                float y = event.getY() + scrollOffsetY;
                float tilt = isStylus ? event.getAxisValue(MotionEvent.AXIS_TILT) : 0f;
                addLiveSample(x, y, event.getPressure(), tilt, event.getEventTime(), isStylus);
                invalidate();
                return true;
            }

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                float strokeMaxY = 0f;
                if (activeStroke != null) {
                    float x = event.getX();
                    float y = event.getY() + scrollOffsetY;
                    float tilt = isStylus ? event.getAxisValue(MotionEvent.AXIS_TILT) : 0f;
                    addLiveSample(x, y, event.getPressure(), tilt, event.getEventTime(), isStylus);

                    List<Sample> pts = activeStroke.samples;
                    for (Sample s : pts) {
                        if (s.y > strokeMaxY) {
                            strokeMaxY = s.y;
                        }
                    }

                    if (!activeStroke.eraser && activeStroke.tool == ToolType.PENCIL) {
                        if (pts.size() >= 2) {
                            Sample penult = pts.get(pts.size() - 2);
                            Sample last = pts.get(pts.size() - 1);
                            Sample tailStart = lerpSample(penult, last, 0.5f);
                            appendPencilQuadCurve(tailStart, lerpSample(tailStart, last, 0.5f), last,
                                    activePencil);
                            appendPencilEndCap(last, activePencil);
                        }
                        if (backingCanvas != null) {
                            float avgP = activePencil.sampleCount > 0
                                    ? activePencil.pressureSum / activePencil.sampleCount
                                    : smoothedPressure;
                            drawPencilPaths(backingCanvas, activeStroke.color, avgP,
                                    activePencil);
                        }
                        resetActivePencilPaths();
                    } else if (backingCanvas != null && pts.size() >= 2) {
                        Sample penult = pts.get(pts.size() - 2);
                        Sample last = pts.get(pts.size() - 1);
                        Sample tailStart = lerpSample(penult, last, 0.5f);
                        boolean[] bInit = new boolean[]{liveBristlesInitialized};
                        renderQuadCurve(backingCanvas, activeStroke, tailStart,
                                lerpSample(tailStart, last, 0.5f), last,
                                liveBristleX, liveBristleY, bInit);
                        liveBristlesInitialized = bInit[0];
                        renderStrokeEndCap(backingCanvas, activeStroke, last);
                    }
                    activeStroke = null;
                }
                activePointerIsStylus = false;
                liveBristlesInitialized = false;
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(false);
                }

                // Auto-extend sheet seamlessly when writing near the bottom of the page
                if (strokeMaxY > pageHeightPx - 110f * density) {
                    expandPageByDp(AUTO_EXTEND_STEP_DP);
                }
                invalidate();
                return true;
            }

            default:
                return super.onTouchEvent(event);
        }
    }

    private void scrollByDrag(float deltaY) {
        int maxScroll = getMaxScrollY();
        if (deltaY > 0 && scrollOffsetY + deltaY > maxScroll - 24f * density) {
            expandPageByDp(AUTO_EXTEND_STEP_DP);
            maxScroll = getMaxScrollY();
        }
        scrollOffsetY = clamp(scrollOffsetY + deltaY, 0f, maxScroll);
        notifyScrollState();
        invalidate();
    }

    private void updateScrollFromScrollbarY(float touchY) {
        int maxScroll = getMaxScrollY();
        if (maxScroll <= 0) {
            return;
        }
        float trackH = Math.max(1f, trackRect.height());
        float thumbH = Math.max(1f, thumbRect.height());
        float maxTravel = Math.max(1f, trackH - thumbH);
        float targetThumbTop = clamp(touchY - scrollbarGrabOffsetY, trackRect.top, trackRect.bottom - thumbH);
        float progress = (targetThumbTop - trackRect.top) / maxTravel;
        scrollOffsetY = clamp(progress * maxScroll, 0f, maxScroll);
        notifyScrollState();
        invalidate();
    }

    private void cancelRecentAccidentalStroke(long nowMs) {
        if (activeStroke == null) {
            return;
        }
        boolean wasBrief = (nowMs - activeStrokeStartTime) < 180L || activeStroke.samples.size() <= 5;
        if (wasBrief && !strokes.isEmpty() && strokes.get(strokes.size() - 1) == activeStroke) {
            strokes.remove(strokes.size() - 1);
            resetActivePencilPaths();
            activeStroke = null;
            redrawAllStrokes();
            invalidate();
        } else {
            if (!activeStroke.eraser && activeStroke.tool == ToolType.PENCIL && backingCanvas != null) {
                float avgP = activePencil.sampleCount > 0
                        ? activePencil.pressureSum / activePencil.sampleCount
                        : smoothedPressure;
                drawPencilPaths(backingCanvas, activeStroke.color, avgP,
                        activePencil);
            }
            resetActivePencilPaths();
            activeStroke = null;
        }
    }

    private void addLiveSample(float x, float y, float rawPressure, float tilt, long timeMs, boolean isStylus) {
        float dx = x - lastRawX;
        float dy = y - lastRawY;
        float dist = (float) Math.hypot(dx, dy);
        if (dist < 0.75f) {
            return;
        }
        long dt = Math.max(1L, timeMs - lastEventTime);
        float instSpeed = (dist / density) / dt;
        smoothedSpeed = smoothedSpeed * 0.65f + instSpeed * 0.35f;

        float targetPressure = extractPressure(rawPressure, isStylus, smoothedSpeed);
        smoothedPressure = smoothedPressure * 0.52f + targetPressure * 0.48f;

        Sample s = new Sample(x, y, smoothedPressure, tilt, smoothedSpeed);
        activeStroke.samples.add(s);

        lastRawX = x;
        lastRawY = y;
        lastEventTime = timeMs;

        List<Sample> pts = activeStroke.samples;
        int n = pts.size();

        if (!activeStroke.eraser && activeStroke.tool == ToolType.PENCIL) {
            activePencil.pressureSum += s.pressure;
            activePencil.sampleCount++;
            if (n == 2) {
                Sample p0 = pts.get(0);
                Sample p1 = pts.get(1);
                Sample mid = lerpSample(p0, p1, 0.5f);
                appendPencilQuadCurve(p0, lerpSample(p0, mid, 0.5f), mid,
                        activePencil);
            } else if (n >= 3) {
                Sample prev = pts.get(n - 3);
                Sample ctrl = pts.get(n - 2);
                Sample curr = pts.get(n - 1);
                Sample start = lerpSample(prev, ctrl, 0.5f);
                Sample end = lerpSample(ctrl, curr, 0.5f);
                appendPencilQuadCurve(start, ctrl, end,
                        activePencil);
            }
            return;
        }

        if (backingCanvas == null) {
            return;
        }
        boolean[] bInit = new boolean[]{liveBristlesInitialized};
        if (n == 2) {
            Sample p0 = pts.get(0);
            Sample p1 = pts.get(1);
            Sample mid = lerpSample(p0, p1, 0.5f);
            renderQuadCurve(backingCanvas, activeStroke, p0, lerpSample(p0, mid, 0.5f), mid,
                    liveBristleX, liveBristleY, bInit);
        } else if (n >= 3) {
            Sample prev = pts.get(n - 3);
            Sample ctrl = pts.get(n - 2);
            Sample curr = pts.get(n - 1);
            Sample start = lerpSample(prev, ctrl, 0.5f);
            Sample end = lerpSample(ctrl, curr, 0.5f);
            renderQuadCurve(backingCanvas, activeStroke, start, ctrl, end,
                    liveBristleX, liveBristleY, bInit);
        }
        liveBristlesInitialized = bInit[0];
    }

    private static float extractPressure(float rawPressure, boolean isStylus, float speedDpPerMs) {
        if (isStylus) {
            float p = clamp(rawPressure, 0.05f, 1.0f);
            return (float) Math.pow(p, 0.85);
        }
        float normSpeed = clamp(speedDpPerMs / 1.4f, 0f, 1f);
        return clamp(0.74f - normSpeed * 0.44f, 0.22f, 0.80f);
    }

    // --- Clean Real Graphite Pencil Ribbon Engine (Zero Splatter) ---

    /** Intensidad 0..1 del grafito: más presión = más oscuro; más rápido = más claro. */
    private static float pencilDarkness(float pressure, float speedDpPerMs) {
        float fast = clamp((speedDpPerMs - 0.30f) / 1.20f, 0f, 1f);
        return clamp(pressure * (1f - 0.38f * fast), 0f, 1f);
    }

    /** Banda de intensidad, con histéresis para no llenar el trazo de saltos de tono. */
    private static int pencilBand(PencilPaths pp, float darkness) {
        float scaled = darkness * PENCIL_BANDS;
        int band = clampInt((int) scaled, 0, PENCIL_BANDS - 1);
        int last = pp.lastBand;
        if (last >= 0 && band != last && scaled >= last - 0.30f && scaled <= last + 1.30f) {
            band = last;
        }
        return band;
    }

    private float pencilEdgeRadius(float pressure, float tf) {
        return (0.90f + pressure * 0.48f) * density * (1f - tf * 0.40f);
    }

    private float pencilCoreRadius(float pressure, float tf) {
        return (0.72f + pressure * 0.42f) * density * (1f - tf * 0.50f);
    }

    private float pencilShadeRadius(float tf) {
        return (2.2f + tf * 5.8f) * density;
    }

    private static float pencilTiltFactor(float tilt) {
        return clamp((tilt - 0.55f) / 0.60f, 0f, 1f);
    }

    private void appendPencilDot(Sample s, PencilPaths pp) {
        int band = pencilBand(pp, pencilDarkness(s.pressure, s.speed));
        pp.lastBand = band;
        addPencilCircles(s, band, pp);
    }

    /** Remate redondo al final del trazo (los tramos solo llevan remate al empezar). */
    private void appendPencilEndCap(Sample s, PencilPaths pp) {
        int band = pp.lastBand >= 0 ? pp.lastBand : pencilBand(pp, pencilDarkness(s.pressure, s.speed));
        addPencilCircles(s, band, pp);
    }

    private void addPencilCircles(Sample s, int band, PencilPaths pp) {
        float tf = pencilTiltFactor(s.tilt);
        if (tf < 0.75f) {
            float coreR = pencilCoreRadius(s.pressure, tf);
            pp.edge[band].addCircle(s.x, s.y, pencilEdgeRadius(s.pressure, tf), Path.Direction.CW);
            pp.core[band].addCircle(s.x, s.y, coreR, Path.Direction.CW);
            if (s.pressure > 0.65f) {
                pp.heavy.addCircle(s.x, s.y, coreR * 0.96f, Path.Direction.CW);
            }
        }
        if (tf > 0.15f) {
            pp.shade.addCircle(s.x, s.y, pencilShadeRadius(tf), Path.Direction.CW);
        }
    }

    private void appendPencilQuadCurve(Sample s0, Sample ctrl, Sample s1, PencilPaths pp) {
        float approxLen = (float) (Math.hypot(ctrl.x - s0.x, ctrl.y - s0.y)
                + Math.hypot(s1.x - ctrl.x, s1.y - ctrl.y));
        float spacingPx = Math.max(2.0f, 1.4f * density);
        int steps = Math.max(1, (int) Math.ceil(approxLen / spacingPx));

        float prevX = s0.x;
        float prevY = s0.y;
        float prevP = s0.pressure;
        float prevT = s0.tilt;

        for (int i = 1; i <= steps; i++) {
            float t = i / (float) steps;
            float inv = 1f - t;
            float cx = inv * inv * s0.x + 2f * inv * t * ctrl.x + t * t * s1.x;
            float cy = inv * inv * s0.y + 2f * inv * t * ctrl.y + t * t * s1.y;
            float cp = s0.pressure + (s1.pressure - s0.pressure) * t;
            float ct = s0.tilt + (s1.tilt - s0.tilt) * t;
            float cs = s0.speed + (s1.speed - s0.speed) * t;

            // Cada tramo va a la banda de su intensidad. Si cambia de banda, el tramo nuevo
            // no lleva remate al empezar: así las dos bandas no se solapan (no salen puntos
            // más oscuros en el cambio de tono).
            int band = pencilBand(pp, pencilDarkness((prevP + cp) * 0.5f, cs));
            boolean sameBand = band == pp.lastBand;
            pp.lastBand = band;

            float tf0 = pencilTiltFactor(prevT);
            float tf1 = pencilTiltFactor(ct);

            if (tf0 < 0.75f || tf1 < 0.75f) {
                appendClockwiseSegment(pp.edge[band], prevX, prevY, pencilEdgeRadius(prevP, tf0),
                        cx, cy, pencilEdgeRadius(cp, tf1), sameBand);
                float coreR0 = pencilCoreRadius(prevP, tf0);
                float coreR1 = pencilCoreRadius(cp, tf1);
                appendClockwiseSegment(pp.core[band], prevX, prevY, coreR0, cx, cy, coreR1, sameBand);
                if (prevP > 0.65f || cp > 0.65f) {
                    appendClockwiseSegment(pp.heavy, prevX, prevY, coreR0 * 0.96f,
                            cx, cy, coreR1 * 0.96f, true);
                }
            }

            if (tf0 > 0.15f || tf1 > 0.15f) {
                appendClockwiseSegment(pp.shade, prevX, prevY, pencilShadeRadius(tf0),
                        cx, cy, pencilShadeRadius(tf1), true);
            }

            prevX = cx;
            prevY = cy;
            prevP = cp;
            prevT = ct;
        }
    }

    private static void appendClockwiseSegment(
            Path path,
            float x0, float y0, float r0,
            float x1, float y1, float r1,
            boolean startCap
    ) {
        float dx = x1 - x0;
        float dy = y1 - y0;
        float dist = (float) Math.hypot(dx, dy);
        if (dist < 0.05f) {
            if (startCap) {
                path.addCircle(x1, y1, Math.max(r0, r1), Path.Direction.CW);
            }
            return;
        }
        float nx = -dy / dist;
        float ny = dx / dist;

        path.moveTo(x0 - nx * r0, y0 - ny * r0);
        path.lineTo(x1 - nx * r1, y1 - ny * r1);
        path.lineTo(x1 + nx * r1, y1 + ny * r1);
        path.lineTo(x0 + nx * r0, y0 + ny * r0);
        path.close();
        if (startCap) {
            path.addCircle(x0, y0, r0, Path.Direction.CW);
        }
    }

    private void drawPencilPaths(Canvas canvas, int baseColor, float avgPressure, PencilPaths pp) {
        int graphiteColor = toGraphiteTone(baseColor);

        // Primero los bordes suaves y encima el núcleo, banda a banda (de claro a oscuro).
        for (int b = 0; b < PENCIL_BANDS; b++) {
            if (!pp.edge[b].isEmpty()) {
                float d = (b + 0.5f) / PENCIL_BANDS;
                drawWithPaperShader(canvas, pp.edge[b], pencilEdgeShaders[b], graphiteColor,
                        clamp(0.22f + d * 0.44f, 0.18f, 0.66f));
            }
        }
        for (int b = 0; b < PENCIL_BANDS; b++) {
            if (!pp.core[b].isEmpty()) {
                float d = (b + 0.5f) / PENCIL_BANDS;
                drawWithPaperShader(canvas, pp.core[b], pencilCoreShaders[b], graphiteColor,
                        clamp(0.34f + d * 0.60f, 0.26f, 0.94f));
            }
        }
        if (!pp.heavy.isEmpty()) {
            int deepGraphite = darkenColor(graphiteColor, 0.35f);
            float heavyOpacity = clamp((avgPressure - 0.60f) * 0.90f, 0.15f, 0.55f);
            drawWithPaperShader(canvas, pp.heavy, pencilCoreShaders[PENCIL_BANDS - 1], deepGraphite, heavyOpacity);
        }
        if (!pp.shade.isEmpty()) {
            float shadeOpacity = clamp(0.30f + avgPressure * 0.38f, 0.18f, 0.68f);
            drawWithPaperShader(canvas, pp.shade, pencilShadeShader, graphiteColor, shadeOpacity);
        }
    }

    private static float mix(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private void drawWithPaperShader(Canvas canvas, Path path, BitmapShader shader, int rgbColor, float opacity) {
        float r = Color.red(rgbColor) / 255f;
        float g = Color.green(rgbColor) / 255f;
        float b = Color.blue(rgbColor) / 255f;
        float[] matrix = new float[]{
                r, 0, 0, 0, 0,
                0, g, 0, 0, 0,
                0, 0, b, 0, 0,
                0, 0, 0, opacity, 0
        };
        pencilFillPaint.setShader(shader);
        pencilFillPaint.setColorFilter(new ColorMatrixColorFilter(matrix));
        canvas.drawPath(path, pencilFillPaint);
    }

    private static int toGraphiteTone(int color) {
        int r = Color.red(color);
        int g = Color.green(color);
        int b = Color.blue(color);
        if (r < 40 && g < 40 && b < 55) {
            return Color.rgb(68, 72, 80);
        }
        int avg = (r + g + b) / 3;
        r = (int) (r * 0.82f + avg * 0.18f);
        g = (int) (g * 0.82f + avg * 0.18f);
        b = (int) (b * 0.82f + avg * 0.18f);
        return Color.rgb(r, g, b);
    }

    private static int darkenColor(int color, float amount) {
        float f = 1f - clamp(amount, 0f, 1f);
        return Color.rgb(
                (int) (Color.red(color) * f),
                (int) (Color.green(color) * f),
                (int) (Color.blue(color) * f)
        );
    }

    // --- Boli, Montblanc Fountain Pen, Brush, Eraser ---

    private void renderDot(Canvas canvas, StrokeRecord record, Sample s) {
        if (record.eraser) {
            eraserPaint.setStrokeWidth(16f * density);
            canvas.drawPoint(s.x, s.y, eraserPaint);
            return;
        }
        switch (record.tool) {
            case PEN:
                penPaint.setColor(record.color);
                penPaint.setAlpha(244);
                penPaint.setStrokeWidth(1.85f * density);
                canvas.drawPoint(s.x, s.y, penPaint);
                break;
            case FOUNTAIN: {
                float halfNib = computeFountainHalfNib(s.pressure, s.speed, 0.55f);
                fountainEdgePaint.setColor(shadeFountainInk(record.color, 0.85f));
                fountainEdgePaint.setAlpha(255);
                fountainEdgePaint.setStrokeWidth(0.75f * density);
                canvas.drawLine(
                        s.x - NIB_UX * halfNib, s.y - NIB_UY * halfNib,
                        s.x + NIB_UX * halfNib, s.y + NIB_UY * halfNib,
                        fountainEdgePaint
                );
                break;
            }
            case BRUSH: {
                float r = computeBrushRadius(s.pressure, s.speed);
                brushWashPaint.setColor(record.color);
                brushWashPaint.setAlpha(110);
                brushWashPaint.setStrokeWidth(r * 1.4f);
                canvas.drawPoint(s.x, s.y, brushWashPaint);
                break;
            }
            default:
                break;
        }
    }

    private void renderStrokeEndCap(Canvas canvas, StrokeRecord record, Sample last) {
        if (record.eraser) {
            return;
        }
        if (record.tool == ToolType.FOUNTAIN) {
            float halfNib = computeFountainHalfNib(last.pressure, last.speed, 0.50f);
            fountainEdgePaint.setColor(shadeFountainInk(record.color, 1.0f));
            fountainEdgePaint.setAlpha(235);
            fountainEdgePaint.setStrokeWidth(1.0f * density);
            canvas.drawLine(
                    last.x - NIB_UX * halfNib, last.y - NIB_UY * halfNib,
                    last.x + NIB_UX * halfNib, last.y + NIB_UY * halfNib,
                    fountainEdgePaint
            );
        }
    }

    private void renderQuadCurve(
            Canvas canvas,
            StrokeRecord record,
            Sample s0,
            Sample ctrl,
            Sample s1,
            float[] bristleX,
            float[] bristleY,
            boolean[] bristlesInitialized
    ) {
        float approxLen = (float) (Math.hypot(ctrl.x - s0.x, ctrl.y - s0.y)
                + Math.hypot(s1.x - ctrl.x, s1.y - ctrl.y));

        if (record.eraser) {
            eraserPaint.setStrokeWidth(16f * density);
            quadPath.reset();
            quadPath.moveTo(s0.x, s0.y);
            quadPath.quadTo(ctrl.x, ctrl.y, s1.x, s1.y);
            canvas.drawPath(quadPath, eraserPaint);
            return;
        }

        if (record.tool == ToolType.PEN) {
            float p = (s0.pressure + s1.pressure) * 0.5f;
            float width = (1.70f + p * 0.30f) * density;
            penPaint.setColor(record.color);
            penPaint.setAlpha(245);
            penPaint.setStrokeWidth(width);
            quadPath.reset();
            quadPath.moveTo(s0.x, s0.y);
            quadPath.quadTo(ctrl.x, ctrl.y, s1.x, s1.y);
            canvas.drawPath(quadPath, penPaint);
            return;
        }

        float spacingPx = (record.tool == ToolType.FOUNTAIN)
                ? Math.max(1.2f, 0.70f * density)
                : Math.max(2.0f, 1.4f * density);

        int steps = Math.max(1, (int) Math.ceil(approxLen / spacingPx));
        float prevX = s0.x;
        float prevY = s0.y;
        float prevP = s0.pressure;
        float prevS = s0.speed;

        for (int i = 1; i <= steps; i++) {
            float t = i / (float) steps;
            float inv = 1f - t;
            float cx = inv * inv * s0.x + 2f * inv * t * ctrl.x + t * t * s1.x;
            float cy = inv * inv * s0.y + 2f * inv * t * ctrl.y + t * t * s1.y;
            float cp = s0.pressure + (s1.pressure - s0.pressure) * t;
            float cSpeed = s0.speed + (s1.speed - s0.speed) * t;

            if (record.tool == ToolType.FOUNTAIN) {
                drawFountainSubStep(canvas, record.color, prevX, prevY, prevP, prevS, cx, cy, cp, cSpeed);
            } else if (record.tool == ToolType.BRUSH) {
                drawBrushSubStep(canvas, record.color, prevX, prevY, cx, cy, cp, cSpeed,
                        bristleX, bristleY, bristlesInitialized);
            }

            prevX = cx;
            prevY = cy;
            prevP = cp;
            prevS = cSpeed;
        }
    }

    private void drawFountainSubStep(
            Canvas canvas,
            int baseColor,
            float x0, float y0, float p0, float sp0,
            float x1, float y1, float p1, float sp1
    ) {
        float dx = x1 - x0;
        float dy = y1 - y0;
        float dist = (float) Math.hypot(dx, dy);
        if (dist < 0.01f) {
            return;
        }

        float downAlignment = clamp(dy / dist, -1f, 1f);
        float downFlexBias = clamp(0.28f + 0.72f * ((downAlignment + 1f) * 0.5f), 0.12f, 1.0f);

        float h0 = computeFountainHalfNib(p0, sp0, downFlexBias);
        float h1 = computeFountainHalfNib(p1, sp1, downFlexBias);

        float avgP = (p0 + p1) * 0.5f;
        float avgSp = (sp0 + sp1) * 0.5f;
        float slowness = 1f - clamp(avgSp / 1.5f, 0f, 1f);
        float richness = clamp(avgP * 0.45f + slowness * 0.25f + downFlexBias * 0.35f, 0f, 1f);
        int shadedColor = shadeFountainInk(baseColor, richness);

        float a0x = x0 - NIB_UX * h0;
        float a0y = y0 - NIB_UY * h0;
        float b0x = x0 + NIB_UX * h0;
        float b0y = y0 + NIB_UY * h0;

        float a1x = x1 - NIB_UX * h1;
        float a1y = y1 - NIB_UY * h1;
        float b1x = x1 + NIB_UX * h1;
        float b1y = y1 + NIB_UY * h1;

        quadPath.reset();
        quadPath.moveTo(a0x, a0y);
        quadPath.lineTo(b0x, b0y);
        quadPath.lineTo(b1x, b1y);
        quadPath.lineTo(a1x, a1y);
        quadPath.close();

        fountainFillPaint.setColor(shadedColor);
        fountainFillPaint.setAlpha(255);
        canvas.drawPath(quadPath, fountainFillPaint);

        fountainEdgePaint.setColor(shadedColor);
        fountainEdgePaint.setAlpha(255);
        fountainEdgePaint.setStrokeWidth(0.65f * density);
        canvas.drawLine(a1x, a1y, b1x, b1y, fountainEdgePaint);
        canvas.drawLine(x0, y0, x1, y1, fountainEdgePaint);
    }

    private float computeFountainHalfNib(float pressure, float speed, float downFlexBias) {
        float baseHalfDp = 1.65f;
        float flexBoostDp = pressure * downFlexBias * 2.05f;
        float speedTighten = 1f - clamp(speed / 2.8f, 0f, 0.22f);
        return (baseHalfDp + flexBoostDp) * speedTighten * density;
    }

    private static int shadeFountainInk(int baseColor, float richness) {
        int r = Color.red(baseColor);
        int g = Color.green(baseColor);
        int b = Color.blue(baseColor);
        if (richness < 0.5f) {
            float t = (0.5f - richness) * 0.52f;
            r = (int) (r + (255 - r) * t);
            g = (int) (g + (255 - g) * t);
            b = (int) (b + (255 - b) * t);
        } else {
            float t = (richness - 0.5f) * 0.62f;
            r = (int) (r * (1f - t));
            g = (int) (g * (1f - t));
            b = (int) (b * (1f - t));
        }
        return Color.rgb(clampInt(r, 0, 255), clampInt(g, 0, 255), clampInt(b, 0, 255));
    }

    private void drawBrushSubStep(
            Canvas canvas,
            int baseColor,
            float x0, float y0,
            float x1, float y1,
            float pressure,
            float speed,
            float[] bristleX,
            float[] bristleY,
            boolean[] bristlesInitialized
    ) {
        float dx = x1 - x0;
        float dy = y1 - y0;
        float dist = (float) Math.hypot(dx, dy);
        if (dist < 0.05f) {
            return;
        }

        float nx = -dy / dist;
        float ny = dx / dist;

        float halfWidth = computeBrushRadius(pressure, speed);
        float dryFactor = clamp((speed - 0.50f) / 1.35f, 0f, 0.78f);

        brushWashPaint.setColor(baseColor);
        brushWashPaint.setAlpha((int) clamp(12 + pressure * 16 - dryFactor * 10, 5, 30));
        brushWashPaint.setStrokeWidth(halfWidth * 1.95f);
        canvas.drawLine(x0, y0, x1, y1, brushWashPaint);

        float baseBristleW = Math.max(1.1f, halfWidth * 0.24f);

        for (int k = 0; k < BRISTLE_COUNT; k++) {
            float offset = BRISTLE_OFFSETS[k] * halfWidth;
            float tx = x1 + nx * offset;
            float ty = y1 + ny * offset;

            if (!bristlesInitialized[0]) {
                bristleX[k] = x0 + nx * offset;
                bristleY[k] = y0 + ny * offset;
            }

            float weight = BRISTLE_WEIGHTS[k];
            float drySplit = 1f - dryFactor * (1f - weight) * 1.25f;
            if (drySplit > 0.14f) {
                float strandRichness = (k % 2 == 0) ? 0.65f : 0.35f;
                brushBristlePaint.setColor(shadeFountainInk(baseColor, strandRichness));
                brushBristlePaint.setStrokeWidth(Math.max(0.75f * density, baseBristleW * weight * drySplit));
                int alpha = (int) clamp((48 + pressure * 118) * weight * drySplit, 20, 180);
                brushBristlePaint.setAlpha(alpha);
                canvas.drawLine(bristleX[k], bristleY[k], tx, ty, brushBristlePaint);
            }

            bristleX[k] = tx;
            bristleY[k] = ty;
        }
        bristlesInitialized[0] = true;
    }

    private float computeBrushRadius(float pressure, float speed) {
        float speedTaper = 1f - clamp(speed / 2.2f, 0f, 0.52f);
        float radiusDp = (1.6f + pressure * 9.8f) * speedTaper;
        return Math.max(1.1f, radiusDp) * density;
    }

    private static Sample lerpSample(Sample a, Sample b, float t) {
        return new Sample(
                a.x + (b.x - a.x) * t,
                a.y + (b.y - a.y) * t,
                a.pressure + (b.pressure - a.pressure) * t,
                a.tilt + (b.tilt - a.tilt) * t,
                a.speed + (b.speed - a.speed) * t
        );
    }

    private static float clamp(float val, float min, float max) {
        return Math.max(min, Math.min(max, val));
    }

    private static int clampInt(int val, int min, int max) {
        return Math.max(min, Math.min(max, val));
    }
}
