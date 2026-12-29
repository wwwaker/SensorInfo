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
import android.content.res.Configuration;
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
import android.widget.HorizontalScrollView;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public final class MainActivity extends Activity {
    private static final Uri GITHUB_REPOSITORY = Uri.parse("https://github.com/wwwaker/SensorInfo");
    private static final int PREVIEW_LIMIT = 16_384;
    private static final int REQUEST_PERMISSIONS = 10;
    private static final int REQUEST_EXPORT = 11;
    private static final int REQUEST_RECORD_VIDEO = 12;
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
    private boolean receiverRegistered;
    private boolean landscape;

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
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(AppLanguage.context(base));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            pendingExport = savedInstanceState.getString("pending_export");
        }
        buildScreen();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("pending_export", pendingExport);
    }

    private void buildScreen() {
        landscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        int topPadding = landscape ? 6 : 14;
        int bottomPadding = landscape ? 8 : 12;
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(BACKGROUND);
        page.setPadding(dp(20), dp(topPadding), dp(20), dp(bottomPadding));
        if (Build.VERSION.SDK_INT >= 35) {
            page.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(bars.left + dp(20), bars.top + dp(topPadding), bars.right + dp(20), bars.bottom + dp(bottomPadding));
                return WindowInsets.CONSUMED;
            });
        }

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(label("SensorInfo", landscape ? 25 : 29, TEXT, true), new LinearLayout.LayoutParams(0, -2, 1f));
        ImageButton video = icon(R.drawable.ic_video, getString(R.string.video));
        ImageButton settings = icon(R.drawable.ic_settings, getString(R.string.app_settings));
        ImageButton info = icon(R.drawable.ic_info, getString(R.string.about));
        header.addView(video, params(dp(48), dp(48)));
        LinearLayout.LayoutParams settingsParams = params(dp(48), dp(48));
        settingsParams.leftMargin = dp(4);
        header.addView(settings, settingsParams);
        LinearLayout.LayoutParams infoParams = params(dp(48), dp(48));
        infoParams.leftMargin = dp(4);
        header.addView(info, infoParams);
        video.setOnClickListener(view -> recordVideo());
        settings.setOnClickListener(this::showSettings);
        info.setOnClickListener(view -> showAbout());
        page.addView(header);

        LinearLayout captureColumn = page;
        LinearLayout filesColumn = page;
        if (landscape) {
            LinearLayout columns = new LinearLayout(this);
            page.addView(columns, topMargin(new LinearLayout.LayoutParams(-1, 0, 1), 8));

            captureColumn = new LinearLayout(this);
            captureColumn.setOrientation(LinearLayout.VERTICAL);
            columns.addView(captureColumn, new LinearLayout.LayoutParams(0, -1, 0.78f));

            filesColumn = new LinearLayout(this);
            filesColumn.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams filesParams = new LinearLayout.LayoutParams(0, -1, 1.22f);
            filesParams.leftMargin = dp(16);
            columns.addView(filesColumn, filesParams);
        }

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        card.setBackground(background(Color.WHITE, 18));
        captureColumn.addView(card, topMargin(params(-1, -2), landscape ? 0 : 10));
        statusText = label(getString(R.string.idle), 17, TEXT, true);
        card.addView(statusText);
        detailText = label(getString(R.string.stored_locally), 13, MUTED, false);
        card.addView(detailText, topMargin(params(-1, -2), 2));

        LinearLayout controls = new LinearLayout(this);
        startButton = button(getString(R.string.start), GREEN, Color.WHITE);
        stopButton = button(getString(R.string.stop), SOFT, MUTED);
        controls.addView(startButton, new LinearLayout.LayoutParams(0, dp(48), 1f));
        LinearLayout.LayoutParams stopParams = new LinearLayout.LayoutParams(0, dp(48), 1f);
        stopParams.leftMargin = dp(8);
        controls.addView(stopButton, stopParams);
        card.addView(controls, topMargin(params(-1, -2), 8));
        startButton.setOnClickListener(view -> requestPermissionsAndStart());
        stopButton.setOnClickListener(view -> sendServiceAction(SensorCaptureService.ACTION_STOP));

        Button terminal = button(getString(R.string.terminal_link), SOFT, TEXT);
        terminal.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        captureColumn.addView(terminal, topMargin(params(-1, dp(48)), 8));
        terminal.setOnClickListener(view -> startActivity(new Intent(this, CaptureTerminalActivity.class)));

        LinearLayout heading = new LinearLayout(this);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.addView(label(getString(R.string.recent_files), 16, TEXT, true), new LinearLayout.LayoutParams(0, -2, 1f));
        allFilesButton = button(getString(R.string.all_link), BACKGROUND, GREEN);
        heading.addView(allFilesButton, params(-2, dp(48)));
        allFilesButton.setOnClickListener(view -> showAllFiles());
        filesColumn.addView(heading, topMargin(params(-1, -2), landscape ? 0 : 12));

        FrameLayout area = new FrameLayout(this);
        filesColumn.addView(area, topMargin(new LinearLayout.LayoutParams(-1, 0, 1), 6));
        ListView list = newFileList();
        recentFiles = new FileListAdapter(0);
        list.setAdapter(recentFiles);
        area.addView(list, new FrameLayout.LayoutParams(-1, -2));
        area.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            int limit = Math.min(4, (bottom - top) / fileRowHeight());
            if (limit != recentFiles.limit) list.post(() -> recentFiles.setLimit(limit));
        });
        emptyFiles = label(getString(R.string.no_files), 14, MUTED, false);
        emptyFiles.setPadding(dp(14), dp(18), dp(14), dp(18));
        emptyFiles.setBackground(background(Color.WHITE, 14));
        area.addView(emptyFiles, new FrameLayout.LayoutParams(-1, -2));
        setRunning(false);
        setContentView(page);
    }

    private void showSettings(View anchor) {
        PopupMenu settings = new PopupMenu(this, anchor);
        settings.getMenu().add(R.string.settings).setOnMenuItemClickListener(item -> {
            showCaptureSettings();
            return true;
        });
        settings.getMenu().add(R.string.capture_rate).setOnMenuItemClickListener(item -> {
            showCaptureRate();
            return true;
        });
        settings.getMenu().add(R.string.language).setOnMenuItemClickListener(item -> {
            showLanguage();
            return true;
        });
        settings.show();
    }

    private void showCaptureRate() {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        TextView description = label(getString(R.string.capture_rate_help), 14, MUTED, false);
        description.setPadding(dp(24), dp(8), dp(24), dp(4));
        content.addView(description);
        android.widget.RadioGroup choices = new android.widget.RadioGroup(this);
        choices.setPadding(dp(20), 0, dp(20), 0);
        CaptureRate selected = CaptureRate.selected(this);
        for (CaptureRate rate : CaptureRate.values()) {
            android.widget.RadioButton choice = new android.widget.RadioButton(this);
            choice.setId(View.generateViewId());
            choice.setTag(rate);
            choice.setText(rate.label(this));
            choice.setMinHeight(dp(44));
            choices.addView(choice);
            if (rate == selected) choices.check(choice.getId());
        }
        content.addView(choices);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        new AlertDialog.Builder(this).setTitle(R.string.capture_rate_title).setView(scroll)
                .setPositiveButton(R.string.save, (dialog, which) -> {
                    View choice = choices.findViewById(choices.getCheckedRadioButtonId());
                    ((CaptureRate) choice.getTag()).save(this);
                }).setNegativeButton(R.string.cancel, null).show();
    }

    private void showLanguage() {
        CharSequence[] names = {getString(R.string.chinese), getString(R.string.english)};
        new AlertDialog.Builder(this).setTitle(R.string.language)
                .setSingleChoiceItems(names, AppLanguage.isEnglish(this) ? 1 : 0, (dialog, index) -> {
                    dialog.dismiss();
                    boolean english = index == 1;
                    if (english != AppLanguage.isEnglish(this)) {
                        AppLanguage.setEnglish(this, english);
                        SensorCaptureService.refreshNotificationLanguage();
                        recreate();
                    }
                }).setNegativeButton(R.string.cancel, null).show();
    }

    private void showAbout() {
        new AlertDialog.Builder(this).setTitle(R.string.about)
                .setMessage(getString(R.string.about_message,
                        getString(R.string.version_label),
                        getString(R.string.capture_info_body)))
                .setNeutralButton("GitHub", (dialog, which) -> {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, GITHUB_REPOSITORY));
                    } catch (ActivityNotFoundException exception) {
                        new AlertDialog.Builder(this).setTitle("GitHub")
                                .setMessage(GITHUB_REPOSITORY.toString())
                                .setPositiveButton(R.string.close, null).show();
                    }
                })
                .setPositiveButton(getString(R.string.close), null).show();
    }

    private void showCaptureSettings() {
        SharedPreferences preferences = CaptureOptions.preferences(this);
        CaptureOptions[] options = CaptureOptions.values();
        String[] labels = new String[options.length];
        boolean[] checked = new boolean[options.length];
        for (int index = 0; index < options.length; index++) {
            labels[index] = getString(options[index].label);
            checked[index] = options[index].enabled(preferences);
        }
        new AlertDialog.Builder(this).setTitle(getString(R.string.settings_title))
                .setMultiChoiceItems(labels, checked, (dialog, index, enabled) -> checked[index] = enabled)
                .setPositiveButton(getString(R.string.save), (dialog, which) -> {
                    SharedPreferences.Editor editor = preferences.edit();
                    for (int index = 0; index < options.length; index++) {
                        editor.putBoolean(options[index].name(), checked[index]);
                    }
                    editor.apply();
                })
                .setNeutralButton(R.string.reset_all, (dialog, which) -> {
                    SharedPreferences.Editor editor = preferences.edit();
                    for (CaptureOptions option : options) editor.remove(option.name());
                    editor.apply();
                })
                .setNegativeButton(getString(R.string.cancel), null).show();
    }

    private void requestPermissionsAndStart() {
        SharedPreferences options = CaptureOptions.preferences(this);
        boolean hasCaptureSource = false;
        for (CaptureOptions option : CaptureOptions.values()) {
            if (option.enabled(options)) hasCaptureSource = true;
        }
        if (!hasCaptureSource) {
            showExportResult(getString(R.string.select_source));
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
            Toast.makeText(this, getString(R.string.precise_unavailable), Toast.LENGTH_SHORT).show();
        }
        startCapture();
    }

    private void startCapture() {
        Intent start = new Intent(this, SensorCaptureService.class).setAction(SensorCaptureService.ACTION_START);
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(start);
            else startService(start);
            statusText.setText(getString(R.string.starting));
            startButton.setEnabled(false);
        } catch (IllegalStateException | SecurityException exception) {
            statusText.setText(getString(R.string.start_error));
            detailText.setText(getString(R.string.check_location));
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
        createDocument(CaptureFileProvider.mimeType(file), file.getName(), REQUEST_EXPORT);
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
            showExportResult(getString(R.string.no_camera));
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        Uri result = resultCode == RESULT_OK && data != null ? data.getData() : null;
        if (requestCode == REQUEST_RECORD_VIDEO) {
            if (result != null) {
                new Thread(() -> saveVideoToPrivateDirectory(result), "video-save").start();
            } else if (resultCode == RESULT_OK) {
                showExportResult(getString(R.string.no_video_result));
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

    private void saveVideoToPrivateDirectory(Uri source) {
        File destination = null;
        try (InputStream input = getContentResolver().openInputStream(source)) {
            if (input == null) throw new IllegalStateException(getString(R.string.open_source_error));
            destination = createVideoFile(videoExtension(source));
            try (OutputStream output = new FileOutputStream(destination)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
            }
            runOnUiThread(this::refreshFiles);
            showExportResult(getString(R.string.video_saved));
        } catch (Exception exception) {
            if (destination != null) destination.delete();
            showExportResult(getString(R.string.export_error, exception.getMessage()));
        }
    }

    private String videoExtension(Uri source) {
        String mime = getContentResolver().getType(source);
        String extension = mime == null ? null
                : android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime);
        if (extension == null) return "mp4";
        extension = extension.toLowerCase(java.util.Locale.ROOT);
        return CaptureFileProvider.isVideoExtension(extension) ? extension : "mp4";
    }

    private File createVideoFile(String extension) throws IOException {
        File directory = SensorCaptureService.captureDirectory(this);
        if (!directory.exists() && !directory.mkdirs()) {
            throw new IOException(getString(R.string.create_folder_error));
        }
        String timestamp = new java.text.SimpleDateFormat(
                "yyyyMMddHHmmss_SSS", java.util.Locale.US).format(new java.util.Date());
        for (int suffix = 0; suffix < 1000; suffix++) {
            String duplicate = suffix == 0 ? "" : "_" + suffix;
            File file = new File(directory, timestamp + "_Video" + duplicate + "." + extension);
            if (file.createNewFile()) return file;
        }
        throw new IOException(getString(R.string.create_file_error));
    }

    private void copyExport(Uri source, Uri destination) {
        try (InputStream input = getContentResolver().openInputStream(source);
             OutputStream output = getContentResolver().openOutputStream(destination, "w")) {
            if (input == null) throw new IllegalStateException(getString(R.string.open_source_error));
            if (output == null) throw new IllegalStateException(getString(R.string.open_destination_error));
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
            showExportResult(getString(R.string.exported));
        } catch (Exception exception) {
            showExportResult(getString(R.string.export_error, exception.getMessage()));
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

    private static boolean isVideoFile(File file) {
        return file.getName().contains("_Video");
    }

    private static String sessionName(File file) {
        String name = file.getName();
        if (isVideoFile(file)) return name.substring(0, name.indexOf("_Video"));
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
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(getString(R.string.all_files))
                .setView(list).setPositiveButton(getString(R.string.close), null).create();
        dialog.setOnDismissListener(dismissed -> allFiles = null);
        dialog.show();
    }

    private void showFileMenu(View anchor, File file) {
        if (!canManage(file)) return;
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(0, 4, 0, R.string.preview);
        menu.getMenu().add(0, 1, 1, R.string.export);
        menu.getMenu().add(0, 2, 2, R.string.share);
        menu.getMenu().add(0, 3, 3, R.string.delete);
        menu.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 4: previewFile(file); return true;
                case 1: exportFile(file.getAbsolutePath()); return true;
                case 2: shareFile(file); return true;
                case 3: confirmDelete(file); return true;
                default: return false;
            }
        });
        menu.show();
    }

    private void previewFile(File file) {
        if (!canManage(file)) return;
        if (isVideoFile(file)) {
            Intent preview = new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(CaptureFileProvider.uriFor(this, file), CaptureFileProvider.mimeType(file))
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try {
                startActivity(Intent.createChooser(preview, file.getName()));
            } catch (ActivityNotFoundException exception) {
                showExportResult(getString(R.string.no_video_player));
            }
            return;
        }
        TextView message = label(getString(R.string.preview_loading), 13, MUTED, false);
        TextView text = label("", 13, TEXT, false);
        text.setTypeface(Typeface.MONOSPACE);
        text.setTextIsSelectable(true);
        text.setHorizontallyScrolling(true);
        HorizontalScrollView columns = new HorizontalScrollView(this);
        columns.addView(text);
        ScrollView lines = new ScrollView(this);
        lines.addView(columns);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(20), dp(8), dp(20), dp(4));
        panel.addView(message);
        panel.addView(lines, params(-1, -2));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(file.getName()).setView(panel)
                .setPositiveButton(R.string.close, null).show();

        new Thread(() -> {
            try (InputStreamReader reader = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) {
                char[] buffer = new char[PREVIEW_LIMIT];
                int count = 0;
                while (count < buffer.length) {
                    int read = reader.read(buffer, count, buffer.length - count);
                    if (read < 0) break;
                    count += read;
                }
                boolean truncated = count == buffer.length && reader.read() != -1;
                String preview = new String(buffer, 0, count);
                runOnUiThread(() -> {
                    if (!dialog.isShowing() || isDestroyed()) return;
                    if (preview.isEmpty()) message.setText(R.string.preview_empty);
                    else if (truncated) message.setText(R.string.preview_truncated);
                    else message.setVisibility(View.GONE);
                    text.setText(preview);
                });
            } catch (IOException exception) {
                runOnUiThread(() -> {
                    if (dialog.isShowing() && !isDestroyed()) message.setText(R.string.preview_error);
                });
            }
        }, "capture-preview").start();
    }

    private boolean canManage(File file) {
        if (!file.isFile()) {
            showExportResult(getString(R.string.missing_file));
            refreshFiles();
            return false;
        }
        if (SensorCaptureService.isWriting(file)) {
            showExportResult(getString(R.string.file_in_progress));
            return false;
        }
        return true;
    }

    private void shareFile(File file) {
        if (!canManage(file)) return;
        Uri uri = CaptureFileProvider.uriFor(this, file);
        Intent share = new Intent(Intent.ACTION_SEND).setType(CaptureFileProvider.mimeType(file));
        share.putExtra(Intent.EXTRA_STREAM, uri);
        share.setClipData(ClipData.newUri(getContentResolver(), file.getName(), uri));
        share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(share, getString(R.string.share_file)));
    }

    private void confirmDelete(File file) {
        if (!canManage(file)) return;
        new AlertDialog.Builder(this).setTitle(getString(R.string.delete_file)).setMessage(file.getName())
                .setNegativeButton(getString(R.string.cancel), null)
                .setPositiveButton(getString(R.string.delete), (dialog, which) -> {
                    if (!canManage(file)) return;
                    revokeUriPermission(CaptureFileProvider.uriFor(this, file), Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    showExportResult(file.delete() ? getString(R.string.deleted) : getString(R.string.delete_error));
                    refreshFiles();
                }).show();
    }

    private void setRunning(boolean running) {
        statusText.setText(running ? getString(R.string.recording) : getString(R.string.idle));
        statusText.setTextColor(running ? GREEN : TEXT);
        String unavailable = running ? SensorCaptureService.unavailableSources(this) : null;
        detailText.setText(unavailable != null ? unavailable
                : getString(running ? R.string.background_recording : R.string.stored_locally));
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
            setLayoutParams(new android.widget.AbsListView.LayoutParams(-1, fileRowHeight() - dp(1)));
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(dp(14), 0, dp(4), 0);
            LinearLayout text = new LinearLayout(MainActivity.this);
            text.setOrientation(landscape ? HORIZONTAL : VERTICAL);
            text.setGravity(Gravity.CENTER_VERTICAL);
            type = label("", 15, TEXT, true);
            time = label("", 13, MUTED, false);
            if (landscape) {
                text.addView(type, new LinearLayout.LayoutParams(0, -2, 1));
                LinearLayout.LayoutParams timeParams = params(-2, -2);
                timeParams.leftMargin = dp(8);
                text.addView(time, timeParams);
            } else {
                text.addView(type);
                text.addView(time);
            }
            addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
            actions = button("⋮", Color.WHITE, GREEN);
            actions.setTextSize(24);
            addView(actions, params(dp(48), dp(48)));
        }

        void bind(File file) {
            String typeName = isVideoFile(file) ? getString(R.string.video_data)
                    : isWifiFile(file) ? getString(R.string.wifi_data) : getString(R.string.sensor_data);
            boolean writing = SensorCaptureService.isWriting(file);
            type.setText(writing ? getString(R.string.file_writing, typeName) : typeName);
            time.setText(displayTime(file));
            actions.setContentDescription(getString(R.string.file_actions, typeName, displayTime(file)));
            actions.setEnabled(!writing);
            actions.setAlpha(writing ? 0.35f : 1f);
            actions.setOnClickListener(view -> showFileMenu(view, file));
        }
    }

    private int fileRowHeight() {
        return dp(landscape ? 50 : ROW_HEIGHT);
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
