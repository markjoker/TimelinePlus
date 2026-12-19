package io.github.markjoker.timelineplus.gps;

/**
 * 「只在移动时定位」的判断（参考 GPSLogger 的 significant motion 逻辑重写）。
 *
 * 每轮开始前重新挂一次系统的显著移动传感器（一次性触发）。到下一轮时，
 * 如果这期间传感器没触发过，就认为静止，跳过 GPS；设置了心跳间隔时，
 * 静止期间每隔这么久仍定位一次。
 */
final class MotionGate {
    enum Decision {
        /** 正常定位。 */
        RUN,
        /** 静止，但心跳间隔到了，定位一次。 */
        HEARTBEAT,
        /** 静止，跳过。 */
        SKIP,
    }

    private MotionGate() {
    }

    /**
     * @param motionSinceLastCycle 上一轮开始后传感器是否触发过（第一轮视为 true）
     * @param lastCycleStart       上一轮开始时间（毫秒，单调时钟），还没有过时传 0
     */
    static Decision decide(boolean onlyWhenMoving, boolean sensorAvailable,
                           boolean motionSinceLastCycle, long now, long lastCycleStart,
                           int heartbeatMinutes) {
        if (!onlyWhenMoving || !sensorAvailable || motionSinceLastCycle) return Decision.RUN;
        if (heartbeatMinutes > 0 && now - lastCycleStart >= heartbeatMinutes * 60_000L) {
            return Decision.HEARTBEAT;
        }
        return Decision.SKIP;
    }

    /**
     * 静止时下一次检查的时间：重挂传感器的周期，和心跳到期时间取较早者。
     * 系统的显著移动传感器长时间不触发后可能失灵（issuetracker 259298110），GPSLogger 也定期重挂。
     */
    static long nextStillCheck(long now, long lastCycleStart, int heartbeatMinutes, long rearmMillis) {
        long next = now + rearmMillis;
        if (heartbeatMinutes > 0) {
            long heartbeat = lastCycleStart + heartbeatMinutes * 60_000L;
            next = Math.min(next, Math.max(heartbeat, now));
        }
        return next;
    }
}
