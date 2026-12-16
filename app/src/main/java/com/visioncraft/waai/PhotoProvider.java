package com.visioncraft.waai;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/** Shares product photos with WhatsApp and lets the camera save straight into the app. content://com.visioncraft.waai.photos/<file> */
public class PhotoProvider extends ContentProvider {
    /** <applicationId>.photos, so several branded apps can be on one phone. */
    public static String AUTH = "com.visioncraft.waai.photos";

    public static File dir(android.content.Context c) { File d = new File(c.getFilesDir(), "photos"); d.mkdirs(); return d; }
    public static Uri uri(String fileName) { return Uri.parse("content://" + AUTH + "/" + Uri.encode(fileName)); }

    private File file(Uri u) throws FileNotFoundException {
        String name = u.getLastPathSegment();
        if (name == null || name.contains("/") || name.contains("..")) throw new FileNotFoundException();
        return new File(dir(getContext()), name);
    }
    @Override public boolean onCreate() { AUTH = getContext().getPackageName() + ".photos"; return true; }
    @Override public String getType(Uri u) { String n = String.valueOf(u.getLastPathSegment()).toLowerCase(); return n.endsWith(".png") ? "image/png" : "image/jpeg"; }
    @Override public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException {
        return ParcelFileDescriptor.open(file(u), ParcelFileDescriptor.parseMode(mode));
    }
    @Override public Cursor query(Uri u, String[] projection, String sel, String[] args, String sort) {
        File f; try { f = file(u); } catch (FileNotFoundException e) { return null; }
        MatrixCursor c = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        c.addRow(new Object[]{f.getName(), f.length()});
        return c;
    }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
