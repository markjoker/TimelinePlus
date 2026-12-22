package io.github.markjoker.timelineplus.recorder;

/**
 * 一轮定位里，收到定位后何时结束本轮（参考 GPSLogger 的精度过滤和重试逻辑重写）。
 *
 * 和 GPSLogger 不同，这里不保存点：GMS 已经被动收到了所有 GPS 定位，
 * 精度要求只决定"什么时候可以关 GPS"。
 *
 * 小米的定位层（MI GLP）收到 GPS 请求后，会先把网络定位当作 gps 定位送出来
 * （精度固定 ±30 米、海拔 0），这时 GNSS 芯片还没启动。这个辅助位置 GMS 照样会收到，
 * 但不能据此结束本轮，否则卫星永远不会开始工作。所以：
 * 只有精度达标的卫星定位能立即结束本轮；辅助位置和精度不够的卫星定位都只算"第一个定位"，
 * 从它开始计算精度重试时间，到期仍没有达标的卫星定位就结束本轮。
 * 精度重试时间设为 0 时，辅助位置一到就结束本轮（最省电，但户外也很少用上卫星）。
 */
final class FixPolicy {
    enum Decision {
        /** 精度达标的卫星定位，结束本轮。 */
        ACCEPT,
        /** 还没有达标的卫星定位，且在重试时间内，继续等。 */
        KEEP_TRYING,
        /** 重试时间已到，结束本轮。是否拿到过卫星定位由调用方区分（精度不足 / 辅助位置）。 */
        GIVE_UP,
    }

    static final long NO_DEADLINE = Long.MAX_VALUE;

    private FixPolicy() {
    }

    /**
     * @param fromSatellites 这个定位有卫星依据（不是系统先送出的辅助位置）
     * @param firstFixAt     本轮第一个定位（含辅助位置）的时间，毫秒，单调时钟；调用前必须已设置
     * @param accuracyMeters 精度要求；0 表示不要求，第一个卫星定位即结束
     */
    static Decision onFix(boolean fromSatellites, boolean hasAccuracy, float accuracy, long now,
                          long firstFixAt, int accuracyMeters, int retrySeconds) {
        if (fromSatellites && (accuracyMeters <= 0 || hasAccuracy && accuracy <= accuracyMeters)) {
            return Decision.ACCEPT;
        }
        return now - firstFixAt >= retrySeconds * 1000L ? Decision.GIVE_UP : Decision.KEEP_TRYING;
    }

    /**
     * 本轮最晚什么时候必须结束：单轮超时（从开 GPS 算）和精度重试（从第一个定位算）取较早者。
     * 都不限时返回 {@link #NO_DEADLINE}。
     *
     * @param firstFixAt 还没收到定位时传 0
     */
    static long deadline(long cycleStart, long firstFixAt, int timeoutSeconds, int retrySeconds) {
        long d = NO_DEADLINE;
        if (timeoutSeconds > 0) d = cycleStart + timeoutSeconds * 1000L;
        if (firstFixAt > 0) d = Math.min(d, firstFixAt + retrySeconds * 1000L);
        return d;
    }
}
