package io.github.markjoker.timelineplus.recorder;

import android.annotation.SuppressLint;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.hardware.TriggerEvent;
import android.hardware.TriggerEventListener;
import android.location.GnssStatus;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import androidx.core.content.ContextCompat;

import java.util.Collections;
import java.util.Locale;

import io.github.markjoker.timelineplus.history.HistoryDb;
import io.github.markjoker.timelineplus.track.TrackPoint;

import static io.github.markjoker.timelineplus.recorder.GpsStatusContract.*;

/**
 * 轨迹记录引擎：分轮请求 GPS（参考 GPSLogger 的调度方式重写），把卫星定位存成轨迹点。
 * 由 {@link RecorderService} 创建和停止，运行在应用自己的进程里，不依赖 Xposed。
 *
 * 只用 GPS_PROVIDER，不用融合定位和网络定位，避免 Wi-Fi BSSID 定位漂移到国外。
 * 系统把 GPS 定位同时送给所有被动监听者，Google Play 服务的融合定位也在其中，
 * 所以这里开 GPS，Google 时间轴也能拿到卫星定位，效果等同于后台常开 GPSLogger。
 *
 * 分轮：开 GPS → 精度达标、重试到期或单轮超时就关 GPS → 等间隔后开始下一轮，
 * 由 AlarmManager 唤醒。「保持 GPS 开启」时改为一直挂着请求。
 * 「只在移动时定位」时，两轮之间显著移动传感器没触发就暂停，触发后立即恢复。
 *
 * 达标的卫星定位经 {@link TrackFilter} 过滤后直接写进 {@link HistoryDb}。
 *
 * 所有状态只在 worker 线程里读写。统计只在内存里，服务重启后清零。日志写到 logcat（标签 TimelinePlus）。
 */
public final class Recorder {
    private static final String TAG = "TimelinePlus";
    /** 静止时多久重挂一次显著移动传感器。 */
    private static final long STILL_REARM_MS = 5 * 60_000L;
    /** 每轮开 GPS 时的请求间隔。 */
    private static final long CYCLE_MIN_TIME_MS = 1000;

    /** 会话状态变化（开始、暂停、恢复、停止）时在 worker 线程回调，服务用它刷新通知。 */
    interface Listener {
        void onStateChanged();

        /** 存下了新的轨迹点。 */
        void onProgress();

        /** 设置里关掉了记录，服务该停了。 */
        void onDisabled();
    }

    /** 状态查询的回调，在主线程。status 的 extras 见 {@link GpsStatusContract}。 */
    public interface StatusCallback {
        void onStatus(Intent status);
    }

    /** 当前正在运行的实例（服务运行期间不为 null），设置页查询状态用。只在主线程读写。 */
    @SuppressLint("StaticFieldLeak") // 持有的是 Service 的 Application Context
    private static Recorder running;

    private final Context app;
    private final Listener listener;
    private final SharedPreferences prefs;
    private final HandlerThread thread;
    private final Handler handler;
    private final Handler main = new Handler(Looper.getMainLooper());

    private LocationManager locationManager;
    private AlarmManager alarmManager;
    private SensorManager sensorManager;
    private Sensor motionSensor;
    private PendingIntent alarmIntent;
    private HistoryDb history;
    private boolean shutDown;

    private GpsSettings settings = GpsSettings.defaults();
    private boolean sessionActive;

    private String state = STATE_OFF;
    private long stateSince = SystemClock.elapsedRealtime();
    private boolean heartbeat;
    private String lastResult = RESULT_NONE;

    // 本次运行的统计
    private long sessionStart;
    private int cycles;
    private int fixes;
    private int accepted;
    private int assisted;
    private int inaccurate;
    private int timeouts;
    private long gpsOnTotal;
    private long lastTtff = -1;
    private final DistanceMeter distance = new DistanceMeter();
    /** 本次运行存下的轨迹点数。 */
    private int pointsRecorded;
    /** 轨迹点过滤；跨会话保留上一个记录点，改设置重启会话不会多记一个点。 */
    private final TrackFilter trackFilter = new TrackFilter();

    // GPS 请求和当前一轮
    private boolean gpsOn;
    private long gpsOnSince;
    private long cycleStart;
    /** 本轮第一个定位（含辅助位置）的时间，精度重试从这里算。 */
    private long firstFixAt;
    /** 本轮第一个卫星定位的时间，用于首次定位用时。 */
    private long firstSatFixAt;
    /** 上一轮开始的时间；持续定位转入静止时改成停下的时间，静止心跳从这里算。 */
    private long lastCycleStart;

