package io.github.markjoker.timelineplus.recorder;

/**
 * 「只在移动时定位」的判断（参考 GPSLogger 的 significant motion 逻辑重写）。
 *
 * 每轮开始前重新挂一次系统的显著移动传感器（一次性触发）。到下一轮时，
 * 如果这期间传感器没触发过，记一次「未检测到移动」。连续 {@link #MISSES_BEFORE_PAUSE} 次
 * 才认为静止并跳过 GPS：慢走、路口等灯时传感器偶尔会漏掉一轮，不应该因此中断定位。
 * 设置了心跳间隔时，静止期间每隔这么久仍定位一次。
 */
final class MotionGate {
    /** 连续几轮没检测到移动才暂停。 */
    static final int MISSES_BEFORE_PAUSE = 2;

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
     * @param consecutiveMisses    算上这一次，已经连续多少轮没检测到移动
     * @param lastCycleStart       上一轮开始时间（毫秒，单调时钟），还没有过时传 0
     */
    static Decision decide(boolean onlyWhenMoving, boolean sensorAvailable,
                           boolean motionSinceLastCycle, int consecutiveMisses,
                           long now, long lastCycleStart, int heartbeatMinutes) {
        if (!onlyWhenMoving || !sensorAvailable || motionSinceLastCycle) return Decision.RUN;
        if (consecutiveMisses < MISSES_BEFORE_PAUSE) return Decision.RUN;
        if (heartbeatMinutes > 0 && now - lastCycleStart >= heartbeatMinutes * 60_000L) {
            return Decision.HEARTBEAT;
        }
        return Decision.SKIP;
    }

    /**
     * 是否需要（重新）挂传感器。显著移动传感器挂上后要累计一段时间的运动才触发（小米 13 Pro 上约 10～20 秒），
     * 每次检查都取消重挂会把这段累计清掉，慢走时永远等不到触发。所以只在还没挂、已经触发过（一次性的，
     * 触发后自动失效），或挂了太久可能失灵时才重挂。
     */
    static boolean needsRearm(boolean armed, long armedAt, long now, long maxAgeMillis) {
        return !armed || now - armedAt >= maxAgeMillis;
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
