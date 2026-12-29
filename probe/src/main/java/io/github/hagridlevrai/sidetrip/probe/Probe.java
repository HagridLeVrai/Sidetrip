package io.github.hagridlevrai.sidetrip.probe;

import android.app.Activity;
import android.app.Application;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Debug;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Sends reports to Sidetrip from inside an app being tested.
 *
 * <p>Holding three fingers on the screen, or calling {@link #report}, opens Sidetrip with a
 * screenshot and the recent log. A crash opens it too, with its stack trace. Nothing leaves the
 * phone from here: Sidetrip shows what it received and waits for the tester to send it.
 *
 * <p>The probe starts by itself. It belongs in test builds only.
 */
public final class Probe {
    static final String TAG = "SidetripProbe";
    private static final String SIDETRIP = "io.github.hagridlevrai.sidetrip";
    private static final String ACTION = SIDETRIP + ".REPORT";
    private static final int FINGERS = 3;
    private static final long HOLD_MS = 600;
    private static final int LOG_LINES = 400;
    /** An intent carries less than a megabyte in all. */
    private static final int MAX_LOG = 60_000;

    private static final Map<String, String> details = new LinkedHashMap<>();
    private static final ArrayDeque<String> ownLog = new ArrayDeque<>();
    private static Application application;
    private static WeakReference<Activity> current = new WeakReference<>(null);
    private static boolean busy;

    private Probe() {
    }

    /** Adds a line to every report: a level, a seed, a number of frames per second. */
    public static void put(String name, Object value) {
        synchronized (details) {
            if (value == null) details.remove(name); else details.put(name, String.valueOf(value));
        }
    }

    /** Keeps a line for the next report, and writes it to the usual log as well. */
    public static void log(String line) {
        Log.i(TAG, line);
        synchronized (ownLog) {
            ownLog.add(line);
            while (ownLog.size() > LOG_LINES) ownLog.poll();
        }
    }

    /** Opens Sidetrip with the current screen. */
    public static void report() {
        Activity activity = current.get();
        if (activity != null) report(activity);
    }

    public static void report(final Activity activity) {
        if (busy) return;
        busy = true;
        final HandlerThread worker = new HandlerThread("sidetrip-probe");
        worker.start();
        new Handler(worker.getLooper()).post(() -> {
            Uri picture = null;
            try {
                Bitmap bitmap = capture(activity, worker.getLooper());
                if (bitmap != null) picture = save(activity, bitmap);
            } catch (IOException | InterruptedException | RuntimeException e) {
                Log.w(TAG, "No screenshot", e);
            }
            final Intent intent = intent(activity, "bug", null, readLog(), picture);
            activity.runOnUiThread(() -> {
                busy = false;
                open(activity, intent);
            });
            worker.quitSafely();
        });
    }

    static void install(Application app) {
        if (application != null) return;
        application = app;
        app.registerActivityLifecycleCallbacks(new Lifecycle());
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> crashed(previous, thread, error));
    }

    private static void crashed(Thread.UncaughtExceptionHandler previous, Thread thread, Throwable error) {
        boolean opened = false;
        try {
            StringWriter trace = new StringWriter();
            error.printStackTrace(new PrintWriter(trace));
            Log.e(TAG, "Crash in thread " + thread.getName(), error);
            Activity activity = current.get();
            if (activity != null) {
                Throwable cause = error;
                while (cause.getCause() != null && cause.getCause() != cause) cause = cause.getCause();
                String log = readLog();
                // The trace comes last: Sidetrip keeps the end when it has to cut.
                Intent intent = intent(activity, "crash", cause.toString(), log + "\n\n" + trace, null);
                opened = open(activity, intent);
            }
        } catch (Throwable e) {
            Log.w(TAG, "The crash could not be handed over", e);
        }
        boolean systemHandler = previous == null || previous.getClass().getName().startsWith("com.android.internal.os.RuntimeInit");
        if (opened && systemHandler) {
            // Android's own window would hide the report.
            Process.killProcess(Process.myPid());
            System.exit(10);
        } else if (previous != null) {
            previous.uncaughtException(thread, error);
        }
    }

    private static boolean open(Activity activity, Intent intent) {
        try {
            activity.startActivity(intent);
            return true;
        } catch (ActivityNotFoundException e) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                Toast.makeText(activity, say("Sidetrip isn’t installed", "Sidetrip n’est pas installé"), Toast.LENGTH_LONG).show();
            }
            return false;
        }
    }

    private static Intent intent(Context context, String kind, String text, String log, Uri picture) {
        Intent intent = new Intent(ACTION)
                .setPackage(SIDETRIP)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("app", context.getPackageName())
                .putExtra("kind", kind)
                .putExtra("log", log.length() > MAX_LOG ? log.substring(log.length() - MAX_LOG) : log)
                .putExtra("details", describe(context));
        if (text != null) intent.putExtra(Intent.EXTRA_TEXT, text);
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            long code = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ? info.getLongVersionCode() : info.versionCode;
            intent.putExtra("versionCode", code).putExtra("versionName", info.versionName);
        } catch (PackageManager.NameNotFoundException e) {
            Log.w(TAG, "No version", e);
        }
        if (picture != null) {
            intent.setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, picture).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            intent.setClipData(android.content.ClipData.newRawUri(null, picture));
        }
        return intent;
    }

    private static String say(String english, String french) {
        return "fr".equals(java.util.Locale.getDefault().getLanguage()) ? french : english;
    }

    private static Bundle describe(Context context) {
        Bundle bundle = new Bundle();
        Debug.MemoryInfo memory = new Debug.MemoryInfo();
        Debug.getMemoryInfo(memory);
        bundle.putString(say("Memory", "Mémoire"), memory.getTotalPss() / 1024 + say(" MB", " Mo"));
        boolean portrait = context.getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT;
        bundle.putString("Orientation", portrait ? "portrait" : say("landscape", "paysage"));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            long seconds = (SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()) / 1000;
            bundle.putString(say("Open for", "Ouverte depuis"), seconds < 120 ? seconds + " s" : seconds / 60 + " min");
        }
        synchronized (details) {
            for (Map.Entry<String, String> entry : details.entrySet()) bundle.putString(entry.getKey(), entry.getValue());
        }
        return bundle;
    }

    /** An app may read its own log without asking for anything. */
    private static String readLog() {
        StringBuilder text = new StringBuilder();
        java.lang.Process process = null;
        try {
            process = new ProcessBuilder("logcat", "-d", "-v", "time", "-t", String.valueOf(LOG_LINES)).redirectErrorStream(true).start();
            BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), "UTF-8"));
            for (String line; (line = reader.readLine()) != null; ) {
                if (!line.startsWith("---------")) text.append(line).append('\n');
            }
        } catch (IOException e) {
            // Without logcat, the lines given to log() are better than nothing.
            synchronized (ownLog) {
                for (String line : ownLog) text.append(line).append('\n');
            }
        } finally {
            if (process != null) process.destroy();
        }
        return text.toString();
    }

    /** The window, plus what games draw on a surface of their own underneath it. */
    private static Bitmap capture(Activity activity, Looper looper) throws InterruptedException {
        final View root = activity.getWindow().getDecorView();
        if (root.getWidth() == 0 || root.getHeight() == 0) return null;
        Bitmap window = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            final CountDownLatch drawn = new CountDownLatch(1);
            activity.runOnUiThread(() -> {
                root.draw(new Canvas(window));
                drawn.countDown();
            });
            return drawn.await(2, TimeUnit.SECONDS) ? window : null;
        }
        // Answers come on the main thread: this one is waiting for them.
        Handler answers = new Handler(Looper.getMainLooper());
        Bitmap result = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(result);
        List<SurfaceView> surfaces = new ArrayList<>();
        collect(root, surfaces);
        for (SurfaceView surface : surfaces) {
            if (!surface.getHolder().getSurface().isValid() || surface.getWidth() == 0 || surface.getHeight() == 0) continue;
            Bitmap part = Bitmap.createBitmap(surface.getWidth(), surface.getHeight(), Bitmap.Config.ARGB_8888);
            CountDownLatch done = new CountDownLatch(1);
            int[] status = {-1};
            PixelCopy.request(surface, part, code -> {
                status[0] = code;
                done.countDown();
            }, answers);
            if (done.await(2, TimeUnit.SECONDS) && status[0] == PixelCopy.SUCCESS) {
                int[] place = new int[2];
                surface.getLocationInWindow(place);
                canvas.drawBitmap(part, null, new Rect(place[0], place[1], place[0] + surface.getWidth(), place[1] + surface.getHeight()), null);
            }
        }
        CountDownLatch done = new CountDownLatch(1);
        int[] status = {-1};
        PixelCopy.request(activity.getWindow(), window, code -> {
            status[0] = code;
            done.countDown();
        }, answers);
        if (done.await(2, TimeUnit.SECONDS) && status[0] == PixelCopy.SUCCESS) canvas.drawBitmap(window, 0, 0, null);
        else if (surfaces.isEmpty()) return null;
        return result;
    }

    private static void collect(View view, List<SurfaceView> into) {
        if (view.getVisibility() != View.VISIBLE) return;
        if (view instanceof SurfaceView) into.add((SurfaceView) view);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), into);
        }
    }

    private static Uri save(Context context, Bitmap bitmap) throws IOException {
        File file = ProbeProvider.picture(context);
        File folder = file.getParentFile();
        if (folder != null && !folder.isDirectory() && !folder.mkdirs()) throw new IOException("No cache folder");
        try (FileOutputStream out = new FileOutputStream(file)) {
            bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out);
        }
        return ProbeProvider.uri(context);
    }

    private static final class Lifecycle implements Application.ActivityLifecycleCallbacks {
        @Override
        public void onActivityResumed(Activity activity) {
            current = new WeakReference<>(activity);
            Window window = activity.getWindow();
            Window.Callback callback = window.getCallback();
            if (callback != null && !(callback instanceof TouchWatcher)) window.setCallback(new TouchWatcher(callback, activity));
        }

        @Override
        public void onActivityDestroyed(Activity activity) {
            if (current.get() == activity) current.clear();
        }

        @Override
        public void onActivityCreated(Activity activity, Bundle state) {
        }

        @Override
        public void onActivityStarted(Activity activity) {
        }

        @Override
        public void onActivityPaused(Activity activity) {
        }

        @Override
        public void onActivityStopped(Activity activity) {
        }

        @Override
        public void onActivitySaveInstanceState(Activity activity, Bundle state) {
        }
    }

    /** Notices three fingers held still, and lets every touch through to the app. */
    private static final class TouchWatcher extends WindowCallbackWrapper {
        private final Handler handler = new Handler(Looper.getMainLooper());
        private final Activity activity;
        private final Runnable trigger;
        private final float[] startX = new float[FINGERS];
        private final float[] startY = new float[FINGERS];
        private boolean armed;

        TouchWatcher(Window.Callback inner, Activity activity) {
            super(inner);
            this.activity = activity;
            this.trigger = () -> {
                armed = false;
                activity.getWindow().getDecorView().performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                report(activity);
            };
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent event) {
            watch(event);
            return super.dispatchTouchEvent(event);
        }

        private void watch(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_POINTER_DOWN:
                    if (event.getPointerCount() == FINGERS) {
                        for (int i = 0; i < FINGERS; i++) {
                            startX[i] = event.getX(i);
                            startY[i] = event.getY(i);
                        }
                        armed = true;
                        handler.postDelayed(trigger, HOLD_MS);
                    } else {
                        disarm();
                    }
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (armed && moved(event)) disarm();
                    break;
                case MotionEvent.ACTION_POINTER_UP:
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    disarm();
                    break;
                default:
                    break;
            }
        }

        private boolean moved(MotionEvent event) {
            float slop = 24 * activity.getResources().getDisplayMetrics().density;
            for (int i = 0; i < Math.min(FINGERS, event.getPointerCount()); i++) {
                if (Math.abs(event.getX(i) - startX[i]) > slop || Math.abs(event.getY(i) - startY[i]) > slop) return true;
            }
            return false;
        }

        private void disarm() {
            armed = false;
            handler.removeCallbacks(trigger);
        }
    }
}
