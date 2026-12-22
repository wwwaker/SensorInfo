package com.sensorinfo;

import android.hardware.Sensor;
import android.location.Location;

import java.util.Arrays;
import java.util.Locale;

final class SensorFrame {
    final float[] acceleration = new float[3];
    final float[] gyroscope = new float[3];
    final float[] magnetic = new float[3];
    final float[] gravity = new float[3];
    final float[] orientation = new float[3];
    final float[] rotation = new float[9];
    private float pressure;
    private float light;
    private double latitude;
    private double longitude;
    private double altitude;
    private float accuracy;
    private float bearing;
    private float speed;

    synchronized void setVector(float[] destination, float[] source) {
        System.arraycopy(source, 0, destination, 0, Math.min(destination.length, source.length));
    }

    synchronized void setPressure(float value) { pressure = value; }
    synchronized void setLight(float value) { light = value; }

    synchronized String motionSummary(int receivedTypes, boolean hasAttitude) {
        return "加速度  m/s²\n" + vector(acceleration, 0, receivedTypes, Sensor.TYPE_ACCELEROMETER)
                + "\n\n陀螺仪  rad/s\n" + vector(gyroscope, 0, receivedTypes, Sensor.TYPE_GYROSCOPE)
                + "\n\n磁力计  μT\n" + vector(magnetic, 0, receivedTypes, Sensor.TYPE_MAGNETIC_FIELD)
                + "\n\n重力  m/s²\n" + vector(gravity, 0, receivedTypes, Sensor.TYPE_GRAVITY)
                + "\n\n航向 / 俯仰 / 横滚  °\n" + (hasAttitude ? vector(orientation, 0) : "无读数")
                + "\n\n旋转矩阵\n" + (hasAttitude
                        ? vector(rotation, 0) + "\n" + vector(rotation, 3) + "\n" + vector(rotation, 6) : "无读数");
    }

    synchronized String environmentSummary(int receivedTypes) {
        return "气压\n" + scalar(pressure, "hPa", receivedTypes, Sensor.TYPE_PRESSURE)
                + "\n\n光照\n" + scalar(light, "lux", receivedTypes, Sensor.TYPE_LIGHT);
    }

    private static String vector(float[] values, int start, int receivedTypes, int sensorType) {
        return (receivedTypes & (1 << sensorType)) == 0 ? "无读数" : vector(values, start);
    }

    private static String scalar(float value, String unit, int receivedTypes, int sensorType) {
        return (receivedTypes & (1 << sensorType)) == 0 ? "无读数" : String.format(Locale.US, "%.2f %s", value, unit);
    }

    private static String vector(float[] values, int start) {
        return String.format(Locale.US, "%.3f / %.3f / %.3f", values[start], values[start + 1], values[start + 2]);
    }

    void clear() {
        Arrays.fill(acceleration, 0);
        Arrays.fill(gyroscope, 0);
        Arrays.fill(magnetic, 0);
        Arrays.fill(gravity, 0);
        Arrays.fill(orientation, 0);
        Arrays.fill(rotation, 0);
        pressure = 0;
        light = 0;
        latitude = 0;
        longitude = 0;
        altitude = 0;
        accuracy = 0;
        bearing = 0;
        speed = 0;
    }

    synchronized void setLocation(Location location) {
        latitude = location.getLatitude();
        longitude = location.getLongitude();
        altitude = location.hasAltitude() ? location.getAltitude() : 0.0;
        accuracy = location.hasAccuracy() ? location.getAccuracy() : 0.0f;
        bearing = location.hasBearing() ? location.getBearing() : 0.0f;
        speed = location.hasSpeed() ? location.getSpeed() : 0.0f;
    }

    synchronized String toTsv(long timestampMillis) {
        StringBuilder row = new StringBuilder(240);
        row.append(timestampMillis);
        append(row, acceleration);
        append(row, gyroscope);
        append(row, magnetic);
        append(row, orientation);
        append(row, gravity);
        append(row, pressure);
        append(row, light);
        append(row, rotation);
        row.append('\t').append(latitude)
                .append('\t').append(longitude)
                .append('\t').append(altitude)
                .append('\t').append(accuracy)
                .append('\t').append(bearing)
                .append('\t').append(speed);
        return row.toString();
    }

    private static void append(StringBuilder row, float[] values) {
        for (float value : values) {
            row.append('\t').append(value);
        }
    }

    private static void append(StringBuilder row, float value) {
        row.append('\t').append(value);
    }
}
