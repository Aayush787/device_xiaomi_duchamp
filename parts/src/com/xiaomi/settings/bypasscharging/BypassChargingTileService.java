/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.bypasscharging;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

import androidx.preference.PreferenceManager;

import com.xiaomi.settings.R;
import com.xiaomi.settings.turbocharging.ChargeController;
import com.xiaomi.settings.turbocharging.ChargingUtils;
import com.xiaomi.settings.turbocharging.PerAppBypassStore;

public class BypassChargingTileService extends TileService {

    public static void refresh(Context context) {
        requestListeningState(context,
                new ComponentName(context, BypassChargingTileService.class));
    }

    @Override
    public void onStartListening() {
        super.onStartListening();
        updateTile();
    }

    @Override
    public void onClick() {
        super.onClick();
        // Toggle the intent, not the hardware node: the MTK current_cmd node is
        // committed by the charger thread asynchronously, so its read-back can
        // lag the write by several seconds. Deriving the target from the node
        // made the tile sit in "Off" for 5-6 seconds before flipping.
        boolean enabled = ChargeController.isBypassWanted(this);
        boolean newEnabled = !enabled;
        if (newEnabled && !ChargingUtils.isUsbOnline(this)) {
            android.widget.Toast.makeText(this, R.string.bypass_tile_toast_plug_in,
                    android.widget.Toast.LENGTH_SHORT).show();
            updateTile();
            return;
        }
        // The controller persists the preference and applies the hardware state
        // off the UI thread, so the tile flips on the intent immediately.
        ChargeController.setBypassAsync(this, newEnabled);
        if (startService(new Intent(this, BypassChargingService.class)
                .setAction(BypassChargingService.ACTION_REFRESH)) == null) {
            // Status publisher unavailable; just refresh the tile from the current state.
            BypassChargingTileService.refresh(this);
        }
        updateTile();
    }

    private void updateTile() {
        // The tile reflects the intent (manual pref or per-app auto-intent) and
        // the live charger state; the node read-back is only a verification
        // signal published later by the status service.
        boolean enabled = ChargeController.isBypassWanted(this);
        boolean connected = ChargingUtils.isUsbOnline(this);
        String mode = PreferenceManager.getDefaultSharedPreferences(this)
                .getString(BypassChargingService.PREF_SESSION_STATE,
                        BypassChargingService.SESSION_IDLE);
        boolean perApp = PerAppBypassStore.isAutoActive(this);

        Tile tile = getQsTile();
        if (tile == null) return;

        tile.setIcon(Icon.createWithResource(this, R.drawable.ic_bypass_charging));
        if (!enabled) {
            tile.setState(Tile.STATE_INACTIVE);
            tile.setSubtitle(getString(R.string.bypass_tile_off));
        } else if (!connected) {
            tile.setState(Tile.STATE_INACTIVE);
            tile.setSubtitle(getString(R.string.bypass_tile_waiting));
        } else if (BypassChargingService.SESSION_ACTIVE.equals(mode)) {
            tile.setState(Tile.STATE_ACTIVE);
            tile.setSubtitle(getString(perApp
                    ? R.string.bypass_tile_active_per_app
                    : R.string.bypass_tile_active));
        } else {
            // Command written, hardware verification still pending.
            tile.setState(Tile.STATE_ACTIVE);
            tile.setSubtitle(getString(R.string.bypass_tile_checking));
        }
        tile.updateTile();
    }
}
