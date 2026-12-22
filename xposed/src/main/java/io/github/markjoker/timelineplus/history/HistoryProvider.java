package io.github.markjoker.timelineplus.history;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Process;

import java.util.Arrays;

/**
 * 接收 GMS 进程交来的移动历史：{@code /points} 是轨迹点，{@code /buckets} 是旧版本的 15 分钟格子
 * （升级后还没重启的 GMS 进程仍会交来）。只接受 Google Play 服务（和模块自己）写入，
 * 其他应用一律拒绝；不提供读取接口，设置页直接读 {@link HistoryDb}。
 */
public final class HistoryProvider extends ContentProvider {
    private static final String GMS_PACKAGE = "com.google.android.gms";

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        bulkInsert(uri, new ContentValues[]{values});
        return uri;
    }

    @Override
    public int bulkInsert(Uri uri, ContentValues[] values) {
        checkCaller();
        if (values == null || values.length == 0) return 0;
        String path = uri.getLastPathSegment();
        long token = Binder.clearCallingIdentity();
        try {
            HistoryDb db = HistoryDb.get(context());
            if (HistoryContract.POINTS_PATH.equals(path)) return db.addPointValues(Arrays.asList(values));
            if (HistoryContract.BUCKETS_PATH.equals(path)) return db.addAll(Arrays.asList(values));
            throw new IllegalArgumentException("unknown uri " + uri);
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    private void checkCaller() {
        int uid = Binder.getCallingUid();
        if (uid == Process.myUid()) return;
        String[] packages = context().getPackageManager().getPackagesForUid(uid);
        if (packages != null && Arrays.asList(packages).contains(GMS_PACKAGE)) return;
        throw new SecurityException("uid " + uid + " may not write movement history");
    }

    /** ContentProvider.requireContext() 要 Android 11，这里自己判断。 */
    private Context context() {
        Context c = getContext();
        if (c == null) throw new IllegalStateException("provider not attached");
        return c;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs,
                        String sortOrder) {
        throw new UnsupportedOperationException("read HistoryDb directly");
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }
}
