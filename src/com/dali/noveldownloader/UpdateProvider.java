package com.dali.noveldownloader;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;

/** 把缓存里下载好的更新包交给系统安装器。 */
public class UpdateProvider extends ContentProvider {
    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode)
            throws FileNotFoundException {
        String name = uri.getLastPathSegment();
        if (name == null || name.contains("/") || name.contains("..")) {
            name = "kanxia.apk";
        }
        File f = new File(getContext().getCacheDir(), "update/" + name);
        if (!f.exists()) {
            throw new FileNotFoundException("update apk missing");
        }
        return ParcelFileDescriptor.open(
                f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public String getType(Uri uri) {
        return "application/vnd.android.package-archive";
    }

    @Override
    public Cursor query(Uri uri, String[] p, String s, String[] a,
                        String o) {
        String name = uri.getLastPathSegment();
        if (name == null || name.contains("/") || name.contains("..")) {
            name = "kanxia.apk";
        }
        File f = new File(getContext().getCacheDir(), "update/" + name);
        android.database.MatrixCursor cursor =
                new android.database.MatrixCursor(new String[]{
                        android.provider.OpenableColumns.DISPLAY_NAME,
                        android.provider.OpenableColumns.SIZE});
        cursor.addRow(new Object[]{name, f.exists() ? f.length() : 0});
        return cursor;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String s, String[] a) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues v, String s, String[] a) {
        return 0;
    }
}
