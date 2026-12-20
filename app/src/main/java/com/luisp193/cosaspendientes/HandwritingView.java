package com.luisp193.cosaspendientes;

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
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * High-fidelity S Pen handwriting canvas supporting scrollable/auto-extending notebook pages
 * and four clearly distinct writing instruments:
 * - PEN (Boli): crisp, uniform monoline ballpoint ink.
 * - PENCIL (Lápiz): tight, clean HB/2B graphite ribbon masked by ultra-fine notebook paper
 *   grain (no splatters/spray halo), with pressure depth, layering, and tilted S Pen shading.
 * - FOUNTAIN (Pluma estilo Montblanc): ~28° oblique/stub calligraphy nib producing rich flexed
 *   downstrokes, razor-thin cross/upstrokes, chiseled diagonal cuts, and liquid ink shading.
 * - BRUSH (Pincel): multi-bristle expressive paint/sumi-e brush with dramatic pressure & speed taper.
 */
public class HandwritingView extends View {

    public enum ToolType {
        PEN,       // Boli
        PENCIL,    // Lápiz (grafito limpio sobre papel fino)
        FOUNTAIN,  // Pluma (estilo Montblanc)
        BRUSH      // Pincel
    }

    public interface OnPageExtendedListener {
        void onPageExtended(int newHeightPx);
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

    // Classic Montblanc oblique/stub calligraphy nib angle (~28° up-right in screen coordinates)
    private static final float NIB_ANGLE_RAD = (float) Math.toRadians(-28.0);
    private static final float NIB_UX = (float) Math.cos(NIB_ANGLE_RAD);
    private static final float NIB_UY = (float) Math.sin(NIB_ANGLE_RAD);

    private static final int GRAIN_SIZE = 256;
    private static final int MAX_PAGE_HEIGHT_DP = 2600;
    private static final int AUTO_EXTEND_STEP_DP = 360;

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
    private boolean activePointerIsStylus = false;
    private boolean multiTouchScrolling = false;
    private OnPageExtendedListener pageExtendedListener;

    private Bitmap backingBitmap;
    private Canvas backingCanvas;

    // Seamless 256x256 ultra-fine notebook paper-tooth BitmapShaders (clean graphite, zero splatter)
    private Bitmap pencilCoreToothBmp;
    private Bitmap pencilEdgeToothBmp;
    private Bitmap pencilShadeToothBmp;
    private BitmapShader pencilCoreShader;
    private BitmapShader pencilEdgeShader;
    private BitmapShader pencilShadeShader;

    private final Paint guidePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint penPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fountainFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fountainEdgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pencilFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint brushWashPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint brushBristlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint eraserPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Path quadPath = new Path();

    // Active continuous pencil ribbon paths (drawn in a single non-overlapping WINDING pass)
    private final Path activePencilEdgePath = new Path();
    private final Path activePencilCorePath = new Path();
    private final Path activePencilHeavyPath = new Path();
    private final Path activePencilShadePath = new Path();
    private float activePencilPressureSum = 0f;
    private int activePencilSampleCount = 0;

    // Reusable paths for replaying completed pencil strokes on Undo / resize
    private final Path replayEdgePath = new Path();
    private final Path replayCorePath = new Path();
    private final Path replayHeavyPath = new Path();
    private final Path replayShadePath = new Path();

    // Live stroke tracking state
    private float density = 1f;
    private float lastRawX;
    private float lastRawY;
    private long lastEventTime;
    private float smoothedPressure = 0.5f;
    private float smoothedSpeed = 0.2f;

    // Live brush bristle continuity across segments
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

        activePencilEdgePath.setFillType(Path.FillType.WINDING);
        activePencilCorePath.setFillType(Path.FillType.WINDING);
        activePencilHeavyPath.setFillType(Path.FillType.WINDING);
        activePencilShadePath.setFillType(Path.FillType.WINDING);

