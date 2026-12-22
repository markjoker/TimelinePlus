package io.github.markjoker.timelineplus.ui;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.color.MaterialColors;
import com.google.android.material.progressindicator.CircularProgressIndicator;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.github.markjoker.timelineplus.ModuleSettings;
import io.github.markjoker.timelineplus.R;
import io.github.markjoker.timelineplus.timelineentry.MapsInspector;
import io.github.markjoker.timelineplus.timelineentry.SignatureMatch;
import io.github.markjoker.timelineplus.timelineentry.SignatureTable;
import io.github.markjoker.timelineplus.timelineentry.TimelineEntryTarget;

/**
 * 更多：时间轴入口签名（高级）、桌面图标、关于。
 *
 * 签名区会加载已安装的地图代码，用和 hook 相同的逻辑检查签名是否匹配：
 * 内置签名已匹配且没填过签名时收起输入框。
 */
public class MoreFragment extends TabFragment {
    private static final String TAG = "TimelinePlus";
    /** 输入停顿多久后再检查签名是否匹配地图。 */
    private static final long TYPING_CHECK_DELAY_MS = 300;
    private static final String STATE_EDITOR_EXPANDED = "editor_expanded";

    private TextInputLayout signaturesLayout;
    private TextInputEditText signatures;
    private Button save;
    private CircularProgressIndicator matchProgress;
    private ImageView matchIcon;
    private TextView matchText;
    private Button editButton;
    private View editor;
    private SettingRow launcherIcon;

    private final ExecutorService checker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable typedCheck = this::checkTyped;
    /** 最近一次检查拿到的地图；null 表示还没检查完、未安装或加载失败。 */
    private MapsInspector.Snapshot maps;
    /** 用户点过「手动填写签名」后不再自动收起。 */
    private boolean editorExpanded;
    private boolean signaturesLoaded;
    private boolean syncing;
    /** 当前已保存的签名文本，用来判断输入框有没有未保存的修改。 */
    private String savedSignatures = ModuleSettings.DEFAULT_USER_SIGNATURES;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_more, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        signaturesLayout = view.findViewById(R.id.layout_signatures);
        signatures = view.findViewById(R.id.edit_signatures);
        save = view.findViewById(R.id.button_save_signatures);
        matchProgress = view.findViewById(R.id.match_progress);
        matchIcon = view.findViewById(R.id.match_icon);
        matchText = view.findViewById(R.id.match_text);
        editButton = view.findViewById(R.id.button_edit_signatures);
        editor = view.findViewById(R.id.signature_editor);
        if (savedInstanceState != null) {
            editorExpanded = savedInstanceState.getBoolean(STATE_EDITOR_EXPANDED);
        }

        view.findViewById(R.id.row_contact).setOnClickListener(
                v -> openLink(getString(R.string.settings_contact_url)));

