package app.thorsaver;

import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.UserManager;
import android.view.Display;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;

import java.util.List;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public final class RefresherHook implements IXposedHookLoadPackage {
    private static final String PACKAGE = "com.odin.settings";
    private static final String NAME = Target.ODIN ? "Odin Saver" : "Thor Saver";
    private static final String BUILD = Target.ODIN
            ? "Odin3_V1.0.0.187_20260616_193307_user"
            : "Thor_V1.0.0.377_20260206_165408_user";
    private final WeakHashMap<Object, EffectCatalog.Run> runs = new WeakHashMap<>();
    private final ExecutorService renderer = Executors.newSingleThreadExecutor();
    private Application application;
    private boolean artAvailable;
    private Future<?> preparation;
    private EffectCatalog.Frames next;
    private int generation;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam app) {
        if (!PACKAGE.equals(app.packageName) || !PACKAGE.equals(app.processName)
                || !BUILD.equals(Build.DISPLAY)) return;

        Class<?> refresher = XposedHelpers.findClassIfExists("q1.m", app.classLoader);
        if (refresher == null) {
            XposedBridge.log(NAME + ": stock renderer unavailable");
            return;
        }
        try {
            // Check and register cleanup before registering the rendering hook.
            XposedHelpers.findAndHookMethod(refresher, Target.ODIN ? "j" : "i", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam call) {
                    if (runs.remove(call.thisObject) != null) prepareNext();
                }
            });
            XposedHelpers.findAndHookMethod(refresher, Target.ODIN ? "k" : "j", Context.class, Rect.class,
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam call) {
                            applyAnimation(call);
                        }
                    });
            XposedHelpers.findAndHookMethod(Application.class, "attach", Context.class,
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam call) {
                            Application candidate = (Application) call.thisObject;
                            if (PACKAGE.equals(candidate.getPackageName())) {
                                // Wait for LoadedApk to finish binding the application context.
                                new Handler(Looper.getMainLooper()).post(() -> initialize(candidate));
                            }
                        }
                    });
            XposedBridge.log(NAME + ": hooks ready for " + BUILD);
        } catch (RuntimeException | LinkageError error) {
            XposedBridge.log(error);
        }
    }

    private void applyAnimation(XC_MethodHook.MethodHookParam call) {
        if (!(call.getResult() instanceof FrameLayout frame)
                || !(frame.getChildAt(0) instanceof ImageView stock)) return;

        try {
            Context host = (Context) call.args[0];
            boolean primary = host.getDisplay().getDisplayId() == Display.DEFAULT_DISPLAY;
            if (Target.ODIN && !primary) return;
            if (application == null && host.getApplicationContext() instanceof Application app) {
                initialize(app);
            }
            EffectCatalog.Run run = runs.get(call.thisObject);
            if (run == null) {
                EffectCatalog.Frames frames = next;
                next = null;
                if (frames == null) {
                    Context source = host.createPackageContext("app.thorsaver", 0);
                    frames = EffectCatalog.Frames.load(source, EffectCatalog.pick(EffectCatalog.load(source)));
                }
                run = new EffectCatalog.Run(frames);
                runs.put(call.thisObject, run);
            }
            SaverView view = new SaverView(host,
                    primary ? run.frames().upper() : run.frames().lower(), run.startedAt());
            FrameLayout.LayoutParams fullWindow = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            // AYN still treats child zero as the original ImageView. Keep the countdown above us.
            frame.addView(view, 1, fullWindow);
            stock.setVisibility(View.INVISIBLE);
        } catch (Exception | LinkageError error) {
            XposedBridge.log(error);
        }
    }

    private void initialize(Application host) {
        if (application != null) return;
        application = host;
        UserManager users = host.getSystemService(UserManager.class);
        if (users.isUserUnlocked()) {
            observeArt(host);
            return;
        }

        // Odin Settings starts before credential-protected app data is available.
        BroadcastReceiver unlock = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                observeArt(host);
                unregisterUnlockReceiver(host, this);
            }
        };
        try {
            host.registerReceiver(unlock, new IntentFilter(Intent.ACTION_USER_UNLOCKED),
                    Context.RECEIVER_NOT_EXPORTED);
        } catch (RuntimeException error) {
            XposedBridge.log(error);
        }
        if (users.isUserUnlocked()) {
            observeArt(host);
            unregisterUnlockReceiver(host, unlock);
        } else {
            prepareNext();
        }
    }

    private void unregisterUnlockReceiver(Application host, BroadcastReceiver unlock) {
        try {
            host.unregisterReceiver(unlock);
        } catch (IllegalArgumentException ignored) {
            // The settings process can replace its context while Android is starting.
        }
    }

    private void observeArt(Application host) {
        if (artAvailable) return;
        artAvailable = true;
        try {
            host.getContentResolver().registerContentObserver(ArtProvider.URI, false,
                    new ContentObserver(new Handler(Looper.getMainLooper())) {
                        @Override
                        public void onChange(boolean selfChange) {
                            next = null;
                            prepareNext();
                        }
                    });
        } catch (RuntimeException error) {
            XposedBridge.log(error);
        }
        prepareNext();
    }

    private void prepareNext() {
        Application host = application;
        if (host == null) return;
        int requested = ++generation;
        if (preparation != null) preparation.cancel(true);
        Handler ui = new Handler(Looper.getMainLooper());
        boolean readSavedArt = artAvailable;
        preparation = renderer.submit(() -> {
            try {
                Context source = host.createPackageContext("app.thorsaver", 0);
                List<String> effects = EffectCatalog.load(source);
                String effect = EffectCatalog.pick(effects);
                String art = "";
                if (readSavedArt) {
                    try {
                        art = ArtProvider.loadForRefresher(host);
                    } catch (RuntimeException error) {
                        XposedBridge.log(error);
                    }
                }
                EffectCatalog.Frames result = art.isEmpty()
                        ? EffectCatalog.Frames.load(source, effect)
                        : TtfxRenderer.render(source, host.getCacheDir(), art, effect);
                boolean custom = !art.isEmpty();
                ui.post(() -> {
                    if (requested == generation) {
                        next = result;
                        if (custom) XposedBridge.log(NAME + ": saved artwork prepared");
                    }
                });
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            } catch (Exception | LinkageError error) {
                XposedBridge.log(error);
            }
        });
    }
}
