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
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.Interpolator;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;

/**
 * Shared look: Jupiter's colours, warm liquid glass, the banded backdrop and the press animation.
 * Ivory for text and lines; ochre, tan and the Great Red Spot's rust for accents.
 */
final class Ui {
    /** Ivory: text, icons and lines. */
    static final int WHITE = 0xFFF6ECDF;
    /** The Great Red Spot: selection, "on" and the pen. Follows your accent (Theme). */
    static int RED = 0xFFD0603F;
    /** Ochre and tan: fine accent lines. Ochre is your accent colour (Theme). */
    static int OCHRE = 0xFFE3A857;
    static int TAN = 0xFFD8B48E;
    /** Brown of Jupiter's darker belts. */
    static int BELT = 0xFF8E5B3C;
    /** Light glass for controls over the picture, warmed a little. */
    static final int GLASS = 0x26FFE6CC;
    /** Dark glass for panels that hold text. */
    static final int DARK_GLASS = 0xE61C1512;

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
        Theme.load(c);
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
    /** "Just now", "5 minutes ago", "Yesterday", "3 Dec": how long ago something changed. */
    static String ago(long time) {
        long now = System.currentTimeMillis();
        if (Math.abs(now - time) < 60_000) return "Just now";
        return android.text.format.DateUtils.getRelativeTimeSpanString(time, now, android.text.format.DateUtils.MINUTE_IN_MILLIS).toString();
    }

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
        private final Paint lit = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();
        private final int top, bottom;
        /** How much brighter it shows while pressed, 0 to 1. */
        private float lift;

        Glass(float radius, int tint) {
            this(radius, tint, tint);
        }

        /** Coloured glass, shading from one colour at the top to another at the bottom. */
        Glass(float radius, int top, int bottom) {
            this.radius = radius;
            this.top = top;
            this.bottom = bottom;
            body.setColor(top);
            lit.setColor(0xFFFFF4E6);
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(Math.max(1, dp(1)));
        }

        void setLift(float lift) {
            this.lift = lift;
            invalidateSelf();
        }

        @Override
        protected void onBoundsChange(Rect b) {
            float half = rim.getStrokeWidth() / 2;
            box.set(b.left + half, b.top + half, b.right - half, b.bottom - half);
            body.setShader(top == bottom ? null : new LinearGradient(b.left, b.top, b.right * 0.3f, b.bottom,
                    top, bottom, Shader.TileMode.CLAMP));
            sheen.setShader(new LinearGradient(0, b.top, 0, b.top + b.height() * 0.55f,
                    0x24FFF1E0, 0x00FFF1E0, Shader.TileMode.CLAMP));
            // Ivory light catches the top edge; a warm ochre glow the bottom one.
            rim.setShader(new LinearGradient(0, b.top, 0, b.bottom,
                    new int[] {0xA6FFF3E3, 0x18FFE6CC, 0x18FFE6CC, 0x80E3A857},
                    new float[] {0f, 0.35f, 0.65f, 1f}, Shader.TileMode.CLAMP));
        }

