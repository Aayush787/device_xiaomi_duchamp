/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.bypasscharging;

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
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import androidx.preference.PreferenceManager;

import java.util.HashMap;
import java.util.Map;

import com.xiaomi.settings.R;
import com.xiaomi.settings.turbocharging.ChargeController;
import com.xiaomi.settings.turbocharging.ChargerReader;
import com.xiaomi.settings.turbocharging.ChargingUtils;

public class BypassChargingService extends Service {

    private static final String TAG = "BypassCharging";

    public static final String PREF_ENABLED = ChargingUtils.PREF_BYPASS_ENABLED;

    // Session markers for the QS tile.
    public static final String PREF_SESSION_STATE = "bypass_session_state";
    public static final String SESSION_IDLE = "idle";
    public static final String SESSION_ARMING = "arming";
    public static final String SESSION_ACTIVE = "bypass";

    public static final String PREF_STATUS_MESSAGE = "bypass_status_message";
    public static final String PREF_STATUS_CHARGER = "bypass_status_charger";
    public static final String PREF_STATUS_COMMAND = "bypass_status_command";
    public static final String PREF_STATUS_POWER_PATH = "bypass_status_power_path";
    public static final String PREF_STATUS_CURRENT_LIMIT = "bypass_status_current_limit";
    public static final String PREF_STATUS_BATTERY_CURRENT = "bypass_status_battery_current";
    public static final String PREF_STATUS_PUMP = "bypass_status_pump";
    public static final String PREF_STATUS_INPUT = "bypass_status_input";
    public static final String PREF_STATUS_CHARGER_CONNECTED = "bypass_status_charger_connected_state";
    // Runtime battery-current sign-convention calibration.
    public static final String PREF_CURRENT_SIGN_KNOWN = "bypass_current_sign_known";
    public static final String PREF_CURRENT_DISCHARGE_POSITIVE = "bypass_current_discharge_positive";

    public static final String ACTION_REFRESH = "com.xiaomi.settings.action.REFRESH_BYPASS_CHARGING";

    // Command values written by the ChargingUtils engine.
    private static final String CMD_NORMAL = "0 0";
    // duchamp-tested bypass command: usb_unlimited = 0, charging disable = 1
    private static final String CMD_BYPASS = "0 1";
    private static final String POWER_PATH_ENABLED = "1";

    // Zero current is only a hard clamp; a refused write never fails the session.
    private static final String BYPASS_CURRENT_UA = "0";
    private static final int CURRENT_NEAR_ZERO_UA = 50000;
    // Calibration: charger-disconnected samples reveal the gauge sign convention.
    private static final int SIGN_SAMPLE_MIN_ABS_UA = 120000;
    private static final int SIGN_SAMPLE_COUNT = 3;
    private static final long TICK_MS = 2500;
    private static final long TICK_SCREEN_OFF_MS = 10000;
    private static final long IDLE_TICK_MS = 30000;
    private static final long DEAD_TICK_MS = 60000;
    private static final int MAX_DEAD_TICKS = 3;
    private static final long STATUS_WRITE_MIN_MS = 2500;
    // Re-send the bypass command after the charger finishes negotiating.
    private static final long PLUG_REASSERT_FIRST_DELAY_MS = 5000;
    private static final long PLUG_REASSERT_SECOND_DELAY_MS = 20000;
    private static final int NOTIFICATION_ID = 8173;
    private static final String NOTIFICATION_CHANNEL = "bypass_charging";

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private SharedPreferences mPrefs;
    private volatile boolean mScreenOn = true;
    private volatile boolean mExternalPowerConnected;
    private volatile boolean mFrameworkPowerStateKnown;
    private volatile boolean mLastChargerOnline;
    private volatile int mLastBatteryCapacity = -1;
    private long mLastBatteryStatusWrite;
    private String mLastTileState;
    private String mLastNotificationKey;
    private int mDeadTicks;
    private boolean mWasActive;
    /*
     * duchamp's MediaTek fuel gauge reports CURRENT_NOW with the discharge-
     * positive convention; runtime calibration can correct this.
     */
    private boolean mDischargePositive = true;
    private int mSignSampleSign;
    private int mSignSampleCount;
    private final Map<String, String> mLastPublished = new HashMap<>();

    private final Runnable mTick = new Runnable() {
        @Override
        public void run() {
            tick();
        }
    };

