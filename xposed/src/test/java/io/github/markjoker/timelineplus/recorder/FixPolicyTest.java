package io.github.markjoker.timelineplus.recorder;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import io.github.markjoker.timelineplus.recorder.FixPolicy.Decision;

public class FixPolicyTest {
    @Test
    public void accurateSatelliteFixEndsRound() {
        assertEquals(Decision.ACCEPT, FixPolicy.onFix(true, true, 12f, 1_000, 1_000, 40, 15));
        assertEquals(Decision.ACCEPT, FixPolicy.onFix(true, true, 40f, 1_000, 1_000, 40, 15));
    }

    @Test
    public void noRequirementAcceptsFirstSatelliteFix() {
        assertEquals(Decision.ACCEPT, FixPolicy.onFix(true, false, 0f, 1_000, 1_000, 0, 15));
        assertEquals(Decision.ACCEPT, FixPolicy.onFix(true, true, 300f, 1_000, 1_000, 0, 15));
    }

    @Test
    public void assistedPositionWaitsForSatellitesUntilRetryEnds() {
        // 小米送出的辅助位置：精度 30 米看起来达标，但没有卫星依据，不能立即结束
        long first = 10_000;
        assertEquals(Decision.KEEP_TRYING, FixPolicy.onFix(false, true, 30f, first, first, 40, 15));
        assertEquals(Decision.KEEP_TRYING, FixPolicy.onFix(false, true, 30f, first + 14_999, first, 40, 15));
        assertEquals(Decision.GIVE_UP, FixPolicy.onFix(false, true, 30f, first + 15_000, first, 40, 15));
        // 不要求精度时也一样要等卫星
        assertEquals(Decision.KEEP_TRYING, FixPolicy.onFix(false, true, 30f, first, first, 0, 15));
    }

    @Test
    public void satelliteFixAfterAssistedEndsRound() {
        long first = 10_000;
        assertEquals(Decision.ACCEPT, FixPolicy.onFix(true, true, 9f, first + 3_000, first, 40, 15));
    }

    @Test
    public void zeroRetryAcceptsAssistedImmediately() {
        // 精度重试时间 0：辅助位置一到就结束（等同于直接接受辅助位置）
        assertEquals(Decision.GIVE_UP, FixPolicy.onFix(false, true, 30f, 5_000, 5_000, 40, 0));
        assertEquals(Decision.GIVE_UP, FixPolicy.onFix(true, true, 80f, 5_000, 5_000, 40, 0));
    }

    @Test
    public void inaccurateSatelliteFixKeepsTryingUntilRetryEnds() {
        long first = 10_000;
        assertEquals(Decision.KEEP_TRYING, FixPolicy.onFix(true, true, 80f, first, first, 40, 15));
        assertEquals(Decision.GIVE_UP, FixPolicy.onFix(true, true, 80f, first + 15_000, first, 40, 15));
        // 没有精度值视为不达标
        assertEquals(Decision.KEEP_TRYING, FixPolicy.onFix(true, false, 0f, first, first, 40, 15));
    }

    @Test
    public void deadlineIsEarlierOfTimeoutAndRetry() {
        // 还没定位：只有单轮超时
        assertEquals(61_000, FixPolicy.deadline(1_000, 0, 60, 15));
        // 已定位：重试截止更早
        assertEquals(25_000, FixPolicy.deadline(1_000, 10_000, 60, 15));
        // 已定位但重试截止晚于单轮超时
        assertEquals(61_000, FixPolicy.deadline(1_000, 50_000, 60, 15));
        // 不限超时
        assertEquals(FixPolicy.NO_DEADLINE, FixPolicy.deadline(1_000, 0, 0, 15));
        assertEquals(25_000, FixPolicy.deadline(1_000, 10_000, 0, 15));
    }
}
