package app.thorsaver;

import android.content.Context;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

/** Runs the bundled ttfx engine with the user's text and samples one complete effect. */
final class TtfxRenderer {
    private static final int ROWS = 45;
    private static final int FRAMES = 270;
    private static final int DEFAULT_INK = 0xffebebeb;
    private static final byte[] FRAME_MARKER = "\u001b7\u001b[45A".getBytes(StandardCharsets.US_ASCII);

    static EffectCatalog.Frames render(Context source, File scratch, String art, String effect)
            throws IOException, InterruptedException {
        File engine = new File(source.getApplicationInfo().nativeLibraryDir, "libttfx.so");
        File input = File.createTempFile("ttfx-art-", ".txt", scratch);
        try {
            try (var writer = new FileOutputStream(input)) {
                writer.write(art.getBytes(StandardCharsets.UTF_8));
            }
            String seed = Integer.toString(ThreadLocalRandom.current().nextInt(Integer.MAX_VALUE));
            return new EffectCatalog.Frames(renderPanel(engine, input, scratch, effect, 120, seed),
                    Target.ODIN ? null : renderPanel(engine, input, scratch, effect, 96, seed));
        } finally {
            input.delete();
        }
    }

    private static SaverView.Sequence renderPanel(File engine, File input, File scratch,
            String effect, int columns, String seed) throws IOException, InterruptedException {
        File terminal = File.createTempFile("ttfx-", ".ansi", scratch);
        try {
            var command = new ArrayList<>(List.of(engine.getAbsolutePath(), "-i",
                    input.getAbsolutePath(), "--frame-rate", "0", "--canvas-width",
                    Integer.toString(columns), "--canvas-height", Integer.toString(ROWS),
                    "--ignore-terminal-dimensions", "--reuse-canvas", "--anchor-canvas", "c",
                    "--anchor-text", "c", "--no-eol", "--no-restore-cursor", "--seed", seed,
                    effect));
            if (effect.equals("matrix")) command.addAll(List.of("--rain-time", "6"));
            if (effect.equals("thunderstorm")) command.addAll(List.of("--storm-time", "6"));
            Process render = new ProcessBuilder(command).redirectOutput(terminal)
                    .redirectError(new File("/dev/null")).start();
            try {
                if (!render.waitFor(30, TimeUnit.SECONDS) || render.exitValue() != 0) {
                    throw new IOException("ttfx could not render " + effect);
                }
            } finally {
                if (render.isAlive()) render.destroyForcibly();
            }
            return sample(terminal, columns);
        } finally {
            terminal.delete();
        }
    }

    private static List<Long> frameOffsets(File terminal) throws IOException {
        var offsets = new ArrayList<Long>();
        try (var input = new BufferedInputStream(new FileInputStream(terminal))) {
            byte[] buffer = new byte[64 * 1024];
            long position = 0;
            int matched = 0;
            int count;
            while ((count = input.read(buffer)) != -1) {
                for (int i = 0; i < count; i++) {
                    byte value = buffer[i];
                    if (value == FRAME_MARKER[matched]) {
                        matched++;
                        if (matched == FRAME_MARKER.length) {
                            offsets.add(position + i + 1);
                            matched = 0;
                        }
                    } else {
                        matched = value == FRAME_MARKER[0] ? 1 : 0;
                    }
                }
                position += count;
            }
        }
        if (offsets.isEmpty()) throw new IOException("ttfx produced no animation");
        return offsets;
    }

