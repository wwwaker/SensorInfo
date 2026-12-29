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
import android.content.res.Configuration;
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
import android.os.PowerManager;
import android.os.SystemClock;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Arrays;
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
    private static final long LOCATION_INTERVAL_MS = 1_000L;
    private static final long LOCATION_STALE_MS = 10_000L;

    private final SensorFrame frame = new SensorFrame();
    private final SensorFrame pendingFrame = new SensorFrame();
    private final SensorFrame locationFrame = new SensorFrame();
    private final EnumSet<CaptureOptions> options = EnumSet.noneOf(CaptureOptions.class);
    private final EnumSet<CaptureOptions> unavailableOptions = EnumSet.noneOf(CaptureOptions.class);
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
    private PowerManager.WakeLock captureWakeLock;
    private ScheduledExecutorService wifiExecutor;
    private BufferedWriter sensorWriter;
    private BufferedWriter wifiWriter;
    private File sensorFile;
    private File wifiFile;
    private boolean firstWifiResult = true;
    private boolean attitudeRegistered;
    private CaptureRate captureRate = CaptureRate.CALLBACK;
    private boolean pendingReadings;
    private boolean wifiReceiverRegistered;
    private volatile boolean locationUpdatesRegistered;
    private boolean satelliteCallbackRegistered;
    private boolean foreground;
    private volatile long sensorRows;
    private volatile int receivedTypes;
    private volatile boolean hasAttitude;
    private volatile Float temperature;
    private volatile Location lastLocation;
    private long latestFixNanos;
    private volatile int satellites = -1;
    private volatile WifiSummary wifiSummary = new WifiSummary(R.string.waiting_wifi);

    private static final class WifiSummary {
        final int message;
        final int count;
        final String details;
        final String strongest;

        WifiSummary(int message) {
            this(message, 0, "", "");
        }

        WifiSummary(int message, int count, String details, String strongest) {
            this.message = message;
            this.count = count;
            this.details = details;
            this.strongest = strongest;
        }

        String describe(Context context) {
            return message == R.string.access_points ? context.getString(message, count) + details
                    : context.getString(message);
        }
    }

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

    static CaptureRate currentRate(Context context) {
        SensorCaptureService capture = activeCapture;
        return capture == null ? CaptureRate.selected(context) : capture.captureRate;
    }

    static String unavailableSources(Context context) {
        SensorCaptureService capture = activeCapture;
        if (capture == null || capture.unavailableOptions.isEmpty()) return null;
        return context.getString(R.string.unavailable_sources, capture.unavailableSourceNames(context));
    }

    private String unavailableSourceNames(Context context) {
        StringBuilder names = new StringBuilder();
        for (CaptureOptions option : unavailableOptions) {
            if (names.length() > 0) names.append(", ");
            names.append(context.getString(option.label));
        }
        return names.toString();
    }

    static String wifiOverview(Context context) {
        SensorCaptureService capture = activeCapture;
        if (capture == null) return context.getString(R.string.no_reading);
        if (!capture.options.contains(CaptureOptions.WIFI)) return context.getString(R.string.wifi_disabled);
        WifiSummary wifi = capture.wifiSummary;
        if (wifi.message != R.string.access_points) return context.getString(wifi.message);
        String count = context.getString(R.string.access_points, wifi.count);
        return wifi.count == 0 ? count : count + "\n" + context.getString(R.string.wifi_best, wifi.strongest);
    }

    enum Panel { MOTION, ENVIRONMENT, GPS, WIFI }

    static String terminalDetails(Context context, Panel panel) {
        SensorCaptureService capture = activeCapture;
        if (capture == null) return context.getString(R.string.start_for_readings);
        switch (panel) {
            case MOTION:
                return capture.frame.motionSummary(context, capture.receivedTypes, capture.hasAttitude);
            case ENVIRONMENT:
                return capture.frame.environmentSummary(context, capture.receivedTypes)
                        + "\n\n" + context.getString(R.string.temperature) + "\n" + (capture.temperature == null ? context.getString(R.string.no_reading) : capture.temperature + " °C");
            case GPS:
                return capture.options.contains(CaptureOptions.GPS) ? capture.locationSummary(context) : context.getString(R.string.gps_disabled);
            case WIFI:
                return capture.options.contains(CaptureOptions.WIFI) ? capture.wifiSummary.describe(context) : context.getString(R.string.wifi_disabled);
            default: throw new AssertionError(panel);
        }
    }

    private String locationSummary(Context context) {
        if (!hasFineLocation()) return context.getString(R.string.precise_missing);
        if (!locationUpdatesRegistered || !canUseGps()) return context.getString(R.string.gps_unavailable);
        String satelliteCount = satellites < 0 ? context.getString(R.string.waiting_satellites) : context.getString(R.string.satellite_count, satellites);
        Location fix = lastLocation;
        if (fix == null) return context.getString(R.string.waiting_fix, satelliteCount);
        long ageMs = TimeUnit.NANOSECONDS.toMillis(SystemClock.elapsedRealtimeNanos() - fix.getElapsedRealtimeNanos());
        if (ageMs >= LOCATION_STALE_MS) return context.getString(R.string.gps_stale, ageMs / 1_000L, satelliteCount);
        int summary = context.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE
                ? R.string.gps_landscape_summary : R.string.gps_summary;
        return context.getString(summary,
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
                long fixNanos = location.getElapsedRealtimeNanos();
                if (activeCapture != SensorCaptureService.this || sensorWriter == null
                        || fixNanos <= latestFixNanos) return;
                latestFixNanos = fixNanos;
                lastLocation = location;
                locationFrame.setLocation(location);
                // Preserve TSV time ordering by using arrival time, as with sensor callbacks.
                writeSensorRow(locationFrame, System.currentTimeMillis());
            }
        }

        @Override public void onStatusChanged(String provider, int status, Bundle extras) { }
        @Override public void onProviderEnabled(String provider) { }
        @Override public void onProviderDisabled(String provider) {
            Location fix = lastLocation;
            if (fix != null && provider.equals(fix.getProvider())) lastLocation = null;
            if (LocationManager.GPS_PROVIDER.equals(provider)) satellites = -1;
        }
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
        options.clear();
        for (CaptureOptions option : CaptureOptions.values()) {
            if (option.enabled(preferences)) options.add(option);
        }
        try {
            boolean gpsAvailable = options.contains(CaptureOptions.GPS) && canUseGps();
            if (Build.VERSION.SDK_INT >= 29) {
                int type = Build.VERSION.SDK_INT >= 34 ? ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE : 0;
                if (gpsAvailable) {
                    type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION;
                }
                startForeground(NOTIFICATION_ID, createNotification(), type);
            } else {
                startForeground(NOTIFICATION_ID, createNotification());
            }
            foreground = true;
            startCapture(gpsAvailable);
        } catch (Exception exception) {
            releaseCapture();
            broadcastStatus(localized(R.string.start_failed, exception.getMessage()), null);
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void startCapture(boolean gpsAvailable) throws IOException {
        if (sensorThread != null) return;
        if (options.isEmpty()) throw new IllegalStateException(localized(R.string.select_source));
        frame.clear();
        pendingFrame.clear();
        locationFrame.clear();
        Arrays.fill(gravity, 0);
        Arrays.fill(magnetic, 0);
        latestFixNanos = SystemClock.elapsedRealtimeNanos();
        temperature = null;
        receivedTypes = 0;
        hasAttitude = false;
        pendingReadings = false;
        lastLocation = null;
        satellites = -1;
        sensorRows = 0;
        captureRate = CaptureRate.selected(this);
        sensorThread = new HandlerThread("sensor-capture");
        sensorThread.start();
        Handler handler = new Handler(sensorThread.getLooper());
        synchronized (writerLock) {
            unavailableOptions.clear();
            unavailableOptions.addAll(options);
            boolean logsSensors = registerSensors(handler);
            if (gpsAvailable) registerLocation(handler);
            if (locationUpdatesRegistered) unavailableOptions.remove(CaptureOptions.GPS);

            firstWifiResult = true;
            wifiSummary = new WifiSummary(R.string.waiting_wifi);
            if (options.contains(CaptureOptions.WIFI)) prepareWifiCapture();

            if (unavailableOptions.equals(options)) {
                Context context = AppLanguage.context(this);
                String reason = context.getString(R.string.no_available_sources, unavailableSourceNames(context));
                if (options.equals(EnumSet.of(CaptureOptions.GPS))) {
                    reason += "\n" + locationSummary(context);
                } else if (options.equals(EnumSet.of(CaptureOptions.WIFI))) {
                    reason += "\n" + wifiSummary.describe(context);
                }
                throw new IllegalStateException(reason);
            }

            PowerManager powerManager = getSystemService(PowerManager.class);
            captureWakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SensorInfo:Capture");
            captureWakeLock.acquire();
            openCaptureFiles(logsSensors || locationUpdatesRegistered, wifiReceiverRegistered);
            activeCapture = this;
            if (logsSensors && captureRate != CaptureRate.CALLBACK) startTimedWrites(handler, captureRate.intervalMs());
            if (wifiReceiverRegistered) startWifiScanLoop();
        }
        broadcastStatus(localized(R.string.recording_events),
                sensorFile == null ? null : sensorFile.getAbsolutePath());
    }

    private void openCaptureFiles(boolean recordsSensorData, boolean recordsWifiData) throws IOException {
        if (!recordsSensorData && !recordsWifiData) return;
        File directory = captureDirectory(this);
        if (!directory.exists() && !directory.mkdirs()) {
            throw new IOException(localized(R.string.create_folder_error));
        }
        Date now = new Date();
        String session = new SimpleDateFormat("yyyyMMddHHmmss", Locale.US).format(now);
        File sensorCandidate = new File(directory, session + "_SensorInfo.txt");
        File wifiCandidate = new File(directory, session + "_APInfo.txt");
        if (sensorCandidate.exists() || wifiCandidate.exists()) {
            session = new SimpleDateFormat("yyyyMMddHHmmss_SSS", Locale.US).format(now);
        }
        sensorFile = recordsSensorData ? new File(directory, session + "_SensorInfo.txt") : null;
        wifiFile = recordsWifiData
                ? new File(directory, session + "_APInfo.txt") : null;
        sensorWriter = sensorFile == null ? null : openWriter(sensorFile);
        wifiWriter = wifiFile == null ? null : openWriter(wifiFile);
    }

    static File captureDirectory(Context context) {
        return new File(context.getFilesDir(), "_SensorInfo");
    }

    private BufferedWriter openWriter(File file) throws IOException {
        return new BufferedWriter(new OutputStreamWriter(
                new FileOutputStream(file, true), StandardCharsets.UTF_8));
    }

    private boolean registerSensors(Handler handler) {
        registerSensor(CaptureOptions.ACCELEROMETER, Sensor.TYPE_ACCELEROMETER, handler);
        registerSensor(CaptureOptions.GYROSCOPE, Sensor.TYPE_GYROSCOPE, handler);
        boolean magneticRegistered = registerSensor(CaptureOptions.MAGNETIC, Sensor.TYPE_MAGNETIC_FIELD, handler);
        registerSensor(CaptureOptions.PRESSURE, Sensor.TYPE_PRESSURE, handler);
        boolean gravityRegistered = registerSensor(CaptureOptions.GRAVITY, Sensor.TYPE_GRAVITY, handler);
        registerSensor(CaptureOptions.LIGHT, Sensor.TYPE_LIGHT, handler);
        registerSensor(CaptureOptions.TEMPERATURE, Sensor.TYPE_AMBIENT_TEMPERATURE, handler);
        attitudeRegistered = options.contains(CaptureOptions.ATTITUDE) && magneticRegistered && gravityRegistered;
        if (attitudeRegistered) unavailableOptions.remove(CaptureOptions.ATTITUDE);

        EnumSet<CaptureOptions> loggedSensors = options.clone();
        loggedSensors.removeAll(unavailableOptions);
        loggedSensors.remove(CaptureOptions.TEMPERATURE);
        return !loggedSensors.isEmpty();
    }

    private boolean registerSensor(CaptureOptions option, int type, Handler handler) {
        boolean attitudeDependency = options.contains(CaptureOptions.ATTITUDE)
                && (option == CaptureOptions.MAGNETIC || option == CaptureOptions.GRAVITY);
        if (sensorManager == null || (!options.contains(option) && !attitudeDependency)) return false;
        try {
            Sensor sensor = sensorManager.getDefaultSensor(type);
            if (sensor != null && sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME, handler)) {
                unavailableOptions.remove(option);
                return true;
            }
        } catch (IllegalArgumentException | SecurityException ignored) {
            // This sensor is unavailable. The remaining registrations can still succeed.
        }
        return false;
    }

    @SuppressWarnings("deprecation")
    private void registerLocation(Handler handler) {
        boolean gpsRegistered = registerLocationProvider(LocationManager.GPS_PROVIDER, handler);
        boolean networkRegistered = registerLocationProvider(LocationManager.NETWORK_PROVIDER, handler);
        locationUpdatesRegistered = gpsRegistered || networkRegistered;
        if (!gpsRegistered) return;
        try {
            satelliteCallbackRegistered = Build.VERSION.SDK_INT >= 24
                    ? locationManager.registerGnssStatusCallback(gnssCallback, mainHandler)
                    : locationManager.addGpsStatusListener(gpsListener);
        } catch (IllegalArgumentException | SecurityException ignored) { }
    }

    private boolean registerLocationProvider(String provider, Handler handler) {
        if (!isProviderEnabled(provider)) return false;
        try {
            locationManager.requestLocationUpdates(provider, LOCATION_INTERVAL_MS, 0.0f, locationListener, handler.getLooper());
            return true;
        } catch (IllegalArgumentException | SecurityException ignored) {
            return false;
        }
    }

    private void prepareWifiCapture() {
        if (!hasFineLocation()) {
            wifiSummary = new WifiSummary(R.string.precise_missing);
        } else if (wifiManager == null || !wifiManager.isWifiEnabled()) {
            wifiSummary = new WifiSummary(R.string.wifi_unavailable);
        } else if (Build.VERSION.SDK_INT >= 28 && (locationManager == null || !locationManager.isLocationEnabled())) {
            wifiSummary = new WifiSummary(R.string.wifi_scan_rejected);
        } else {
            registerWifiReceiver();
            unavailableOptions.remove(CaptureOptions.WIFI);
        }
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
                wifiSummary = new WifiSummary(R.string.wifi_unavailable);
                return;
            }
            if (!hasFineLocation()) {
                wifiSummary = new WifiSummary(R.string.precise_missing);
                return;
            }
            try {
                if (!wifiManager.startScan()) wifiSummary = new WifiSummary(R.string.wifi_scan_deferred);
            } catch (SecurityException ignored) {
                wifiSummary = new WifiSummary(R.string.wifi_scan_rejected);
            }
        }, 0L, WIFI_SCAN_INTERVAL_MS, TimeUnit.MILLISECONDS);
    }

    private void writeWifiResults() {
        if (wifiWriter == null || wifiManager == null || !hasFineLocation()) return;
        try {
            List<ScanResult> results = wifiManager.getScanResults();
            StringBuilder details = new StringBuilder();
            int bestLevel = Integer.MIN_VALUE;
            String strongest = "";
            for (ScanResult result : results) {
                String ssid = result.SSID == null ? "" : result.SSID.replace(" ", "");
                if (ssid.isEmpty()) ssid = "wifiname";
                int channel = channelForFrequency(result.frequency);
                details.append('\n').append(ssid).append(" · ").append(result.BSSID)
                        .append(" · ").append(result.level).append(" dBm · ").append(result.frequency).append(" MHz");
                if (channel >= 0) details.append(" · CH ").append(channel);
                if (result.level > bestLevel) {
                    bestLevel = result.level;
                    String shortName = ssid.length() > 22 ? ssid.substring(0, ssid.offsetByCodePoints(0,
                            Math.min(21, ssid.codePointCount(0, ssid.length())))) + "…" : ssid;
                    strongest = shortName.replace('\n', ' ').replace('\r', ' ') + " · " + result.level + " dBm";
                }
                if (firstWifiResult) {
                    firstWifiResult = false;
                    continue;
                }
                wifiWriter.write(System.currentTimeMillis() + "\t\t" + ssid
                        + "\t" + result.BSSID + "\t" + result.level + "\t" + channel + "\r\n");
            }
            wifiWriter.flush();
            wifiSummary = new WifiSummary(R.string.access_points, results.size(), details.toString(), strongest);
        } catch (SecurityException | IllegalStateException ignored) {
            wifiSummary = new WifiSummary(R.string.wifi_scan_error);
            broadcastStatus(localized(R.string.wifi_scan_error), sensorFile == null ? null : sensorFile.getAbsolutePath());
        } catch (Exception exception) {
            wifiSummary = new WifiSummary(R.string.wifi_write_error);
            broadcastStatus(localized(R.string.wifi_write_error), sensorFile == null ? null : sensorFile.getAbsolutePath());
        }
    }

    private boolean hasFineLocation() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean canUseGps() {
        return hasFineLocation() && locationManager != null
                && (isProviderEnabled(LocationManager.GPS_PROVIDER)
                || isProviderEnabled(LocationManager.NETWORK_PROVIDER));
    }

    private boolean isProviderEnabled(String provider) {
        try {
            return locationManager != null && locationManager.isProviderEnabled(provider);
        } catch (IllegalArgumentException | SecurityException ignored) {
            return false;
        }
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
        synchronized (writerLock) {
            if (activeCapture != this) return;
            if (event.sensor.getType() == Sensor.TYPE_AMBIENT_TEMPERATURE) {
                temperature = event.values[0]; // Live only; the 33-column TSV has no temperature field.
                return;
            }
            if (sensorWriter == null || !updateFrames(event)) return;
            if (captureRate != CaptureRate.CALLBACK) {
                pendingReadings = true;
                return;
            }
            // CSensorInfo 1.1 writes the pending values on each sensor callback and resets them.
            writeSensorRowWithAttitude(System.currentTimeMillis());
        }
    }

    private void startTimedWrites(Handler handler, long interval) {
        handler.postDelayed(new Runnable() {
            private long scheduled = SystemClock.uptimeMillis() + interval;

            @Override public void run() {
                synchronized (writerLock) {
                    if (sensorWriter == null) return;
                    if (pendingReadings) writeSensorRowWithAttitude(System.currentTimeMillis());
                }
                long now = SystemClock.uptimeMillis();
                scheduled += Math.max(1, (now - scheduled) / interval + 1) * interval;
                handler.postAtTime(this, scheduled);
            }
        }, interval);
    }

    private void writeSensorRowWithAttitude(long timestamp) {
        if (hasAttitude) {
            pendingFrame.setVector(pendingFrame.rotation, rotation);
            pendingFrame.setVector(pendingFrame.orientation, orientation);
        }
        writeSensorRow(pendingFrame, timestamp);
        pendingFrame.clear();
        pendingReadings = false;
    }

    private void writeSensorRow(SensorFrame row, long timestamp) {
        try {
            sensorWriter.write(row.toTsv(timestamp));
            sensorWriter.write("\r\n");
            sensorWriter.flush();
            sensorRows++;
        } catch (IOException exception) {
            closeWriter(sensorWriter);
            sensorWriter = null;
            mainHandler.post(() -> {
                if (activeCapture == this) finishCapture(localized(R.string.sensor_write_error));
            });
        }
    }

    private boolean updateFrames(SensorEvent event) {
        int type = event.sensor.getType();
        boolean showRawReading = true;
        switch (type) {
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
                showRawReading = options.contains(CaptureOptions.MAGNETIC);
                if (showRawReading) {
                    frame.setVector(frame.magnetic, event.values);
                    pendingFrame.setVector(pendingFrame.magnetic, event.values);
                }
                break;
            case Sensor.TYPE_GRAVITY:
                System.arraycopy(event.values, 0, gravity, 0, 3);
                showRawReading = options.contains(CaptureOptions.GRAVITY);
                if (showRawReading) {
                    frame.setVector(frame.gravity, event.values);
                    pendingFrame.setVector(pendingFrame.gravity, event.values);
                }
                break;
            case Sensor.TYPE_PRESSURE:
                frame.setPressure(event.values[0]);
                pendingFrame.setPressure(event.values[0]);
                break;
            case Sensor.TYPE_LIGHT:
                frame.setLight(event.values[0]);
                pendingFrame.setLight(event.values[0]);
                break;
            default:
                return false;
        }
        if (showRawReading) receivedTypes |= 1 << type;
        if ((type == Sensor.TYPE_GRAVITY || type == Sensor.TYPE_MAGNETIC_FIELD)
                && attitudeRegistered
                && SensorManager.getRotationMatrix(rotation, null, gravity, magnetic)) {
            SensorManager.getOrientation(rotation, orientation);
            toDegrees(orientation);
            frame.setVector(frame.orientation, orientation);
            frame.setVector(frame.rotation, rotation);
            hasAttitude = true;
            return true;
        }
        return showRawReading;
    }

    private static void toDegrees(float[] angles) {
        for (int index = 0; index < angles.length; index++) {
            angles[index] = (float) Math.toDegrees(angles[index]);
        }
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) { }

    private void stopCapture() {
        finishCapture(localized(R.string.stopped));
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
        if (satelliteCallbackRegistered) {
            if (Build.VERSION.SDK_INT >= 24) locationManager.unregisterGnssStatusCallback(gnssCallback);
            else locationManager.removeGpsStatusListener(gpsListener);
            satelliteCallbackRegistered = false;
        }
        if (locationUpdatesRegistered && locationManager != null) {
            locationManager.removeUpdates(locationListener);
            locationUpdatesRegistered = false;
        }
        if (sensorThread != null) {
            sensorThread.quit();
            sensorThread = null;
        }
        if (wifiReceiverRegistered) {
            unregisterReceiver(wifiReceiver);
            wifiReceiverRegistered = false;
        }
        synchronized (writerLock) {
            if (sensorWriter != null && captureRate != CaptureRate.CALLBACK && pendingReadings) {
                writeSensorRowWithAttitude(System.currentTimeMillis());
            }
            closeWriter(sensorWriter);
            sensorWriter = null;
        }
        if (captureWakeLock != null) {
            if (captureWakeLock.isHeld()) captureWakeLock.release();
            captureWakeLock = null;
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

    private String localized(int resource, Object... arguments) {
        return AppLanguage.context(this).getString(resource, arguments);
    }

    static void refreshNotificationLanguage() {
        SensorCaptureService capture = activeCapture;
        if (capture == null) return;
        capture.createNotificationChannel();
        if (Build.VERSION.SDK_INT >= 33 && capture.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return;
        capture.getSystemService(NotificationManager.class).notify(NOTIFICATION_ID, capture.createNotification());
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
                .setContentTitle(localized(R.string.notification_title))
                .setContentText(localized(R.string.notification_body))
                .setContentIntent(openPendingIntent)
                .setOngoing(true)
                .addAction(android.R.drawable.ic_media_pause, localized(R.string.stop), stopPendingIntent)
                .build();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                    localized(R.string.channel), NotificationManager.IMPORTANCE_LOW);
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
