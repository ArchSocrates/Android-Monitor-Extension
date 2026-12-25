package app.voyager;

import android.app.PendingIntent;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Build;
import android.text.TextPaint;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * What the phone itself is doing, for Craft parts: the earbuds and headsets connected over
 * Bluetooth with their battery, and the music playing in any app. Read on the phone only;
 * nothing goes over the network.
 */
final class Phone {
    private Phone() { }

    // ---------------------------------------------------------------- Bluetooth

    static final class Buds {
        final String name;
        /** 0 to 100, or -1 when the earbuds do not say. */
        final int battery;
        Buds(String name, int battery) {
            this.name = name;
            this.battery = battery;
        }
    }

    /** For tests: what the Bluetooth part shows instead of asking the phone. */
    static List<Buds> fakeBuds;
    static Boolean fakeBluetoothAllowed;

    static boolean bluetoothAllowed(Context c) {
        if (fakeBluetoothAllowed != null) return fakeBluetoothAllowed;
        return Build.VERSION.SDK_INT < 31 || c.checkSelfPermission("android.permission.BLUETOOTH_CONNECT") == PackageManager.PERMISSION_GRANTED;
    }

    /** Connected headphones, earbuds, speakers and headsets, with their battery where they give it. */
    static List<Buds> buds(Context c) {
        if (fakeBuds != null) return fakeBuds;
        ArrayList<Buds> out = new ArrayList<>();
        if (!bluetoothAllowed(c)) return out;
        try {
            BluetoothManager bm = (BluetoothManager) c.getSystemService(Context.BLUETOOTH_SERVICE);
            BluetoothAdapter a = bm == null ? null : bm.getAdapter();
            if (a == null || !a.isEnabled()) return out;
            Set<BluetoothDevice> bonded = a.getBondedDevices();
            if (bonded == null) return out;
            for (BluetoothDevice d : bonded) {
                BluetoothClass k = d.getBluetoothClass();
                if (k != null && k.getMajorDeviceClass() != BluetoothClass.Device.Major.AUDIO_VIDEO
                        && k.getMajorDeviceClass() != BluetoothClass.Device.Major.WEARABLE) continue;
                if (!Boolean.TRUE.equals(hidden(d, "isConnected"))) continue;
                Object level = hidden(d, "getBatteryLevel");
                int battery = level instanceof Integer ? (Integer) level : -1;
                String name = d.getName();
                out.add(new Buds(name == null || name.isEmpty() ? "Headphones" : name, battery < 0 || battery > 100 ? -1 : battery));
            }
        } catch (RuntimeException e) {
            Ui.warn("Bluetooth not read", e);
        }
        return out;
    }

