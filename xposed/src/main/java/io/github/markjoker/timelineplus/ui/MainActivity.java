package io.github.markjoker.timelineplus.ui;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.util.Log;
import android.view.View;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.widget.NestedScrollView;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.FragmentTransaction;

import com.google.android.material.appbar.AppBarLayout;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.snackbar.Snackbar;

import io.github.libxposed.service.XposedService;
import io.github.markjoker.timelineplus.ModuleSettings;
import io.github.markjoker.timelineplus.R;
import io.github.markjoker.timelineplus.recorder.RecorderControl;
import io.github.markjoker.timelineplus.recorder.RecorderPrefs;

/**
 * 模块设置页。由 LSPosed / Vector 的「模块设置」入口或桌面图标打开。
 *
 * 底部是 M3 底部导航栏，四个 Tab：轨迹（地图时间轴和移动图）、状态、设置、更多。
 * 设置保存在框架的 Remote Preferences 里（{@link XposedService#getRemotePreferences}），
 * hook 进程只读。轨迹记录的设置在应用自己的 SharedPreferences 里（{@link RecorderPrefs}），
 * 记录服务的状态在页面可见期间轮询。
 */
public class MainActivity extends AppCompatActivity
        implements ModuleApp.ServiceListener, GpsStatusClient.Listener, TabFragment.Host {
    private static final String TAG = "TimelinePlus";
    private static final String STATE_TAB = "tab";

    private static final int[] NAV_IDS = {R.id.nav_track, R.id.nav_status, R.id.nav_settings, R.id.nav_more};
    private static final int[] NAV_LABELS = {R.string.nav_track, R.string.nav_status,
            R.string.nav_settings, R.string.nav_more};
    private static final String[] TAGS = {"track", "status", "settings", "more"};

    private View coordinator;
    private AppBarLayout appBar;
    private MaterialToolbar toolbar;
    private BottomNavigationView bottomNav;
    private int selectedTab;
    /** 底部导航栏占用的高度（含系统导航栏），各 Tab 的滚动区域留出这么多空白。 */
    private int bottomInset;

    private XposedService service;
    private SharedPreferences prefs;
    private SharedPreferences recorderPrefs;
    private GpsStatusClient gpsClient;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        coordinator = findViewById(R.id.coordinator);
        appBar = findViewById(R.id.app_bar);
        toolbar = findViewById(R.id.toolbar);
        bottomNav = findViewById(R.id.bottom_nav);
        toolbar.setNavigationOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());
        recorderPrefs = RecorderPrefs.get(this);
        gpsClient = new GpsStatusClient(this);

        FragmentManager fm = getSupportFragmentManager();
        if (savedInstanceState == null) {
            FragmentTransaction tx = fm.beginTransaction();
            Fragment[] tabs = {new TrackFragment(), new OverviewFragment(),
                    new GpsSettingsFragment(), new MoreFragment()};
            for (int i = 0; i < tabs.length; i++) {
                tx.add(R.id.fragment_container, tabs[i], TAGS[i]);
                if (i != 0) tx.hide(tabs[i]);
            }
            tx.commitNow();
        } else {
            selectedTab = savedInstanceState.getInt(STATE_TAB, 0);
        }
        bottomNav.setOnItemSelectedListener(item -> {
            int index = indexOf(item.getItemId());
            if (index >= 0) showTab(index);
            return index >= 0;
        });
        // 底部导航栏高度变化（含边到边留白）时，各 Tab 底部留出同样的空白
        bottomNav.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int space = v.getHeight();
            if (space != bottomInset) {
                bottomInset = space;
                applyBottomInsets();
            }
        });
        bottomNav.setSelectedItemId(NAV_IDS[selectedTab]);
        showTab(selectedTab);

        bind(ModuleApp.addListener(this));
    }

    @Override
    protected void onStart() {
        super.onStart();
        // 应用在前台时才能启动前台服务：记录服务被系统停掉或从没启动过时，在这里补上
        RecorderControl.sync(this);
        gpsClient.start();
    }

    @Override
    protected void onStop() {
        gpsClient.stop();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        ModuleApp.removeListener(this);
        super.onDestroy();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_TAB, selectedTab);
    }

    // ---- Tab ----

    private void showTab(int index) {
        FragmentManager fm = getSupportFragmentManager();
        FragmentTransaction tx = fm.beginTransaction().setReorderingAllowed(true);
        for (int i = 0; i < TAGS.length; i++) {
            Fragment f = fm.findFragmentByTag(TAGS[i]);
            if (f == null) continue;
            if (i == index) tx.show(f); else tx.hide(f);
        }
        tx.commitNow();
        selectedTab = index;
        toolbar.setTitle(index == 0 ? getString(R.string.app_name) : getString(NAV_LABELS[index]));

        TabFragment current = (TabFragment) fm.findFragmentByTag(TAGS[index]);
        NestedScrollView scroll = current == null ? null : current.scrollView();
        if (scroll != null) {
            appBar.setLiftOnScrollTargetView(scroll);
            appBar.setLifted(scroll.canScrollVertically(-1));
        }
    }

    @Override
    public void selectTab(int navId) {
        // 触发 OnItemSelectedListener，由它切换 Tab
        if (indexOf(navId) >= 0) bottomNav.setSelectedItemId(navId);
    }

    private static int indexOf(int navId) {
        for (int i = 0; i < NAV_IDS.length; i++) {
            if (NAV_IDS[i] == navId) return i;
        }
        return -1;
    }

    private void applyBottomInsets() {
        for (Fragment f : getSupportFragmentManager().getFragments()) {
            if (f instanceof TabFragment && ((TabFragment) f).hasView()) {
                ((TabFragment) f).applyBottomInset(bottomInset);
            }
        }
    }

    // ---- 框架服务 ----

    @Override
    public void onServiceChanged(XposedService s) {
        runOnUiThread(() -> {
            if (!isDestroyed()) bind(s);
        });
    }

    private void bind(XposedService s) {
        service = s;
        prefs = openPrefs(s);
        // 以前的版本把轨迹记录的设置存在 Remote Preferences 里，第一次拿到时搬到本地
        if (RecorderPrefs.migrateFrom(prefs, recorderPrefs)) RecorderControl.sync(this);
        for (Fragment f : getSupportFragmentManager().getFragments()) {
            if (f instanceof TabFragment && ((TabFragment) f).hasView()) {
                ((TabFragment) f).onModuleChanged();
            }
        }
    }

    private static SharedPreferences openPrefs(XposedService service) {
        if (service == null) return null;
        try {
            return service.getRemotePreferences(ModuleSettings.PREFS_NAME);
        } catch (RuntimeException e) {
            Log.w(TAG, "open remote preferences failed", e);
            return null;
        }
    }

    // ---- GPS 状态 ----

    @Override
    public void onGpsStatus(GpsStatus status) {
        for (Fragment f : getSupportFragmentManager().getFragments()) {
            if (f instanceof TabFragment && ((TabFragment) f).hasView()) {
                ((TabFragment) f).onGpsStatus();
            }
        }
    }

    // ---- Host ----

    @Override
    public int bottomInset() {
        return bottomInset;
    }

    @Override
    public SharedPreferences prefs() {
        return prefs;
    }

    @Override
    public XposedService service() {
        return service;
    }

    @Override
    public GpsStatus gpsStatus() {
        return gpsClient.latest();
    }

    @Override
    public SharedPreferences recorderPrefs() {
        return recorderPrefs;
    }

    @Override
    public boolean recorderNotRunning() {
        return gpsClient.notRunning();
    }

    @Override
    public void syncRecorder() {
        RecorderControl.sync(this);
        gpsClient.refreshSoon();
    }

    @Override
    public void refreshGpsStatus() {
        gpsClient.refreshSoon();
    }

    @Override
    public void showMessage(CharSequence message) {
        Snackbar.make(coordinator, message, Snackbar.LENGTH_SHORT)
                .setAnchorView(bottomNav).show();
    }

    @Override
    public void showMessage(CharSequence message, int actionRes, Runnable action) {
        Snackbar.make(coordinator, message, Snackbar.LENGTH_LONG)
                .setAnchorView(bottomNav)
                .setAction(actionRes, v -> action.run())
                .show();
    }
}
