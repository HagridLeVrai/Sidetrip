package io.github.hagridlevrai.sidetrip.probe;

import android.app.Application;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;

/** Android creates it before the app starts, which is what turns the probe on. */
public final class ProbeProvider extends ContentProvider {
    static File picture(Context context) {
        return new File(new File(context.getCacheDir(), "sidetrip"), "capture.jpg");
    }

    static Uri uri(Context context) {
        // The number keeps Android from serving an older picture from memory.
        return Uri.parse("content://" + context.getPackageName() + ".sidetrip.probe/capture.jpg?" + System.currentTimeMillis());
    }

    @Override
    public boolean onCreate() {
        Context context = getContext();
        if (context != null && context.getApplicationContext() instanceof Application) {
            Probe.install((Application) context.getApplicationContext());
        }
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        Context context = getContext();
        if (context == null || !"r".equals(mode)) throw new FileNotFoundException(uri.toString());
        return ParcelFileDescriptor.open(picture(context), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public String getType(Uri uri) {
        return "image/jpeg";
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] arguments, String order) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] arguments) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] arguments) {
        return 0;
    }
}