        replayEdgePath.setFillType(Path.FillType.WINDING);
        replayCorePath.setFillType(Path.FillType.WINDING);
        replayHeavyPath.setFillType(Path.FillType.WINDING);
        replayShadePath.setFillType(Path.FillType.WINDING);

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
    }

    /**
     * Generates three seamless 256x256 ultra-fine notebook paper-tooth BitmapShaders:
     * - Core tooth: silky velvety graphite micro-texture (floor 0.48 -> 1.0) with NO white holes.
     * - Edge tooth: clean tight dry-graphite border with zero outer splatters.
     * - Shade tooth: smooth fine-grain texture for tilted S Pen side-lead shading.
     */
    private void initPaperToothShaders() {
        float[] heightfield = buildFineNotebookPaperHeightfield();

        pencilCoreToothBmp = buildToothBitmap(heightfield, 0.08f, 0.65f, 0.48f);
        pencilEdgeToothBmp = buildToothBitmap(heightfield, 0.22f, 0.75f, 0.12f);
        pencilShadeToothBmp = buildToothBitmap(heightfield, 0.30f, 0.80f, 0.04f);

        pencilCoreShader = new BitmapShader(pencilCoreToothBmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        pencilEdgeShader = new BitmapShader(pencilEdgeToothBmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        pencilShadeShader = new BitmapShader(pencilShadeToothBmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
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

                float val = nMed * 0.12f + nFine * 0.34f + nMicro * 0.44f + fH * 0.10f;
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

    public void setInkColor(int color) {
        this.inkColor = color;
    }

    public void setToolType(ToolType toolType) {
        this.currentTool = toolType;
    }

    public void setOnPageExtendedListener(OnPageExtendedListener listener) {
        this.pageExtendedListener = listener;
    }

    /**
     * Expands the scrollable writing sheet vertically (up to MAX_PAGE_HEIGHT_DP) while preserving
     * all drawn strokes seamlessly. Returns true if the page grew.
     */
    public boolean expandPageByDp(int extraDp) {
        ViewGroup.LayoutParams lp = getLayoutParams();
        if (lp == null) {
            return false;
        }
        int currentH = Math.max(getHeight(), lp.height);
        int maxH = (int) (MAX_PAGE_HEIGHT_DP * density);
        if (currentH >= maxH) {
            return false;
        }
        int targetH = Math.min(maxH, currentH + (int) (extraDp * density));
        if (targetH <= currentH) {
            return false;
        }
        lp.height = targetH;
        setLayoutParams(lp);
        if (pageExtendedListener != null) {
            pageExtendedListener.onPageExtended(targetH);
        }
        return true;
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
        invalidate();
    }

    /**
     * Exports the handwritten note cropped cleanly to the actual written vertical range
     * (so short notes stay compact and tall multi-page notes export every written line).
     */
    public Bitmap exportToBitmap() {
        int w = Math.max(getWidth(), 1);
        int fullH = Math.max(getHeight(), 1);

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
        renderGuides(canvas, w, exportH);
        if (backingBitmap != null) {
            canvas.drawBitmap(backingBitmap, 0f, 0f, null);
        }
        return bitmap;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w > 0 && h > 0) {
            if (backingBitmap != null) {
                backingBitmap.recycle();
                backingBitmap = null;
            }
            backingBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            backingCanvas = new Canvas(backingBitmap);
            redrawAllStrokes();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawColor(Color.WHITE);
        renderGuides(canvas, getWidth(), getHeight());
        if (backingBitmap != null) {
            canvas.drawBitmap(backingBitmap, 0f, 0f, null);
        }
        if (activeStroke != null && !activeStroke.eraser && activeStroke.tool == ToolType.PENCIL) {
            float avgP = activePencilSampleCount > 0
                    ? activePencilPressureSum / activePencilSampleCount
                    : smoothedPressure;
            drawPencilPaths(canvas, activeStroke.color, avgP,
                    activePencilEdgePath, activePencilCorePath,
                    activePencilHeavyPath, activePencilShadePath);
        }
    }

    private void renderGuides(Canvas canvas, int width, int height) {
        float spacing = 42f * density;
        for (float y = spacing; y < height; y += spacing) {
            canvas.drawLine(0f, y, width, y, guidePaint);
        }
    }

    private void clearBackingBitmap() {
        if (backingCanvas != null) {
            backingCanvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
        }
    }

    private void resetActivePencilPaths() {
        activePencilEdgePath.reset();
        activePencilCorePath.reset();
        activePencilHeavyPath.reset();
        activePencilShadePath.reset();
        activePencilPressureSum = 0f;
        activePencilSampleCount = 0;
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
            replayEdgePath.reset();
            replayCorePath.reset();
            replayHeavyPath.reset();
            replayShadePath.reset();
            float pSum = 0f;
            for (Sample s : pts) {
                pSum += s.pressure;
            }
            float avgP = pSum / pts.size();

            if (pts.size() == 1) {
                appendPencilDot(pts.get(0), replayEdgePath, replayCorePath, replayHeavyPath, replayShadePath);
            } else {
                Sample p0 = pts.get(0);
                appendPencilDot(p0, replayEdgePath, replayCorePath, replayHeavyPath, replayShadePath);
                for (int i = 1; i < pts.size(); i++) {
                    Sample p1 = pts.get(i);
                    if (i == 1) {
                        Sample mid = lerpSample(p0, p1, 0.5f);
                        appendPencilQuadCurve(p0, lerpSample(p0, mid, 0.5f), mid,
                                replayEdgePath, replayCorePath, replayHeavyPath, replayShadePath);
                    } else {
                        Sample prev = pts.get(i - 2);
                        Sample ctrl = pts.get(i - 1);
                        Sample start = lerpSample(prev, ctrl, 0.5f);
                        Sample end = lerpSample(ctrl, p1, 0.5f);
                        appendPencilQuadCurve(start, ctrl, end,
                                replayEdgePath, replayCorePath, replayHeavyPath, replayShadePath);
                    }
                }
                Sample penult = pts.get(pts.size() - 2);
                Sample last = pts.get(pts.size() - 1);
                Sample tailStart = lerpSample(penult, last, 0.5f);
                appendPencilQuadCurve(tailStart, lerpSample(tailStart, last, 0.5f), last,
                        replayEdgePath, replayCorePath, replayHeavyPath, replayShadePath);
            }

            drawPencilPaths(canvas, record.color, avgP,
                    replayEdgePath, replayCorePath, replayHeavyPath, replayShadePath);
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

        // Allow 2-finger vertical scrolling anytime inside parent ScrollView without stray marks
        if (event.getPointerCount() >= 2 && !isStylus && !isEraser) {
            if (!multiTouchScrolling) {
                multiTouchScrolling = true;
                cancelRecentAccidentalStroke(event.getEventTime());
            }
            if (getParent() != null) {
                getParent().requestDisallowInterceptTouchEvent(false);
            }
            return false;
        }

        if (multiTouchScrolling) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                multiTouchScrolling = false;
            }
            return false;
        }

        // In "Solo S Pen" mode, let 1-finger touches fall through so ScrollView scrolls smoothly!
        if (stylusOnly && !isStylus && !isEraser) {
            return false;
        }

        if (action == MotionEvent.ACTION_DOWN) {
            activePointerIsStylus = isStylus || isEraser;
        } else if (activePointerIsStylus && !isStylus && !isEraser) {
            return false;
        }

        switch (action) {
            case MotionEvent.ACTION_DOWN: {
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                float x = event.getX();
                float y = event.getY();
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
                    activePencilPressureSum = first.pressure;
                    activePencilSampleCount = 1;
                    appendPencilDot(first, activePencilEdgePath, activePencilCorePath,
                            activePencilHeavyPath, activePencilShadePath);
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
                    float hy = event.getHistoricalY(0, h);
                    float hp = event.getHistoricalPressure(0, h);
                    float ht = isStylus ? event.getHistoricalAxisValue(MotionEvent.AXIS_TILT, 0, h) : 0f;
                    long hTime = event.getHistoricalEventTime(h);
                    addLiveSample(hx, hy, hp, ht, hTime, isStylus);
                }
                float x = event.getX();
                float y = event.getY();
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
                    float y = event.getY();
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
                                    activePencilEdgePath, activePencilCorePath,
                                    activePencilHeavyPath, activePencilShadePath);
                        }
                        if (backingCanvas != null) {
                            float avgP = activePencilSampleCount > 0
                                    ? activePencilPressureSum / activePencilSampleCount
                                    : smoothedPressure;
                            drawPencilPaths(backingCanvas, activeStroke.color, avgP,
                                    activePencilEdgePath, activePencilCorePath,
                                    activePencilHeavyPath, activePencilShadePath);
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

                // Auto-extend page cleanly when writing near the bottom edge
                if (strokeMaxY > getHeight() - 100f * density) {
                    expandPageByDp(AUTO_EXTEND_STEP_DP);
                }
                invalidate();
                return true;
            }

            default:
                return super.onTouchEvent(event);
        }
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
            // Bake what was already intentionally drawn before pausing for scroll
            if (!activeStroke.eraser && activeStroke.tool == ToolType.PENCIL && backingCanvas != null) {
                float avgP = activePencilSampleCount > 0
                        ? activePencilPressureSum / activePencilSampleCount
                        : smoothedPressure;
                drawPencilPaths(backingCanvas, activeStroke.color, avgP,
                        activePencilEdgePath, activePencilCorePath,
                        activePencilHeavyPath, activePencilShadePath);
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
        float instSpeed = (dist / density) / dt; // dp per ms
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
            activePencilPressureSum += s.pressure;
            activePencilSampleCount++;
            if (n == 2) {
                Sample p0 = pts.get(0);
                Sample p1 = pts.get(1);
                Sample mid = lerpSample(p0, p1, 0.5f);
                appendPencilQuadCurve(p0, lerpSample(p0, mid, 0.5f), mid,
                        activePencilEdgePath, activePencilCorePath,
                        activePencilHeavyPath, activePencilShadePath);
            } else if (n >= 3) {
                Sample prev = pts.get(n - 3);
                Sample ctrl = pts.get(n - 2);
                Sample curr = pts.get(n - 1);
                Sample start = lerpSample(prev, ctrl, 0.5f);
                Sample end = lerpSample(ctrl, curr, 0.5f);
                appendPencilQuadCurve(start, ctrl, end,
                        activePencilEdgePath, activePencilCorePath,
                        activePencilHeavyPath, activePencilShadePath);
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

    // --- V10 Clean Real Graphite Pencil Ribbon Engine (Zero Splatter) ---

    private void appendPencilDot(
            Sample s,
            Path edgePath,
            Path corePath,
            Path heavyPath,
            Path shadePath
    ) {
        float tf = clamp((s.tilt - 0.55f) / 0.60f, 0f, 1f);
        if (tf < 0.75f) {
            float edgeR = (0.90f + s.pressure * 0.48f) * density * (1f - tf * 0.40f);
            float coreR = (0.72f + s.pressure * 0.42f) * density * (1f - tf * 0.50f);
            edgePath.addCircle(s.x, s.y, edgeR, Path.Direction.CW);
            corePath.addCircle(s.x, s.y, coreR, Path.Direction.CW);
            if (s.pressure > 0.65f) {
                heavyPath.addCircle(s.x, s.y, coreR * 0.96f, Path.Direction.CW);
            }
        }
        if (tf > 0.15f) {
            float wideR = (2.2f + tf * 5.8f) * density;
            shadePath.addCircle(s.x, s.y, wideR, Path.Direction.CW);
        }
    }

    private void appendPencilQuadCurve(
            Sample s0,
            Sample ctrl,
            Sample s1,
            Path edgePath,
            Path corePath,
            Path heavyPath,
            Path shadePath
    ) {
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

            float tf0 = clamp((prevT - 0.55f) / 0.60f, 0f, 1f);
            float tf1 = clamp((ct - 0.55f) / 0.60f, 0f, 1f);

            if (tf0 < 0.75f || tf1 < 0.75f) {
                // Ultra-tight micro-textured outer border (~0.18dp beyond core -> clean edge, zero splatters)
                float edgeR0 = (0.90f + prevP * 0.48f) * density * (1f - tf0 * 0.40f);
                float edgeR1 = (0.90f + cp * 0.48f) * density * (1f - tf1 * 0.40f);
                appendClockwiseSegment(edgePath, prevX, prevY, edgeR0, cx, cy, edgeR1);

                float coreR0 = (0.72f + prevP * 0.42f) * density * (1f - tf0 * 0.50f);
                float coreR1 = (0.72f + cp * 0.42f) * density * (1f - tf1 * 0.50f);
                appendClockwiseSegment(corePath, prevX, prevY, coreR0, cx, cy, coreR1);

                if (prevP > 0.65f || cp > 0.65f) {
                    appendClockwiseSegment(heavyPath, prevX, prevY, coreR0 * 0.96f, cx, cy, coreR1 * 0.96f);
                }
            }

            if (tf0 > 0.15f || tf1 > 0.15f) {
                float wR0 = (2.2f + tf0 * 5.8f) * density;
                float wR1 = (2.2f + tf1 * 5.8f) * density;
                appendClockwiseSegment(shadePath, prevX, prevY, wR0, cx, cy, wR1);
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
            float x1, float y1, float r1
    ) {
        float dx = x1 - x0;
        float dy = y1 - y0;
        float dist = (float) Math.hypot(dx, dy);
        if (dist < 0.05f) {
            path.addCircle(x1, y1, r1, Path.Direction.CW);
            return;
        }
        float nx = -dy / dist;
        float ny = dx / dist;

        path.moveTo(x0 - nx * r0, y0 - ny * r0);
        path.lineTo(x1 - nx * r1, y1 - ny * r1);
        path.lineTo(x1 + nx * r1, y1 + ny * r1);
        path.lineTo(x0 + nx * r0, y0 + ny * r0);
        path.close();
        path.addCircle(x1, y1, r1, Path.Direction.CW);
    }

    private void drawPencilPaths(
            Canvas canvas,
            int baseColor,
            float avgPressure,
            Path edgePath,
            Path corePath,
            Path heavyPath,
            Path shadePath
    ) {
        int graphiteColor = toGraphiteTone(baseColor);

        if (!edgePath.isEmpty()) {
            float edgeOpacity = clamp(0.28f + avgPressure * 0.36f, 0.20f, 0.62f);
            drawWithPaperShader(canvas, edgePath, pencilEdgeShader, graphiteColor, edgeOpacity);
        }
        if (!corePath.isEmpty()) {
            float coreOpacity = clamp(0.42f + avgPressure * 0.50f, 0.28f, 0.90f);
            drawWithPaperShader(canvas, corePath, pencilCoreShader, graphiteColor, coreOpacity);
        }
        if (!heavyPath.isEmpty()) {
            int deepGraphite = darkenColor(graphiteColor, 0.35f);
            float heavyOpacity = clamp((avgPressure - 0.60f) * 0.90f, 0.15f, 0.55f);
            drawWithPaperShader(canvas, heavyPath, pencilCoreShader, deepGraphite, heavyOpacity);
        }
        if (!shadePath.isEmpty()) {
            float shadeOpacity = clamp(0.30f + avgPressure * 0.38f, 0.18f, 0.68f);
            drawWithPaperShader(canvas, shadePath, pencilShadeShader, graphiteColor, shadeOpacity);
        }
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
        // Authentic matte HB/2B graphite gray instead of flat ink black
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
