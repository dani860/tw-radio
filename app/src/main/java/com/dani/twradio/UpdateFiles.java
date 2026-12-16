package com.dani.twradio;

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
 * Hands the downloaded update (and nothing else) to Android's installer, read-only, for the
 * one moment the install screen is given permission. Not exported.
 */
public final class UpdateFiles extends ContentProvider {
    static final String AUTHORITY = "com.dani.twradio.update";

    private File file() { return Updater.apkFile(getContext()); }

    private boolean ours(Uri u) { return u != null && "TwRadio.apk".equals(u.getLastPathSegment()); }

    @Override public boolean onCreate() { return true; }

    @Override public String getType(Uri uri) { return ours(uri) ? "application/vnd.android.package-archive" : null; }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!ours(uri) || !"r".equals(mode)) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(file(), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri uri, String[] proj, String sel, String[] args, String sort) {
        if (!ours(uri)) return null;
        MatrixCursor c = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        c.addRow(new Object[]{"TwRadio.apk", file().length()});
        return c;
    }

    @Override public Uri insert(Uri uri, ContentValues v) { return null; }
    @Override public int delete(Uri uri, String s, String[] a) { return 0; }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
}
