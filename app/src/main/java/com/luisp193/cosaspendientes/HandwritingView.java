package com.luisp193.cosaspendientes;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * High-fidelity S Pen handwriting canvas with four clearly distinct writing instruments:
 * - PEN (Boli): crisp, uniform monoline ballpoint ink.
 * - PENCIL (Lápiz): procedural paper-tooth graphite texture with S Pen tilt shading and layering.
 * - FOUNTAIN (Pluma estilo Montblanc): ~28° oblique/stub calligraphy nib producing thick flexed
 *   downstrokes, razor-thin cross/upstrokes, chiseled diagonal cuts, and liquid ink shading.
 * - BRUSH (Pincel): multi-bristle expressive paint/sumi-e brush with dramatic pressure & speed taper.
 */
public class HandwritingView extends View {

    public enum ToolType {
        PEN,       // Boli
        PENCIL,    // Lápiz
        FOUNTAIN,  // Pluma (estilo Montblanc)
        BRUSH      // Pincel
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
        final int seed;
        final List<Sample> samples = new ArrayList<>();

        StrokeRecord(ToolType tool, int color, boolean eraser, int seed) {
            this.tool = tool;
            this.color = color;
            this.eraser = eraser;
            this.seed = seed;
        }
    }

    // Classic Montblanc oblique/stub calligraphy nib angle (~28° up-right in screen coordinates)
    private static final float NIB_ANGLE_RAD = (float) Math.toRadians(-28.0);
    private static final float NIB_UX = (float) Math.cos(NIB_ANGLE_RAD);
    private static final float NIB_UY = (float) Math.sin(NIB_ANGLE_RAD);

    private static final int GRAIN_SIZE = 256;
    private static final int BRISTLE_COUNT = 9;
    private static final float[] BRISTLE_OFFSETS = {
            -0.92f, -0.70f, -0.48f, -0.24f, 0.0f, 0.24f, 0.48f, 0.70f, 0.92f
    };
    private static final float[] BRISTLE_WEIGHTS = {
            0.42f, 0.65f, 0.82f, 0.94f, 1.0f, 0.94f, 0.82f, 0.65f, 0.42f
    };

    private final List<StrokeRecord> strokes = new ArrayList<>();
    private StrokeRecord activeStroke;
    private int strokeCounter = 0;

    private int inkColor = Color.parseColor("#0F172A");
    private ToolType currentTool = ToolType.PEN;
    private boolean stylusOnly = false;
    private boolean activePointerIsStylus = false;

    private Bitmap backingBitmap;
    private Canvas backingCanvas;
    private int[] paperGrain;

    private final Paint guidePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint penPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fountainFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fountainEdgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pencilPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint brushWashPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint brushBristlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint eraserPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Path quadPath = new Path();
    private final float[] pencilLightPts = new float[256];
    private final float[] pencilMedPts = new float[256];
    private final float[] pencilDarkPts = new float[256];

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
        paperGrain = buildTileablePaperGrain();

        guidePaint.setColor(Color.parseColor("#E2E8F0"));
        guidePaint.setStrokeWidth(Math.max(1.5f, 1.0f * density));

        penPaint.setStyle(Paint.Style.STROKE);
        penPaint.setStrokeCap(Paint.Cap.ROUND);
        penPaint.setStrokeJoin(Paint.Join.ROUND);

        fountainFillPaint.setStyle(Paint.Style.FILL);
        fountainEdgePaint.setStyle(Paint.Style.STROKE);
        fountainEdgePaint.setStrokeCap(Paint.Cap.ROUND);
        fountainEdgePaint.setStrokeJoin(Paint.Join.ROUND);