        @Override
        public void draw(Canvas c) {
            float r = radius < 0 ? Math.min(box.width(), box.height()) / 2 : radius;
            c.drawRoundRect(box, r, r, body);
            c.drawRoundRect(box, r, r, sheen);
            c.drawRoundRect(box, r, r, rim);
            if (lift > 0) {
                lit.setAlpha(Math.round(lift * 34));
                c.drawRoundRect(box, r, r, lit);
            }
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(ColorFilter filter) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /**
     * The backdrop behind every screen: near-black space warming to deep brown, with Jupiter's
     * bands as fine curved lines across a planet rising from the lower corner, its Great Red
     * Spot outlined, and two thin orbits.
     */
    static final class Backdrop extends Drawable {
        private final Paint base = new Paint(), line = new Paint(Paint.ANTI_ALIAS_FLAG), glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path band = new android.graphics.Path();
        private final RectF oval = new RectF();

        Backdrop() {
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeCap(Paint.Cap.ROUND);
            glow.setStyle(Paint.Style.FILL);
        }

        @Override
        protected void onBoundsChange(Rect b) {
            base.setShader(new LinearGradient(0, b.top, b.width() * 0.4f, b.bottom,
                    Theme.sky(Theme.planet), new float[] {0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        }

        @Override
        public void draw(Canvas c) {
            Rect b = getBounds();
            float w = b.width(), h = b.height(), unit = Math.max(w, h);
            c.drawRect(b, base);
            int planet = Theme.planet;
            if (planet == Theme.MIDNIGHT) {
                // No planet: two faint orbits only.
                line.setStrokeWidth(Math.max(1f, unit * 0.0011f));
                line.setColor(0x1AF6ECDF);
                oval.set(b.left - w * 0.3f, b.top + h * 0.45f, b.left + w * 1.4f, b.top + h * 1.5f);
                c.drawOval(oval, line);
                line.setColor((Ui.OCHRE & 0x00FFFFFF) | 0x22000000);
                oval.set(b.left - w * 0.6f, b.top + h * 0.6f, b.left + w * 1.7f, b.top + h * 1.9f);
                c.drawOval(oval, line);
                return;
            }
            int[] disc = Theme.disc(planet), tones = Theme.bands(planet);
            // The planet: a large disc low on the right, mostly off screen.
            float r = unit * 0.62f, cx = b.left + w * 0.98f, cy = b.top + h + r * 0.38f;
            glow.setShader(new android.graphics.RadialGradient(cx, cy, r * 1.25f,
                    new int[] {disc[3], (disc[3] & 0x00FFFFFF) | 0x14000000, disc[3] & 0x00FFFFFF}, new float[] {0.7f, 0.85f, 1f}, Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, r * 1.25f, glow);
            // The disc itself, faintly lit from the upper left like a planet half in shadow.
            glow.setShader(new android.graphics.RadialGradient(cx - r * 0.55f, cy - r * 0.75f, r * 1.3f,
                    new int[] {disc[0], disc[1], disc[2]}, new float[] {0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, r, glow);
            glow.setShader(null);
            c.save();
            band.reset();
            band.addCircle(cx, cy, r, android.graphics.Path.Direction.CW);
            c.clipPath(band);
            // Bands: gently curved lines, warm colours, close together in places like the real belts.
            float[] at = {-0.86f, -0.78f, -0.71f, -0.58f, -0.52f, -0.40f, -0.31f, -0.22f, -0.12f, 0.0f};
            int t = tones[0], o = tones[1], bl = tones[2], sp = tones[3];
            int[] colors = {t, o, bl, t, sp, o, bl, t, o, bl};
            for (int i = 0; i < at.length; i++) {
                float y = cy + at[i] * r;
                line.setStrokeWidth(Math.max(1f, unit * (i % 3 == 0 ? 0.0028f : 0.0014f)));
                line.setColor((colors[i] & 0x00FFFFFF) | (i % 3 == 0 ? 0x80000000 : 0x52000000));
                band.reset();
                band.moveTo(cx - r, y + r * 0.05f);
                band.quadTo(cx, y - r * 0.07f, cx + r, y + r * 0.05f);
                c.drawPath(band, line);
            }
            // The Great Red Spot, drawn as two fine ovals.
            float sx = cx - r * 0.24f, sy = cy - r * 0.645f;
            line.setColor((sp & 0x00FFFFFF) | 0x80000000);
            line.setStrokeWidth(Math.max(1f, unit * 0.0022f));
            oval.set(sx - r * 0.11f, sy - r * 0.045f, sx + r * 0.11f, sy + r * 0.045f);
            c.drawOval(oval, line);
            line.setColor((sp & 0x00FFFFFF) | 0x40000000);
            oval.inset(-r * 0.03f, -r * 0.017f);
            c.drawOval(oval, line);
            c.restore();
            // The planet's lit edge, and two thin orbits sweeping across the screen.
            line.setStrokeWidth(Math.max(1f, unit * 0.0018f));
            line.setColor((o & 0x00FFFFFF) | 0x66000000);
            oval.set(cx - r, cy - r, cx + r, cy + r);
            c.drawArc(oval, 180, 90, false, line);
            if (planet == Theme.SATURN) {
                // Saturn's rings, tilted across the disc.
                c.save();
                c.rotate(-14, cx, cy);
                for (int i = 0; i < 3; i++) {
                    line.setStrokeWidth(Math.max(1f, unit * (0.006f - i * 0.0016f)));
                    line.setColor((tones[i] & 0x00FFFFFF) | 0x3A000000);
                    float rr = r * (1.35f + i * 0.13f);
                    oval.set(cx - rr, cy - rr * 0.22f, cx + rr, cy + rr * 0.22f);
                    c.drawOval(oval, line);
                }
                c.restore();
            }
            line.setColor(0x1FF6ECDF);
            line.setStrokeWidth(Math.max(1f, unit * 0.0011f));
            oval.set(cx - r * 1.9f, cy - r * 0.95f, cx + r * 0.9f, cy + r * 0.55f);
            c.drawOval(oval, line);
            line.setColor(0x14F6ECDF);
            oval.set(cx - r * 2.4f, cy - r * 1.35f, cx + r * 1.2f, cy + r * 0.8f);
            c.drawOval(oval, line);
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(ColorFilter filter) { }
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }

    /** Squeezes on touch and springs back like a drop of liquid, then runs the action. */
    /**
     * Makes a view a button that feels like soft glass: pressed, it lights up and stretches a
     * little towards the finger, follows it a few pixels, and springs back when let go. A bigger
     * squeeze (a smaller number) stretches it more.
     */
    static void pressable(View v, float squeeze, Runnable action) {
        v.setClickable(true);
        // TalkBack, a keyboard's Enter and a mouse arrive as clicks; fingers go through the touch
        // listener below, which uses up the touch, so a tap never runs the action twice.
        v.setOnClickListener(x -> action.run());
        final float[] down = new float[2];
        v.setOnTouchListener((view, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    down[0] = e.getRawX();
                    down[1] = e.getRawY();
                    int w = Math.max(1, view.getWidth()), h = Math.max(1, view.getHeight());
                    // Stretch from the finger: a few dp wider, a touch flatter, like pressed jelly.
                    float give = Math.max(0.02f, 1 - squeeze);
                    float grow = Math.min(dp(10) + w * give * 0.5f, dp(22));
                    view.setPivotX(Math.max(0, Math.min(w, e.getX())));
                    view.setPivotY(h / 2f);
                    view.animate().scaleX(1 + grow / w).scaleY(1 - Math.min(give * 0.35f, dp(3) / (float) h))
                            .setDuration(160).setInterpolator(EASE).start();
                    light(view, 1);
                    return true;
                }
                case MotionEvent.ACTION_MOVE: {
                    // Follows the finger a little, with resistance, like something elastic.
                    float dx = e.getRawX() - down[0], dy = e.getRawY() - down[1];
                    view.setTranslationX(rubber(dx));
                    view.setTranslationY(rubber(dy) * 0.6f);
                    return true;
                }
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

    /** Pull with resistance: the first pixels move it most, never more than 14 dp. */
    private static float rubber(float d) {
        float max = dp(14);
        return Math.signum(d) * max * (1 - (float) Math.exp(-Math.abs(d) / (max * 2.5f)));
    }

    private static void light(View view, float to) {
        if (!(view.getBackground() instanceof Glass)) return;
        Glass g = (Glass) view.getBackground();
        android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(g.lift, to);
        a.setDuration(to > 0 ? 120 : 380);
        a.addUpdateListener(x -> g.setLift((float) x.getAnimatedValue()));
        a.start();
    }

    private static void release(View view) {
        view.animate().scaleX(1f).scaleY(1f).translationX(0).translationY(0)
                .setDuration(520).setInterpolator(JELLY).start();
        light(view, 0);
    }

    /** Settles like jelly: overshoots, comes back a little past, then rests. */
    static final Interpolator JELLY = t -> (float) (1 - Math.exp(-6.5 * t) * Math.cos(11 * t));

    private static final java.util.HashMap<String, Typeface> FACES = new java.util.HashMap<>();

    /** A bundled font from assets/fonts, such as "Montserrat-Bold" for headings. */
    static Typeface face(Context c, String file) {
        Typeface t = FACES.get(file);
        if (t == null) {
            try {
                t = Typeface.createFromAsset(c.getAssets(), "fonts/" + file + ".ttf");
            } catch (RuntimeException e) {
                t = Typeface.DEFAULT_BOLD;
            }
            FACES.put(file, t);
        }
        return t;
    }

    private Ui() { }
}
