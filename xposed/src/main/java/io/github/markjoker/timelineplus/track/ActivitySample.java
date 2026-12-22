package io.github.markjoker.timelineplus.track;

/**
 * Google Play 服务活动识别的一次结果（只留可能性最高的那一种）。纯 Java，记录服务和时间轴共用。
 *
 * 只在装了可用的 Google Play 服务、给了「身体活动」权限的手机上有；没有时时间轴只按速度判断。
 * 数据库里存 {@link Type#code}，不存枚举序号，以后加类型不会打乱旧数据。
 */
public final class ActivitySample {
    public enum Type {
        STILL(1),
        /** 用脚移动，没细分是走还是跑，由速度决定。 */
        FOOT(2),
        WALK(3),
        RUN(4),
        CYCLE(5),
        VEHICLE(6);

        public final int code;

        Type(int code) {
            this.code = code;
        }

        /** 不认识的编码返回 null。 */
        public static Type of(int code) {
            for (Type t : values()) if (t.code == code) return t;
            return null;
        }
    }

    /** UTC 毫秒，也是数据库主键。 */
    public final long timeMillis;
    public final Type type;
    /** 可能性，0–100。 */
    public final int confidence;

    public ActivitySample(long timeMillis, Type type, int confidence) {
        this.timeMillis = timeMillis;
        this.type = type;
        this.confidence = confidence;
    }
}