        pencilPaint.setStyle(Paint.Style.STROKE);
        pencilPaint.setStrokeCap(Paint.Cap.ROUND);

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
     * Generates a seamless 256x256 tileable cold-press paper tooth texture for realistic pencil grain.
     */
    private static int[] buildTileablePaperGrain() {
        int[] grain = new int[GRAIN_SIZE * GRAIN_SIZE];
        float[] coarse = makePeriodicNoise(32, 1013);
        float[] medium = makePeriodicNoise(64, 4919);
        float[] fine = makePeriodicNoise(128, 9137);

        for (int y = 0; y < GRAIN_SIZE; y++) {
            for (int x = 0; x < GRAIN_SIZE; x++) {
                float n1 = samplePeriodic(coarse, 32, x * 32f / GRAIN_SIZE, y * 32f / GRAIN_SIZE);
                float n2 = samplePeriodic(medium, 64, x * 64f / GRAIN_SIZE, y * 64f / GRAIN_SIZE);
                float n3 = samplePeriodic(fine, 128, x * 128f / GRAIN_SIZE, y * 128f / GRAIN_SIZE);
                float micro = hashFloat(x * 374761393 ^ y * 668265263);

                float val = n1 * 0.25f + n2 * 0.35f + n3 * 0.25f + micro * 0.15f;
                // Push contrast slightly so paper valleys stay crisp and white
                val = clamp((val - 0.18f) / 0.68f, 0f, 1f);
                grain[y * GRAIN_SIZE + x] = (int) (val * 255f);
            }
        }
        return grain;
    }

    private static float[] makePeriodicNoise(int gridSize, int seed) {
        float[] grid = new float[gridSize * gridSize];
        for (int i = 0; i < grid.length; i++) {
            grid[i] = hashFloat(i * 1597334677 ^ seed);
        }
        return grid;
    }

    private static float samplePeriodic(float[] grid, int gridSize, float x, float y) {
        int x0 = ((int) Math.floor(x)) & (gridSize - 1);
        int y0 = ((int) Math.floor(y)) & (gridSize - 1);
        int x1 = (x0 + 1) & (gridSize - 1);
        int y1 = (y0 + 1) & (gridSize - 1);
        float fx = x - (float) Math.floor(x);
        float fy = y - (float) Math.floor(y);

        float v00 = grid[y0 * gridSize + x0];
        float v10 = grid[y0 * gridSize + x1];
        float v01 = grid[y1 * gridSize + x0];
        float v11 = grid[y1 * gridSize + x1];

        float top = v00 + (v10 - v00) * fx;
        float bot = v01 + (v11 - v01) * fx;
        return top + (bot - top) * fy;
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
        clearBackingBitmap();
        invalidate();
    }

