package app.thorsaver;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.View;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.zip.GZIPInputStream;

final class SaverView extends View {
    private static final long SWEEP_DURATION_MS = 3000;
    static final long DURATION_MS = 3 * SWEEP_DURATION_MS;
    private static final int[] PALETTE = {0xff0a1030, 0xff361344, 0xff074048, 0xff4d2815};
    private static final float[] GRADIENT_STOPS = {0, .16f, .35f, .61f, .83f, 1};
    private static final int PHASES_PER_COLOR = 12;
    private static final int COLOR_PHASES = PALETTE.length * PHASES_PER_COLOR;

    record Sequence(int columns, int rows, int[] codePoints, String[] glyphs, int[][] frames) {
        static Sequence load(Context context, String effect, String panel) throws IOException {
            String name = effect + "-" + panel + ".frames.gz";
            try (var stream = new DataInputStream(
                    new BufferedInputStream(new GZIPInputStream(context.getAssets().open(name)),
                            32 * 1024))) {
                if (stream.readInt() != 0x54545332) throw new IOException("Invalid frame data");
                int columns = stream.readUnsignedByte();
                int rows = stream.readUnsignedByte();
                int[][] frames = new int[stream.readUnsignedShort()][];
                int[] codePoints = new int[stream.readUnsignedShort()];
                String[] glyphs = new String[codePoints.length];
                for (int i = 0; i < codePoints.length; i++) {
                    codePoints[i] = stream.readInt();
                    glyphs[i] = new String(Character.toChars(codePoints[i]));
                }
                for (int frame = 0; frame < frames.length; frame++) {
                    int[] cells = new int[stream.readUnsignedShort() * 3];
                    for (int i = 0; i < cells.length; i += 3) {
                        cells[i] = stream.readInt(); // Cell position and glyph index, 16 bits each.
                        cells[i + 1] = stream.readInt() | 0xff000000;
                        cells[i + 2] = stream.readInt();
                    }
                    frames[frame] = cells;
                }
                return new Sequence(columns, rows, codePoints, glyphs, frames);
            }
        }
    }

    private final Sequence sequence;
    private final long startedAt;
    private final Paint gradientPaint = new Paint();
    private final Paint glyphPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cellBackground = new Paint();
    private final LinearGradient[] gradientPhases = new LinearGradient[COLOR_PHASES];
    private final RenderNode foreground = new RenderNode("Omarchy glyphs");
    private int recordedFrame = -1;
    private float bandHeight;
    private float cellWidth;
    private float cellHeight;
    private float baseline;

    SaverView(Context context, Sequence sequence, long startedAt) {
        super(context);
        this.sequence = sequence;
        this.startedAt = startedAt;
        glyphPaint.setTypeface(Typeface.MONOSPACE);
        glyphPaint.setTextAlign(Paint.Align.CENTER);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        if (width == 0 || height == 0) return;
        cellWidth = (float) width / sequence.columns();
        cellHeight = (float) height / sequence.rows();
        glyphPaint.setTextSize(Math.min(cellHeight * .86f, cellWidth * 1.5f));
        Paint.FontMetrics metrics = glyphPaint.getFontMetrics();
        baseline = (cellHeight - metrics.ascent - metrics.descent) / 2;
        bandHeight = height * .44f;
        foreground.setPosition(0, 0, width, height);
        recordedFrame = -1;
        for (int phase = 0; phase < gradientPhases.length; phase++) {
            gradientPhases[phase] = gradientForPhase(phase);
        }
    }

    private LinearGradient gradientForPhase(int phase) {
        int firstColor = phase / PHASES_PER_COLOR;
        float blend = (float) (phase % PHASES_PER_COLOR) / PHASES_PER_COLOR;
        int[] colors = new int[GRADIENT_STOPS.length];
        colors[0] = colors[colors.length - 1] = Color.BLACK;
        for (int stop = 0; stop < PALETTE.length; stop++) {
            int from = PALETTE[(firstColor + stop) % PALETTE.length];
            int to = PALETTE[(firstColor + stop + 1) % PALETTE.length];
            colors[stop + 1] = Color.rgb(
                    interpolate(Color.red(from), Color.red(to), blend),
                    interpolate(Color.green(from), Color.green(to), blend),
                    interpolate(Color.blue(from), Color.blue(to), blend));
        }
        return new LinearGradient(0, 0, 0, bandHeight, colors, GRADIENT_STOPS, Shader.TileMode.CLAMP);
    }

    private static int interpolate(int from, int to, float fraction) {
        return Math.round(from + (to - from) * fraction);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        long elapsed = Math.min(DURATION_MS, Math.max(0, SystemClock.uptimeMillis() - startedAt));
        float progress = (float) elapsed / DURATION_MS;
        int width = getWidth();
        canvas.drawColor(Color.BLACK);
        int sweep = (int) Math.min(2, elapsed / SWEEP_DURATION_MS);
        float sweepProgress = (float) (elapsed - sweep * SWEEP_DURATION_MS) / SWEEP_DURATION_MS;
        float verticalPosition = sweep == 1 ? 1 - sweepProgress : sweepProgress;
        float bandTop = (getHeight() + bandHeight) * verticalPosition - bandHeight;
        int colorPhase = (int) (elapsed % SWEEP_DURATION_MS * COLOR_PHASES / SWEEP_DURATION_MS);
        gradientPaint.setShader(gradientPhases[colorPhase]);
        canvas.save();
        canvas.translate(0, bandTop);
        canvas.drawRect(0, 0, width, bandHeight, gradientPaint);
        canvas.restore();

        int[][] frames = sequence.frames();
        int frame = Math.min((int) (progress * frames.length), frames.length - 1);
        if (canvas.isHardwareAccelerated()) {
            if (frame != recordedFrame) {
                Canvas displayList = foreground.beginRecording();
                try {
                    drawCells(displayList, frames[frame]);
                } finally {
                    foreground.endRecording();
                }
                recordedFrame = frame;
            }
            canvas.drawRenderNode(foreground);
        } else {
            drawCells(canvas, frames[frame]);
        }
        if (elapsed < DURATION_MS) postInvalidateOnAnimation();
    }

    private void drawCells(Canvas canvas, int[] cells) {
        for (int i = 0; i < cells.length; i += 3) {
            int position = cells[i] >>> 16;
            int glyph = cells[i] & 0xffff;
            float x = position % sequence.columns() * cellWidth;
            float y = position / sequence.columns() * cellHeight;
            int background = cells[i + 2];
            if (background != 0) {
                // Preserve the traveling gradient behind effects with colored terminal cells.
                cellBackground.setColor(background | 0x60000000);
                canvas.drawRect(x, y, x + cellWidth, y + cellHeight, cellBackground);
            }
            glyphPaint.setColor(cells[i + 1]);
            switch (sequence.codePoints()[glyph]) {
                case ' ' -> { }
                case '█' -> canvas.drawRect(x, y, x + cellWidth, y + cellHeight, glyphPaint);
                case '▀' -> canvas.drawRect(x, y, x + cellWidth, y + cellHeight / 2, glyphPaint);
                case '▄' -> canvas.drawRect(x, y + cellHeight / 2,
                        x + cellWidth, y + cellHeight, glyphPaint);
                default -> canvas.drawText(sequence.glyphs()[glyph],
                        x + cellWidth / 2, y + baseline, glyphPaint);
            }
        }
    }
}
