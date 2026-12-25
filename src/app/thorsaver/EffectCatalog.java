package app.thorsaver;

import android.content.Context;
import android.os.SystemClock;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

final class EffectCatalog {
    record Frames(SaverView.Sequence upper, SaverView.Sequence lower) {
        static Frames load(Context context, String effect) throws IOException {
            SaverView.Sequence upper = SaverView.Sequence.load(context, effect, "upper");
            SaverView.Sequence lower = Target.ODIN ? null : SaverView.Sequence.load(context, effect, "lower");
            return new Frames(upper, lower);
        }
    }

    record Run(Frames frames, long startedAt) {
        Run(Frames frames) {
            this(frames, SystemClock.uptimeMillis());
        }
    }

    static List<String> load(Context context) throws IOException {
        try (var reader = new BufferedReader(new InputStreamReader(
                context.getAssets().open("effects.txt"), StandardCharsets.UTF_8))) {
            List<String> effects = reader.lines().filter(line -> !line.isEmpty())
                    .collect(Collectors.toList());
            if (effects.isEmpty()) throw new IOException("The effect catalog is empty");
            return effects;
        }
    }

    static String pick(List<String> effects) {
        return effects.get(ThreadLocalRandom.current().nextInt(effects.size()));
    }

    static String label(String effect) {
        return switch (effect) {
            case "binarypath" -> "Binary Path";
            case "blackhole" -> "Black Hole";
            case "bouncyballs" -> "Bouncy Balls";
            case "colorshift" -> "Color Shift";
            case "errorcorrect" -> "Error Correct";
            case "laseretch" -> "Laser Etch";
            case "middleout" -> "Middle Out";
            case "orbittingvolley" -> "Orbiting Volley";
            case "randomsequence" -> "Random Sequence";
            case "synthgrid" -> "Synth Grid";
            case "vhstape" -> "VHS Tape";
            default -> Character.toUpperCase(effect.charAt(0)) + effect.substring(1);
        };
    }
}