    public Bitmap exportToBitmap() {
        int w = Math.max(getWidth(), 1);
        int h = Math.max(getHeight(), 1);
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(Color.WHITE);
        renderGuides(canvas, w, h);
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
                renderQuadCurve(canvas, record, p0, lerpSample(p0, mid, 0.5f), mid, i, bx, by, bInit);
            } else {
                Sample prev = pts.get(i - 2);
                Sample ctrl = pts.get(i - 1);
                Sample start = lerpSample(prev, ctrl, 0.5f);
                Sample end = lerpSample(ctrl, p1, 0.5f);
                renderQuadCurve(canvas, record, start, ctrl, end, i, bx, by, bInit);
            }
        }
        Sample penult = pts.get(pts.size() - 2);
        Sample last = pts.get(pts.size() - 1);
        Sample tailStart = lerpSample(penult, last, 0.5f);
        renderQuadCurve(canvas, record, tailStart, lerpSample(tailStart, last, 0.5f), last, pts.size(), bx, by, bInit);
        renderStrokeEndCap(canvas, record, last);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int toolType = event.getToolType(0);
        boolean isStylus = toolType == MotionEvent.TOOL_TYPE_STYLUS;
        boolean isEraser = toolType == MotionEvent.TOOL_TYPE_ERASER
                || (isStylus && (event.getButtonState() & MotionEvent.BUTTON_STYLUS_PRIMARY) != 0);

        if (stylusOnly && !isStylus && !isEraser) {
            return false;
        }

        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            activePointerIsStylus = isStylus || isEraser;
        } else if (activePointerIsStylus && !isStylus && !isEraser) {
            return false;
        }

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                getParent().requestDisallowInterceptTouchEvent(true);
                float x = event.getX();
                float y = event.getY();
                lastRawX = x;
                lastRawY = y;
                lastEventTime = event.getEventTime();
                smoothedSpeed = 0.15f;
                smoothedPressure = extractPressure(event.getPressure(), isStylus, 0.15f);
                float tilt = isStylus ? event.getAxisValue(MotionEvent.AXIS_TILT) : 0f;

                int seed = (++strokeCounter) * 73856093 ^ (int) (x * 31f) ^ (int) (y * 97f);
                activeStroke = new StrokeRecord(currentTool, inkColor, isEraser, seed);
                strokes.add(activeStroke);
                liveBristlesInitialized = false;

                Sample first = new Sample(x, y, smoothedPressure, tilt, smoothedSpeed);
                activeStroke.samples.add(first);
                if (backingCanvas != null) {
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
                if (activeStroke != null) {
                    float x = event.getX();
                    float y = event.getY();
                    float tilt = isStylus ? event.getAxisValue(MotionEvent.AXIS_TILT) : 0f;
                    addLiveSample(x, y, event.getPressure(), tilt, event.getEventTime(), isStylus);

                    List<Sample> pts = activeStroke.samples;
                    if (backingCanvas != null && pts.size() >= 2) {
                        Sample penult = pts.get(pts.size() - 2);
                        Sample last = pts.get(pts.size() - 1);
                        Sample tailStart = lerpSample(penult, last, 0.5f);
                        boolean[] bInit = new boolean[]{liveBristlesInitialized};
                        renderQuadCurve(backingCanvas, activeStroke, tailStart,
                                lerpSample(tailStart, last, 0.5f), last, pts.size(),
                                liveBristleX, liveBristleY, bInit);
                        liveBristlesInitialized = bInit[0];
                        renderStrokeEndCap(backingCanvas, activeStroke, last);
                    }
                    activeStroke = null;
                }
                activePointerIsStylus = false;
                liveBristlesInitialized = false;
                getParent().requestDisallowInterceptTouchEvent(false);
                invalidate();
                return true;
            }

            default:
                return super.onTouchEvent(event);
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

        if (backingCanvas == null) {
            return;
        }
        List<Sample> pts = activeStroke.samples;
        int n = pts.size();
        boolean[] bInit = new boolean[]{liveBristlesInitialized};
        if (n == 2) {
            Sample p0 = pts.get(0);
            Sample p1 = pts.get(1);
            Sample mid = lerpSample(p0, p1, 0.5f);
            renderQuadCurve(backingCanvas, activeStroke, p0, lerpSample(p0, mid, 0.5f), mid, 1,
                    liveBristleX, liveBristleY, bInit);
        } else if (n >= 3) {
            Sample prev = pts.get(n - 3);
            Sample ctrl = pts.get(n - 2);
            Sample curr = pts.get(n - 1);
            Sample start = lerpSample(prev, ctrl, 0.5f);
            Sample end = lerpSample(ctrl, curr, 0.5f);
            renderQuadCurve(backingCanvas, activeStroke, start, ctrl, end, n - 1,
                    liveBristleX, liveBristleY, bInit);
        }
        liveBristlesInitialized = bInit[0];
    }

    private static float extractPressure(float rawPressure, boolean isStylus, float speedDpPerMs) {
        if (isStylus) {
            // S Pen pressure typically ranges 0.05..1.0; curve gently for natural feel
            float p = clamp(rawPressure, 0.05f, 1.0f);
            return (float) Math.pow(p, 0.85);
        }
        // Synthesize expressive pressure from velocity when drawing with a finger
        float normSpeed = clamp(speedDpPerMs / 1.4f, 0f, 1f);
        return clamp(0.76f - normSpeed * 0.46f, 0.22f, 0.82f);
    }

    private void renderDot(Canvas canvas, StrokeRecord record, Sample s) {
        if (record.eraser) {
            eraserPaint.setStrokeWidth(16f * density);
            canvas.drawPoint(s.x, s.y, eraserPaint);
            return;
        }
        switch (record.tool) {
            case PEN:
                penPaint.setColor(record.color);
                penPaint.setAlpha(242);
                penPaint.setStrokeWidth(1.9f * density);
                canvas.drawPoint(s.x, s.y, penPaint);
                break;
            case FOUNTAIN: {
                float halfNib = computeFountainHalfNib(s.pressure, s.speed, 0.6f);
                fountainEdgePaint.setColor(shadeFountainInk(record.color, 0.85f));
                fountainEdgePaint.setAlpha(248);
                fountainEdgePaint.setStrokeWidth(0.95f * density);
                canvas.drawLine(
                        s.x - NIB_UX * halfNib, s.y - NIB_UY * halfNib,
                        s.x + NIB_UX * halfNib, s.y + NIB_UY * halfNib,
                        fountainEdgePaint
                );
                break;
            }
            case PENCIL:
                stampPencilStep(canvas, record.color, s.x, s.y, s.pressure, s.tilt, record.seed);
                break;
            case BRUSH: {
                float r = computeBrushRadius(s.pressure, s.speed);
                brushWashPaint.setColor(record.color);
                brushWashPaint.setAlpha(120);
                brushWashPaint.setStrokeWidth(r * 1.4f);
                canvas.drawPoint(s.x, s.y, brushWashPaint);
                break;
            }
        }
    }

    private void renderStrokeEndCap(Canvas canvas, StrokeRecord record, Sample last) {
        if (record.eraser) {
            return;
        }
        if (record.tool == ToolType.FOUNTAIN) {
            // Subtle Montblanc wet-ink pooling where the nib lifts off the paper
            float halfNib = computeFountainHalfNib(last.pressure, last.speed, 0.55f);
            fountainEdgePaint.setColor(shadeFountainInk(record.color, 1.0f));
            fountainEdgePaint.setAlpha(210);
            fountainEdgePaint.setStrokeWidth(1.25f * density);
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
            int segIndex,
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
            // Boli: crisp, uniform ballpoint line with barely perceptible pressure variation
            float p = (s0.pressure + s1.pressure) * 0.5f;
            float width = (1.75f + p * 0.35f) * density;
            penPaint.setColor(record.color);
            penPaint.setAlpha(244);
            penPaint.setStrokeWidth(width);
            quadPath.reset();
            quadPath.moveTo(s0.x, s0.y);
            quadPath.quadTo(ctrl.x, ctrl.y, s1.x, s1.y);
            canvas.drawPath(quadPath, penPaint);
            return;
        }

        float spacingPx;
        switch (record.tool) {
            case FOUNTAIN:
                spacingPx = Math.max(1.2f, 0.75f * density);
                break;
            case PENCIL:
                spacingPx = Math.max(1.5f, 1.0f * density);
                break;
            case BRUSH:
            default:
                spacingPx = Math.max(2.0f, 1.4f * density);
                break;
        }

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
            float cTilt = s0.tilt + (s1.tilt - s0.tilt) * t;
            float cSpeed = s0.speed + (s1.speed - s0.speed) * t;

            switch (record.tool) {
                case FOUNTAIN:
                    drawFountainSubStep(canvas, record.color, prevX, prevY, prevP, prevS, cx, cy, cp, cSpeed);
                    break;
                case PENCIL: {
                    int stepSeed = record.seed ^ (segIndex * 19349663) ^ (i * 83492791);
                    stampPencilStep(canvas, record.color, cx, cy, cp, cTilt, stepSeed);
                    break;
                }
                case BRUSH:
                    drawBrushSubStep(canvas, record.color, prevX, prevY, cx, cy, cp, cSpeed,
                            bristleX, bristleY, bristlesInitialized);
                    break;
                default:
                    break;
            }

            prevX = cx;
            prevY = cy;
            prevP = cp;
            prevS = cSpeed;
        }
    }

    /**
     * Montblanc Meisterstück Oblique/Stub + Calligraphy Flex simulation:
     * Sweeps an angled (~38°) chisel nib blade along the curve so downstrokes become rich broad
     * ribbons while cross/upstrokes snap to razor-sharp hairlines, with authentic liquid-ink shading.
     */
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

        // Real gold flex nibs open their tines on downstrokes (dy > 0), stay tight on upstrokes
        float downAlignment = clamp(dy / dist, -1f, 1f);
        float downFlexBias = clamp(0.32f + 0.68f * ((downAlignment + 1f) * 0.5f), 0.15f, 1.0f);

        float h0 = computeFountainHalfNib(p0, sp0, downFlexBias);
        float h1 = computeFountainHalfNib(p1, sp1, downFlexBias);

        // Ink shading: deeper/richer ink on slow pressed downstrokes, luminous on fast hairlines
        float avgP = (p0 + p1) * 0.5f;
        float avgSp = (sp0 + sp1) * 0.5f;
        float slowness = 1f - clamp(avgSp / 1.5f, 0f, 1f);
        float richness = clamp(avgP * 0.50f + slowness * 0.30f + downFlexBias * 0.25f, 0f, 1f);
        int shadedColor = shadeFountainInk(baseColor, richness);

        float a0x = x0 - NIB_UX * h0;
        float a0y = y0 - NIB_UY * h0;
        float b0x = x0 + NIB_UX * h0;
        float b0y = y0 + NIB_UY * h0;

        float a1x = x1 - NIB_UX * h1;
        float a1y = y1 - NIB_UY * h1;
        float b1x = x1 + NIB_UX * h1;
        float b1y = y1 + NIB_UY * h1;

        // Convex trapezoid swept by the parallel nib blades
        quadPath.reset();
        quadPath.moveTo(a0x, a0y);
        quadPath.lineTo(b0x, b0y);
        quadPath.lineTo(b1x, b1y);
        quadPath.lineTo(a1x, a1y);
        quadPath.close();

        fountainFillPaint.setColor(shadedColor);
        fountainFillPaint.setAlpha(255);
        canvas.drawPath(quadPath, fountainFillPaint);

        // Bridge sub-pixel seam along the nib edge and guarantee razor-sharp hairline on parallel upstrokes
        fountainEdgePaint.setColor(shadedColor);
        fountainEdgePaint.setAlpha(255);
        fountainEdgePaint.setStrokeWidth(0.75f * density);
        canvas.drawLine(a1x, a1y, b1x, b1y, fountainEdgePaint);
        canvas.drawLine(x0, y0, x1, y1, fountainEdgePaint);
    }

    private float computeFountainHalfNib(float pressure, float speed, float downFlexBias) {
        // Base Montblanc oblique broad nib + calligraphy flex on pressure & downstrokes
        float baseHalfDp = 2.6f;
        float flexBoostDp = pressure * downFlexBias * 2.8f;
        float speedTighten = 1f - clamp(speed / 2.8f, 0f, 0.22f);
        return (baseHalfDp + flexBoostDp) * speedTighten * density;
    }

    private static int shadeFountainInk(int baseColor, float richness) {
        int r = Color.red(baseColor);
        int g = Color.green(baseColor);
        int b = Color.blue(baseColor);
        if (richness < 0.5f) {
            // Slightly brighter/luminous thin liquid film on fast hairlines
            float t = (0.5f - richness) * 0.52f;
            r = (int) (r + (255 - r) * t);
            g = (int) (g + (255 - g) * t);
            b = (int) (b + (255 - b) * t);
        } else {
            // Deeper concentrated ink pool on heavy/slow downstrokes
            float t = (richness - 0.5f) * 0.62f;
            r = (int) (r * (1f - t));
            g = (int) (g * (1f - t));
            b = (int) (b * (1f - t));
        }
        return Color.rgb(clampInt(r, 0, 255), clampInt(g, 0, 255), clampInt(b, 0, 255));
    }

    /**
     * Realistic graphite pencil renderer: samples a fixed screen-space paper-tooth heightfield
     * so graphite catches paper bumps and leaves dry micro-pores, widening into side-lead shading
     * when the S Pen is tilted.
     */
    private void stampPencilStep(
            Canvas canvas,
            int baseColor,
            float cx,
            float cy,
            float pressure,
            float tilt,
            int seed
    ) {
        // Convert pure ink black to natural graphite charcoal; soften colored pencils slightly
        int graphiteColor = toGraphiteTone(baseColor);

        // Upright S Pen = sharp textured lead; tilted S Pen (> ~28°) = wide side-lead shading
        float tiltFactor = clamp((tilt - 0.48f) / 0.65f, 0f, 1f);
        float radiusPx = (1.65f + pressure * 1.15f + tiltFactor * 6.2f) * density;
        int samples = (int) (24 + tiltFactor * 48 + pressure * 14);
        if (samples > 120) {
            samples = 120;
        }

        int lightCount = 0;
        int medCount = 0;
        int darkCount = 0;
        int rng = seed | 1;

        // Pressure controls how deeply graphite fills paper valleys
        float toothThreshold = 0.70f - pressure * 0.44f + tiltFactor * 0.14f;

        for (int i = 0; i < samples; i++) {
            rng ^= (rng << 13);
            rng ^= (rng >>> 17);
            rng ^= (rng << 5);
            float u1 = (rng & 0xFFFF) / 65535f;
            float u2 = ((rng >>> 16) & 0xFFFF) / 65535f;

            // Triangular radial distribution concentrates graphite near core with dusty edges
            float angle = u1 * 6.2831853f;
            float radial = (float) Math.sqrt(u2);
            float px = cx + (float) Math.cos(angle) * radial * radiusPx;
            float py = cy + (float) Math.sin(angle) * radial * radiusPx;

            int gx = ((int) px) & (GRAIN_SIZE - 1);
            int gy = ((int) py) & (GRAIN_SIZE - 1);
            float tooth = paperGrain[gy * GRAIN_SIZE + gx] / 255f;

            // Edges catch less graphite than the center of the lead
            float edgeFalloff = 1f - radial * 0.58f;
            float strength = (tooth * edgeFalloff - toothThreshold) * 2.7f;
            if (strength <= 0.04f) {
                continue;
            }

            if (strength > 0.62f && darkCount < pencilDarkPts.length - 2) {
                pencilDarkPts[darkCount++] = px;
                pencilDarkPts[darkCount++] = py;
            } else if (strength > 0.28f && medCount < pencilMedPts.length - 2) {
                pencilMedPts[medCount++] = px;
                pencilMedPts[medCount++] = py;
            } else if (lightCount < pencilLightPts.length - 2) {
                pencilLightPts[lightCount++] = px;
                pencilLightPts[lightCount++] = py;
            }
        }

        float grainDotPx = Math.max(1.4f, (0.85f + tiltFactor * 0.45f) * density);
        pencilPaint.setColor(graphiteColor);
        pencilPaint.setStrokeWidth(grainDotPx);

        float shadeScale = 1f - tiltFactor * 0.32f;
        if (lightCount > 0) {
            pencilPaint.setAlpha((int) clamp((32 + pressure * 34) * shadeScale, 18, 86));
            canvas.drawPoints(pencilLightPts, 0, lightCount, pencilPaint);
        }
        if (medCount > 0) {
            pencilPaint.setAlpha((int) clamp((68 + pressure * 64) * shadeScale, 40, 152));
            canvas.drawPoints(pencilMedPts, 0, medCount, pencilPaint);
        }
        if (darkCount > 0) {
            pencilPaint.setAlpha((int) clamp((118 + pressure * 96) * shadeScale, 75, 224));
            canvas.drawPoints(pencilDarkPts, 0, darkCount, pencilPaint);
        }
    }

    private static int toGraphiteTone(int color) {
        int r = Color.red(color);
        int g = Color.green(color);
        int b = Color.blue(color);
        // Lift very dark black slightly into natural metallic graphite charcoal
        if (r < 40 && g < 40 && b < 55) {
            return Color.rgb(54, 58, 66);
        }
        // Subtle dusty matte tint for colored pencils
        int avg = (r + g + b) / 3;
        r = (int) (r * 0.88f + avg * 0.12f);
        g = (int) (g * 0.88f + avg * 0.12f);
        b = (int) (b * 0.88f + avg * 0.12f);
        return Color.rgb(r, g, b);
    }

    /**
     * Expressive painterly brush with a soft translucent watercolor/sumi wash and 9 individual
     * curved bristle filaments that swell with pressure and splay into dry-brush streaks on fast flicks.
     */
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

        // Perpendicular vector across brush head
        float nx = -dy / dist;
        float ny = dx / dist;

        float halfWidth = computeBrushRadius(pressure, speed);
        float dryFactor = clamp((speed - 0.50f) / 1.35f, 0f, 0.78f);

        // 1. Soft translucent ink/watercolor halo wash (kept subtle so bristles read clearly)
        brushWashPaint.setColor(baseColor);
        brushWashPaint.setAlpha((int) clamp(12 + pressure * 16 - dryFactor * 10, 5, 30));
        brushWashPaint.setStrokeWidth(halfWidth * 1.95f);
        canvas.drawLine(x0, y0, x1, y1, brushWashPaint);

        // 2. Individual bristle tracks across the brush width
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
            // Outer bristles thin and separate on fast flicks (dry brush effect)
            float drySplit = 1f - dryFactor * (1f - weight) * 1.25f;
            if (drySplit > 0.14f) {
                // Alternate subtle ink richness across strands so hair strokes remain distinctly visible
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
        // Dramatic tapering: fine pointed tip on light/fast strokes, wide belly on firm press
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
