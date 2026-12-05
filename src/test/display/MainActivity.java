package test.display;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.Presentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.hardware.display.DisplayManager;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.WindowManager;
import android.view.View;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

public class MainActivity extends Activity {
    private TextView log;
    private Presentation presentation;
    private WebView web;
    private View dot;
    private EditText address;
    private static final int PICK_VIDEO = 1;
    private MediaPlayer player;
    private boolean ready;
    private SeekBar seek;
    private final Handler ticker = new Handler();
    private final Runnable tick = new Runnable() {
        public void run() {
            if (player != null && ready) seek.setProgress(player.getCurrentPosition());
            ticker.postDelayed(this, 500);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(48, 96, 48, 48);
        button(box, "Play a video on monitor", new View.OnClickListener() {
            public void onClick(View v) { pickVideo(); }
        });
        button(box, "Video: play / pause", new View.OnClickListener() {
            public void onClick(View v) {
                if (player == null || !ready) return;
                if (player.isPlaying()) player.pause(); else player.start();
            }
        });
        seek = new SeekBar(this);
        seek.setPadding(48, 32, 48, 32);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int position, boolean fromUser) {
                if (fromUser && player != null && ready) player.seekTo(position);
            }
            public void onStartTrackingTouch(SeekBar s) { }
            public void onStopTrackingTouch(SeekBar s) { }
        });
        box.addView(seek);
        button(box, "1. Check for monitor", new View.OnClickListener() {
            public void onClick(View v) { check(); }
        });
        button(box, "2. Show different content on monitor", new View.OnClickListener() {
            public void onClick(View v) { present(); }
        });
        button(box, "3. Open Chrome on monitor", new View.OnClickListener() {
            public void onClick(View v) { openChrome(); }
        });
        button(box, "4. Open our own screen on monitor", new View.OnClickListener() {
            public void onClick(View v) { openOwn(); }
        });
        address = new EditText(this);
        address.setSingleLine(true);
        address.setText("https://en.wikipedia.org");
        box.addView(address);
        button(box, "5. Browse this address on monitor", new View.OnClickListener() {
            public void onClick(View v) { browse(); }
        });
        button(box, "Browser: go back", new View.OnClickListener() {
            public void onClick(View v) { if (web != null && web.canGoBack()) web.goBack(); }
        });
        box.addView(touchpad(), new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 600));
        button(box, "Stop (back to mirroring)", new View.OnClickListener() {
            public void onClick(View v) { stop(); say("Stopped."); }
        });
        log = new TextView(this);
        log.setTextSize(16);
        log.setTextIsSelectable(true);
        box.addView(log);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        setContentView(scroll);
        say("Connect the monitor, tap Mirror, then try each button in order.");
    }

    private void button(LinearLayout box, String label, View.OnClickListener action) {
        Button b = new Button(this);
        b.setText(label);
        b.setOnClickListener(action);
        box.addView(b);
    }

    private void say(String text) { log.append("\n" + text + "\n"); }

    private Display monitor() {
        DisplayManager dm = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        Display[] list = dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION);
        return list.length > 0 ? list[0] : null;
    }

    private void check() {
        DisplayManager dm = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        for (Display d : dm.getDisplays()) {
            say("Display " + d.getDisplayId() + ": " + d.getName());
        }
        say(monitor() != null ? "RESULT 1: PASS, monitor usable by apps."
                              : "RESULT 1: FAIL, no usable monitor found.");
    }

    private void present() {
        Display d = monitor();
        if (d == null) { say("No usable monitor found."); return; }
        stop();
        try {
            presentation = new Presentation(this, d);
            TextView t = new TextView(presentation.getContext());
            t.setText("This is the MONITOR.\nThe tablet should show something else.");
            t.setTextSize(36);
            t.setTextColor(Color.WHITE);
            t.setBackgroundColor(Color.rgb(20, 90, 60));
            t.setGravity(Gravity.CENTER);
            presentation.setContentView(t);
            presentation.show();
            say("RESULT 2: sent. PASS only if the monitor is green and the tablet is not.");
        } catch (Exception e) {
            say("RESULT 2: FAIL, " + e);
        }
    }

    private void openChrome() {
        Display d = monitor();
        if (d == null) { say("No usable monitor found."); return; }
        stop();
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"));
            i.setPackage("com.android.chrome");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
            ActivityOptions o = ActivityOptions.makeBasic();
            // Looked up by name because the build SDK predates this method.
            ActivityOptions.class.getMethod("setLaunchDisplayId", int.class).invoke(o, d.getDisplayId());
            startActivity(i, o.toBundle());
            say("RESULT 3: request sent. PASS only if Chrome appeared on the monitor and not the tablet.");
        } catch (Exception e) {
            say("RESULT 3: FAIL, " + e);
        }
    }

    private void openOwn() {
        Display d = monitor();
        if (d == null) { say("No usable monitor found."); return; }
        stop();
        try {
            Intent i = new Intent(this, MonitorActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
            ActivityOptions o = ActivityOptions.makeBasic();
            ActivityOptions.class.getMethod("setLaunchDisplayId", int.class).invoke(o, d.getDisplayId());
            startActivity(i, o.toBundle());
            say("RESULT 4: request sent. PASS only if a blue screen appeared on the monitor and not the tablet.");
        } catch (Exception e) {
            say("RESULT 4: FAIL, " + e);
        }
    }

    private void browse() {
        Display d = monitor();
        if (d == null) { say("No usable monitor found."); return; }
        String url = address.getText().toString().trim();
        if (!url.startsWith("http://") && !url.startsWith("https://")) url = "https://" + url;
        try {
            if (web == null || !presentation.isShowing()) {
                stop();
                presentation = new Presentation(this, d);
                Context c = presentation.getContext();
                FrameLayout frame = new FrameLayout(c);
                web = new WebView(c);
                web.getSettings().setJavaScriptEnabled(true);
                web.getSettings().setDomStorageEnabled(true);
                web.setWebViewClient(new WebViewClient());
                frame.addView(web);
                dot = new View(c);
                dot.setBackgroundColor(Color.RED);
                dot.setVisibility(View.INVISIBLE);
                frame.addView(dot, new FrameLayout.LayoutParams(14, 14));
                presentation.setContentView(frame);
                presentation.show();
            }
            web.loadUrl(url);
            say("RESULT 5: loading. PASS if the page shows on the monitor.");
        } catch (Exception e) {
            say("RESULT 5: FAIL, " + e);
        }
    }

    /** Forwards touches on the tablet to the same relative spot in our browser. */
    private View touchpad() {
        TextView pad = new TextView(this);
        pad.setText("Touchpad: tap or swipe here to control the page on the monitor");
        pad.setGravity(Gravity.CENTER);
        pad.setBackgroundColor(Color.DKGRAY);
        pad.setOnTouchListener(new View.OnTouchListener() {
            public boolean onTouch(View v, MotionEvent e) {
                v.getParent().requestDisallowInterceptTouchEvent(true);
                if (web == null) return true;
                float x = Math.max(0, Math.min(1, e.getX() / v.getWidth())) * web.getWidth();
                float y = Math.max(0, Math.min(1, e.getY() / v.getHeight())) * web.getHeight();
                dot.setX(x - 7);
                dot.setY(y - 7);
                dot.setVisibility(View.VISIBLE);
                MotionEvent copy = MotionEvent.obtain(e);
                copy.setLocation(x, y);
                web.dispatchTouchEvent(copy);
                copy.recycle();
                return true;
            }
        });
        return pad;
    }

    private void pickVideo() {
        if (monitor() == null) { say("No usable monitor found."); return; }
        stop();
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("video/*");
        startActivityForResult(i, PICK_VIDEO);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (request == PICK_VIDEO && result == RESULT_OK && data != null) play(data.getData());
    }

    /** The largest mode the monitor offers, preferring the refresh rate nearest 60 Hz. */
    private Display.Mode bestMode(Display d) {
        Display.Mode best = d.getMode();
        for (Display.Mode m : d.getSupportedModes()) {
            long size = (long) m.getPhysicalWidth() * m.getPhysicalHeight();
            long bestSize = (long) best.getPhysicalWidth() * best.getPhysicalHeight();
            if (size > bestSize || (size == bestSize
                    && Math.abs(m.getRefreshRate() - 60) < Math.abs(best.getRefreshRate() - 60))) {
                best = m;
            }
        }
        return best;
    }

    private String describe(Display.Mode m) {
        return m.getPhysicalWidth() + "x" + m.getPhysicalHeight() + " at " + Math.round(m.getRefreshRate()) + " Hz";
    }

    private void play(final Uri video) {
        Display d = monitor();
        if (d == null) { say("No usable monitor found."); return; }
        try {
            stop();
            Display.Mode mode = bestMode(d);
            presentation = new Presentation(this, d);
            WindowManager.LayoutParams params = presentation.getWindow().getAttributes();
            params.preferredDisplayModeId = mode.getModeId();
            presentation.getWindow().setAttributes(params);
            presentation.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            Context c = presentation.getContext();
            final FrameLayout frame = new FrameLayout(c);
            frame.setBackgroundColor(Color.BLACK);
            final SurfaceView surface = new SurfaceView(c);
            frame.addView(surface, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER));
            presentation.setContentView(frame);
            say("Asking the monitor for " + describe(mode) + ".");

            final MediaPlayer p = new MediaPlayer();
            player = p;
            p.setAudioStreamType(AudioManager.STREAM_MUSIC);
            p.setDataSource(this, video);
            p.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                public void onPrepared(MediaPlayer mp) {
                    ready = true;
                    seek.setMax(mp.getDuration());
                    mp.start();
                    ticker.post(tick);
                }
            });
            p.setOnVideoSizeChangedListener(new MediaPlayer.OnVideoSizeChangedListener() {
                public void onVideoSizeChanged(MediaPlayer mp, int w, int h) {
                    if (w == 0 || h == 0 || presentation == null) return;
                    float scale = Math.min((float) frame.getWidth() / w, (float) frame.getHeight() / h);
                    surface.setLayoutParams(new FrameLayout.LayoutParams(
                            Math.round(w * scale), Math.round(h * scale), Gravity.CENTER));
                    say("Video is " + w + "x" + h + ". Monitor is now "
                            + describe(presentation.getDisplay().getMode()) + ".");
                }
            });
            p.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                public boolean onError(MediaPlayer mp, int what, int extra) {
                    say("Could not play this video (error " + what + ", " + extra + ").");
                    stop();
                    return true;
                }
            });
            surface.getHolder().addCallback(new SurfaceHolder.Callback() {
                private boolean started;
                public void surfaceCreated(SurfaceHolder holder) {
                    if (player != p) return;
                    p.setDisplay(holder);
                    if (!started) { started = true; p.prepareAsync(); }
                }
                public void surfaceChanged(SurfaceHolder holder, int format, int w, int h) { }
                public void surfaceDestroyed(SurfaceHolder holder) {
                    if (player == p) p.setDisplay(null);
                }
            });
            presentation.show();
        } catch (Exception e) {
            say("Could not play this video: " + e);
            stop();
        }
    }

    private void releaseVideo() {
        ticker.removeCallbacks(tick);
        ready = false;
        if (player != null) { player.release(); player = null; }
        if (seek != null) seek.setProgress(0);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    @Override
    protected void onStop() {
        if (player != null && ready && player.isPlaying()) player.pause();
        super.onStop();
    }

    private void stop() {
        releaseVideo();
        if (presentation != null) { presentation.dismiss(); presentation = null; }
        if (web != null) { web.destroy(); web = null; }
    }

    @Override
    protected void onDestroy() { stop(); super.onDestroy(); }
}
