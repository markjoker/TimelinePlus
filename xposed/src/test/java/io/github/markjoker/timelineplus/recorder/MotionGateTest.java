package io.github.markjoker.timelineplus.recorder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import io.github.markjoker.timelineplus.recorder.MotionGate.Decision;

public class MotionGateTest {
    private static final long MIN = 60_000L;

    @Test
    public void runsWhenGatingOffOrSensorMissing() {
        assertEquals(Decision.RUN, MotionGate.decide(false, true, false, 5, 10 * MIN, 0, 0));
        assertEquals(Decision.RUN, MotionGate.decide(true, false, false, 5, 10 * MIN, 0, 0));
    }

    @Test
    public void runsAfterMotion() {
        assertEquals(Decision.RUN, MotionGate.decide(true, true, true, 0, 10 * MIN, 9 * MIN, 0));
    }

    @Test
    public void singleMissDoesNotPause() {
        // 慢走、等灯时传感器漏掉一轮：继续定位
        assertEquals(Decision.RUN, MotionGate.decide(true, true, false, 1, 10 * MIN, 9 * MIN, 0));
        // 连续两轮没检测到移动才暂停
        assertEquals(Decision.SKIP, MotionGate.decide(true, true, false, 2, 10 * MIN, 9 * MIN, 0));
        assertEquals(Decision.SKIP, MotionGate.decide(true, true, false, 9, 10 * MIN, 9 * MIN, 0));
    }

    @Test
    public void heartbeatWhenStillLongEnough() {
        long last = 100 * MIN;
        assertEquals(Decision.SKIP, MotionGate.decide(true, true, false, 3, last + 29 * MIN, last, 30));
        assertEquals(Decision.HEARTBEAT, MotionGate.decide(true, true, false, 3, last + 30 * MIN, last, 30));
        // 还没确认静止时不算心跳，照常定位
        assertEquals(Decision.RUN, MotionGate.decide(true, true, false, 1, last + 30 * MIN, last, 30));
    }

    @Test
    public void armedSensorIsNotResetEveryCheck() {
        long max = 5 * MIN;
        long now = 100 * MIN;
        // 没挂或已触发：要挂
        assertTrue(MotionGate.needsRearm(false, now - 1000, now, max));
        // 挂着还没触发：每 15 秒一次的检查不能把它重挂（会清掉传感器正在累计的运动）
        assertFalse(MotionGate.needsRearm(true, now - 15_000, now, max));
        assertFalse(MotionGate.needsRearm(true, now - max + 1, now, max));
        // 挂了太久可能失灵：重挂
        assertTrue(MotionGate.needsRearm(true, now - max, now, max));
    }

    @Test
    public void nextStillCheckIsRearmOrHeartbeat() {
        long rearm = 5 * MIN;
        long now = 100 * MIN;
        // 没有心跳：按重挂周期
        assertEquals(now + rearm, MotionGate.nextStillCheck(now, now - MIN, 0, rearm));
        // 心跳先到期
        assertEquals(now + 2 * MIN, MotionGate.nextStillCheck(now, now - 28 * MIN, 30, rearm));
        // 心跳已过期：立即检查
        assertEquals(now, MotionGate.nextStillCheck(now, now - 60 * MIN, 30, rearm));
        // 心跳晚于重挂周期
        assertEquals(now + rearm, MotionGate.nextStillCheck(now, now, 30, rearm));
    }
}