    // 最近一次定位
    private Location lastFix;
    private long lastFixAt;
    /** 当前（或最近）一轮里的最大值；GnssStatus 每秒更新，关 GPS 前最后一次常常是 0。 */
    private int satsInView = -1;
    private int satsUsed = -1;
    /** 最近一次定位是否有卫星依据（不是小米定位层先送出的网络位置）。 */
    private boolean lastFixFromSatellites;
    /** 本次开 GPS 后 GNSS 引擎是否已报告首次定位。 */
    private boolean gnssFirstFix;

    private long alarmAt;

    private boolean motionSinceLastCycle = true;
    /** 连续多少轮没检测到移动；达到 MotionGate.MISSES_BEFORE_PAUSE 才暂停。 */
    private int motionMisses;
    private long lastMotionAt;
    /** 传感器挂着且还没触发；只在 worker 线程读写。 */
    private boolean motionArmed;
    private long motionArmedAt;

    /** SharedPreferences 只弱引用监听器，必须由这里持有。 */
    private final SharedPreferences.OnSharedPreferenceChangeListener prefsListener =
            (p, key) -> {
                if (key == null || key.startsWith("gps_")) post(this::apply);
            };

    private final LocationListener locationListener = new LocationListener() {
        @Override
        public void onLocationChanged(Location location) {
            handleFix(location);
        }

        // 下面三个在旧系统上是抽象方法，必须实现
        @Override
        public void onStatusChanged(String provider, int status, Bundle extras) {
        }

        @Override
        public void onProviderEnabled(String provider) {
            log("provider %s enabled", provider);
        }

        @Override
        public void onProviderDisabled(String provider) {
            log("provider %s disabled (location off?)", provider);
        }
    };

    private final GnssStatus.Callback gnssCallback = new GnssStatus.Callback() {
        @Override
        public void onSatelliteStatusChanged(GnssStatus status) {
            int used = 0;
            int n = status.getSatelliteCount();
            for (int i = 0; i < n; i++) {
                if (status.usedInFix(i)) used++;
            }
            satsInView = Math.max(satsInView, n);
            satsUsed = Math.max(satsUsed, used);
        }

        @Override
        public void onFirstFix(int ttffMillis) {
            gnssFirstFix = true;
        }
    };

    /** 显著移动传感器是一次性触发的，回调在主线程，转到 worker 线程处理。 */
    private final TriggerEventListener motionListener = new TriggerEventListener() {
        @Override
        public void onTrigger(TriggerEvent event) {
            post(Recorder.this::onMotion);
        }
    };

