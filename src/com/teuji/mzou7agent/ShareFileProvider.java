package com.teuji.mzou7agent;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * v27 minimal file provider (no AndroidX): serves only files
 * inside the app's private publish folder to the target app
 * the user chose, via a granted content Uri. Nothing outside
 * that folder is ever exposed.
 */
public class ShareFileProvider extends ContentProvider {

    static final String AUTHORITY = "com.teuji.mzou7agent.files";

    static File publishDir(android.content.Context ctx) {
        File dir = new File(ctx.getFilesDir(), "publish");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    static Uri uriFor(File file) {
        return new Uri.Builder().scheme("content")
                .authority(AUTHORITY)
                .appendPath(file.getName()).build();
    }

    private File resolve(Uri uri) throws FileNotFoundException {
        String name = uri.getLastPathSegment();
        if (name == null || name.contains("/")
                || name.contains("..")) {
            throw new FileNotFoundException("bad name");
        }
        File f = new File(publishDir(getContext()), name);
        if (!f.exists()) throw new FileNotFoundException(name);
        return f;
    }

    @Override public boolean onCreate() { return true; }

    @Override public String getType(Uri uri) {
        String n = uri.getLastPathSegment();
        if (n == null) return "application/octet-stream";
        String lower = n.toLowerCase();
        if (lower.endsWith(".mp4")) return "video/mp4";
        if (lower.endsWith(".webm")) return "video/webm";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) {
            return "image/jpeg";
        }
        if (lower.endsWith(".png")) return "image/png";
        return "application/octet-stream";
    }

    @Override public ParcelFileDescriptor openFile(Uri uri,
            String mode) throws FileNotFoundException {
        return ParcelFileDescriptor.open(resolve(uri),
                ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri uri, String[] projection,
            String selection, String[] selectionArgs,
            String sortOrder) {
        MatrixCursor c = new MatrixCursor(new String[]{
                OpenableColumns.DISPLAY_NAME,
                OpenableColumns.SIZE});
        try {
            File f = resolve(uri);
            c.addRow(new Object[]{f.getName(), f.length()});
        } catch (Exception ignored) {
        }
        return c;
    }

    @Override public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override public int delete(Uri uri, String selection,
            String[] selectionArgs) {
        return 0;
    }

    @Override public int update(Uri uri, ContentValues values,
            String selection, String[] selectionArgs) {
        return 0;
    }
}
