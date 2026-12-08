package app.voyager;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.Interpolator;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;

/** Shared look: colours, glass surfaces and the press animation. */
final class Ui {
    static final int WHITE = 0xFFFFFFFF;
    static final int RED = 0xFFE5342B;
    /** Light glass for controls over the picture. */
    static final int GLASS = 0x24FFFFFF;
    /** Dark glass for panels that hold text. */
    static final int DARK_GLASS = 0xD91B1B1F;

    static final Interpolator EASE = new PathInterpolator(0.2f, 0f, 0f, 1f);
    static final Interpolator SPRING = new OvershootInterpolator(1.4f);

    private static float density = 1;

    /**
     * The layouts are drawn for a tablet. On a phone everything is scaled down together, by the
     * phone's short side against 560 dp, so rows of buttons still fit across the screen.
     */
    static void init(Context c) {
        android.util.DisplayMetrics m = c.getResources().getDisplayMetrics();
        float shortSide = Math.min(m.widthPixels, m.heightPixels) / m.density;
        density = m.density * Math.max(0.68f, Math.min(1f, shortSide / 560f));
    }

    /** True on a phone-sized screen, where some screens use a narrower layout. */
    static boolean compact(Context c) {
        android.util.DisplayMetrics m = c.getResources().getDisplayMetrics();
        return Math.min(m.widthPixels, m.heightPixels) / m.density < 600;
    }

    static int dp(float v) { return Math.round(v * density); }

    /**
     * Hides the status and navigation bars; a swipe from the edge shows them for a moment.
     * Android 11 and newer use WindowInsetsController; older versions keep the old flags.
     */
    @SuppressWarnings("deprecation")
    static void immersive(android.view.Window w) {
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
            android.view.WindowInsetsController c = w.getInsetsController();
            if (c != null) {
                c.hide(android.view.WindowInsets.Type.systemBars());
                c.setSystemBarsBehavior(android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
    }

    /**
     * Sends Back to one handler. Android 13 and newer call it through OnBackInvokedCallback
     * (enabled in the manifest); older versions call it from the activity's onBackPressed.
     */
    static void onBack(android.app.Activity a, Runnable back) {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            a.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, back::run);
        }
    }

    /** What Back does when a screen has nothing of its own to close, as Activity.onBackPressed does. */
    static void leave(android.app.Activity a) {
        // Since Android 12 Back on the first screen sends the app to the background instead of closing it.
        if (android.os.Build.VERSION.SDK_INT >= 31 && a.isTaskRoot()) a.moveTaskToBack(false);
        else a.finishAfterTransition();
    }

    /** The home screen's "Send to monitor" switch: tools put their content on a connected monitor by themselves. */
    static boolean sendToMonitor(Context c) {
        return c.getSharedPreferences("home", Context.MODE_PRIVATE).getBoolean("send", true);
    }

    static void setSendToMonitor(Context c, boolean on) {
        c.getSharedPreferences("home", Context.MODE_PRIVATE).edit().putBoolean("send", on).apply();
    }

    /** Logs a failure the app recovers from, so it shows in logcat under "Voyager". */
    static void warn(String what, Throwable e) { android.util.Log.w("Voyager", what, e); }

    /**
     * Frosted glass: a translucent body, a sheen on the upper half and a rim that catches
     * light at the top and bottom edges. A negative radius makes a capsule or circle.
     */
    static final class Glass extends Drawable {
        private final float radius;
        private final Paint body = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();

        Glass(float radius, int tint) {
            this.radius = radius;
            body.setColor(tint);
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(Math.max(1, dp(1)));
        }

        @Override
        protected void onBoundsChange(Rect b) {
            float half = rim.getStrokeWidth() / 2;
            box.set(b.left + half, b.top + half, b.right - half, b.bottom - half);
            sheen.setShader(new LinearGradient(0, b.top, 0, b.top + b.height() * 0.55f,
                    0x22FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
            rim.setShader(new LinearGradient(0, b.top, 0, b.bottom,
                    new int[] {0x99FFFFFF, 0x14FFFFFF, 0x14FFFFFF, 0x55FFFFFF},
                    new float[] {0f, 0.35f, 0.65f, 1f}, Shader.TileMode.CLAMP));
        }

        @Override
        public void draw(Canvas c) {
            float r = radius < 0 ? Math.min(box.width(), box.height()) / 2 : radius;
            c.drawRoundRect(box, r, r, body);
            c.drawRoundRect(box, r, r, sheen);
            c.drawRoundRect(box, r, r, rim);
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(ColorFilter filter) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** Squeezes on touch and springs back like a drop of liquid, then runs the action. */
    static void pressable(View v, float squeeze, Runnable action) {
        v.setClickable(true);
        v.setOnTouchListener((view, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    view.animate().scaleX(squeeze).scaleY(squeeze).setDuration(110).setInterpolator(EASE).start();
                    return true;
                case MotionEvent.ACTION_UP:
                    release(view);
                    if (e.getX() >= 0 && e.getY() >= 0 && e.getX() <= view.getWidth() && e.getY() <= view.getHeight()) {
                        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        action.run();
                    }
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    release(view);
                    return true;
                default:
                    return true;
            }
        });
    }

    private static void release(View view) {
        view.animate().scaleX(1f).scaleY(1f).setDuration(420).setInterpolator(SPRING).start();
    }

    private Ui() { }
}