    private final BroadcastReceiver mEventReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (action == null) return;
            switch (action) {
                case Intent.ACTION_POWER_CONNECTED:
                case Intent.ACTION_SCREEN_ON:
                    tick();
                    break;
                case Intent.ACTION_POWER_DISCONNECTED:
                case Intent.ACTION_SCREEN_OFF:
                    mScreenOn = Intent.ACTION_SCREEN_ON.equals(action);
                    tick();
                    break;
            }
        }
    };

    private final Runnable mPlugReassertFirst = new Runnable() {
        @Override
        public void run() {
            reassertBypassAfterPlug("plug-in +5s");
        }
    };

    private final Runnable mPlugReassertSecond = new Runnable() {
        @Override
        public void run() {
            reassertBypassAfterPlug("plug-in +20s");
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        mPrefs = PreferenceManager.getDefaultSharedPreferences(this);
        mDischargePositive = mPrefs.getBoolean(PREF_CURRENT_DISCHARGE_POSITIVE, true);
        mScreenOn = ((android.os.PowerManager) getSystemService(POWER_SERVICE))
                .isInteractive();
        createNotificationChannel();

        // The sticky battery broadcast is the authoritative charger signal on duchamp.
        Intent stickyBattery = registerReceiver(null,
                new android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        updateBatteryBroadcast(stickyBattery);

        android.content.IntentFilter eventFilter = new android.content.IntentFilter();
        eventFilter.addAction(Intent.ACTION_POWER_CONNECTED);
        eventFilter.addAction(Intent.ACTION_POWER_DISCONNECTED);
        eventFilter.addAction(Intent.ACTION_SCREEN_ON);
        eventFilter.addAction(Intent.ACTION_SCREEN_OFF);
        registerReceiver(mEventReceiver, eventFilter, Context.RECEIVER_NOT_EXPORTED);
        tick();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        mHandler.removeCallbacks(mTick);
        tick();
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        mHandler.removeCallbacksAndMessages(null);
        unregisterReceiver(mEventReceiver);
        // Never leave charging inhibited after the publisher is destroyed.
        boolean enabled = mPrefs.getBoolean(PREF_ENABLED, false);
        if (!enabled && ChargingUtils.isUsbOnline(this)
                && CMD_BYPASS.equals(normalize(readNode(ChargingUtils.PROC_CURRENT_CMD)))) {
            ChargeController.reapply(this);
        }
        cancelNotification();
        super.onDestroy();
    }

    private void tick() {
        boolean enabled = mPrefs.getBoolean(PREF_ENABLED, false);
        boolean chargerOnline = ChargingUtils.isUsbOnline(this);
        ChargeController.reconcile(this);
        boolean active = ChargeController.isBypassWanted(this) && chargerOnline;

        // One gauge read per tick, translated into charging-positive semantics.
        int rawCurrentUa = readBatteryCurrentUa();
        int currentUa = toChargeSemantics(rawCurrentUa);
        if (!chargerOnline) {
            calibrateCurrentSign(rawCurrentUa);
        }

        if (chargerOnline != mLastChargerOnline) {
            mLastChargerOnline = chargerOnline;
            if (chargerOnline && enabled) {
                schedulePlugReassertions();
            } else {
                cancelPlugReassertions();
            }
        }

        if (active != mWasActive) {
            mWasActive = active;
            Log.i(TAG, "Bypass " + (active ? "engaged" : "released")
                    + " (enabled=" + enabled + ", charger=" + chargerOnline + ")");
        }

        boolean verified = isBypassVerified(active, currentUa);
        publishSessionState(enabled, chargerOnline, active);
        publishStatus(enabled, chargerOnline, active, verified, currentUa);
        publishTelemetry(chargerOnline);
        // Auto (per-app) sessions publish their own notification from
        // PerAppBypassService; the generic one is for manual sessions only.
        if (active && mPrefs.getBoolean(PREF_ENABLED, false)) {
            updateNotification(verified, currentUa);
        } else {
            cancelNotification();
        }
        if (active) {
            mDeadTicks = 0;
        } else if (!enabled && !chargerOnline) {
            if (++mDeadTicks >= MAX_DEAD_TICKS) {
                stopSelf();
                return;
            }
        } else {
            mDeadTicks = 0;
        }
        long next = active
                ? (mScreenOn ? TICK_MS : TICK_SCREEN_OFF_MS)
                : (enabled || chargerOnline ? IDLE_TICK_MS : DEAD_TICK_MS);
        scheduleNext(next);
    }

    private boolean isBypassVerified(boolean active, int currentUa) {
        if (!active) return false;
        String command = readNode(ChargingUtils.PROC_CURRENT_CMD);
        String powerPath = readNode(ChargingUtils.PROC_EN_POWER_PATH);
        return CMD_BYPASS.equals(normalize(command))
                && POWER_PATH_ENABLED.equals(normalize(powerPath))
                && currentUa != Integer.MIN_VALUE
                // Only a sustained positive current above the noise threshold is a failure.
                && currentUa <= CURRENT_NEAR_ZERO_UA;
    }

    private void publishSessionState(boolean enabled, boolean chargerOnline, boolean active) {
        String session;
        if (active) {
            session = SESSION_ACTIVE;
        } else if (enabled) {
            session = SESSION_ARMING;
        } else {
            session = SESSION_IDLE;
        }
        SharedPreferences.Editor editor = mPrefs.edit();
        boolean dirty = false;
        dirty |= putIfChanged(editor, PREF_SESSION_STATE, session);
        dirty |= putIfChanged(editor, PREF_STATUS_CHARGER, getString(chargerOnline
                ? R.string.bypass_status_charger_connected
                : R.string.bypass_status_charger_disconnected));
        if (mExternalPowerConnected != chargerOnline || !mFrameworkPowerStateKnown) {
            mExternalPowerConnected = chargerOnline;
            mFrameworkPowerStateKnown = true;
            editor.putBoolean(PREF_STATUS_CHARGER_CONNECTED, chargerOnline);
            dirty = true;
        }
        if (dirty) editor.apply();
    }

    private void publishStatus(boolean enabled, boolean chargerOnline,
            boolean active, boolean verified, int currentUa) {
        String command = readNode(ChargingUtils.PROC_CURRENT_CMD);
        String powerPath = readNode(ChargingUtils.PROC_EN_POWER_PATH);
        int capacity = readCapacity();

        String message;
        if (active && ChargeController.isLowBatteryGated()) {
            message = getString(R.string.bypass_status_low_battery);
        } else if (active && ChargeController.isHighTempGated()) {
            message = getString(R.string.bypass_status_high_temp);
        } else if (active && verified) {
            message = getString(R.string.bypass_status_verified);
        } else if (active) {
            message = getString(R.string.bypass_status_command_active_unverified);
        } else if (enabled && !chargerOnline) {
            message = getString(R.string.bypass_status_waiting);
        } else if (!enabled) {
            message = getString(R.string.bypass_status_off);
        } else {
            message = getString(R.string.bypass_status_checking);
        }

        String commandSummary;
        if (command == null) {
            commandSummary = getString(R.string.bypass_status_node_error);
        } else if (CMD_NORMAL.equals(normalize(command))
                || CMD_BYPASS.equals(normalize(command))) {
            commandSummary = getString(R.string.bypass_status_node_ok, normalize(command));
        } else {
            commandSummary = getString(R.string.bypass_status_node_error);
        }
        String pathSummary;
        if (powerPath == null) {
            pathSummary = getString(R.string.bypass_status_node_error);
        } else if (POWER_PATH_ENABLED.equals(normalize(powerPath))) {
            pathSummary = getString(R.string.bypass_status_node_ok, normalize(powerPath));
        } else {
            pathSummary = getString(R.string.bypass_status_node_error);
        }
        String chargeLimit = normalize(readNode(ChargingUtils.NODE_CHARGE_CURRENT));
        String currentLimitSummary = chargeLimit.isEmpty()
                ? getString(R.string.bypass_status_node_error)
                : getString(R.string.bypass_status_node_ok, chargeLimit + " µA");
        String currentSummary;
        if (currentUa == Integer.MIN_VALUE) {
            currentSummary = getString(R.string.bypass_status_current_unavailable);
        } else {
            long magnitudeMa = Math.abs((long) currentUa) / 1000L;
            if (currentUa > CURRENT_NEAR_ZERO_UA) {
                currentSummary = getString(R.string.bypass_status_current_charging,
                        magnitudeMa);
            } else if (currentUa < -CURRENT_NEAR_ZERO_UA) {
                currentSummary = getString(R.string.bypass_status_current_discharging,
                        magnitudeMa);
            } else {
                currentSummary = getString(R.string.bypass_status_current_near_zero,
                        magnitudeMa);
            }
        }
        if (capacity >= 0) {
            currentSummary = currentSummary + "  •  "
                    + getString(R.string.bypass_status_capacity_inline, capacity);
        }

        SharedPreferences.Editor editor = mPrefs.edit();
        boolean dirty = false;
        dirty |= putIfChanged(editor, PREF_STATUS_MESSAGE, message);
        dirty |= putIfChanged(editor, PREF_STATUS_COMMAND, commandSummary);
        dirty |= putIfChanged(editor, PREF_STATUS_POWER_PATH, pathSummary);
        dirty |= putIfChanged(editor, PREF_STATUS_CURRENT_LIMIT, currentLimitSummary);
        long now = System.currentTimeMillis();
        if (now - mLastBatteryStatusWrite >= STATUS_WRITE_MIN_MS) {
            dirty |= putIfChanged(editor, PREF_STATUS_BATTERY_CURRENT, currentSummary);
            mLastBatteryStatusWrite = now;
        }
        if (dirty) editor.apply();

        String tileState = enabled + ":" + chargerOnline + ":" + active;
        if (!tileState.equals(mLastTileState)) {
            mLastTileState = tileState;
            BypassChargingTileService.refresh(this);
        }
    }

    private void publishTelemetry(boolean chargerOnline) {
        String pumpSummary;
        String inputSummary;
        if (!chargerOnline) {
            pumpSummary = getString(R.string.bypass_status_pump_idle);
            inputSummary = getString(R.string.bypass_status_charger_disconnected);
        } else {
            com.xiaomi.settings.turbocharging.ChargerStatus status = ChargerReader.read();
            if (status.getPumpActive()) {
                pumpSummary = getString(R.string.bypass_status_pump_active,
                        status.getVolts(), status.getAmps(), status.getChipTemp());
            } else {
                pumpSummary = getString(R.string.bypass_status_pump_idle);
            }
            float watts = status.getWatts();
            if (watts >= 0f) {
                inputSummary = getString(R.string.bypass_status_input_value, watts,
                        status.getPumpActive() ? "cp_master" : "usb");
            } else {
                inputSummary = getString(R.string.bypass_status_input_unavailable);
            }
        }

        SharedPreferences.Editor editor = mPrefs.edit();
        boolean dirty = false;
        dirty |= putIfChanged(editor, PREF_STATUS_PUMP, pumpSummary);
        dirty |= putIfChanged(editor, PREF_STATUS_INPUT, inputSummary);
        if (dirty) editor.apply();
    }

    private boolean putIfChanged(SharedPreferences.Editor editor, String key, String value) {
        String previous = mLastPublished.get(key);
        if (value != null && value.equals(previous)) return false;
        mLastPublished.put(key, value);
        editor.putString(key, value);
        return true;
    }

    private void reassertBypassAfterPlug(String reason) {
        boolean enabled = mPrefs.getBoolean(PREF_ENABLED, false);
        if (!enabled || !ChargingUtils.isUsbOnline(this)) {
            return;
        }
        if (!POWER_PATH_ENABLED.equals(normalize(readNode(ChargingUtils.PROC_EN_POWER_PATH)))) {
            Log.w(TAG, "Skipped " + reason + ": en_power_path is not verified");
            return;
        }
        ChargeController.reapply(this);
        Log.i(TAG, "Reasserted bypass hardware state after " + reason);
        BypassChargingTileService.refresh(this);
        mHandler.removeCallbacks(mTick);
        mHandler.post(mTick);
    }

    private void schedulePlugReassertions() {
        cancelPlugReassertions();
        mHandler.postDelayed(mPlugReassertFirst, PLUG_REASSERT_FIRST_DELAY_MS);
        mHandler.postDelayed(mPlugReassertSecond, PLUG_REASSERT_SECOND_DELAY_MS);
    }

    private void cancelPlugReassertions() {
        mHandler.removeCallbacks(mPlugReassertFirst);
        mHandler.removeCallbacks(mPlugReassertSecond);
    }

    private void updateBatteryBroadcast(Intent intent) {
        if (intent == null) return;
        if (Intent.ACTION_BATTERY_CHANGED.equals(intent.getAction())
                && intent.hasExtra(BatteryManager.EXTRA_PLUGGED)) {
            mFrameworkPowerStateKnown = true;
            mExternalPowerConnected =
                    intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
        }
        int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        if (level >= 0 && scale > 0) {
            mLastBatteryCapacity = Math.max(0, Math.min(100,
                    Math.round(level * 100f / scale)));
        }
    }

    private int readCapacity() {
        BatteryManager manager = getSystemService(BatteryManager.class);
        if (manager != null) {
            int value = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
            if (value >= 0 && value <= 100) return value;
        }
        // ACTION_BATTERY_CHANGED provides level/scale through the framework.
        return mLastBatteryCapacity;
    }

    private int readBatteryCurrentUa() {
        BatteryManager manager = getSystemService(BatteryManager.class);
        if (manager == null) return Integer.MIN_VALUE;
        return manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
    }

    private int toChargeSemantics(int rawCurrentUa) {
        if (rawCurrentUa == Integer.MIN_VALUE) return rawCurrentUa;
        return mDischargePositive ? -rawCurrentUa : rawCurrentUa;
    }

    private void calibrateCurrentSign(int rawCurrentUa) {
        if (rawCurrentUa == Integer.MIN_VALUE) return;
        if (Math.abs(rawCurrentUa) < SIGN_SAMPLE_MIN_ABS_UA) return;
        int sign = rawCurrentUa > 0 ? 1 : -1;
        if (mSignSampleSign != sign) {
            mSignSampleSign = sign;
            mSignSampleCount = 1;
        } else if (mSignSampleCount < SIGN_SAMPLE_COUNT) {
            mSignSampleCount++;
        }
        if (mSignSampleCount < SIGN_SAMPLE_COUNT) return;

        boolean dischargePositive = sign > 0;
        mSignSampleCount = 0;
        // Persist only the first latch or an actual change, never periodic confirmations.
        if (mPrefs.getBoolean(PREF_CURRENT_SIGN_KNOWN, false)
                && dischargePositive == mDischargePositive) {
            return;
        }
        if (dischargePositive != mDischargePositive) {
            Log.i(TAG, "Battery-current sign convention calibrated from "
                    + "charger-disconnected samples: discharge is "
                    + (dischargePositive ? "positive" : "negative"));
        }
        mDischargePositive = dischargePositive;
        mPrefs.edit()
                .putBoolean(PREF_CURRENT_SIGN_KNOWN, true)
                .putBoolean(PREF_CURRENT_DISCHARGE_POSITIVE, dischargePositive)
                .apply();
    }

    private static String readNode(String path) {
        return new java.io.File(path).exists()
                ? com.xiaomi.settings.utils.FileUtils.readOneLine(path) : null;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().replaceAll("\\s+", " ");
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    NOTIFICATION_CHANNEL,
                    getString(R.string.bypass_notification_channel),
                    NotificationManager.IMPORTANCE_LOW);
            channel.setDescription(getString(R.string.bypass_notification_channel_summary));
            channel.setShowBadge(false);
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }
    }

    private void updateNotification(boolean verified, int currentUa) {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                        != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            return;
        }
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager == null) return;

        String title = verified
                ? getString(R.string.bypass_notification_verified_title)
                : getString(R.string.bypass_notification_active_title);
        String text;
        if (ChargeController.isLowBatteryGated()) {
            text = getString(R.string.bypass_status_low_battery);
        } else if (ChargeController.isHighTempGated()) {
            text = getString(R.string.bypass_status_high_temp);
        } else if (verified) {
            com.xiaomi.settings.turbocharging.ChargerStatus status = ChargerReader.read();
            float watts = status.getWatts();
            text = watts >= 0f
                    ? getString(R.string.bypass_notification_watts_verified, watts)
                    : getString(R.string.bypass_notification_active_text);
        } else if (currentUa == Integer.MIN_VALUE) {
            text = getString(R.string.bypass_notification_active_text);
        } else {
            long magnitudeMa = Math.abs((long) currentUa) / 1000L;
            if (currentUa > CURRENT_NEAR_ZERO_UA) {
                text = getString(R.string.bypass_notification_current_charging,
                        magnitudeMa);
            } else if (currentUa < -CURRENT_NEAR_ZERO_UA) {
                text = getString(R.string.bypass_notification_current_discharging,
                        magnitudeMa);
            } else {
                text = getString(R.string.bypass_notification_current_near_zero,
                        magnitudeMa);
            }
        }

        // Rebuild the notification only when its content actually changed.
        String notificationKey = title + "/" + text;
        if (notificationKey.equals(mLastNotificationKey)) return;
        mLastNotificationKey = notificationKey;

        Intent openSettings = new Intent(this, BypassChargingActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentIntent = PendingIntent.getActivity(
                this, 0, openSettings,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(this, NOTIFICATION_CHANNEL)
                .setSmallIcon(R.drawable.ic_bypass_charging)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(contentIntent)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .build();
        manager.notify(NOTIFICATION_ID, notification);
    }

    private void cancelNotification() {
        mLastNotificationKey = null;
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) manager.cancel(NOTIFICATION_ID);
    }

    private void scheduleNext(long delayMs) {
        mHandler.removeCallbacks(mTick);
        mHandler.postDelayed(mTick, delayMs);
    }
}
