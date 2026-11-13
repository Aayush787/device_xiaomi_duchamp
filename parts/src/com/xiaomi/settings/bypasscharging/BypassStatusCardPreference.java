/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.bypasscharging;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;

import com.xiaomi.settings.R;

public class BypassStatusCardPreference extends Preference {

    private static final int ROW_COUNT = 8;
    private final String[] mTitles = new String[ROW_COUNT];
    private final String[] mSummaries = new String[ROW_COUNT];
    private final int[] mTitleIds = {
            R.id.bypass_status_title_0,
            R.id.bypass_status_title_1,
            R.id.bypass_status_title_2,
            R.id.bypass_status_title_3,
            R.id.bypass_status_title_4,
            R.id.bypass_status_title_5,
            R.id.bypass_status_title_6,
            R.id.bypass_status_title_7
    };
    private final int[] mSummaryIds = {
            R.id.bypass_status_summary_0,
            R.id.bypass_status_summary_1,
            R.id.bypass_status_summary_2,
            R.id.bypass_status_summary_3,
            R.id.bypass_status_summary_4,
            R.id.bypass_status_summary_5,
            R.id.bypass_status_summary_6,
            R.id.bypass_status_summary_7
    };

    public BypassStatusCardPreference(Context context, AttributeSet attrs) {
        this(context, attrs, androidx.preference.R.attr.preferenceStyle);
    }

    public BypassStatusCardPreference(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        setLayoutResource(R.layout.preference_bypass_status_card);
        setPersistent(false);
        setSelectable(false);
        mTitles[0] = context.getString(R.string.bypass_status_overall_title);
        mTitles[1] = context.getString(R.string.bypass_status_charger_title);
        mTitles[2] = context.getString(R.string.bypass_status_command_title);
        mTitles[3] = context.getString(R.string.bypass_status_power_path_title);
        mTitles[4] = context.getString(R.string.bypass_status_current_limit_title);
        mTitles[5] = context.getString(R.string.bypass_status_battery_current_title);
        mTitles[6] = context.getString(R.string.bypass_status_pump_title);
        mTitles[7] = context.getString(R.string.bypass_status_input_title);
        for (int i = 0; i < ROW_COUNT; i++) {
            mSummaries[i] = context.getString(R.string.bypass_status_checking);
        }
    }

    public void setStatusSummaries(String overall, String charger, String command,
            String powerPath, String currentLimit, String batteryCurrent,
            String pump, String input) {
        String[] values = {overall, charger, command, powerPath, currentLimit,
                batteryCurrent, pump, input};
        boolean changed = false;
        for (int i = 0; i < ROW_COUNT; i++) {
            String next = values[i] != null ? values[i] : "";
            if (!next.equals(mSummaries[i])) {
                mSummaries[i] = next;
                changed = true;
            }
        }
        if (changed) notifyChanged();
    }

    @Override
    public void onBindViewHolder(PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        holder.setDividerAllowedAbove(false);
        holder.setDividerAllowedBelow(false);
        View root = holder.itemView;
        for (int i = 0; i < ROW_COUNT; i++) {
            TextView title = root.findViewById(mTitleIds[i]);
            TextView summary = root.findViewById(mSummaryIds[i]);
            title.setText(mTitles[i]);
            summary.setText(mSummaries[i]);
        }
        ImageView overallIcon = root.findViewById(R.id.bypass_status_icon_0);
        String overall = mSummaries[0];
        if (overall.startsWith("Verified")) {
            overallIcon.setImageResource(R.drawable.ic_bypass_status_ok);
        } else if (overall.startsWith("Blocked") || overall.contains("unavailable")
                || overall.contains("could not")) {
            overallIcon.setImageResource(R.drawable.ic_bypass_status_error);
        } else {
            overallIcon.setImageResource(R.drawable.ic_bypass_status_info);
        }
        applyCardMargins(root);
        root.setClipToOutline(true);
    }

    private void applyCardMargins(View root) {
        float density = getContext().getResources().getDisplayMetrics().density;
        ViewGroup.LayoutParams raw = root.getLayoutParams();
        if (raw instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) raw;
            int side = Math.round(16 * density);
            int vertical = Math.round(5 * density);
            margins.setMarginStart(side);
            margins.setMarginEnd(side);
            margins.topMargin = vertical;
            margins.bottomMargin = vertical;
            root.setLayoutParams(margins);
        }
    }
}
