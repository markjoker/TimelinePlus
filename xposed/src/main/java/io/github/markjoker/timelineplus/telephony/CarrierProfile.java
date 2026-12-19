package io.github.markjoker.timelineplus.telephony;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 对 Google 应用报告的运营商身份：美国，MCC 310 / MNC 030。
 * GMS 按 SIM 和注册网络的国家决定能否开启时间轴，报告成美国即可开启。
 *
 * 纯 Java，不依赖 Android，方便单元测试。
 */
public final class CarrierProfile {
    static final int MCC = 310;
    static final int MNC = 30;
    static final String MCC_TEXT = "310";
    /** MNC 按三位数字报告。 */
    static final String MNC_TEXT = "030";
    static final String MCC_MNC = MCC_TEXT + MNC_TEXT;
    /** TelephonyManager 的国家码是小写。 */
    static final String COUNTRY = "us";
    /** SubscriptionInfo.getCountryIso() 的约定是大写。 */
    static final String COUNTRY_UPPER = "US";

    /**
     * 系统属性 gsm.operator.numeric / gsm.sim.operator.numeric / gsm.operator.iso-country /
     * gsm.sim.operator.iso-country，以及双卡时带卡槽后缀的形式（".1"、",0" 这类）。
     */
    private static final Pattern OPERATOR_PROPERTY =
            Pattern.compile("gsm\\.(?:sim\\.)?operator\\.(numeric|iso-country)(?:[.,][0-9]+)?");

    private CarrierProfile() {
    }

    /**
     * 系统属性的伪装值；不是运营商属性时返回 null，调用方应读取真实值。
     * SystemProperties.get 调用很频繁，先用前缀快速排除绝大多数 key。
     */
    static String propertyOverride(String key) {
        if (key == null || !key.startsWith("gsm.")) return null;
        Matcher m = OPERATOR_PROPERTY.matcher(key);
        if (!m.matches()) return null;
        return "numeric".equals(m.group(1)) ? MCC_MNC : COUNTRY;
    }
}
