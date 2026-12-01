package app.thorsaver;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Process;

/** Shares only the saved artwork with the system UID that owns Odin Settings. */
public final class ArtProvider extends ContentProvider {
    static final Uri URI = Uri.parse("content://app.thorsaver.art");
    private static final String KEY = "ascii";

    static String load(Context context) {
        return context.getSharedPreferences("art", Context.MODE_PRIVATE).getString(KEY, "");
    }

    static void save(Context context, String text) {
        context.getSharedPreferences("art", Context.MODE_PRIVATE).edit().putString(KEY, text).apply();
        context.getContentResolver().notifyChange(URI, null);
    }

    static String loadForRefresher(Context context) {
        Bundle result = context.getContentResolver().call(URI, "read", null, null);
        return result == null ? "" : result.getString(KEY, "");
    }

    @Override public boolean onCreate() { return true; }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        int caller = Binder.getCallingUid();
        if (caller != 1000 && caller != Process.myUid()) throw new SecurityException();
        if (!"read".equals(method)) throw new UnsupportedOperationException();
        Bundle bundle = new Bundle();
        bundle.putString(KEY, load(getContext()));
        return bundle;
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection,
            String[] selectionArgs, String sortOrder) { throw new UnsupportedOperationException(); }
    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) {
        throw new UnsupportedOperationException();
    }
}
