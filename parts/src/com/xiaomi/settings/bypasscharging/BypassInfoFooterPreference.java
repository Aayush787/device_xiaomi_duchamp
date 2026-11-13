/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.bypasscharging;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;

import com.xiaomi.settings.R;

public class BypassInfoFooterPreference extends Preference {

    public BypassInfoFooterPreference(Context context, AttributeSet attrs) {
        this(context, attrs, androidx.preference.R.attr.preferenceStyle);
    }

    public BypassInfoFooterPreference(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        setLayoutResource(R.layout.preference_bypass_info_footer);
        setPersistent(false);
        setSelectable(false);
    }

    @Override
    public void onBindViewHolder(PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        holder.setDividerAllowedAbove(false);
        holder.setDividerAllowedBelow(false);
        View root = holder.itemView;
        TextView text = root.findViewById(R.id.bypass_info_footer_text);
        text.setText(getTitle());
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
