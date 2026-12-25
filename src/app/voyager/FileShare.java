package app.voyager;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Hands files from the device's storage to Voyager's own tools and, for Open with and Share, to
 * other apps, as content:// addresses with a one-time permission. Only files on the device's
 * storage volumes and in Voyager's own folder are served; nothing goes over the network.
 */
public final class FileShare extends ContentProvider {
    static final String AUTHORITY = "app.voyager.files";

    /** The address of a file, for an intent. */
    static Uri uriFor(File f) {
        return new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath("f")
                .appendEncodedPath(Uri.encode(f.getAbsolutePath(), "/").substring(1)).build();
    }

    /** The file behind one of our addresses, or null. */
    static File fileFor(Uri u) {
        if (u == null) return null;
        if ("file".equals(u.getScheme()) && u.getPath() != null) return new File(u.getPath());
        if (!"content".equals(u.getScheme()) || !AUTHORITY.equals(u.getAuthority())) return null;
        List<String> parts = u.getPathSegments();
        if (parts.size() < 2 || !"f".equals(parts.get(0))) return null;
        StringBuilder b = new StringBuilder();
        for (int i = 1; i < parts.size(); i++) b.append('/').append(parts.get(i));
        return new File(b.toString());
    }

    /** The MIME type for a file name, from its extension. */
    static String mimeOf(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        int dot = n.lastIndexOf('.');
        String ext = dot < 0 ? "" : n.substring(dot + 1);
        switch (ext) {
            case "md": case "markdown": return "text/markdown";
            case "ora": return "image/openraster";
            case "ics": return "text/calendar";
            case "srt": return "application/x-subrip";
            case "mkv": return "video/x-matroska";
            case "pdf": return "application/pdf";
            case "jpg": case "jpeg": return "image/jpeg";
            case "png": return "image/png";
            case "gif": return "image/gif";
            case "webp": return "image/webp";
            case "heic": return "image/heic";
            case "heif": return "image/heif";
            case "bmp": return "image/bmp";
            case "mp4": case "m4v": return "video/mp4";
            case "webm": return "video/webm";
            case "mov": return "video/quicktime";
            case "3gp": return "video/3gpp";
            case "avi": return "video/x-msvideo";
            case "mp3": return "audio/mpeg";
            case "m4a": return "audio/mp4";
            case "flac": return "audio/flac";
            case "wav": return "audio/wav";
            case "ogg": case "opus": return "audio/ogg";
            case "txt": return "text/plain";
            case "csv": return "text/csv";
            case "html": case "htm": return "text/html";
            case "docx": return "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            case "xlsx": return "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
            case "pptx": return "application/vnd.openxmlformats-officedocument.presentationml.presentation";
            case "doc": return "application/msword";
            case "zip": return "application/zip";
            case "apk": return "application/vnd.android.package-archive";
            default: break;
        }
        String m = ext.isEmpty() ? null : MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
        return m == null ? "application/octet-stream" : m;
    }

    /** The folders files may be served from: each storage volume and Voyager's own folders. */
    static List<File> roots(Context c) {
        ArrayList<File> out = new ArrayList<>();
        out.add(Environment.getExternalStorageDirectory());
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            StorageManager sm = (StorageManager) c.getSystemService(Context.STORAGE_SERVICE);
            if (sm != null) for (StorageVolume v : sm.getStorageVolumes()) {
                File d = v.getDirectory();
                if (d != null && !out.contains(d)) out.add(d);
            }
        } else {
            File[] dirs = c.getExternalFilesDirs(null);
            if (dirs != null) for (File d : dirs) {
                // .../Android/data/app.voyager/files → the volume's top folder.
                if (d == null) continue;
                String p = d.getAbsolutePath();
                int cut = p.indexOf("/Android/data/");
                File top = cut > 0 ? new File(p.substring(0, cut)) : d;
                if (!out.contains(top)) out.add(top);
            }
        }
        out.add(c.getFilesDir());
        File ext = c.getExternalFilesDir(null);
        if (ext != null) out.add(ext);
        return out;
    }

    private File allowed(Uri u) throws FileNotFoundException {
        File f = fileFor(u);
        if (f == null) throw new FileNotFoundException(String.valueOf(u));
        try {
            String path = f.getCanonicalPath();
            for (File r : roots(getContext())) {
                String root = r.getCanonicalPath();
                if (path.equals(root) || path.startsWith(root + "/")) return f;
            }
        } catch (IOException e) {
            throw new FileNotFoundException(e.getMessage());
        }
        throw new FileNotFoundException("Not a shared folder: " + f);
    }

    @Override
    public boolean onCreate() { return true; }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
        File f;
        try {
            f = allowed(uri);
        } catch (FileNotFoundException e) {
            return null;
        }
        String[] cols = projection == null ? new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : projection;
        ArrayList<String> names = new ArrayList<>();
        ArrayList<Object> values = new ArrayList<>();
        for (String c : cols) {
            if (OpenableColumns.DISPLAY_NAME.equals(c)) {
                names.add(c);
                values.add(f.getName());
            } else if (OpenableColumns.SIZE.equals(c)) {
                names.add(c);
                values.add(f.length());
            }
        }
        MatrixCursor cursor = new MatrixCursor(names.toArray(new String[0]), 1);
        cursor.addRow(values.toArray());
        return cursor;
    }

    @Override
    public String getType(Uri uri) {
        File f = fileFor(uri);
        return f == null ? null : mimeOf(f.getName());
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        return ParcelFileDescriptor.open(allowed(uri), ParcelFileDescriptor.parseMode(mode));
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }

    @Override
    public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException(); }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] args) {
        throw new UnsupportedOperationException();
    }
}