    /** Android tells apps these through methods it keeps for itself; where a phone refuses, they are left out. */
    private static Object hidden(BluetoothDevice d, String method) {
        try {
            return BluetoothDevice.class.getMethod(method).invoke(d);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    // ---------------------------------------------------------------- music

    static final class Song {
        String title = "", artist = "", app = "";
        Bitmap art;
        boolean playing;
        PendingIntent open;
        MediaController controller;
    }

    /** For tests: what the music part shows instead of asking the phone. */
    static Song fakeSong;
    static Boolean fakeMusicAllowed;

    /** Whether Voyager may see what is playing: given in the phone's settings, under notification access. */
    static boolean musicAllowed(Context c) {
        if (fakeMusicAllowed != null) return fakeMusicAllowed;
        String on = android.provider.Settings.Secure.getString(c.getContentResolver(), "enabled_notification_listeners");
        return on != null && on.contains(new ComponentName(c, MusicListener.class).flattenToString());
    }

    /** What is playing now, in whichever app: the one playing first, else the latest paused. Null for nothing. */
    static Song song(Context c) {
        if (fakeSong != null) return fakeSong;
        if (!musicAllowed(c)) return null;
        try {
            MediaSessionManager m = (MediaSessionManager) c.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (m == null) return null;
            List<MediaController> all = m.getActiveSessions(new ComponentName(c, MusicListener.class));
            MediaController pick = null;
            for (MediaController mc : all) {
                PlaybackState s = mc.getPlaybackState();
                if (s != null && s.getState() == PlaybackState.STATE_PLAYING) {
                    pick = mc;
                    break;
                }
                if (pick == null && mc.getMetadata() != null) pick = mc;
            }
            if (pick == null) return null;
            Song out = new Song();
            out.controller = pick;
            MediaMetadata md = pick.getMetadata();
            if (md != null) {
                CharSequence t = md.getText(MediaMetadata.METADATA_KEY_TITLE);
                CharSequence ar = md.getText(MediaMetadata.METADATA_KEY_ARTIST);
                if (ar == null) ar = md.getText(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
                out.title = t == null ? "" : t.toString();
                out.artist = ar == null ? "" : ar.toString();
                Bitmap art = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
                if (art == null) art = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
                if (art == null) art = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
                out.art = art;
            }
            PlaybackState s = pick.getPlaybackState();
            out.playing = s != null && s.getState() == PlaybackState.STATE_PLAYING;
            out.open = pick.getSessionActivity();
            try {
                PackageManager pm = c.getPackageManager();
                out.app = pm.getApplicationLabel(pm.getApplicationInfo(pick.getPackageName(), 0)).toString();
            } catch (PackageManager.NameNotFoundException ignored) {
                out.app = pick.getPackageName();
            }
            if (out.title.isEmpty()) out.title = out.app;
            return out;
        } catch (SecurityException e) {
            return null;
        } catch (RuntimeException e) {
            Ui.warn("Music not read", e);
            return null;
        }
    }

    static final int PREVIOUS = 0, PLAY_PAUSE = 1, NEXT = 2;

    /** Back, play or pause, and on, in the app that is playing. */
    static void control(Context c, int what) {
        Song s = song(c);
        if (s == null || s.controller == null) return;
        MediaController.TransportControls t = s.controller.getTransportControls();
        if (what == PREVIOUS) t.skipToPrevious();
        else if (what == NEXT) t.skipToNext();
        else if (s.playing) t.pause();
        else t.play();
    }

    // ---------------------------------------------------------------- drawing

    /** Where the music part's buttons are: back, play, on. */
    static RectF[] musicButtons(WidgetDesign.Element e, RectF b) {
        float h = b.height(), w = b.width();
        boolean art = e.format != 1 && w > h * 1.6f;
        float left = art ? b.left + h + h * 0.12f : b.left;
        float size = Math.min(h * 0.4f, (b.right - left) / 4.2f);
        float cy = b.bottom - size * 0.62f;
        float mid = (left + b.right) / 2;
        RectF[] out = new RectF[3];
        for (int i = 0; i < 3; i++) {
            float cx = mid + (i - 1) * size * 1.45f;
            out[i] = new RectF(cx - size / 2, cy - size / 2, cx + size / 2, cy + size / 2);
        }
        return out;
    }

    static void drawMusic(Context c, Canvas cv, WidgetDesign.Element e, RectF b, float width) {
        Song s = WidgetDesign.live("song", () -> song(c));
        boolean allowed = s != null || musicAllowed(c);
        float h = b.height(), w = b.width();
        boolean art = e.format != 1 && w > h * 1.6f;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        float textLeft = b.left;
        if (art) {
            RectF a = new RectF(b.left, b.top, b.left + h, b.bottom);
            float r = h * 0.14f;
            if (s != null && s.art != null) {
                cv.save();
                Path clip = new Path();
                clip.addRoundRect(a, r, r, Path.Direction.CW);
                cv.clipPath(clip);
                float k = Math.max(a.width() / s.art.getWidth(), a.height() / s.art.getHeight());
                float aw = s.art.getWidth() * k, ah = s.art.getHeight() * k;
                p.setAlpha(Math.round(255 * e.opacity / 100f));
                cv.drawBitmap(s.art, null, new RectF(a.centerX() - aw / 2, a.centerY() - ah / 2, a.centerX() + aw / 2, a.centerY() + ah / 2), p);
                cv.restore();
            } else {
                p.setColor(WidgetDesign.withOpacity(e.fill, e.opacity));
                p.setShader(WidgetDesign.gradient(e, a, e.fill));
                cv.drawRoundRect(a, r, r, p);
                p.setShader(null);
                note(cv, a, WidgetDesign.withOpacity(WidgetDesign.inkOn(e.fill), e.opacity));
            }
            textLeft = a.right + h * 0.12f;
        }
        TextPaint t = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        t.setTypeface(Typeface.create(WidgetDesign.FAMILIES[e.font], Typeface.BOLD));
        t.setColor(WidgetDesign.withOpacity(e.color, e.opacity));
        float room = b.right - textLeft;
        float size = Math.min(h * 0.2f, e.size * width);
        t.setTextSize(size);
        String title = !allowed ? "See what is playing" : s == null ? "Nothing playing" : s.title;
        String sub = !allowed ? "Tap to allow, in settings" : s == null ? "Play something in any app" : s.artist.isEmpty() ? s.app : s.artist;
        RectF[] btn = musicButtons(e, b);
        float line = btn[0].top - b.top;
        float y = b.top + Math.min(line * 0.42f, size * 1.1f);
        cv.drawText(TextUtils.ellipsize(title, t, room, TextUtils.TruncateAt.END).toString(), textLeft, y, t);
        TextPaint st = new TextPaint(t);
        st.setTypeface(Typeface.create(WidgetDesign.FAMILIES[e.font], Typeface.NORMAL));
        st.setTextSize(size * 0.78f);
        st.setColor(WidgetDesign.withOpacity((e.color & 0xFFFFFF) | 0xA6000000, e.opacity));
        if (y + size * 1.05f < btn[0].top + size * 0.2f) cv.drawText(TextUtils.ellipsize(sub, st, room, TextUtils.TruncateAt.END).toString(), textLeft, y + size * 1.05f, st);
        if (!allowed) return;
        boolean playing = s != null && s.playing;
        for (int i = 0; i < 3; i++) {
            RectF r = btn[i];
            int ink = WidgetDesign.withOpacity(e.color, e.opacity);
            if (i == 1) {
                p.setColor(WidgetDesign.withOpacity(e.fill, e.opacity));
                p.setShader(WidgetDesign.gradient(e, r, e.fill));
                cv.drawCircle(r.centerX(), r.centerY(), r.width() / 2, p);
                p.setShader(null);
                ink = WidgetDesign.withOpacity(WidgetDesign.inkOn(e.fill), e.opacity);
            }
            p.setColor(ink);
            float u = r.width() * 0.2f, cx = r.centerX(), cy = r.centerY();
            Path g = new Path();
            if (i == 1 && playing) {
                cv.drawRoundRect(cx - u * 0.9f, cy - u, cx - u * 0.25f, cy + u, u * 0.15f, u * 0.15f, p);
                cv.drawRoundRect(cx + u * 0.25f, cy - u, cx + u * 0.9f, cy + u, u * 0.15f, u * 0.15f, p);
            } else if (i == 1) {
                g.moveTo(cx - u * 0.6f, cy - u);
                g.lineTo(cx + u * 1.0f, cy);
                g.lineTo(cx - u * 0.6f, cy + u);
                g.close();
                cv.drawPath(g, p);
            } else {
                float dir = i == 0 ? -1 : 1;
                g.moveTo(cx - dir * u, cy - u * 0.85f);
                g.lineTo(cx + dir * u * 0.5f, cy);
                g.lineTo(cx - dir * u, cy + u * 0.85f);
                g.close();
                cv.drawPath(g, p);
                cv.drawRect(Math.min(cx + dir * u * 0.5f, cx + dir * u * 0.85f), cy - u * 0.85f, Math.max(cx + dir * u * 0.5f, cx + dir * u * 0.85f), cy + u * 0.85f, p);
            }
        }
    }

    /** A note, where there is no cover to show. */
    private static void note(Canvas cv, RectF a, int ink) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(ink);
        float u = a.width() * 0.12f, cx = a.centerX(), cy = a.centerY();
        cv.drawOval(cx - u * 1.6f, cy + u * 0.6f, cx - u * 0.2f, cy + u * 1.6f, p);
        cv.drawOval(cx + u * 0.6f, cy + u * 0.2f, cx + u * 2.0f, cy + u * 1.2f, p);
        p.setStrokeWidth(u * 0.32f);
        cv.drawLine(cx - u * 0.36f, cy + u * 1.1f, cx - u * 0.36f, cy - u * 1.6f, p);
        cv.drawLine(cx + u * 1.84f, cy + u * 0.7f, cx + u * 1.84f, cy - u * 2.0f, p);
        p.setStrokeWidth(u * 0.5f);
        cv.drawLine(cx - u * 0.36f, cy - u * 1.6f, cx + u * 1.84f, cy - u * 2.0f, p);
    }

    static void drawBuds(Context c, Canvas cv, WidgetDesign.Element e, RectF b, float width) {
        boolean allowed = bluetoothAllowed(c);
        List<Buds> list = allowed ? WidgetDesign.live("buds", () -> buds(c)) : new ArrayList<>();
        float h = b.height(), w = b.width();
        boolean round = e.format == 1;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        TextPaint t = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        t.setColor(WidgetDesign.withOpacity(e.color, e.opacity));
        Buds first = list.isEmpty() ? null : list.get(0);
        if (round) {
            // A ring of battery round the earbuds, the percentage below.
            float r = Math.min(w, h * 0.78f) / 2 * 0.86f, cx = b.centerX(), cy = b.top + r / 0.86f;
            float stroke = r * 0.14f;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(stroke);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setColor(WidgetDesign.withOpacity((e.color & 0xFFFFFF) | 0x33000000, e.opacity));
            RectF ring = new RectF(cx - r, cy - r, cx + r, cy + r);
            cv.drawArc(ring, 0, 360, false, p);
            if (first != null && first.battery >= 0) {
                p.setColor(WidgetDesign.withOpacity(first.battery <= 20 ? 0xFFE8534A : e.fill, e.opacity));
                p.setShader(first.battery <= 20 ? null : WidgetDesign.gradient(e, ring, e.fill));
                cv.drawArc(ring, -90, 360 * first.battery / 100f, false, p);
                p.setShader(null);
            }
            p.setStyle(Paint.Style.FILL);
            phones(cv, cx, cy, r * 0.55f, WidgetDesign.withOpacity(first != null ? e.color : (e.color & 0xFFFFFF) | 0x66000000, e.opacity));
            t.setTypeface(Typeface.create(WidgetDesign.FAMILIES[e.font], Typeface.BOLD));
            t.setTextSize(Math.max(4, Math.min(h - (cy + r + stroke - b.top), r * 0.5f) * 0.8f));
            String s = !allowed ? "Allow" : first == null ? "—" : first.battery >= 0 ? first.battery + "%" : "On";
            WidgetDesign.centredText(cv, s, cx, (cy + r + stroke + b.bottom) / 2, t);
            return;
        }
        float icon = Math.min(h * 0.8f, w * 0.22f);
        phones(cv, b.left + icon / 2, b.centerY(), icon * 0.42f, WidgetDesign.withOpacity(e.color, e.opacity));
        float left = b.left + icon * 1.2f, room = b.right - left;
        float size = Math.min(h * 0.3f, e.size * width);
        t.setTypeface(Typeface.create(WidgetDesign.FAMILIES[e.font], Typeface.BOLD));
        t.setTextSize(size);
        String name = !allowed ? "Earbuds" : first == null ? "No earbuds connected" : first.name;
        String sub = !allowed ? "Tap to let Voyager see them" : first == null ? (list.isEmpty() ? "Bluetooth headphones show here" : "") : first.battery >= 0 ? first.battery + "% battery" : "Connected";
        if (first != null && list.size() > 1) sub += " · and " + (list.size() - 1) + " more";
        float barH = first != null && first.battery >= 0 ? size * 0.32f : 0;
        float block = size * 1.1f + size * 0.95f + (barH > 0 ? barH + size * 0.4f : 0);
        float y = b.centerY() - block / 2 + size * 0.9f;
        cv.drawText(TextUtils.ellipsize(name, t, room, TextUtils.TruncateAt.END).toString(), left, y, t);
        TextPaint st = new TextPaint(t);
        st.setTypeface(Typeface.create(WidgetDesign.FAMILIES[e.font], Typeface.NORMAL));
        st.setTextSize(size * 0.78f);
        st.setColor(WidgetDesign.withOpacity((e.color & 0xFFFFFF) | 0xA6000000, e.opacity));
        cv.drawText(TextUtils.ellipsize(sub, st, room, TextUtils.TruncateAt.END).toString(), left, y + size * 1.05f, st);
        if (barH > 0) {
            float by = y + size * 1.05f + size * 0.5f;
            RectF bar = new RectF(left, by, left + room * 0.9f, by + barH);
            p.setColor(WidgetDesign.withOpacity((e.color & 0xFFFFFF) | 0x33000000, e.opacity));
            cv.drawRoundRect(bar, barH / 2, barH / 2, p);
            RectF fill = new RectF(bar.left, bar.top, bar.left + bar.width() * first.battery / 100f, bar.bottom);
            p.setColor(WidgetDesign.withOpacity(first.battery <= 20 ? 0xFFE8534A : e.fill, e.opacity));
            p.setShader(first.battery <= 20 ? null : WidgetDesign.gradient(e, bar, e.fill));
            cv.drawRoundRect(fill, barH / 2, barH / 2, p);
            p.setShader(null);
        }
    }

    /** Over-ear headphones: a band and two cups. */
    static void phones(Canvas cv, float cx, float cy, float r, int ink) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(ink);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(r * 0.2f);
        p.setStrokeCap(Paint.Cap.ROUND);
        cv.drawArc(new RectF(cx - r * 0.85f, cy - r * 0.9f, cx + r * 0.85f, cy + r * 0.8f), 180, 180, false, p);
        p.setStyle(Paint.Style.FILL);
        cv.drawRoundRect(cx - r * 1.0f, cy - r * 0.05f, cx - r * 0.45f, cy + r * 0.85f, r * 0.2f, r * 0.2f, p);
        cv.drawRoundRect(cx + r * 0.45f, cy - r * 0.05f, cx + r * 1.0f, cy + r * 0.85f, r * 0.2f, r * 0.2f, p);
    }
}
