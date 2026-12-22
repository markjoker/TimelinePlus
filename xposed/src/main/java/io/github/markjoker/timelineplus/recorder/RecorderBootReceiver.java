package io.github.markjoker.timelineplus.recorder;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 开机和应用升级后重新启动记录服务。这两个广播属于系统允许后台启动前台服务的例外；
 * 小米等系统还要在系统设置里允许「自启动」才会送达。
 */
public class RecorderBootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            RecorderControl.sync(context);
        }
    }
}
