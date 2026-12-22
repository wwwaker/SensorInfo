package com.sensorinfo;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.GnssStatus;
import android.location.GpsStatus;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public final class SensorCaptureService extends Service implements SensorEventListener {
    static final String ACTION_START = "com.sensorinfo.action.START";
    static final String ACTION_STOP = "com.sensorinfo.action.STOP";
    static final String ACTION_STATUS = "com.sensorinfo.action.STATUS";
    static final String STATUS_PERMISSION = "com.sensorinfo.permission.CAPTURE_STATUS";
    static final String EXTRA_STATUS = "status";
    static final String EXTRA_FILE = "file";
    static final String EXTRA_WIFI_FILE = "wifi_file";
    static final String EXTRA_RUNNING = "running";
    private static final String CHANNEL_ID = "sensor_capture";
    private static final int NOTIFICATION_ID = 1;
    private static final long WIFI_SCAN_INTERVAL_MS = 30_000L;

    private final SensorFrame frame = new SensorFrame();
    private final SensorFrame pendingFrame = new SensorFrame();
    private final EnumSet<CaptureOptions> options = EnumSet.noneOf(CaptureOptions.class);
    private static volatile SensorCaptureService activeCapture;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Object writerLock = new Object();
    private final float[] gravity = new float[3];
    private final float[] magnetic = new float[3];
    private final float[] rotation = new float[9];
    private final float[] orientation = new float[3];
    private SensorManager sensorManager;
    private LocationManager locationManager;
    private WifiManager wifiManager;
    private HandlerThread sensorThread;
    private ScheduledExecutorService wifiExecutor;
    private BufferedWriter sensorWriter;
    private BufferedWriter wifiWriter;
    private File sensorFile;
    private File wifiFile;
    private boolean firstWifiResult = true;
    private boolean hasSensorCallbacks;
    private boolean wifiReceiverRegistered;
    private boolean locationUpdatesRegistered;
    private boolean satelliteCallbackRegistered;
    private boolean foreground;
    private volatile long sensorRows;
    private volatile int receivedTypes;
    private volatile boolean hasAttitude;
    private volatile Float temperature;
    private volatile Location lastLocation;
    private volatile int satellites = -1;
    private volatile String wifiDetails = "等待扫描结果";

    static boolean isRecording() {
        return activeCapture != null;
    }

    static boolean isWriting(File file) {
        SensorCaptureService capture = activeCapture;
        return capture != null && (file.equals(capture.sensorFile) || file.equals(capture.wifiFile));
    }

    static long recordedRows() {
        SensorCaptureService capture = activeCapture;
        return capture == null ? -1 : capture.sensorRows;
    }

    enum Panel { MOTION, ENVIRONMENT, GPS, WIFI }

    static String terminalDetails(Panel panel) {
        SensorCaptureService capture = activeCapture;
        if (capture == null) return "开始采集后显示实时读数。";
        switch (panel) {
            case MOTION:
                return capture.frame.motionSummary(capture.receivedTypes, capture.hasAttitude);
            case ENVIRONMENT:
                return capture.frame.environmentSummary(capture.receivedTypes)
                        + "\n\n环境温度\n" + (capture.temperature == null ? "无读数" : capture.temperature + " °C");
            case GPS:
                return capture.options.contains(CaptureOptions.GPS) ? capture.locationSummary() : "本次采集未启用 GPS。";
            case WIFI:
                return capture.options.contains(CaptureOptions.WIFI) ? capture.wifiDetails : "本次采集未启用 Wi‑Fi。";
            default: throw new AssertionError(panel);
        }
    }

    private String locationSummary() {
        if (!hasFineLocation()) return "未授予精确位置权限";
        if (!canUseGps()) return "系统定位已关闭或 GPS 不可用";
        String satelliteCount = satellites < 0 ? "等待卫星状态" : "可见卫星 " + satellites;
        Location fix = lastLocation;
        if (fix == null) return "等待定位 · " + satelliteCount;
        return String.format(Locale.US,
                "提供方 %s · %s\n纬度 %.7f / 经度 %.7f\n高度 %.2f m · 精度 %.2f m"
                        + "\n方向 %.2f° · 速度 %.2f m/s",
                fix.getProvider(), satelliteCount, fix.getLatitude(), fix.getLongitude(),
                fix.getAltitude(), fix.getAccuracy(), fix.getBearing(), fix.getSpeed());
    }

    private final GnssStatus.Callback gnssCallback = Build.VERSION.SDK_INT >= 24
            ? new GnssStatus.Callback() {
                @Override public void onSatelliteStatusChanged(GnssStatus status) {
                    satellites = status.getSatelliteCount();
                }
            } : null;

    @SuppressWarnings("deprecation")
    private final GpsStatus.Listener gpsListener = event -> {
        if (event != GpsStatus.GPS_EVENT_SATELLITE_STATUS || !hasFineLocation()) return;
        try {
            GpsStatus status = locationManager.getGpsStatus(null);
            if (status == null) return;
            int count = 0;
            for (android.location.GpsSatellite ignored : status.getSatellites()) count++;
            satellites = count;
        } catch (SecurityException ignored) { }
    };

    private final BroadcastReceiver wifiReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (WifiManager.SCAN_RESULTS_AVAILABLE_ACTION.equals(intent.getAction())
                    && intent.getBooleanExtra(WifiManager.EXTRA_RESULTS_UPDATED, true)) {
                writeWifiResults();
            }
        }
    };

    private final LocationListener locationListener = new LocationListener() {
        @Override
        public void onLocationChanged(Location location) {
            synchronized (writerLock) {
                pendingFrame.setLocation(location);
                lastLocation = location;
                if (!hasSensorCallbacks && sensorWriter != null) writeSensorRow(System.currentTimeMillis());
            }
        }

        @Override public void onStatusChanged(String provider, int status, Bundle extras) { }
        @Override public void onProviderEnabled(String provider) { }
        @Override public void onProviderDisabled(String provider) { }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        sensorManager = (SensorManager) getSystemService(SENSOR_SERVICE);
        locationManager = (LocationManager) getSystemService(LOCATION_SERVICE);
        wifiManager = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopCapture();
            return START_NOT_STICKY;
        }
        if (foreground) return START_NOT_STICKY;
        SharedPreferences preferences = CaptureOptions.preferences(this);
        for (CaptureOptions option : CaptureOptions.values()) {
            if (option.enabled(preferences)) options.add(option);
        }
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                int type = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE;
                if (options.contains(CaptureOptions.GPS) && canUseGps()) {
                    type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION;
                }
                startForeground(NOTIFICATION_ID, createNotification(), type);
            } else {
                startForeground(NOTIFICATION_ID, createNotification());
            }
            foreground = true;
            startCapture();
        } catch (Exception exception) {
            broadcastStatus("采集启动失败：" + exception.getMessage(), null);
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void startCapture() throws Exception {
        if (sensorThread != null) return;
        File directory = captureDirectory(this);
        if (!directory.exists() && !directory.mkdirs()) {
            throw new IllegalStateException("无法创建数据目录");
        }
        Date now = new Date();
        String session = new SimpleDateFormat("yyyyMMddHHmmss", Locale.US).format(now);
        if (new File(directory, session + "_SensorInfo.txt").exists()
                || new File(directory, session + "_APInfo.txt").exists()) {
            session = new SimpleDateFormat("yyyyMMddHHmmss_SSS", Locale.US).format(now);
        }
        sensorFile = new File(directory, session + "_SensorInfo.txt");
        wifiFile = new File(directory, session + "_APInfo.txt");
        sensorWriter = openWriter(sensorFile);
        wifiWriter = openWriter(wifiFile);

        sensorThread = new HandlerThread("sensor-capture");
        sensorThread.start();
        activeCapture = this;
        registerSensors(new Handler(sensorThread.getLooper()));
        if (options.contains(CaptureOptions.GPS)) registerLocation();
        if (options.contains(CaptureOptions.WIFI)) {
            registerWifiReceiver();
            startWifiScanLoop();
        }
        broadcastStatus("正在采集 · 传感器事件", sensorFile.getAbsolutePath());
    }

    static File captureDirectory(Context context) {
        return new File(context.getFilesDir(), "_SensorInfo");
    }

    private BufferedWriter openWriter(File file) throws Exception {
        return new BufferedWriter(new OutputStreamWriter(
                new FileOutputStream(file, true), StandardCharsets.UTF_8));
    }

    private void registerSensors(Handler handler) {
        registerSensor(CaptureOptions.ACCELEROMETER, Sensor.TYPE_ACCELEROMETER, handler);
        registerSensor(CaptureOptions.GYROSCOPE, Sensor.TYPE_GYROSCOPE, handler);
        registerSensor(CaptureOptions.MAGNETIC, Sensor.TYPE_MAGNETIC_FIELD, handler);
        registerSensor(CaptureOptions.PRESSURE, Sensor.TYPE_PRESSURE, handler);
        registerSensor(CaptureOptions.GRAVITY, Sensor.TYPE_GRAVITY, handler);
        registerSensor(CaptureOptions.LIGHT, Sensor.TYPE_LIGHT, handler);
        registerSensor(CaptureOptions.TEMPERATURE, Sensor.TYPE_AMBIENT_TEMPERATURE, handler);
    }

    private void registerSensor(CaptureOptions option, int type, Handler handler) {
        if (!options.contains(option)) return;
        Sensor sensor = sensorManager.getDefaultSensor(type);
        if (sensor != null && sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME, handler)) {
            hasSensorCallbacks = true;
        }
    }

    @SuppressWarnings("deprecation")
    private void registerLocation() {
        if (!canUseGps()) return;
        try {
            Location last = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            if (last != null) locationListener.onLocationChanged(last);
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 0L, 0.0f, locationListener);
            locationUpdatesRegistered = true;
            satelliteCallbackRegistered = Build.VERSION.SDK_INT >= 24
                    ? locationManager.registerGnssStatusCallback(gnssCallback, mainHandler)
                    : locationManager.addGpsStatusListener(gpsListener);
        } catch (IllegalArgumentException | SecurityException ignored) { }
    }

    private void registerWifiReceiver() {
        IntentFilter filter = new IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(wifiReceiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(wifiReceiver, filter);
        }
        wifiReceiverRegistered = true;
    }

    private void startWifiScanLoop() {
        wifiExecutor = Executors.newSingleThreadScheduledExecutor();
        wifiExecutor.scheduleWithFixedDelay(() -> {
            if (wifiManager == null || !wifiManager.isWifiEnabled()) {
                wifiDetails = "Wi‑Fi 未开启或不可用";
                return;
            }
            if (!hasFineLocation()) {
                wifiDetails = "未授予精确位置权限";
                return;
            }
            try {
                if (!wifiManager.startScan()) wifiDetails = "系统未接受扫描请求，等待下一次扫描";
            } catch (SecurityException ignored) {
                wifiDetails = "系统拒绝扫描，请检查位置权限及定位开关";
            }
        }, 0L, WIFI_SCAN_INTERVAL_MS, TimeUnit.MILLISECONDS);
    }

    private void writeWifiResults() {
        if (wifiWriter == null || wifiManager == null || !hasFineLocation()) return;
        try {
            List<ScanResult> results = wifiManager.getScanResults();
            StringBuilder details = new StringBuilder("发现 ").append(results.size()).append(" 个接入点");
            for (ScanResult result : results) {
                String ssid = result.SSID == null ? "" : result.SSID.replace(" ", "");
                if (ssid.isEmpty()) ssid = "wifiname";
                int channel = channelForFrequency(result.frequency);
                details.append('\n').append(ssid).append(" · ").append(result.BSSID)
                        .append(" · ").append(result.level).append(" dBm · ").append(result.frequency).append(" MHz");
                if (channel >= 0) details.append(" · 信道 ").append(channel);
                if (firstWifiResult) {
                    firstWifiResult = false;
                    continue;
                }
                wifiWriter.write(System.currentTimeMillis() + "\t\t" + ssid
                        + "\t" + result.BSSID + "\t" + result.level + "\t" + channel + "\r\n");
            }
            wifiWriter.flush();
            wifiDetails = details.toString();
        } catch (SecurityException | IllegalStateException ignored) {
            wifiDetails = "Wi‑Fi 扫描不可用";
            broadcastStatus("Wi‑Fi 扫描不可用", sensorFile == null ? null : sensorFile.getAbsolutePath());
        } catch (Exception exception) {
            wifiDetails = "Wi‑Fi 写入失败";
            broadcastStatus("Wi‑Fi 写入失败", sensorFile == null ? null : sensorFile.getAbsolutePath());
        }
    }

    private boolean hasFineLocation() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean canUseGps() {
        return hasFineLocation() && locationManager != null
                && locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER);
    }

    private static int channelForFrequency(int frequencyMhz) {
        if (frequencyMhz == 2484) return 14;
        if (frequencyMhz >= 2412 && frequencyMhz <= 2472 && (frequencyMhz - 2407) % 5 == 0) {
            return (frequencyMhz - 2407) / 5;
        }
        if (frequencyMhz >= 5745 && frequencyMhz <= 5825 && (frequencyMhz - 5745) % 20 == 0) {
            return (frequencyMhz - 5000) / 5;
        }
        return -1;
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        long timestamp = System.currentTimeMillis();
        synchronized (writerLock) {
            if (sensorWriter == null) return;
            updateFrames(event);
            // CSensorInfo 1.1 writes the pending values on each sensor callback and resets them.
            if (options.contains(CaptureOptions.ATTITUDE)) {
                SensorManager.getRotationMatrix(pendingFrame.rotation, null, pendingFrame.gravity, pendingFrame.magnetic);
                SensorManager.getOrientation(pendingFrame.rotation, pendingFrame.orientation);
                toDegrees(pendingFrame.orientation);
            }
            writeSensorRow(timestamp);
        }
    }

    private void writeSensorRow(long timestamp) {
        try {
            sensorWriter.write(pendingFrame.toTsv(timestamp));
            sensorWriter.write("\r\n");
            sensorWriter.flush();
            sensorRows++;
            pendingFrame.clear();
        } catch (IOException exception) {
            closeWriter(sensorWriter);
            sensorWriter = null;
            mainHandler.post(() -> {
                if (activeCapture == this) finishCapture("传感器数据写入失败");
            });
        }
    }

    private void updateFrames(SensorEvent event) {
        switch (event.sensor.getType()) {
            case Sensor.TYPE_ACCELEROMETER:
                frame.setVector(frame.acceleration, event.values);
                pendingFrame.setVector(pendingFrame.acceleration, event.values);
                break;
            case Sensor.TYPE_GYROSCOPE:
                frame.setVector(frame.gyroscope, event.values);
                pendingFrame.setVector(pendingFrame.gyroscope, event.values);
                break;
            case Sensor.TYPE_MAGNETIC_FIELD:
                System.arraycopy(event.values, 0, magnetic, 0, 3);
                frame.setVector(frame.magnetic, event.values);
                pendingFrame.setVector(pendingFrame.magnetic, event.values);
                break;
            case Sensor.TYPE_GRAVITY:
                System.arraycopy(event.values, 0, gravity, 0, 3);
                frame.setVector(frame.gravity, event.values);
                pendingFrame.setVector(pendingFrame.gravity, event.values);
                break;
            case Sensor.TYPE_PRESSURE:
                frame.setPressure(event.values[0]);
                pendingFrame.setPressure(event.values[0]);
                break;
            case Sensor.TYPE_LIGHT:
                frame.setLight(event.values[0]);
                pendingFrame.setLight(event.values[0]);
                break;
            case Sensor.TYPE_AMBIENT_TEMPERATURE:
                temperature = event.values[0];
                break;
            default:
                break;
        }
        if (options.contains(CaptureOptions.ATTITUDE)
                && SensorManager.getRotationMatrix(rotation, null, gravity, magnetic)) {
            SensorManager.getOrientation(rotation, orientation);
            toDegrees(orientation);
            frame.setVector(frame.orientation, orientation);
            frame.setVector(frame.rotation, rotation);
            hasAttitude = true;
        }
        receivedTypes |= 1 << event.sensor.getType();
    }

    private static void toDegrees(float[] angles) {
        for (int index = 0; index < angles.length; index++) {
            angles[index] = (float) Math.toDegrees(angles[index]);
        }
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) { }

    private void stopCapture() {
        finishCapture("采集已停止");
    }

    private void finishCapture(String status) {
        releaseCapture();
        broadcastStatus(status, sensorFile == null ? null : sensorFile.getAbsolutePath());
        stopSelf();
    }

    @SuppressWarnings("deprecation")
    private void releaseCapture() {
        if (activeCapture == this) activeCapture = null;
        if (wifiExecutor != null) {
            wifiExecutor.shutdownNow();
            wifiExecutor = null;
        }
        if (sensorManager != null) sensorManager.unregisterListener(this);
        if (sensorThread != null) {
            sensorThread.quit();
            sensorThread = null;
        }
        if (satelliteCallbackRegistered) {
            if (Build.VERSION.SDK_INT >= 24) locationManager.unregisterGnssStatusCallback(gnssCallback);
            else locationManager.removeGpsStatusListener(gpsListener);
            satelliteCallbackRegistered = false;
        }
        if (locationUpdatesRegistered && locationManager != null) {
            locationManager.removeUpdates(locationListener);
            locationUpdatesRegistered = false;
        }
        if (wifiReceiverRegistered) {
            unregisterReceiver(wifiReceiver);
            wifiReceiverRegistered = false;
        }
        synchronized (writerLock) {
            closeWriter(sensorWriter);
            sensorWriter = null;
        }
        closeWriter(wifiWriter);
        wifiWriter = null;
        if (foreground) {
            stopForeground(true);
            foreground = false;
        }
    }

    private static void closeWriter(BufferedWriter writer) {
        if (writer == null) return;
        try { writer.close(); } catch (Exception ignored) { }
    }

    private void broadcastStatus(String status, String file) {
        Intent update = new Intent(ACTION_STATUS).setPackage(getPackageName());
        update.putExtra(EXTRA_STATUS, status);
        update.putExtra(EXTRA_RUNNING, isRecording());
        update.putExtra(EXTRA_FILE, file);
        update.putExtra(EXTRA_WIFI_FILE, wifiFile == null ? null : wifiFile.getAbsolutePath());
        sendBroadcast(update, STATUS_PERMISSION);
    }

    private Notification createNotification() {
        Intent stopIntent = new Intent(this, SensorCaptureService.class).setAction(ACTION_STOP);
        PendingIntent stopPendingIntent = PendingIntent.getService(this, 1, stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent openPendingIntent = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID) : new Notification.Builder(this);
        return builder.setSmallIcon(android.R.drawable.ic_menu_compass)
                .setContentTitle("SensorInfo 正在采集")
                .setContentText("传感器与定位数据正在保存到本机")
                .setContentIntent(openPendingIntent)
                .setOngoing(true)
                .addAction(android.R.drawable.ic_media_pause, "停止", stopPendingIntent)
                .build();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                    "传感器采集", NotificationManager.IMPORTANCE_LOW);
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }
    }

    @Override
    public void onDestroy() {
        releaseCapture();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
