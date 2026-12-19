package io.github.markjoker.timelineplus.telephony;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import io.github.libxposed.api.XposedInterface;
import io.github.markjoker.timelineplus.MainHook;

/**
 * 运营商伪装：让 GMS / GSF / 地图读到的 SIM 和网络运营商都是 {@link CarrierProfile}。
 *
 * 只改读取运营商身份的方法，其他电话功能不受影响。这些都是框架类，整个进程共用，
 * 每个进程只需安装一次（由调用方保证）。
 */
public final class CarrierSpoofHook {

    /** 一组同名方法（含所有重载）统一返回同一个值。 */
    private static final class Rule {
        final String className;
        final Object value;
        final Set<String> methods;

        Rule(String className, Object value, String... methods) {
            this.className = className;
            this.value = value;
            this.methods = new HashSet<>(Arrays.asList(methods));
        }
    }

    private static final String TELEPHONY_MANAGER = "android.telephony.TelephonyManager";
    private static final String SUBSCRIPTION_INFO = "android.telephony.SubscriptionInfo";

    private static final Rule[] RULES = {
            new Rule(TELEPHONY_MANAGER, CarrierProfile.COUNTRY,
                    "getSimCountryIso", "getNetworkCountryIso",
                    "getSimCountryIsoForPhone", "getNetworkCountryIsoForPhone"),
            new Rule(TELEPHONY_MANAGER, CarrierProfile.MCC_MNC,
                    "getSimOperator", "getSimOperatorNumeric", "getSimOperatorNumericForPhone",
                    "getNetworkOperator", "getNetworkOperatorNumeric", "getNetworkOperatorForPhone"),
            new Rule(SUBSCRIPTION_INFO, CarrierProfile.COUNTRY_UPPER, "getCountryIso"),
            new Rule(SUBSCRIPTION_INFO, CarrierProfile.MCC_TEXT, "getMccString"),
            new Rule(SUBSCRIPTION_INFO, CarrierProfile.MNC_TEXT, "getMncString"),
            new Rule(SUBSCRIPTION_INFO, CarrierProfile.MCC, "getMcc"),
            new Rule(SUBSCRIPTION_INFO, CarrierProfile.MNC, "getMnc"),
    };

    private CarrierSpoofHook() {
    }

    public static void install(MainHook module, ClassLoader cl) {
        int hooked = 0;
        for (Rule rule : RULES) {
            hooked += apply(module, cl, rule);
        }
        module.log("carrier spoof: %d method(s) return %s / %s", hooked,
                CarrierProfile.MCC_MNC, CarrierProfile.COUNTRY);
        hookSystemProperties(module, cl);
    }

    private static int apply(MainHook module, ClassLoader cl, Rule rule) {
        Class<?> target = MainHook.findClassOrNull(rule.className, cl);
        if (target == null) {
            module.log("carrier spoof: %s not found", rule.className);
            return 0;
        }
        final Object value = rule.value;
        XposedInterface.Hooker constant = chain -> value;
        int n = 0;
        for (Method m : target.getDeclaredMethods()) {
            if (!rule.methods.contains(m.getName()) || !returns(m, value)) continue;
            try {
                module.hook(m).intercept(constant);
                n++;
            } catch (Throwable t) {
                module.log("carrier spoof: hook %s.%s failed: %s", target.getSimpleName(), m.getName(), t);
            }
        }
        return n;
    }

    /** 只 hook 返回类型和伪装值相符的重载。 */
    private static boolean returns(Method m, Object value) {
        Class<?> type = m.getReturnType();
        if (value instanceof Integer) return type == int.class || type == Integer.class;
        return type.isInstance(value);
    }

    /**
     * SystemProperties.get(key) / get(key, def)：命中运营商属性时直接返回伪装值，
     * 其他 key 照常读取。
     */
    private static void hookSystemProperties(MainHook module, ClassLoader cl) {
        Class<?> props = MainHook.findClassOrNull("android.os.SystemProperties", cl);
        if (props == null) {
            module.log("carrier spoof: SystemProperties not found");
            return;
        }
        XposedInterface.Hooker override = chain -> {
            Object key = chain.getArg(0);
            String fake = key instanceof String ? CarrierProfile.propertyOverride((String) key) : null;
            return fake != null ? fake : chain.proceed();
        };
        int n = 0;
        for (Method m : props.getDeclaredMethods()) {
            Class<?>[] p = m.getParameterTypes();
            boolean getter = m.getName().equals("get") && m.getReturnType() == String.class
                    && p.length >= 1 && p.length <= 2 && p[0] == String.class
                    && (p.length == 1 || p[1] == String.class);
            if (!getter) continue;
            try {
                module.hook(m).intercept(override);
                n++;
            } catch (Throwable t) {
                module.log("carrier spoof: hook SystemProperties.get failed: %s", t);
            }
        }
        module.log("carrier spoof: %d SystemProperties getter(s) hooked", n);
    }
}