        signatures.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                updateSignatureState();
            }
        });
        save.setOnClickListener(v -> saveSignatures());
        editButton.setOnClickListener(v -> {
            editorExpanded = true;
            setEditorVisible(true);
            signatures.requestFocus();
        });

        launcherIcon = SettingRow.addSwitch(view.findViewById(R.id.more_rows_app),
                R.string.more_launcher_title, R.string.more_launcher_summary)
                .icon(R.drawable.ic_row_launcher, Accent.GREEN);
        syncing = true;
        launcherIcon.toggle.setChecked(LauncherIcon.isShown(requireContext()));
        launcherIcon.toggle.jumpDrawablesToCurrentState();
        syncing = false;
        launcherIcon.toggle.setOnCheckedChangeListener((b, checked) -> {
            if (syncing) return;
            LauncherIcon.setShown(requireContext(), checked);
        });

        super.onViewCreated(view, savedInstanceState);
    }

    @Override
    public void onResume() {
        super.onResume();
        // 地图可能在离开页面期间更新过，回来时重新检查。
        checkSaved();
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_EDITOR_EXPANDED, editorExpanded);
    }

    @Override
    public void onDestroyView() {
        main.removeCallbacks(typedCheck);
        super.onDestroyView();
    }

    @Override
    public void onDestroy() {
        checker.shutdownNow();
        super.onDestroy();
    }

    @Override
    void onModuleChanged() {
        SharedPreferences prefs = host().prefs();
        boolean active = prefs != null;
        signaturesLayout.setEnabled(active);
        editButton.setEnabled(active);
        if (!active) {
            save.setEnabled(false);
            checkSaved();
            return;
        }
        savedSignatures = prefs.getString(ModuleSettings.KEY_USER_SIGNATURES,
                ModuleSettings.DEFAULT_USER_SIGNATURES).trim();
        // 只在首次连上时填入已保存的值；之后（含屏幕旋转恢复的输入）保留用户正在编辑的内容。
        if (!signaturesLoaded) {
            signatures.setText(savedSignatures);
            signaturesLoaded = true;
        }
        updateSignatureState();
        checkSaved();
    }

    private String currentSignatures() {
        Editable e = signatures.getText();
        return e == null ? "" : e.toString().trim();
    }

    /** 输入时实时校验：显示识别到的条数或错误，只有改动且有效时才能保存。 */
    private void updateSignatureState() {
        String text = currentSignatures();
        boolean valid;
        if (text.isEmpty()) {
            valid = true;
            signaturesLayout.setError(null);
            signaturesLayout.setHelperText(getString(R.string.settings_signatures_helper_empty));
        } else {
            int n = SignatureTable.parse(text).size();
            valid = n > 0;
            if (valid) {
                signaturesLayout.setError(null);
                signaturesLayout.setHelperText(parsedText(n));
                // 停顿后再在后台检查这几条签名能不能匹配当前地图
                main.removeCallbacks(typedCheck);
                main.postDelayed(typedCheck, TYPING_CHECK_DELAY_MS);
            } else {
                signaturesLayout.setError(getString(R.string.settings_signatures_error));
            }
        }
        save.setEnabled(host().prefs() != null && valid && !text.equals(savedSignatures));
    }

    private String parsedText(int n) {
        return getResources().getQuantityString(R.plurals.settings_signatures_helper_parsed, n, n);
    }

    /** 检查已保存的配置（hook 实际会用的签名），更新匹配状态行。 */
    private void checkSaved() {
        if (!hasView()) return;
        final String saved = host().prefs() == null ? "" : savedSignatures;
        final android.content.Context app = requireContext().getApplicationContext();
        showMatchProgress();
        submit(() -> {
            MapsInspector.Snapshot snapshot;
            try {
                snapshot = MapsInspector.load(app);
            } catch (PackageManager.NameNotFoundException e) {
                post(this::showMatchNoMaps);
                return;
            } catch (Throwable t) {
                Log.w(TAG, "load Google Maps failed", t);
                post(() -> showMatchFailed(t));
                return;
            }
            SignatureMatch match = SignatureMatch.evaluate(snapshot.lookup(), saved,
                    TimelineEntryTarget.builtInSignatures());
            post(() -> showMatch(snapshot, saved, match));
        });
    }

    /** 输入框里的签名（未保存）能否匹配当前地图，结果追加到输入框下方的提示里。 */
    private void checkTyped() {
        if (!hasView()) return;
        final MapsInspector.Snapshot snapshot = maps;
        final String text = currentSignatures();
        if (snapshot == null || text.isEmpty()) return;
        submit(() -> {
            SignatureMatch match = SignatureMatch.evaluate(snapshot.lookup(), text, new String[0][]);
            post(() -> {
                // 结果回来时用户又改了内容，就丢掉
                if (!text.equals(currentSignatures()) || match.userCount == 0) return;
                String parsed = parsedText(match.userCount);
                signaturesLayout.setHelperText(match.userMatch != null
                        ? getString(R.string.settings_signatures_helper_matches, parsed)
                        : getString(R.string.settings_signatures_helper_no_match, parsed));
            });
        });
    }

    private void showMatch(MapsInspector.Snapshot snapshot, String saved, SignatureMatch match) {
        maps = snapshot;
        String version = snapshot.shortVersion();
        boolean ok = match.effective() != null;
        String text;
        if (match.userMatch != null) {
            text = getString(R.string.settings_match_user_ok, match.userMatch, version);
        } else if (match.builtInMatch != null) {
            text = saved.isEmpty()
                    ? getString(R.string.settings_match_builtin_ok, match.builtInMatch, version)
                    : getString(R.string.settings_match_user_fallback, match.builtInMatch, version);
        } else {
            text = getString(R.string.settings_match_none, version);
        }
        boolean warn = ok && match.userMatch == null && !saved.isEmpty();
        if (!ok) {
            showMatchResult(R.drawable.ic_status_failed, errorColor(), text);
        } else if (warn) {
            showMatchResult(R.drawable.ic_status_inactive, requireContext().getColor(R.color.status_warning), text);
        } else {
            showMatchResult(R.drawable.ic_status_active, requireContext().getColor(R.color.status_success), text);
        }
        // 内置签名能用、也没填过签名：不需要改，收起输入框
        boolean collapse = match.builtInMatch != null && saved.isEmpty()
                && currentSignatures().isEmpty() && !editorExpanded;
        setEditorVisible(!collapse);
        checkTyped();
    }

    private void showMatchProgress() {
        matchProgress.setVisibility(View.VISIBLE);
        matchIcon.setVisibility(View.GONE);
        matchText.setTextColor(MaterialColors.getColor(matchText,
                com.google.android.material.R.attr.colorOnSurfaceVariant));
        matchText.setText(R.string.settings_match_checking);
    }

    private void showMatchNoMaps() {
        maps = null;
        showMatchResult(R.drawable.ic_status_inactive,
                MaterialColors.getColor(matchIcon, com.google.android.material.R.attr.colorOnSurfaceVariant),
                getString(R.string.settings_match_no_maps));
        setEditorVisible(true);
    }

    private void showMatchFailed(Throwable t) {
        maps = null;
        String reason = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
        showMatchResult(R.drawable.ic_status_failed, errorColor(),
                getString(R.string.settings_match_failed, reason));
        setEditorVisible(true);
    }

    private void showMatchResult(int icon, int color, String text) {
        matchProgress.setVisibility(View.GONE);
        matchIcon.setVisibility(View.VISIBLE);
        matchIcon.setImageResource(icon);
        matchIcon.setImageTintList(ColorStateList.valueOf(color));
        matchText.setTextColor(MaterialColors.getColor(matchText,
                com.google.android.material.R.attr.colorOnSurface));
        matchText.setText(text);
    }

    private int errorColor() {
        return MaterialColors.getColor(matchIcon, androidx.appcompat.R.attr.colorError);
    }

    private void setEditorVisible(boolean visible) {
        editor.setVisibility(visible ? View.VISIBLE : View.GONE);
        editButton.setVisibility(visible ? View.GONE : View.VISIBLE);
    }

    private void submit(Runnable task) {
        if (checker.isShutdown()) return;
        try {
            checker.execute(task);
        } catch (RuntimeException e) {
            Log.w(TAG, "schedule check failed", e);
        }
    }

    /** 回到主线程；视图已销毁时丢弃。 */
    private void post(Runnable uiTask) {
        main.post(() -> {
            if (hasView()) uiTask.run();
        });
    }

    private void saveSignatures() {
        SharedPreferences prefs = host().prefs();
        if (prefs == null) return;
        String text = currentSignatures();
        prefs.edit().putString(ModuleSettings.KEY_USER_SIGNATURES, text).apply();
        savedSignatures = text;
        updateSignatureState();
        signatures.clearFocus();
        checkSaved();
        String message;
        if (text.isEmpty()) {
            message = getString(R.string.settings_signatures_cleared);
        } else {
            int n = SignatureTable.parse(text).size();
            message = getResources().getQuantityString(R.plurals.settings_signatures_saved, n, n);
        }
        host().showMessage(message, R.string.settings_action_maps_info, this::openMapsAppInfo);
    }

    private void openMapsAppInfo() {
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", MapsInspector.MAPS_PACKAGE, null));
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Log.w(TAG, "open Maps app info failed", e);
        }
    }

    private void openLink(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (ActivityNotFoundException e) {
            host().showMessage(getString(R.string.settings_link_failed));
        }
    }
}
