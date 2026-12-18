package org.example.sweep;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import moe.shizuku.api.BinderContainer;

public final class Receiver extends ContentProvider {
    @Override public boolean onCreate() { return true; }
    @Override public Bundle call(String method, String arg, Bundle extras) {
        if (!"sendBinder".equals(method) || extras == null) return null;
        extras.setClassLoader(BinderContainer.class.getClassLoader());
        BinderContainer data = extras.getParcelable("moe.shizuku.privileged.api.intent.extra.BINDER");
        if (data == null || data.binder == null || !data.binder.pingBinder()) return null;
        Log.i("SweepFixture", "received live binder");
        return new Bundle();
    }
    @Override public String getType(Uri uri) { return null; }
    @Override public Cursor query(Uri uri, String[] p, String s, String[] args, String order) { return null; }
    @Override public Uri insert(Uri uri, ContentValues v) { return null; }
    @Override public int delete(Uri uri, String s, String[] args) { return 0; }
    @Override public int update(Uri uri, ContentValues v, String s, String[] args) { return 0; }
}
