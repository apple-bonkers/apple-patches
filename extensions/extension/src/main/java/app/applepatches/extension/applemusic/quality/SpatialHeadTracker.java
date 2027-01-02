package app.applepatches.extension.applemusic.quality;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.util.Log;

/**
 * Listens to Android 13+ {@link Sensor#TYPE_HEAD_TRACKER} (type 37) when available on
 * compatible headphones (e.g., Sony WH/WF-1000XM5/XM6 on Pixel) and forwards relative
 * yaw/pitch/roll orientation deltas to {@link SpatialDsp}.
 */
final class SpatialHeadTracker implements SensorEventListener {
    private static final String TAG = "ApplepatchesSpatial";
    private static final int TYPE_HEAD_TRACKER = 37;

    interface OrientationSink {
        void onOrientation(float yawRad, float pitchRad, float rollRad);
    }

    private final SensorManager sensorManager;
    private final Sensor sensor;
    private final OrientationSink sink;
    private final float[] rotationMatrix = new float[9];
    private final float[] euler = new float[3];
    private final float[] rotVec3 = new float[3];
    private final float[] rotVec4 = new float[4];
    private volatile boolean registered;
    private volatile boolean hasReference;
    private float refYaw;
    private float refPitch;
    private float refRoll;

    SpatialHeadTracker(Context context, OrientationSink sink) {
        this.sink = sink;
        SensorManager sm = null;
        Sensor ht = null;
        if (context != null && Build.VERSION.SDK_INT >= 33) {
            try {
                sm = context.getSystemService(SensorManager.class);
                if (sm != null) {
                    ht = sm.getDefaultSensor(TYPE_HEAD_TRACKER);
                }
            } catch (Throwable t) {
                Log.w(TAG, "Unable to query TYPE_HEAD_TRACKER sensor", t);
            }
        }
        this.sensorManager = sm;
        this.sensor = ht;
    }

    boolean isSensorAvailable() {
        return sensorManager != null && sensor != null;
    }

    synchronized void start() {
        if (registered || !isSensorAvailable()) return;
        try {
            registered = sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME);
        } catch (Throwable t) {
            Log.w(TAG, "Failed to register head tracker listener", t);
            registered = false;
        }
    }

    synchronized void stop() {
        if (!registered || sensorManager == null) return;
        try {
            sensorManager.unregisterListener(this);
        } catch (Throwable ignored) {
        }
        registered = false;
        hasReference = false;
        if (sink != null) sink.onOrientation(0f, 0f, 0f);
    }

    synchronized void recenter() {
        hasReference = false;
        if (sink != null) sink.onOrientation(0f, 0f, 0f);
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event == null || event.values == null || event.values.length < 3) return;
        float yaw;
        float pitch;
        float roll;
        try {
            if (event.values.length >= 6) {
                // Android TYPE_HEAD_TRACKER reports axis-angle rotation vector (values[0..2])
                // plus angular velocity (values[3..5]). Compute angle-axis quaternion directly.
                float rx = event.values[0];
                float ry = event.values[1];
                float rz = event.values[2];
                float angle = (float) Math.sqrt(rx * rx + ry * ry + rz * rz);
                float[] rotVec;
                if (angle > 1e-6f) {
                    float half = angle * 0.5f;
                    float sinHalf = (float) Math.sin(half) / angle;
                    rotVec4[0] = rx * sinHalf;
                    rotVec4[1] = ry * sinHalf;
                    rotVec4[2] = rz * sinHalf;
                    rotVec4[3] = (float) Math.cos(half);
                    rotVec = rotVec4;
                } else {
                    rotVec3[0] = rx;
                    rotVec3[1] = ry;
                    rotVec3[2] = rz;
                    rotVec = rotVec3;
                }
                SensorManager.getRotationMatrixFromVector(rotationMatrix, rotVec);
                SensorManager.getOrientation(rotationMatrix, euler);
                yaw = euler[0];
                pitch = euler[1];
                roll = euler[2];
            } else {
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values);
                SensorManager.getOrientation(rotationMatrix, euler);
                yaw = euler[0];
                pitch = euler[1];
                roll = euler[2];
            }
        } catch (Throwable ignored) {
            return;
        }
        if (!hasReference) {
            refYaw = yaw;
            refPitch = pitch;
            refRoll = roll;
            hasReference = true;
        }
        if (sink != null) {
            sink.onOrientation(wrapAngle(yaw - refYaw), wrapAngle(pitch - refPitch), wrapAngle(roll - refRoll));
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
        // Not required for relative head-tracking deltas.
    }

    private static float wrapAngle(float rad) {
        float twoPi = (float) (2.0 * Math.PI);
        while (rad > Math.PI) rad -= twoPi;
        while (rad < -Math.PI) rad += twoPi;
        return rad;
    }
}
