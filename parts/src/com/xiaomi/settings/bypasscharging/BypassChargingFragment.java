/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.bypasscharging;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.service.quicksettings.TileService;
import android.widget.Toast;

import androidx.preference.Preference;
import androidx.preference.PreferenceFragment;
import androidx.preference.PreferenceManager;

import com.android.settingslib.widget.MainSwitchPreference;

import com.xiaomi.settings.R;
import com.xiaomi.settings.turbocharging.ChargeController;
import com.xiaomi.settings.turbocharging.ChargingUtils;
import com.xiaomi.settings.turbocharging.PerAppBypassService;
import com.xiaomi.settings.turbocharging.PerAppBypassStore;

public class BypassChargingFragment extends PreferenceFragment implements
        Preference.OnPreferenceChangeListener,
        SharedPreferences.OnSharedPreferenceChangeListener {

    private static final String KEY_ENABLE = BypassChargingService.PREF_ENABLED;
    private static final String KEY_PER_APP_ENABLE = PerAppBypassStore.PREF_ENABLED;
    private static final String KEY_PER_APP = "bypass_per_app";
    private static final String ACTION_PER_APP_APPS =
            "com.xiaomi.settings.turbocharging.PER_APP_BYPASS_APPS";

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private SharedPreferences mPrefs;
    private MainSwitchPreference mEnabled;
    private BypassStatusCardPreference mStatusCard;
    private androidx.preference.TwoStatePreference mPerAppEnable;
    private Preference mPerApp;

    private final Runnable mStartService = new Runnable() {
        @Override
        public void run() {
            Context context = getActivity();
            if (context != null) {
                if (context.startService(new Intent(context, BypassChargingService.class)
                        .setAction(BypassChargingService.ACTION_REFRESH)) == null) {
                    rollbackUnavailableServiceStart(context);
                }
                refreshTile(context);
            }
        }
    };

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        PreferenceManager.setDefaultValues(getActivity(), R.xml.bypass_charge_panel, false);
        setPreferencesFromResource(R.xml.bypass_charge_panel, rootKey);
        mPrefs = PreferenceManager.getDefaultSharedPreferences(getActivity());

        mEnabled = (MainSwitchPreference) findPreference(KEY_ENABLE);
        mStatusCard = (BypassStatusCardPreference) findPreference("bypass_status_card");
        mPerAppEnable = (androidx.preference.TwoStatePreference) findPreference(KEY_PER_APP_ENABLE);
        mPerApp = findPreference(KEY_PER_APP);

        mEnabled.setOnPreferenceChangeListener(this);
        mPerAppEnable.setOnPreferenceChangeListener(this);
        mPerApp.setOnPreferenceClickListener(preference -> {
            Context context = getContext();
            if (context != null) {
                try {
                    Intent intent = new Intent(context,
                            com.xiaomi.settings.turbocharging.BypassChargingAppSelectActivity.class);
                    intent.setAction(ACTION_PER_APP_APPS);
                    context.startActivity(intent);
                } catch (Exception e) {
                    android.util.Log.e("BypassChargingFragment",
                            "Failed to start per-app bypass selection", e);
                }
            }
            return true;
        });
        refreshFromPreferences();
    }

    @Override
    public void onResume() {
        super.onResume();
        mPrefs.registerOnSharedPreferenceChangeListener(this);
        refreshFromPreferences();
        requestServiceRefresh();
    }

    @Override
    public void onPause() {
        mPrefs.unregisterOnSharedPreferenceChangeListener(this);
        mHandler.removeCallbacks(mStartService);
        super.onPause();
    }

    @Override
    public boolean onPreferenceChange(Preference preference, Object newValue) {
        Context context = getActivity();
        if (context == null) return false;

        if (preference == mEnabled) {
            boolean enabled = Boolean.TRUE.equals(newValue);
            if (enabled && !ChargingUtils.isUsbOnline(context)) {
                Toast.makeText(context, R.string.bypass_tile_toast_plug_in,
                        Toast.LENGTH_SHORT).show();
                return false;
            }
            // The controller applies the state; the service only publishes the status card.
            // Applied off the UI thread so the switch flips immediately.
            ChargeController.setBypassAsync(context, enabled);
            Toast.makeText(context, enabled
                    ? R.string.bypass_tile_toast_enabled
                    : R.string.bypass_tile_toast_disabled,
                    Toast.LENGTH_SHORT).show();
            mHandler.removeCallbacks(mStartService);
            mHandler.post(mStartService);
            return true;
        }

        if (preference == mPerAppEnable) {
            boolean enabled = Boolean.TRUE.equals(newValue);
            PerAppBypassStore.setEnabled(context, enabled);
            if (enabled) {
                PerAppBypassService.start(context);
            } else {
                PerAppBypassService.stop(context);
            }
            if (mPerApp != null) mPerApp.setEnabled(enabled);
            refreshFromPreferences();
            return true;
        }

        return false;
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences sharedPreferences, String key) {
        if (KEY_ENABLE.equals(key)) {
            refreshFromPreferences();
            Context context = getActivity();
            if (context != null) refreshTile(context);
        }
        if (PerAppBypassStore.PREF_ENABLED.equals(key)
                || PerAppBypassStore.PREF_APPS.equals(key)) {
            refreshFromPreferences();
        }
        if (BypassChargingService.PREF_STATUS_MESSAGE.equals(key)
                || BypassChargingService.PREF_STATUS_CHARGER.equals(key)
                || BypassChargingService.PREF_STATUS_CHARGER_CONNECTED.equals(key)
                || BypassChargingService.PREF_STATUS_COMMAND.equals(key)
                || BypassChargingService.PREF_STATUS_POWER_PATH.equals(key)
                || BypassChargingService.PREF_STATUS_CURRENT_LIMIT.equals(key)
                || BypassChargingService.PREF_STATUS_BATTERY_CURRENT.equals(key)
                || BypassChargingService.PREF_STATUS_PUMP.equals(key)
                || BypassChargingService.PREF_STATUS_INPUT.equals(key)) {
            refreshStatusCard();
        }
    }

    private void refreshFromPreferences() {
        if (mPrefs == null || mEnabled == null) return;
        boolean enabled = mPrefs.getBoolean(KEY_ENABLE, false);
        if (mEnabled.isChecked() != enabled) mEnabled.setChecked(enabled);
        if (mPerAppEnable != null) {
            mPerAppEnable.setChecked(PerAppBypassStore.isEnabled(getActivity()));
        }
        if (mPerApp != null) {
            boolean perAppEnabled = PerAppBypassStore.isEnabled(getActivity());
            mPerApp.setEnabled(perAppEnabled);
            int perAppCount = perAppEnabled ? PerAppBypassStore.count(getActivity()) : 0;
            mPerApp.setSummary(perAppCount == 0
                    ? getString(R.string.bypass_per_app_summary_none)
                    : getString(R.string.bypass_per_app_summary_count, perAppCount));
        }
        refreshStatusCard();
    }

    private void refreshStatusCard() {
        if (mPrefs == null || mStatusCard == null) return;
        mStatusCard.setStatusSummaries(
                mPrefs.getString(BypassChargingService.PREF_STATUS_MESSAGE,
                        getString(R.string.bypass_status_checking)),
                mPrefs.getString(BypassChargingService.PREF_STATUS_CHARGER,
                        getString(R.string.bypass_status_checking)),
                mPrefs.getString(BypassChargingService.PREF_STATUS_COMMAND,
                        getString(R.string.bypass_status_checking)),
                mPrefs.getString(BypassChargingService.PREF_STATUS_POWER_PATH,
                        getString(R.string.bypass_status_checking)),
                mPrefs.getString(BypassChargingService.PREF_STATUS_CURRENT_LIMIT,
                        getString(R.string.bypass_status_checking)),
                mPrefs.getString(BypassChargingService.PREF_STATUS_BATTERY_CURRENT,
                        getString(R.string.bypass_status_checking)),
                mPrefs.getString(BypassChargingService.PREF_STATUS_PUMP,
                        getString(R.string.bypass_status_checking)),
                mPrefs.getString(BypassChargingService.PREF_STATUS_INPUT,
                        getString(R.string.bypass_status_checking)));
    }

    private void requestServiceRefresh() {
        mHandler.removeCallbacks(mStartService);
        mHandler.post(mStartService);
    }

    private void rollbackUnavailableServiceStart(Context context) {
        // The controller already applied the state; keep the preference and tile in sync.
        boolean enabled = mPrefs.getBoolean(KEY_ENABLE, false);
        if (!enabled) {
            ChargeController.onPowerDisconnected(context);
        }
    }

    private static void refreshTile(Context context) {
        TileService.requestListeningState(context,
                new ComponentName(context, BypassChargingTileService.class));
    }
}
