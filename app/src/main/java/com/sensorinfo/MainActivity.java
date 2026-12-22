package com.sensorinfo;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;

public final class MainActivity extends Activity {
    private static final int REQUEST_PERMISSIONS = 10;
    private static final int REQUEST_EXPORT = 11;
    private static final int REQUEST_RECORD_VIDEO = 12;
    private static final int REQUEST_SAVE_VIDEO = 13;
    private static final String WIFI_SUFFIX = "_APInfo.txt";
    private static final int TEXT = 0xFF19342E;
    private static final int MUTED = 0xFF536B63;
    private static final int GREEN = 0xFF146B5D;
    private static final int RED = 0xFFB43933;
    private static final int SOFT = 0xFFE5EEE9;
    private static final int BACKGROUND = 0xFFF1F5F2;
    private static final int ROW_HEIGHT = 64;

    private TextView statusText;
    private TextView detailText;
    private TextView emptyFiles;
    private Button startButton;
    private Button stopButton;
    private Button allFilesButton;
    private FileListAdapter recentFiles;
    private FileListAdapter allFiles;
    private File[] captureFiles = new File[0];
    private String pendingExport;
    private Uri pendingVideo;
    private boolean receiverRegistered;

    private final BroadcastReceiver statusReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            String status = intent.getStringExtra(SensorCaptureService.EXTRA_STATUS);
            boolean running = SensorCaptureService.isRecording();
            setRunning(running);
            if (status != null && status.startsWith("Wi")) detailText.setText(status);
            if (!running && status != null) statusText.setText(status);
            refreshFiles();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            pendingExport = savedInstanceState.getString("pending_export");
            String video = savedInstanceState.getString("pending_video");
            if (video != null) pendingVideo = Uri.parse(video);
        }
        buildScreen();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("pending_export", pendingExport);
        if (pendingVideo != null) state.putString("pending_video", pendingVideo.toString());
    }

    private void buildScreen() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(BACKGROUND);
        page.setPadding(dp(20), dp(14), dp(20), dp(12));
        if (Build.VERSION.SDK_INT >= 35) {
            page.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(bars.left + dp(20), bars.top + dp(14), bars.right + dp(20), bars.bottom + dp(12));
                return WindowInsets.CONSUMED;
            });
        }

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(label("SensorInfo", 29, TEXT, true), new LinearLayout.LayoutParams(0, -2, 1f));
        ImageButton video = icon(R.drawable.ic_video, "录像");
        ImageButton settings = icon(R.drawable.ic_settings, "采集设置");
        ImageButton info = icon(R.drawable.ic_info, "采集内容");
        header.addView(video, params(dp(48), dp(48)));
        LinearLayout.LayoutParams settingsParams = params(dp(48), dp(48));
        settingsParams.leftMargin = dp(4);
        header.addView(settings, settingsParams);
        LinearLayout.LayoutParams infoParams = params(dp(48), dp(48));
        infoParams.leftMargin = dp(4);
        header.addView(info, infoParams);
        video.setOnClickListener(view -> recordVideo());
        settings.setOnClickListener(view -> showCaptureSettings());
        info.setOnClickListener(view -> showCaptureInfo());
        page.addView(header);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        card.setBackground(background(Color.WHITE, 18));
        page.addView(card, topMargin(params(-1, -2), 10));
        statusText = label("待采集", 17, TEXT, true);
        card.addView(statusText);
        detailText = label("文件保存在本机", 13, MUTED, false);
        card.addView(detailText, topMargin(params(-1, -2), 2));

        LinearLayout controls = new LinearLayout(this);
        startButton = button("开始采集", GREEN, Color.WHITE);
        stopButton = button("停止", SOFT, MUTED);
        controls.addView(startButton, new LinearLayout.LayoutParams(0, dp(48), 1f));
        LinearLayout.LayoutParams stopParams = new LinearLayout.LayoutParams(0, dp(48), 1f);
        stopParams.leftMargin = dp(8);
        controls.addView(stopButton, stopParams);
        card.addView(controls, topMargin(params(-1, -2), 8));
        startButton.setOnClickListener(view -> requestPermissionsAndStart());
        stopButton.setOnClickListener(view -> sendServiceAction(SensorCaptureService.ACTION_STOP));

        Button terminal = button("采集终端  ›", SOFT, TEXT);
        terminal.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        page.addView(terminal, topMargin(params(-1, dp(48)), 8));
        terminal.setOnClickListener(view -> startActivity(new Intent(this, CaptureTerminalActivity.class)));

        LinearLayout heading = new LinearLayout(this);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.addView(label("最近的数据文件", 16, TEXT, true), new LinearLayout.LayoutParams(0, -2, 1f));
        allFilesButton = button("全部 ›", BACKGROUND, GREEN);
        heading.addView(allFilesButton, params(-2, dp(48)));
        allFilesButton.setOnClickListener(view -> showAllFiles());
        page.addView(heading, topMargin(params(-1, -2), 12));

        FrameLayout area = new FrameLayout(this);
        page.addView(area, topMargin(new LinearLayout.LayoutParams(-1, 0, 1), 6));
        ListView list = newFileList();
        recentFiles = new FileListAdapter(0);
        list.setAdapter(recentFiles);
        area.addView(list, new FrameLayout.LayoutParams(-1, -2));
        area.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            int limit = Math.min(4, (bottom - top) / dp(ROW_HEIGHT));
            if (limit != recentFiles.limit) list.post(() -> recentFiles.setLimit(limit));
        });
        emptyFiles = label("尚无采集文件", 14, MUTED, false);
        emptyFiles.setPadding(dp(14), dp(18), dp(14), dp(18));
        emptyFiles.setBackground(background(Color.WHITE, 14));
        area.addView(emptyFiles, new FrameLayout.LayoutParams(-1, -2));
        setRunning(false);
        setContentView(page);
    }

    private void showCaptureInfo() {
        new AlertDialog.Builder(this).setTitle("采集内容")
                .setMessage("运动与姿态：加速度、陀螺仪、磁场、重力、方向和旋转矩阵\n\n"
                        + "环境：气压、光照和环境温度\n\n空间与网络：GPS 定位、卫星状态和周边 Wi‑Fi\n\n"
                        + "环境温度、卫星状态和电池详情可在采集终端查看。")
                .setPositiveButton("关闭", null).show();
    }

    private void showCaptureSettings() {
        SharedPreferences preferences = CaptureOptions.preferences(this);
        CaptureOptions[] options = CaptureOptions.values();
        String[] labels = new String[options.length];
        boolean[] checked = new boolean[options.length];
        for (int index = 0; index < options.length; index++) {
            labels[index] = options[index].label;
            checked[index] = options[index].enabled(preferences);
        }
        new AlertDialog.Builder(this).setTitle("采集设置 · 下次生效")
                .setMultiChoiceItems(labels, checked, (dialog, index, enabled) -> checked[index] = enabled)
                .setPositiveButton("保存", (dialog, which) -> {
                    SharedPreferences.Editor editor = preferences.edit();
                    for (int index = 0; index < options.length; index++) {
                        editor.putBoolean(options[index].name(), checked[index]);
                    }
                    editor.apply();
                })
                .setNeutralButton("恢复全部", (dialog, which) -> preferences.edit().clear().apply())
                .setNegativeButton("取消", null).show();
    }

    private void requestPermissionsAndStart() {
        SharedPreferences options = CaptureOptions.preferences(this);
        boolean hasCaptureSource = false;
        for (CaptureOptions option : CaptureOptions.values()) {
            if (option != CaptureOptions.ATTITUDE && option.enabled(options)) hasCaptureSource = true;
        }
        if (!hasCaptureSource) {
            showExportResult("请先在采集设置中选择至少一项数据来源");
            return;
        }
        boolean needsLocation = CaptureOptions.GPS.enabled(options) || CaptureOptions.WIFI.enabled(options);
        String[] permissions;
        if (needsLocation && Build.VERSION.SDK_INT >= 33) {
            permissions = new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.POST_NOTIFICATIONS};
        } else if (needsLocation) {
            permissions = new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION};
        } else if (Build.VERSION.SDK_INT >= 33) {
            permissions = new String[]{Manifest.permission.POST_NOTIFICATIONS};
        } else {
            permissions = new String[0];
        }
        boolean needsRequest = false;
        for (String permission : permissions) {
            if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) needsRequest = true;
        }
        if (needsRequest) {
            requestPermissions(permissions, REQUEST_PERMISSIONS);
        } else {
            startCapture();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_PERMISSIONS) return;
        SharedPreferences options = CaptureOptions.preferences(this);
        if ((CaptureOptions.GPS.enabled(options) || CaptureOptions.WIFI.enabled(options))
                && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "未授予精确位置权限，GPS 和 Wi‑Fi 不可用", Toast.LENGTH_SHORT).show();
        }
        startCapture();
    }

    private void startCapture() {
        Intent start = new Intent(this, SensorCaptureService.class).setAction(SensorCaptureService.ACTION_START);
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(start);
            else startService(start);
            statusText.setText("正在启动…");
            startButton.setEnabled(false);
        } catch (IllegalStateException | SecurityException exception) {
            statusText.setText("无法启动采集服务");
            detailText.setText("请检查位置权限与系统定位开关");
            startButton.setEnabled(true);
        }
    }

    private void sendServiceAction(String action) {
        Intent service = new Intent(this, SensorCaptureService.class).setAction(action);
        startService(service);
    }

    private void exportFile(String sourceFile) {
        File file = new File(sourceFile);
        if (!canManage(file)) return;
        pendingExport = sourceFile;
        createDocument("text/plain", file.getName(), REQUEST_EXPORT);
    }

    private void createDocument(String mimeType, String name, int request) {
        Intent create = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        create.addCategory(Intent.CATEGORY_OPENABLE);
        create.setType(mimeType);
        create.putExtra(Intent.EXTRA_TITLE, name);
        startActivityForResult(create, request);
    }

    private void recordVideo() {
        try {
            startActivityForResult(new Intent(MediaStore.ACTION_VIDEO_CAPTURE), REQUEST_RECORD_VIDEO);
        } catch (ActivityNotFoundException exception) {
            showExportResult("设备上没有可用的录像应用");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        Uri result = resultCode == RESULT_OK && data != null ? data.getData() : null;
        if (requestCode == REQUEST_RECORD_VIDEO) {
            if (result != null) {
                pendingVideo = result;
                String mime = getContentResolver().getType(result);
                String extension = mime == null ? null
                        : android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime);
                String name = new java.text.SimpleDateFormat("yyyyMMddHHmmss", java.util.Locale.US)
                        .format(new java.util.Date());
                createDocument(mime == null ? "video/mp4" : mime, name + "." + (extension == null ? "mp4" : extension),
                        REQUEST_SAVE_VIDEO);
            } else if (resultCode == RESULT_OK) {
                showExportResult("录像应用未返回视频文件，可在相册中查看");
            }
            return;
        }
        if (requestCode == REQUEST_SAVE_VIDEO) {
            Uri video = pendingVideo;
            pendingVideo = null;
            if (video != null && result != null) {
                new Thread(() -> copyExport(video, result), "video-export").start();
            }
            return;
        }
        if (requestCode != REQUEST_EXPORT) return;
        String sourceFile = pendingExport;
        pendingExport = null;
        if (sourceFile == null || result == null) return;
        Uri source = Uri.fromFile(new File(sourceFile));
        new Thread(() -> copyExport(source, result), "sensor-export").start();
    }

    private void copyExport(Uri source, Uri destination) {
        try (InputStream input = getContentResolver().openInputStream(source);
             OutputStream output = getContentResolver().openOutputStream(destination, "w")) {
            if (input == null) throw new IllegalStateException("无法打开源文件");
            if (output == null) throw new IllegalStateException("无法打开导出位置");
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
            showExportResult("文件已导出");
        } catch (Exception exception) {
            showExportResult("导出失败：" + exception.getMessage());
        }
    }

    private void showExportResult(String message) {
        runOnUiThread(() -> Toast.makeText(this, message, Toast.LENGTH_SHORT).show());
    }

    // Before API 33, the signature permission restricts this receiver to the app's signer.
    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter filter = new IntentFilter(SensorCaptureService.ACTION_STATUS);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(statusReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(statusReceiver, filter, SensorCaptureService.STATUS_PERMISSION, null);
        }
        receiverRegistered = true;
        refreshFiles();
        setRunning(SensorCaptureService.isRecording());
    }

    @Override
    protected void onPause() {
        if (receiverRegistered) {
            unregisterReceiver(statusReceiver);
            receiverRegistered = false;
        }
        super.onPause();
    }

    private void refreshFiles() {
        File directory = SensorCaptureService.captureDirectory(this);
        File[] files = directory.listFiles(file -> file.isFile() && CaptureFileProvider.isCaptureName(file.getName()));
        captureFiles = files == null ? new File[0] : files;
        Arrays.sort(captureFiles, (left, right) -> {
            int session = sessionName(right).compareTo(sessionName(left));
            return session != 0 ? session : Boolean.compare(isWifiFile(left), isWifiFile(right));
        });
        emptyFiles.setVisibility(captureFiles.length == 0 ? View.VISIBLE : View.GONE);
        allFilesButton.setVisibility(captureFiles.length == 0 ? View.INVISIBLE : View.VISIBLE);
        recentFiles.notifyDataSetChanged();
        if (allFiles != null) allFiles.notifyDataSetChanged();
    }

    private static boolean isWifiFile(File file) {
        return file.getName().endsWith(WIFI_SUFFIX);
    }

    private static String sessionName(File file) {
        String name = file.getName();
        return name.substring(0, name.lastIndexOf('_'));
    }

    private static String displayTime(File file) {
        String time = sessionName(file);
        return time.substring(0, 4) + "-" + time.substring(4, 6) + "-" + time.substring(6, 8)
                + "  " + time.substring(8, 10) + ":" + time.substring(10, 12) + ":" + time.substring(12, 14)
                + (time.length() > 14 ? "." + time.substring(15) : "");
    }

    private ListView newFileList() {
        ListView list = new ListView(this);
        list.setDivider(new android.graphics.drawable.ColorDrawable(BACKGROUND));
        list.setDividerHeight(dp(1));
        list.setBackground(background(Color.WHITE, 14));
        list.setClipToOutline(true);
        return list;
    }

    private void showAllFiles() {
        ListView list = newFileList();
        allFiles = new FileListAdapter(Integer.MAX_VALUE);
        list.setAdapter(allFiles);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("全部采集文件")
                .setView(list).setPositiveButton("关闭", null).create();
        dialog.setOnDismissListener(dismissed -> allFiles = null);
        dialog.show();
    }

    private void showFileMenu(View anchor, File file) {
        if (!canManage(file)) return;
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(0, 1, 0, "导出");
        menu.getMenu().add(0, 2, 1, "分享");
        menu.getMenu().add(0, 3, 2, "删除");
        menu.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1: exportFile(file.getAbsolutePath()); return true;
                case 2: shareFile(file); return true;
                case 3: confirmDelete(file); return true;
                default: return false;
            }
        });
        menu.show();
    }

    private boolean canManage(File file) {
        if (!file.isFile()) {
            showExportResult("文件已不存在");
            refreshFiles();
            return false;
        }
        if (SensorCaptureService.isWriting(file)) {
            showExportResult("采集结束后可操作此文件");
            return false;
        }
        return true;
    }

    private void shareFile(File file) {
        if (!canManage(file)) return;
        Uri uri = CaptureFileProvider.uriFor(this, file);
        Intent share = new Intent(Intent.ACTION_SEND).setType("text/plain");
        share.putExtra(Intent.EXTRA_STREAM, uri);
        share.setClipData(ClipData.newUri(getContentResolver(), file.getName(), uri));
        share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(share, "分享采集文件"));
    }

    private void confirmDelete(File file) {
        if (!canManage(file)) return;
        new AlertDialog.Builder(this).setTitle("删除采集文件？").setMessage(file.getName())
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (dialog, which) -> {
                    if (!canManage(file)) return;
                    revokeUriPermission(CaptureFileProvider.uriFor(this, file), Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    showExportResult(file.delete() ? "文件已删除" : "删除失败");
                    refreshFiles();
                }).show();
    }

    private void setRunning(boolean running) {
        statusText.setText(running ? "正在采集" : "待采集");
        statusText.setTextColor(running ? GREEN : TEXT);
        detailText.setText(running ? "切到后台后继续采集" : "文件保存在本机");
        styleButton(startButton, running ? SOFT : GREEN, running ? MUTED : Color.WHITE);
        styleButton(stopButton, running ? RED : SOFT, running ? Color.WHITE : MUTED);
        startButton.setEnabled(!running);
        stopButton.setEnabled(running);
    }

    private final class FileListAdapter extends BaseAdapter {
        private int limit;
        FileListAdapter(int limit) { this.limit = limit; }

        void setLimit(int limit) {
            this.limit = limit;
            notifyDataSetChanged();
        }

        @Override public int getCount() { return Math.min(limit, captureFiles.length); }
        @Override public File getItem(int position) { return captureFiles[position]; }
        @Override public long getItemId(int position) { return position; }

        @Override public View getView(int position, View reusable, ViewGroup parent) {
            FileRow row = reusable == null ? new FileRow() : (FileRow) reusable;
            row.bind(getItem(position));
            return row;
        }
    }

    private final class FileRow extends LinearLayout {
        private final TextView type;
        private final TextView time;
        private final Button actions;

        FileRow() {
            super(MainActivity.this);
            setLayoutParams(new android.widget.AbsListView.LayoutParams(-1, dp(ROW_HEIGHT) - dp(1)));
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(dp(14), 0, dp(4), 0);
            LinearLayout text = new LinearLayout(MainActivity.this);
            text.setOrientation(VERTICAL);
            type = label("", 15, TEXT, true);
            time = label("", 13, MUTED, false);
            text.addView(type);
            text.addView(time);
            addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
            actions = button("⋮", Color.WHITE, GREEN);
            actions.setTextSize(24);
            addView(actions, params(dp(48), dp(48)));
        }

        void bind(File file) {
            String typeName = isWifiFile(file) ? "Wi‑Fi 数据" : "传感器数据";
            boolean writing = SensorCaptureService.isWriting(file);
            type.setText(writing ? typeName + " · 采集中" : typeName);
            time.setText(displayTime(file));
            actions.setContentDescription(typeName + " " + displayTime(file) + " 操作");
            actions.setEnabled(!writing);
            actions.setAlpha(writing ? 0.35f : 1f);
            actions.setOnClickListener(view -> showFileMenu(view, file));
        }
    }

    private TextView label(String text, int sizeSp, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private Button button(String text, int backgroundColor, int textColor) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setTextSize(15);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(0);
        button.setStateListAnimator(null);
        button.setPadding(dp(12), 0, dp(12), 0);
        styleButton(button, backgroundColor, textColor);
        return button;
    }

    private void styleButton(Button button, int fill, int color) {
        button.setTextColor(color);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x240F4036), background(fill, 12), null));
    }

    private ImageButton icon(int image, String description) {
        ImageButton button = new ImageButton(this);
        button.setImageResource(image);
        button.setImageTintList(ColorStateList.valueOf(GREEN));
        button.setContentDescription(description);
        button.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
        button.setPadding(dp(12), dp(12), dp(12), dp(12));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x240F4036), background(BACKGROUND, 12), null));
        return button;
    }

    private GradientDrawable background(int color, int radiusDp) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radiusDp));
        return shape;
    }

    private LinearLayout.LayoutParams params(int width, int height) {
        return new LinearLayout.LayoutParams(width, height);
    }

    private LinearLayout.LayoutParams topMargin(LinearLayout.LayoutParams params, int marginDp) {
        params.topMargin = dp(marginDp);
        return params;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