    private static SaverView.Sequence sample(File terminal, int columns)
            throws IOException, InterruptedException {
        List<Long> offsets = frameOffsets(terminal);
        var glyphs = new HashMap<Integer, Integer>();
        int[][] frames = new int[FRAMES][];
        try (var input = new RandomAccessFile(terminal, "r")) {
            int last = -1;
            for (int frame = 0; frame < FRAMES; frame++) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                int source = Math.round((float) frame * (offsets.size() - 1) / (FRAMES - 1));
                if (source == last) {
                    frames[frame] = frames[frame - 1];
                    continue;
                }
                long start = offsets.get(source);
                long end = source + 1 == offsets.size()
                        ? input.length() : offsets.get(source + 1) - FRAME_MARKER.length;
                if (end <= start || end - start > 2_000_000) {
                    throw new IOException("Invalid ttfx frame length");
                }
                byte[] data = new byte[(int) (end - start)];
                input.seek(start);
                input.readFully(data);
                frames[frame] = parse(new String(data, StandardCharsets.UTF_8), columns, glyphs);
                last = source;
            }
        }
        int[] codePoints = new int[glyphs.size()];
        String[] labels = new String[glyphs.size()];
        for (var entry : glyphs.entrySet()) {
            int index = entry.getValue();
            codePoints[index] = entry.getKey();
            labels[index] = new String(Character.toChars(codePoints[index]));
        }
        return new SaverView.Sequence(columns, ROWS, codePoints, labels, frames);
    }

    private static int[] parse(String frame, int columns, Map<Integer, Integer> glyphs)
            throws IOException {
        int length = frame.length();
        if (frame.endsWith("\u001b7\u001b8")) length -= 4;
        else if (frame.endsWith("\u001b8")) length -= 2;
        if (length > 0 && frame.charAt(length - 1) == '\n') length--;
        int[] cells = new int[columns * ROWS * 3];
        int[] sgr = new int[16];
        int x = 0, y = 0, count = 0, ink = DEFAULT_INK, background = 0;
        for (int offset = 0; offset < length;) {
            int glyph = frame.codePointAt(offset);
            if (glyph == '\u001b') {
                int end = frame.indexOf('m', offset + 2);
                if (end < 0 || end >= length || frame.charAt(offset + 1) != '[') {
                    throw new IOException("Invalid ttfx escape");
                }
                int params = parseSgr(frame, offset + 2, end, sgr);
                for (int i = 0; i < params; i++) {
                    int code = sgr[i];
                    if (code == 0) {
                        ink = DEFAULT_INK;
                        background = 0;
                    } else if (code == 39) {
                        ink = DEFAULT_INK;
                    } else if (code == 49) {
                        background = 0;
                    } else if ((code == 38 || code == 48) && i + 4 < params && sgr[i + 1] == 2) {
                        int rgb = (sgr[i + 2] << 16) | (sgr[i + 3] << 8) | sgr[i + 4];
                        if (code == 38) ink = rgb | 0xff000000;
                        else background = rgb;
                        i += 4;
                    } else {
                        throw new IOException("Unknown ttfx color");
                    }
                }
                offset = end + 1;
            } else if (glyph == '\n') {
                if (x != columns) throw new IOException("Invalid ttfx row width");
                x = 0;
                y++;
                offset++;
            } else {
                if (x >= columns || y >= ROWS) throw new IOException("Invalid ttfx coordinates");
                if (glyph != ' ' || background != 0) {
                    Integer index = glyphs.get(glyph);
                    if (index == null) {
                        index = glyphs.size();
                        glyphs.put(glyph, index);
                    }
                    cells[count++] = ((y * columns + x) << 16) | index;
                    cells[count++] = ink;
                    cells[count++] = background;
                }
                x++;
                offset += Character.charCount(glyph);
            }
        }
        if (y != ROWS - 1 || x != columns) throw new IOException("Incomplete ttfx frame");
        return Arrays.copyOf(cells, count);
    }

    private static int parseSgr(String text, int start, int end, int[] values) throws IOException {
        int index = 0, value = 0;
        for (int i = start; i < end; i++) {
            char character = text.charAt(i);
            if (character == ';' && index < values.length - 1) {
                values[index++] = value;
                value = 0;
            } else if (character >= '0' && character <= '9') {
                value = 10 * value + character - '0';
            } else {
                throw new IOException("Invalid ttfx color value");
            }
        }
        values[index++] = value;
        return index;
    }
}
