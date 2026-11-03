package com.example.apk1handler;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;

import com.example.apk1handler.utils.FileUtils;

import java.io.File;
import java.io.IOException;

public class MainActivity extends AppCompatActivity {

    private static final int REQUEST_CODE_INSTALL_PERMISSION = 101;
    /** 副本只在启动时清理超过 1 小时的历史残留，不碰本次刚交给安装器的文件。 */
    private static final long STALE_COPY_MILLIS = 60 * 60 * 1000L;
    private static final String FALLBACK_APK_NAME = "incoming.apk";
    /** 诊断开关：把来源 Intent 的 MIME 回显在状态行，用来确认微信实际发出的类型。查清后可关掉。 */
    private static final boolean SHOW_SOURCE_TYPE = true;

    private TextView tvFileName;
    private TextView tvStatus;
    private Button btnInstall;
    private ProgressBar progressBar;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private File apkFile;
    private boolean resumeInstallAfterPermission;
    /** 每收到一个新文件自增，用来丢弃上一个文件还没跑完的后台结果。 */
    private volatile long intentGeneration;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        initViews();
        cleanupStaleCacheCopies();
        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    private void initViews() {
        tvFileName = findViewById(R.id.tvFileName);
        tvStatus = findViewById(R.id.tvStatus);
        btnInstall = findViewById(R.id.btnInstall);
        progressBar = findViewById(R.id.progressBar);

        btnInstall.setOnClickListener(v -> installApk());
        btnInstall.setEnabled(false);
    }

    private void handleIntent(Intent intent) {
        final long generation = ++intentGeneration;   // 让上一次还没跑完的后台结果作废
        apkFile = null;
        resumeInstallAfterPermission = false;
        btnInstall.setEnabled(false);

        if (intent == null || intent.getData() == null) {
            // 从桌面图标进来：本应用没有文件选择器，只提示用法
            tvFileName.setText(R.string.select_apk_file);
            progressBar.setVisibility(View.GONE);
            showStatus(R.string.ready);
            return;
        }

        final Uri fileUri = intent.getData();
        final String mimeType = intent.getType();
        startProcessing();

        new Thread(() -> processFile(fileUri, mimeType, generation), "apk1handler-process").start();
    }

    private void processFile(Uri uri, String mimeType, long generation) {
        String fileName = FileUtils.getFileNameFromUri(this, uri);
        try {
            if (!FileUtils.looksLikeApk(fileName, mimeType)) {
                finishFailure(generation, getString(R.string.not_apk_file, displayNameOrUnknown(fileName))
                        + sourceTypeNote(mimeType));
                return;
            }

            boolean needRename = FileUtils.isApkWithOneSuffix(fileName, mimeType);
            String targetName = needRename ? FileUtils.getRealApkName(fileName) : fileName;
            if (targetName == null || targetName.isEmpty()) {
                targetName = FALLBACK_APK_NAME;
            }

            File copied = FileUtils.copyToCache(this, uri, targetName);
            if (!FileUtils.isApkFile(copied)) {
                FileUtils.deleteQuietly(copied);
                finishFailure(generation, getString(R.string.invalid_apk_content, targetName)
                        + sourceTypeNote(mimeType));
                return;
            }

            final File readyFile = copied;
            final String shownName = needRename ? fileName + " → " + targetName : displayNameOrUnknown(fileName);
            mainHandler.post(() -> {
                if (generation != intentGeneration) {
                    FileUtils.deleteQuietly(readyFile);   // 已被新文件取代，副本不再需要
                    return;
                }
                apkFile = readyFile;
                tvFileName.setText(getString(R.string.file_name_prefix, shownName));
                stopProcessing();
                showStatus(getString(needRename ? R.string.file_renamed : R.string.file_ready)
                        + sourceTypeNote(mimeType));
                btnInstall.setEnabled(true);
            });
        } catch (IOException | RuntimeException e) {
            // SecurityException、IllegalStateException 等运行时异常以前会直接崩掉后台线程
            String reason = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            finishFailure(generation, getString(R.string.processing_failed_detail, reason));
        }
    }

    private String displayNameOrUnknown(String fileName) {
        return fileName == null || fileName.isEmpty() ? getString(R.string.unknown_name) : fileName;
    }

    /** 诊断用后缀：把来源 Intent 的 MIME 显示出来，方便确认「打开方式」到底传了什么类型。 */
    private String sourceTypeNote(String mimeType) {
        if (!SHOW_SOURCE_TYPE) {
            return "";
        }
        return getString(R.string.source_type_suffix, mimeType == null ? "无（type 为 null）" : mimeType);
    }

    private void startProcessing() {
        progressBar.setVisibility(View.VISIBLE);
        showStatus(R.string.file_processing);
    }

    private void stopProcessing() {
        progressBar.setVisibility(View.GONE);
    }

    private void finishFailure(long generation, String message) {
        mainHandler.post(() -> {
            if (generation != intentGeneration) {
                return;
            }
            stopProcessing();
            showStatus(message);
        });
    }

    private void showStatus(int messageResId) {
        tvStatus.setText(messageResId);
    }

    private void showStatus(String message) {
        tvStatus.setText(message);
    }

    private void installApk() {
        if (apkFile == null || !apkFile.exists()) {
            btnInstall.setEnabled(false);
            showStatus(R.string.file_not_exist);
            return;
        }

        if (!hasInstallPermission()) {
            resumeInstallAfterPermission = true;
            showStatus(R.string.grant_install_permission);
            openUnknownSourcesSettings();
            return;
        }

        launchInstaller();
    }

    private boolean hasInstallPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return true;
        }
        return getPackageManager().canRequestPackageInstalls();
    }

    private void openUnknownSourcesSettings() {
        try {
            Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                    .setData(Uri.parse("package:" + getPackageName()));
            startActivityForResult(intent, REQUEST_CODE_INSTALL_PERMISSION);
        } catch (RuntimeException e) {
            resumeInstallAfterPermission = false;
            showStatus(R.string.install_settings_page_missing);
        }
    }

    private void launchInstaller() {
        try {
            Uri contentUri = FileProvider.getUriForFile(this, getPackageName() + ".provider", apkFile);
            Intent intent = new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(contentUri, FileUtils.APK_MIME_TYPE)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
            showStatus(R.string.handled_to_installer);
        } catch (ActivityNotFoundException e) {
            showStatus(R.string.no_installer_found);
        } catch (IllegalArgumentException e) {
            showStatus(getString(R.string.cannot_share_file, String.valueOf(e.getMessage())));
        } catch (RuntimeException e) {
            showStatus(getString(R.string.cannot_install_detail,
                    e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName()));
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_CODE_INSTALL_PERMISSION || !resumeInstallAfterPermission) {
            return;
        }
        resumeInstallAfterPermission = false;
        if (hasInstallPermission()) {
            launchInstaller();
        } else {
            showStatus(R.string.install_permission_not_granted);
        }
    }

    /**
     * 不在 onDestroy 里删副本：那个文件刚刚交给系统安装器，旋转屏幕或后台被回收都会触发
     * onDestroy，删掉就会让安装失败且无法重试。改为每次启动时清理一小时前的历史残留。
     */
    private void cleanupStaleCacheCopies() {
        File[] files = getCacheDir().listFiles();
        if (files == null) {
            return;
        }
        long now = System.currentTimeMillis();
        for (File file : files) {
            boolean staleCopy = file.isFile()
                    && file.getName().toLowerCase().endsWith(".apk")
                    && now - file.lastModified() > STALE_COPY_MILLIS;
            if (staleCopy) {
                FileUtils.deleteQuietly(file);
            }
        }
    }
}
