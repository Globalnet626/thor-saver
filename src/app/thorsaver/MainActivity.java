package app.thorsaver;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Presentation;
import android.graphics.Typeface;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.Log;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public final class MainActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ArrayList<Presentation> previews = new ArrayList<>();
    private final Runnable finishPreview = this::endPreview;
    private boolean previewing;
    private TextView status;
    private List<String> effects = List.of();
    private Button previewButton;
    private int selection;
    private final ExecutorService renderer = Executors.newSingleThreadExecutor();
    private Future<?> pending;
    private int request;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        try {
            effects = EffectCatalog.load(this);
        } catch (IOException exception) {
            // The menu can still show the error if package assets fail to load.
        }
        showMenu();
    }

    private void showMenu() {
        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        menu.setGravity(Gravity.CENTER);
        int padding = Math.round(24 * getResources().getDisplayMetrics().density);
        menu.setPadding(padding, padding, padding, padding);
        TextView title = new TextView(this);
        title.setText(R.string.app_name);
        title.setTextSize(24);
        menu.addView(title);
        status = new TextView(this);
        status.setGravity(Gravity.CENTER);
        status.setTextSize(15);
        status.setText(effects.isEmpty() ? "The bundled effects could not be loaded."
                : (ArtProvider.load(this).isEmpty() ? "" : "Using custom ASCII art. ")
                        + "Plays once. Tap to dismiss the preview.");
        menu.addView(status);
        if (!effects.isEmpty()) {
            var labels = new ArrayList<String>();
            labels.add("Random effect");
            for (String effect : effects) labels.add(EffectCatalog.label(effect));
            Button picker = new Button(this);
            picker.setText(labels.get(selection));
            picker.setContentDescription("Omarchy effect");
            picker.setOnClickListener(view -> chooseEffect(picker, labels));
            menu.addView(picker);
        }
        previewButton = new Button(this);
        previewButton.setText(Target.ODIN ? "Preview on Odin 3" : "Preview on both screens");
        previewButton.setEnabled(!effects.isEmpty());
        previewButton.setOnClickListener(view -> startPreview());
        menu.addView(previewButton);
        Button edit = new Button(this);
        edit.setText("Edit ASCII art");
        edit.setOnClickListener(view -> editArt());
        menu.addView(edit);
        if (Target.ODIN) addOdinControls(menu);
        setContentView(menu);
    }

    private void addOdinControls(LinearLayout menu) {
        Button odin = new Button(this);
        odin.setText("Use ODIN artwork");
        odin.setOnClickListener(v -> {
            try (var stream = getAssets().open("odin-logo.txt")) {
                String logo = new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)
                        .replace("\r", "").replaceFirst("\n$", "");
                cancelPreparation();
                ArtProvider.save(this, logo);
                showMenu();
            } catch (IOException e) {
                status.setText("Unable to read ODIN artwork.");
            }
        });
        menu.addView(odin);
        TextView note = new TextView(this);
        note.setText("OLED Pixel refresher  •  Enable this module for Odin Settings in Vector.");
        note.setGravity(Gravity.CENTER);
        note.setTextSize(13);
        menu.addView(note);
    }

    private void chooseEffect(Button picker, List<String> labels) {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        EditText filter = new EditText(this);
        filter.setSingleLine(true);
        filter.setHint("Find an effect");
        filter.setContentDescription("Filter effects");
        filter.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        content.addView(filter);
        ListView list = new ListView(this);
        int height = Math.round(208 * getResources().getDisplayMetrics().density);
        content.addView(list, new LinearLayout.LayoutParams(-1, height));
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_list_item_1, new ArrayList<>(labels));
        list.setAdapter(adapter);
        filter.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void afterTextChanged(Editable text) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                adapter.getFilter().filter(s);
            }
        });
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Omarchy effect")
                .setView(content)
                .setNegativeButton("Cancel", null)
                .create();
        list.setOnItemClickListener((parent, view, position, id) -> {
            String chosen = adapter.getItem(position);
            selection = labels.indexOf(chosen);
            picker.setText(chosen);
            dialog.dismiss();
        });
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        dialog.show();
    }

    private void editArt() {
        if (pending != null) {
            cancelPreparation();
            showMenu();
        }
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        input.setTypeface(Typeface.MONOSPACE);
        input.setGravity(Gravity.TOP);
        input.setMinLines(4);
        input.setMaxLines(6);
        input.setHorizontallyScrolling(true);
        input.setHint("Uses the Omarchy wordmark when blank");
        input.setText(ArtProvider.load(this));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("ASCII art")
                .setMessage("Up to 80 characters per line and 20 lines.")
                .setView(input)
                .setNegativeButton("Use default", (ignored, which) -> {
                    cancelPreparation();
                    ArtProvider.save(this, "");
                    showMenu();
                })
                .setNeutralButton("Cancel", null)
                .setPositiveButton("Save", null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String art = input.getText().toString().replace("\r\n", "\n")
                    .replace('\r', '\n').replace("\t", "    ");
            if (!art.matches("[\\x20-\\x7e\\u2500-\\u259f\\n]*")) {
                input.setError("Use printable ASCII or box and block characters.");
                return;
            }
            String[] lines = art.split("\n", -1);
            if (lines.length > 20) {
                input.setError("Use 20 lines or fewer.");
                return;
            }
            for (String line : lines) {
                if (line.length() <= 80) continue;
                input.setError("Keep each line to 80 characters.");
                return;
            }
            cancelPreparation();
            ArtProvider.save(this, art.trim().isEmpty() ? "" : art);
            dialog.dismiss();
            showMenu();
        });
    }

    private void startPreview() {
        String effect = selection == 0 ? EffectCatalog.pick(effects) : effects.get(selection - 1);
        String art = ArtProvider.load(this);
        int activeRequest = ++request;
        status.setText("Preparing " + EffectCatalog.label(effect) + "…");
        previewButton.setEnabled(false);
        pending = renderer.submit(() -> {
            try {
                EffectCatalog.Frames frames = art.isEmpty() ? EffectCatalog.Frames.load(this, effect)
                        : TtfxRenderer.render(this, getCacheDir(), art, effect);
                runOnUiThread(() -> {
                    if (request == activeRequest) showPreview(new EffectCatalog.Run(frames));
                });
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            } catch (IOException failure) {
                Log.w("ThorSaver", "Could not prepare " + effect, failure);
                runOnUiThread(() -> {
                    if (request != activeRequest) return;
                    status.setText("This effect could not be prepared.");
                    previewButton.setEnabled(true);
                });
            }
        });
    }

    private void showPreview(EffectCatalog.Run run) {
        pending = null;
        previewing = true;
        getWindow().setDecorFitsSystemWindows(false);
        SaverView main = new SaverView(this, run.frames().upper(), run.startedAt());
        main.setOnClickListener(view -> endPreview());
        setContentView(main);
        hideBars(getWindow());
        handler.postAtTime(finishPreview, run.startedAt() + SaverView.DURATION_MS);
        if (Target.ODIN) return;
        DisplayManager displays = getSystemService(DisplayManager.class);
        for (Display display : displays.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)) {
            if (display.getState() != Display.STATE_ON) continue;
            Presentation presentation = new Presentation(this, display);
            SaverView view = new SaverView(presentation.getContext(), run.frames().lower(),
                    run.startedAt());
            view.setOnClickListener(touch -> endPreview());
            presentation.setContentView(view);
            presentation.getWindow().setDecorFitsSystemWindows(false);
            try {
                presentation.show();
                hideBars(presentation.getWindow());
                previews.add(presentation);
            } catch (WindowManager.InvalidDisplayException ignored) {
                // The secondary screen may be switched off while preview is starting.
            }
        }
    }

    private void cancelPreparation() {
        request++;
        if (pending == null) return;
        pending.cancel(true);
        pending = null;
    }

    private void endPreview() {
        if (!previewing) return;
        closePreview();
        getWindow().setDecorFitsSystemWindows(true);
        getWindow().getDecorView().setSystemUiVisibility(0);
        WindowInsetsController controller = getWindow().getInsetsController();
        if (controller != null) controller.show(WindowInsets.Type.systemBars());
        showMenu();
    }

    private void closePreview() {
        handler.removeCallbacks(finishPreview);
        for (Presentation presentation : previews) presentation.dismiss();
        previews.clear();
        previewing = false;
    }

    @Override
    protected void onStop() {
        if (pending != null) {
            cancelPreparation();
            showMenu();
        }
        endPreview();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        renderer.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (previewing) endPreview();
        else super.onBackPressed();
    }

    private static void hideBars(Window window) {
        window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        WindowInsetsController controller = window.getInsetsController();
        if (controller == null) return;
        controller.setSystemBarsBehavior(
                WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        controller.hide(WindowInsets.Type.systemBars());
    }
}