    private final BroadcastReceiver alarmReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            onAlarm();
        }
    };

    Recorder(Context context, Listener listener) {
        this.app = context.getApplicationContext();
        this.listener = listener;
        this.prefs = RecorderPrefs.get(app);
        thread = new HandlerThread("TimelinePlus-Recorder");
        thread.start();
        handler = new Handler(thread.getLooper());
    }

    /** 主线程调用：开始按设置记录。 */
    void start() {
        running = this;
        prefs.registerOnSharedPreferenceChangeListener(prefsListener);
        post(this::init);
    }

    /** 主线程调用：停止记录并结束 worker 线程。 */
    void shutdown() {
        if (running == this) running = null;
        prefs.unregisterOnSharedPreferenceChangeListener(prefsListener);
        handler.post(() -> {
            try {
                stopSession();
                if (alarmIntent != null) app.unregisterReceiver(alarmReceiver);
            } catch (Throwable t) {
                Log.w(TAG, "recorder shutdown", t);
            }
            shutDown = true;
            thread.quitSafely();
        });
    }

    /**
     * 查询正在运行的记录服务的状态；服务没在运行时回调 null。只在主线程调用。
     * 状态在 worker 线程生成，再回到主线程交给 callback。
     */
    public static void queryStatus(StatusCallback callback) {
        Recorder r = running;
        if (r == null) {
            callback.onStatus(null);
            return;
        }
        r.post(() -> {
            Intent status = r.buildStatus();
            r.main.post(() -> callback.onStatus(status));
        });
    }

    private void post(Runnable r) {
        handler.post(() -> {
            if (shutDown) return;
            try {
                r.run();
            } catch (Throwable t) {
                Log.w(TAG, "recorder: unexpected error", t);
            }
        });
    }

    private static void log(String format, Object... args) {
        Log.i(TAG, "recorder: " + String.format(Locale.US, format, args));
    }

    // ---- 初始化 ----

    private void init() {
        locationManager = (LocationManager) app.getSystemService(Context.LOCATION_SERVICE);
        alarmManager = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
        sensorManager = (SensorManager) app.getSystemService(Context.SENSOR_SERVICE);
        if (locationManager == null || alarmManager == null) {
            log("LocationManager / AlarmManager unavailable");
            return;
        }
        motionSensor = sensorManager == null ? null
                : sensorManager.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION);
        alarmIntent = PendingIntent.getBroadcast(app, 0,
                new Intent(ACTION_ALARM).setPackage(app.getPackageName()),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        history = HistoryDb.get(app);
        ContextCompat.registerReceiver(app, alarmReceiver, new IntentFilter(ACTION_ALARM), null, handler,
                ContextCompat.RECEIVER_NOT_EXPORTED);
        log("ready (motion sensor=%b, exact alarm=%b)", motionSensor != null, canExactAlarm());
        apply();
    }

    // ---- 会话：按设置启动、停止或重启 ----

    private void apply() {
        if (locationManager == null) return;
        GpsSettings s = GpsSettings.read(prefs);
        if (s.equals(settings) && sessionActive == s.enabled) return;
        settings = s;
        if (!s.enabled) {
            stopSession();
            listener.onDisabled();
        } else if (!sessionActive) {
            startSession();
        } else {
            // 运行中改了参数：按新设置重新调度，统计保留
            log("settings changed (%s)", s.signature());
            cancelAlarm();
            stopGps();
            disarmMotion();
            motionSinceLastCycle = true;
            motionMisses = 0;
            resume();
        }
    }

    private void resume() {
        if (settings.keepFix) {
            startContinuous();
        } else {
            startCycle();
        }
    }

    private void startSession() {
        sessionActive = true;
        sessionStart = now();
        cycles = fixes = accepted = assisted = inaccurate = timeouts = pointsRecorded = 0;
        gpsOnTotal = 0;
        lastTtff = -1;
        lastResult = RESULT_NONE;
        distance.reset();
        lastCycleStart = 0;
        motionSinceLastCycle = true;
        motionMisses = 0;
        log("started (enabled|interval|keepFix|accuracy|retry|timeout|onlyWhenMoving|heartbeat|trackDistance = %s)",
                settings.signature());
        resume();
    }

    private void stopSession() {
        if (!sessionActive) return;
        sessionActive = false;
        cancelAlarm();
        stopGps();
        disarmMotion();
        setState(STATE_OFF);
        log("stopped after %d cycle(s), %d fix(es), %d track point(s)", cycles, fixes, pointsRecorded);
    }

    // ---- 分轮 ----

    private void startCycle() {
        long now = now();
        motionMisses = motionSinceLastCycle ? 0 : motionMisses + 1;
        MotionGate.Decision gate = MotionGate.decide(settings.onlyWhenMoving, motionSensor != null,
                motionSinceLastCycle, motionMisses, now, lastCycleStart, settings.heartbeatMinutes);
        if (gate == MotionGate.Decision.SKIP) {
            enterStill();
            return;
        }
        heartbeat = gate == MotionGate.Decision.HEARTBEAT;
        motionSinceLastCycle = false;
        armMotion();
        cycles++;
        cycleStart = lastCycleStart = now;
        firstFixAt = firstSatFixAt = 0;
        if (!startGps(CYCLE_MIN_TIME_MS)) {
            lastResult = RESULT_ERROR;
            scheduleNextCycle();
            return;
        }
        setState(STATE_SEARCHING);
        scheduleDeadline();
    }

    private void endCycle(String result) {
        long onMs = now() - cycleStart;
        stopGps();
        lastResult = result;
        switch (result) {
            case RESULT_ACCEPTED: accepted++; break;
            case RESULT_ASSISTED: assisted++; break;
            case RESULT_INACCURATE: inaccurate++; break;
            case RESULT_TIMEOUT: timeouts++; break;
            default: break;
        }
        logCycle(result, onMs);
        scheduleNextCycle();
    }

    /**
     * 每轮一行，写到 logcat（adb logcat -s TimelinePlus），事后可以对照检查。
     * 不记录坐标，只记录结果、用时、精度、定位来源和卫星数。
     */
    private void logCycle(String result, long onMs) {
        Location f = lastFix;
        boolean fixThisRound = f != null && lastFixAt >= cycleStart;
        String sats = satsUsed > 0 ? satsUsed + "/" + satsInView : satsInView >= 0 ? String.valueOf(satsInView) : "-";
        log("cycle %d %s, gps on %.1fs, ttff=%s, acc=%s, source=%s, sats=%s%s; "
                        + "total accepted=%d assisted=%d inaccurate=%d timeout=%d",
                cycles, result, onMs / 1000.0,
                firstSatFixAt > 0 ? String.format(Locale.US, "%.1fs", (firstSatFixAt - cycleStart) / 1000.0) : "-",
                fixThisRound && f.hasAccuracy() ? String.format(Locale.US, "%.0fm", f.getAccuracy()) : "-",
                fixThisRound ? (lastFixFromSatellites ? "gnss" : "assisted") : "-",
                sats, heartbeat ? ", heartbeat" : "",
                accepted, assisted, inaccurate, timeouts);
    }

    private void scheduleNextCycle() {
        setState(STATE_WAITING);
        setAlarm(now() + settings.intervalSeconds * 1000L);
    }

    private void scheduleDeadline() {
        long d = FixPolicy.deadline(cycleStart, firstFixAt, settings.timeoutSeconds, settings.retrySeconds);
        if (d == FixPolicy.NO_DEADLINE) {
            cancelAlarm();
        } else {
            setAlarm(d);
        }
    }

    /** 保持 GPS 开启：一直挂着请求；开了「只在移动时定位」时每个间隔检查一次是否静止。 */
    private void startContinuous() {
        heartbeat = false;
        motionSinceLastCycle = false;
        armMotion();
        cycles++;
        cycleStart = lastCycleStart = now();
        firstFixAt = firstSatFixAt = 0;
        if (!startGps(settings.intervalSeconds * 1000L)) {
            lastResult = RESULT_ERROR;
            setState(STATE_WAITING);
            setAlarm(now() + settings.intervalSeconds * 1000L);
            return;
        }
        setState(STATE_CONTINUOUS);
        if (gatingActive()) {
            setAlarm(now() + settings.intervalSeconds * 1000L);
        } else {
            cancelAlarm();
        }
    }

    /** 保持 GPS 开启时，静止检查到期：心跳到了就开一段，否则继续等移动。 */
    private void checkStillContinuous() {
        motionMisses = motionSinceLastCycle ? 0 : motionMisses + 1;
        MotionGate.Decision gate = MotionGate.decide(true, true, motionSinceLastCycle, motionMisses,
                now(), lastCycleStart, settings.heartbeatMinutes);
        if (gate == MotionGate.Decision.SKIP) {
            enterStill();
        } else {
            startContinuous();
            heartbeat = gate == MotionGate.Decision.HEARTBEAT;
        }
    }

    private void enterStill() {
        if (!STATE_STILL.equals(state)) {
            log("no motion in the last %d rounds, GPS paused", motionMisses);
        }
        // 持续定位可能已经开了很久：心跳从停下时算，否则移动超过一个心跳间隔后，刚停下就会马上再开一次 GPS
        if (gpsOn) lastCycleStart = now();
        stopGps();
        heartbeat = false;
        // 静止时挂着传感器等移动，同时定期重挂并检查心跳
        armMotion();
        setState(STATE_STILL);
        long now = now();
        setAlarm(MotionGate.nextStillCheck(now, lastCycleStart, settings.heartbeatMinutes, STILL_REARM_MS));
    }

    private boolean gatingActive() {
        return settings.onlyWhenMoving && motionSensor != null;
    }

    // ---- 事件 ----

    private void handleFix(Location loc) {
        long now = now();
        fixes++;
        lastFix = loc;
        lastFixAt = now;
        boolean fromSatellites = fromSatellites(loc);
        lastFixFromSatellites = fromSatellites;
        boolean continuous = STATE_CONTINUOUS.equals(state);
        boolean inCycle = STATE_SEARCHING.equals(state) || STATE_IMPROVING.equals(state);
        // 关 GPS 后才送到的定位只更新显示
        if (!continuous && !inCycle) return;
        if (firstFixAt == 0) firstFixAt = now;
        if (fromSatellites && firstSatFixAt == 0) {
            firstSatFixAt = now;
            lastTtff = now - cycleStart;
        }
        // 距离和轨迹点只用卫星定位；辅助位置是网络定位，混进来会多出假距离和假路线
        if (continuous) {
            if (fromSatellites) {
                addDistance(loc);
                recordPoint(loc, true);
            }
            return;
        }
        FixPolicy.Decision d = FixPolicy.onFix(fromSatellites, loc.hasAccuracy(), loc.getAccuracy(),
                now, firstFixAt, settings.accuracyMeters, settings.retrySeconds);
        switch (d) {
            case ACCEPT:
                addDistance(loc);
                recordPoint(loc, true);
                endCycle(RESULT_ACCEPTED);
                break;
            case GIVE_UP:
                endCycle(giveUpResult());
                break;
            default:
                setState(STATE_IMPROVING);
                scheduleDeadline();
                break;
        }
    }

    /**
     * 概览显示的海拔：只用卫星定位的（小米先送出的辅助位置把海拔填成 0，还声称有海拔）；
     * 优先用平均海平面高度（Android 14+ 由系统提供），否则用 GPS 给出的 WGS-84 椭球高度。
     */
    private static double altitudeOf(Location loc, boolean fromSatellites) {
        if (!fromSatellites) return Double.NaN;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && loc.hasMslAltitude()) {
            return loc.getMslAltitudeMeters();
        }
        return loc.hasAltitude() ? loc.getAltitude() : Double.NaN;
    }

    /** 重试到期时的结果：拿到过卫星定位但精度不够，或者只有系统辅助位置。 */
    private String giveUpResult() {
        return firstSatFixAt > 0 ? RESULT_INACCURATE : RESULT_ASSISTED;
    }

    /**
     * 小米定位层收到 GPS 请求后，会先把网络定位当作 gps 定位送出（精度 ±30 米、海拔 0、
     * extras 里 satellites=0），这时 GNSS 芯片还没开始工作。只有 GNSS 引擎报告过首次定位、
     * 有卫星参与定位，或定位自带的卫星数大于 0，才算卫星定位。
     */
    private boolean fromSatellites(Location loc) {
        if (gnssFirstFix || satsUsed > 0) return true;
        Bundle extras = loc.getExtras();
        return extras != null && extras.getInt("satellites", 0) > 0;
    }

    private void addDistance(Location loc) {
        distance.add(loc.getLatitude(), loc.getLongitude(),
                loc.hasAccuracy() ? loc.getAccuracy() : Float.NaN);
    }

    /**
     * 卫星定位经过 {@link TrackFilter} 后存成轨迹点。时间用墙上时钟，和每日移动图、导出文件的时间一致。
     * 坐标是 GPS 给出的原始 WGS-84。
     */
    private void recordPoint(Location loc, boolean fromSatellites) {
        if (history == null) return;
        long wall = System.currentTimeMillis();
        float acc = loc.hasAccuracy() ? loc.getAccuracy() : Float.NaN;
        if (!trackFilter.accept(wall, loc.getLatitude(), loc.getLongitude(), acc,
                settings.trackDistanceMeters)) {
            return;
        }
        int sats = satsUsed > 0 ? satsUsed : -1;
        if (sats < 0) {
            Bundle extras = loc.getExtras();
            int n = extras != null ? extras.getInt("satellites", 0) : 0;
            if (n > 0) sats = n;
        }
        TrackPoint p = new TrackPoint(wall, loc.getLatitude(), loc.getLongitude(), acc,
                altitudeOf(loc, fromSatellites),
                loc.hasSpeed() ? loc.getSpeed() : Float.NaN,
                loc.hasBearing() ? loc.getBearing() : Float.NaN,
                sats, TrackPoint.SOURCE_LOCAL);
        try {
            history.insertPoints(Collections.singletonList(p));
            pointsRecorded++;
            listener.onProgress();
        } catch (RuntimeException e) {
            // 存储满了或数据库损坏：这个点丢掉，继续记录
            Log.w(TAG, "recorder: save track point failed", e);
        }
    }

    private void onAlarm() {
        handleAlarm();
    }

    private void handleAlarm() {
        if (!sessionActive || alarmAt == 0) return;
        // 闹钟被重新设置前已经发出的旧广播：时间没到，忽略
        if (now() + 500 < alarmAt) return;
        alarmAt = 0;
        switch (state) {
            case STATE_SEARCHING:
            case STATE_IMPROVING:
                // 到了截止时间仍没有达标的卫星定位
                endCycle(firstFixAt > 0 ? giveUpResult() : RESULT_TIMEOUT);
                break;
            case STATE_WAITING:
                resume();
                break;
            case STATE_STILL:
                // 重挂传感器（长时间不触发可能失灵）；心跳到期时定位一次
                disarmMotion();
                if (settings.keepFix) {
                    checkStillContinuous();
                } else {
                    startCycle();
                }
                break;
            case STATE_CONTINUOUS:
                motionMisses = motionSinceLastCycle ? 0 : motionMisses + 1;
                if (gatingActive() && motionMisses >= MotionGate.MISSES_BEFORE_PAUSE) {
                    enterStill();
                } else {
                    motionSinceLastCycle = false;
                    armMotion();
                    setAlarm(now() + settings.intervalSeconds * 1000L);
                }
                break;
            default:
                break;
        }
    }

    private void onMotion() {
        // 一次性传感器触发后自动失效
        motionArmed = false;
        motionSinceLastCycle = true;
        motionMisses = 0;
        lastMotionAt = now();
        if (!sessionActive) return;
        if (!STATE_STILL.equals(state)) {
            // 定位中：马上重挂，让它尽早开始累计下一段运动，不等到下一次检查
            armMotion();
            return;
        }
        log("motion detected, resume");
        cancelAlarm();
        resume();
    }

    // ---- GPS / 传感器 / 闹钟 ----

    /**
     * {@link RecorderService} 只在有精确定位权限时创建 Recorder；运行中权限被收回时
     * 系统抛 SecurityException，这一轮记为出错。
     */
    @SuppressLint("MissingPermission")
    private boolean startGps(long minTimeMs) {
        if (gpsOn) stopGps();
        try {
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER,
                    minTimeMs, 0f, locationListener, handler.getLooper());
        } catch (SecurityException | IllegalArgumentException e) {
            log("request GPS failed: %s", e);
            return false;
        }
        try {
            locationManager.registerGnssStatusCallback(gnssCallback, handler);
        } catch (SecurityException e) {
            log("register GNSS status failed: %s", e);
        }
        gpsOn = true;
        gpsOnSince = now();
        gnssFirstFix = false;
        satsInView = -1;
        satsUsed = -1;
        return true;
    }

    private void stopGps() {
        if (!gpsOn) return;
        try {
            locationManager.removeUpdates(locationListener);
            locationManager.unregisterGnssStatusCallback(gnssCallback);
        } catch (Throwable e) {
            log("remove updates failed: %s", e);
        }
        gpsOnTotal += now() - gpsOnSince;
        gpsOn = false;
    }

    /**
     * 挂上一次性的显著移动传感器；只在开了「只在移动时定位」时用。
     * 已经挂着、还没触发的不动它，见 {@link MotionGate#needsRearm}。
     */
    private void armMotion() {
        if (!gatingActive()) return;
        long now = now();
        if (!MotionGate.needsRearm(motionArmed, motionArmedAt, now, STILL_REARM_MS)) return;
        try {
            sensorManager.cancelTriggerSensor(motionListener, motionSensor);
            motionArmed = sensorManager.requestTriggerSensor(motionListener, motionSensor);
            motionArmedAt = now;
        } catch (Throwable e) {
            motionArmed = false;
            log("arm motion sensor failed: %s", e);
        }
    }

    private void disarmMotion() {
        motionArmed = false;
        if (motionSensor == null || sensorManager == null) return;
        try {
            sensorManager.cancelTriggerSensor(motionListener, motionSensor);
        } catch (Throwable ignored) {
            // 没挂过
        }
    }

    /** 精确闹钟要用户在系统设置里允许（Android 12+），随时可能被开关，每次都查。 */
    private boolean canExactAlarm() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms();
    }

    /**
     * 能用精确闹钟时用精确的，否则退回非精确的。Doze 中非精确的 allow-while-idle 闹钟
     * 大约 9 分钟才能响一次，所以设置页会提示允许精确闹钟、关闭电池优化。
     */
    private void setAlarm(long elapsedAt) {
        alarmAt = elapsedAt;
        if (canExactAlarm()) {
            try {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                        elapsedAt, alarmIntent);
                return;
            } catch (SecurityException e) {
                log("exact alarm not allowed, fall back: %s", e);
            }
        }
        alarmManager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, elapsedAt, alarmIntent);
    }

    private void cancelAlarm() {
        alarmAt = 0;
        if (alarmManager != null && alarmIntent != null) alarmManager.cancel(alarmIntent);
    }

    private void setState(String s) {
        if (!s.equals(state)) {
            state = s;
            stateSince = now();
            listener.onStateChanged();
        }
    }

    private static long now() {
        return SystemClock.elapsedRealtime();
    }

    // ---- 状态 ----

    /** 当前状态；只在 worker 线程调用（{@link Listener} 的回调里可以直接调）。 */
    Intent buildStatus() {
        long now = now();
        Intent reply = new Intent(ACTION_STATUS);
        reply.putExtra(EXTRA_VERSION, VERSION);
        // 当前生效的设置；设置页拿它和自己保存的比对
        reply.putExtra(EXTRA_SETTINGS, settings.signature());
        reply.putExtra(EXTRA_STATE, state);
        reply.putExtra(EXTRA_STATE_AGE_MS, now - stateSince);
        reply.putExtra(EXTRA_HEARTBEAT, heartbeat);
        reply.putExtra(EXTRA_CYCLE_AGE_MS, gpsOn ? now - cycleStart : -1L);
        reply.putExtra(EXTRA_LAST_RESULT, lastResult);
        reply.putExtra(EXTRA_SESSION_MS, sessionActive ? now - sessionStart : -1L);
        reply.putExtra(EXTRA_CYCLES, cycles);
        reply.putExtra(EXTRA_FIXES, fixes);
        reply.putExtra(EXTRA_ACCEPTED, accepted);
        reply.putExtra(EXTRA_ASSISTED, assisted);
        reply.putExtra(EXTRA_INACCURATE, inaccurate);
        reply.putExtra(EXTRA_TIMEOUTS, timeouts);
        reply.putExtra(EXTRA_GPS_ON_MS, gpsOnTotal + (gpsOn ? now - gpsOnSince : 0));
        reply.putExtra(EXTRA_DISTANCE_M, distance.totalMeters());
        reply.putExtra(EXTRA_TTFF_MS, lastTtff);
        reply.putExtra(EXTRA_NEXT_MS, alarmAt > 0 && !gpsOn ? Math.max(0, alarmAt - now) : -1L);
        reply.putExtra(EXTRA_HAS_FIX, lastFix != null);
        reply.putExtra(EXTRA_FIX_SATELLITES, lastFixFromSatellites);
        if (lastFix != null) {
            reply.putExtra(EXTRA_FIX_AGE_MS, now - lastFixAt);
            reply.putExtra(EXTRA_LAT, lastFix.getLatitude());
            reply.putExtra(EXTRA_LNG, lastFix.getLongitude());
            reply.putExtra(EXTRA_ACCURACY, lastFix.hasAccuracy() ? lastFix.getAccuracy() : Float.NaN);
            reply.putExtra(EXTRA_ALTITUDE, altitudeOf(lastFix, lastFixFromSatellites));
            reply.putExtra(EXTRA_SPEED, lastFix.hasSpeed() ? lastFix.getSpeed() : Float.NaN);
            reply.putExtra(EXTRA_BEARING, lastFix.hasBearing() ? lastFix.getBearing() : Float.NaN);
        }
        reply.putExtra(EXTRA_SATS_VIEW, satsInView);
        reply.putExtra(EXTRA_SATS_USED, satsUsed);
        reply.putExtra(EXTRA_MOTION_SENSOR, motionSensor != null);
        reply.putExtra(EXTRA_MOTION_AGE_MS, lastMotionAt > 0 ? now - lastMotionAt : -1L);
        reply.putExtra(EXTRA_EXACT_ALARM, alarmManager != null && canExactAlarm());
        boolean providerEnabled;
        try {
            providerEnabled = locationManager != null
                    && locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER);
        } catch (Throwable e) {
            providerEnabled = false;
        }
        reply.putExtra(EXTRA_PROVIDER_ENABLED, providerEnabled);
        reply.putExtra(EXTRA_POINTS_RECORDED, pointsRecorded);
        return reply;
    }
}
