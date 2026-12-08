package app.voyager;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;

import java.io.IOException;
import java.io.InputStream;

/**
 * Reads pictures downsampled, so a 50-megapixel photo never has to fit in memory whole, and
 * turned upright from the camera's orientation tag. Every result is an ordinary (software)
 * bitmap that can be drawn into, edited and saved.
 */
final class Images {
    private Images() { }

    /** How much to scale a picture of this upright size: 1 keeps it, 0.5 halves it. */
    interface Scale { float of(int width, int height); }

    /** At most this many pixels along the longer side. */
    static Bitmap decode(Context c, Uri uri, int longest) throws IOException {
        return decode(c, uri, (w, h) -> Math.min(1f, longest / (float) Math.max(w, h)));
    }

    /** Just large enough to cover a box of this size, for thumbnails and previews. */
    static Bitmap decodeToCover(Context c, Uri uri, int boxW, int boxH) throws IOException {
        return decode(c, uri, (w, h) -> Math.min(1f, Math.max((float) boxW / w, (float) boxH / h)));
    }

    static Bitmap decode(Context c, Uri uri, Scale scale) throws IOException {
        if (Build.VERSION.SDK_INT >= 28) {
            try {
                return ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.getContentResolver(), uri), (decoder, info, src) -> {
                    int w = info.getSize().getWidth(), h = info.getSize().getHeight();
                    float r = scale.of(w, h);
                    if (r < 1) decoder.setTargetSize(Math.max(1, Math.round(w * r)), Math.max(1, Math.round(h * r)));
                    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                });
            } catch (IOException | RuntimeException e) {
                // Some files ImageDecoder refuses (and some providers) still read with BitmapFactory.
                Ui.warn("ImageDecoder could not read " + uri + "; trying BitmapFactory", e);
            }
        }
        return decodeSampled(c, uri, scale);
    }

    /** Reads the size first, decodes at a power-of-two sample, then scales and turns exactly. */
    private static Bitmap decodeSampled(Context c, Uri uri, Scale scale) throws IOException {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        try (InputStream in = c.getContentResolver().openInputStream(uri)) { BitmapFactory.decodeStream(in, null, o); }
        if (o.outWidth <= 0 || o.outHeight <= 0) throw new IOException("Not a picture Voyager can read");
        int degrees = orientation(c, uri);
        boolean sideways = degrees == 90 || degrees == 270;
        int w = sideways ? o.outHeight : o.outWidth, h = sideways ? o.outWidth : o.outHeight;
        float r = Math.min(1f, scale.of(w, h));
        int sample = 1;
        while (sample * 2 * r <= 1f) sample *= 2;
        o = new BitmapFactory.Options();
        o.inSampleSize = sample;
        Bitmap b;
        try (InputStream in = c.getContentResolver().openInputStream(uri)) { b = BitmapFactory.decodeStream(in, null, o); }
        if (b == null) throw new IOException("Not a picture Voyager can read");
        int targetW = Math.max(1, Math.round(w * r)), targetH = Math.max(1, Math.round(h * r));
        int haveW = sideways ? b.getHeight() : b.getWidth(), haveH = sideways ? b.getWidth() : b.getHeight();
        if (degrees == 0 && haveW == targetW && haveH == targetH) return b;
        Matrix m = new Matrix();
        m.postRotate(degrees);
        m.postScale((float) targetW / haveW, (float) targetH / haveH);
        Bitmap turned = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
        if (turned != b) b.recycle();
        return turned;
    }

    /** Clockwise turn the camera recorded, in degrees. */
    static int orientation(Context c, Uri uri) {
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            switch (new ExifInterface(in).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                case ExifInterface.ORIENTATION_ROTATE_90: return 90;
                case ExifInterface.ORIENTATION_ROTATE_180: return 180;
                case ExifInterface.ORIENTATION_ROTATE_270: return 270;
                default: return 0;
            }
        } catch (IOException | RuntimeException e) {
            Ui.warn("No orientation tag in " + uri, e);
            return 0;
        }
    }
}
