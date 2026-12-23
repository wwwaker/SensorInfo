package com.sensorinfo;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.regex.Pattern;

public final class CaptureFileProvider extends ContentProvider {
    private static final Pattern CAPTURE_NAME = Pattern.compile(
            "\\d{14}(?:_\\d{3})?_(?:SensorInfo|APInfo)\\.txt"
                    + "|\\d{14}_\\d{3}_Video(?:_\\d+)?\\.(?:mp4|m4v|3gp|mov)"
    );

    static boolean isCaptureName(String name) {
        return CAPTURE_NAME.matcher(name).matches();
    }

    static boolean isVideoExtension(String extension) {
        return "mp4".equals(extension) || "m4v".equals(extension)
                || "3gp".equals(extension) || "mov".equals(extension);
    }

    static String mimeType(File file) {
        String name = file.getName();
        if (name.endsWith(".txt")) return "text/plain";
        String extension = name.substring(name.lastIndexOf('.') + 1).toLowerCase(java.util.Locale.ROOT);
        return "3gp".equals(extension) ? "video/3gpp" : "video/" + extension;
    }

    static Uri uriFor(Context context, File file) {
        return new Uri.Builder().scheme("content").authority(context.getPackageName() + ".files")
                .appendPath(file.getName()).build();
    }

    @Override public boolean onCreate() { return true; }

    private File resolve(Uri uri) throws FileNotFoundException {
        if (uri.getPathSegments().size() != 1 || !isCaptureName(uri.getLastPathSegment())) {
            throw new FileNotFoundException("Invalid capture file");
        }
        File file = new File(SensorCaptureService.captureDirectory(getContext()), uri.getLastPathSegment());
        if (!file.isFile() || SensorCaptureService.isWriting(file)) throw new FileNotFoundException(file.getName());
        return file;
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("Read-only capture file");
        return ParcelFileDescriptor.open(resolve(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public String getType(Uri uri) {
        String name = uri.getLastPathSegment();
        if (name == null || name.endsWith(".txt")) return "text/plain";
        String extension = name.substring(name.lastIndexOf('.') + 1).toLowerCase(java.util.Locale.ROOT);
        return "3gp".equals(extension) ? "video/3gpp" : "video/" + extension;
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
        String[] columns = projection == null ? new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : projection;
        MatrixCursor cursor = new MatrixCursor(columns, 1);
        try {
            File file = resolve(uri);
            Object[] row = new Object[columns.length];
            for (int index = 0; index < columns.length; index++) {
                if (OpenableColumns.DISPLAY_NAME.equals(columns[index])) row[index] = file.getName();
                if (OpenableColumns.SIZE.equals(columns[index])) row[index] = file.length();
            }
            cursor.addRow(row);
        } catch (FileNotFoundException ignored) { }
        return cursor;
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException(); }
}
