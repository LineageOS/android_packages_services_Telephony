/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.phone.testapps.testnetworkrequestapp;

import android.app.AlertDialog;
import android.app.AppOpsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.cardview.widget.CardView;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import java.util.List;
import java.util.Locale;

public class SliceMonitorFragment extends Fragment {
    private static final String TAG = "SliceMonitorFrag";
    private NetworkViewModel mViewModel;

    // View targets
    private TextView mTvServiceStatus;
    private TextView mTvServiceDescription;
    private Button mBtnStartMonitor;
    private Button mBtnStopMonitor;
    private Button mBtnStartSim;
    private Button mBtnStopSim;

    // Real-time View targets
    private TextView mTvRealTimeHeader;
    private CardView mCardRealTime;
    private TextView mTvRealTimeIface;
    private TextView mTvRealTimeWaitingPlaceholder;
    private View mLayoutRealTimeStatsContainer;
    private TextView mTvRealTimeTotal;
    private TextView mTvRealTimeSplit;
    private LinearLayout mLayoutRealTimeAppsContainer;

    // History View targets
    private View mLayoutHistoryHeader;
    private CardView mCardLastSession;
    private TextView mTvHistoryIface;
    private TextView mTvHistoryTotal;
    private TextView mTvHistorySplit;
    private LinearLayout mLayoutHistoryAppsContainer;
    private Button mBtnClearHistory;

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_slice_monitor, container, false);

        mViewModel = new ViewModelProvider(requireActivity()).get(NetworkViewModel.class);

        // Find view controllers
        mTvServiceStatus = view.findViewById(R.id.tv_service_status);
        mTvServiceDescription = view.findViewById(R.id.tv_service_description);
        mBtnStartMonitor = view.findViewById(R.id.btn_start_monitor);
        mBtnStopMonitor = view.findViewById(R.id.btn_stop_monitor);
        mBtnStartSim = view.findViewById(R.id.btn_start_sim);
        mBtnStopSim = view.findViewById(R.id.btn_stop_sim);

        // Real-time
        mTvRealTimeHeader = view.findViewById(R.id.tv_real_time_header);
        mCardRealTime = view.findViewById(R.id.card_real_time);
        mTvRealTimeIface = view.findViewById(R.id.tv_real_time_iface);
        mTvRealTimeWaitingPlaceholder = view.findViewById(R.id.tv_real_time_waiting_placeholder);
        mLayoutRealTimeStatsContainer = view.findViewById(R.id.layout_real_time_stats_container);
        mTvRealTimeTotal = view.findViewById(R.id.tv_real_time_total);
        mTvRealTimeSplit = view.findViewById(R.id.tv_real_time_split);
        mLayoutRealTimeAppsContainer = view.findViewById(R.id.layout_real_time_apps_container);

        // History
        mLayoutHistoryHeader = view.findViewById(R.id.layout_history_header);
        mCardLastSession = view.findViewById(R.id.card_last_session);
        mTvHistoryIface = view.findViewById(R.id.tv_history_iface);
        mTvHistoryTotal = view.findViewById(R.id.tv_history_total);
        mTvHistorySplit = view.findViewById(R.id.tv_history_split);
        mLayoutHistoryAppsContainer = view.findViewById(R.id.layout_history_apps_container);
        mBtnClearHistory = view.findViewById(R.id.btn_clear_history);

        // Set control triggers
        mBtnStartMonitor.setOnClickListener(v -> {
            if (!checkOverlayPermission()) {
                showPermissionDialog("Overlay Permission Required",
                        "This app needs overlay permission to display the "
                                + "real-time slice monitor bubble. Please enable "
                                + "'Display over other apps' in Settings.",
                        this::requestOverlayPermission);
            } else if (!checkUsageStatsPermission()) {
                showPermissionDialog("Usage Stats Permission Required",
                        "This app needs usage access permission to track "
                                + "app-specific network traffic. Please enable "
                                + "'Usage Access' in Settings.",
                        this::requestUsageStatsPermission);
            } else {
                mViewModel.startSliceMonitor();
            }
        });
        mBtnStopMonitor.setOnClickListener(v -> mViewModel.stopSliceMonitor());
        mBtnStartSim.setOnClickListener(v -> mViewModel.startSliceSimulation());
        mBtnStopSim.setOnClickListener(v -> mViewModel.stopSliceSimulation());
        mBtnClearHistory.setOnClickListener(v -> mViewModel.clearLastSessionSliceInfo());

        // Wire status updates
        mViewModel.getIsMonitorServiceRunning().observe(
                getViewLifecycleOwner(), running -> updateUiStates());
        mViewModel.getIsSimulationActive().observe(
                getViewLifecycleOwner(), active -> updateUiStates());
        mViewModel.getLiveSliceInfo().observe(getViewLifecycleOwner(), this::updateRealTimeCard);
        mViewModel.getLastSessionSliceInfo().observe(
                getViewLifecycleOwner(), this::updateHistoryCard);

        return view;
    }

    private void updateUiStates() {
        Boolean running = mViewModel.getIsMonitorServiceRunning().getValue();
        Boolean simulated = mViewModel.getIsSimulationActive().getValue();

        boolean isRunning = running != null && running;
        boolean isSimulated = simulated != null && simulated;

        if (isSimulated) {
            mTvServiceStatus.setText("Status: SIMULATING");
            mTvServiceStatus.setTextColor(Color.parseColor("#F57C00")); // Orange
            mTvServiceDescription.setText(
                    "Simulating network slice connection and generating mock traffic data.");
            mBtnStartMonitor.setEnabled(false);
            mBtnStopMonitor.setEnabled(false);
            mBtnStartSim.setEnabled(false);
            mBtnStopSim.setEnabled(true);

            mTvRealTimeHeader.setVisibility(View.VISIBLE);
            mCardRealTime.setVisibility(View.VISIBLE);
        } else if (isRunning) {
            mTvServiceStatus.setText("Status: ON (Listening)");
            mTvServiceStatus.setTextColor(Color.parseColor("#388E3C")); // Green
            mTvServiceDescription.setText(
                    "Listening for active network slices. "
                            + "Connect to a 5G slice to begin tracking.");
            mBtnStartMonitor.setEnabled(false);
            mBtnStopMonitor.setEnabled(true);
            mBtnStartSim.setEnabled(false);
            mBtnStopSim.setEnabled(false);

            mTvRealTimeHeader.setVisibility(View.VISIBLE);
            mCardRealTime.setVisibility(View.VISIBLE);
            // Trigger an initial refresh of real-time card state (shows waiting state)
            updateRealTimeCard(mViewModel.getLiveSliceInfo().getValue());
        } else {
            mTvServiceStatus.setText("Status: OFF (Idle)");
            mTvServiceStatus.setTextColor(Color.GRAY);
            mTvServiceDescription.setText(
                    "The slice monitor is currently idle. Click 'Start Monitor' to start listening"
                            + " for active 5G slices and tracking data.");
            mBtnStartMonitor.setEnabled(true);
            mBtnStopMonitor.setEnabled(false);
            mBtnStartSim.setEnabled(true);
            mBtnStopSim.setEnabled(false);

            mTvRealTimeHeader.setVisibility(View.GONE);
            mCardRealTime.setVisibility(View.GONE);
        }
    }

    private void updateHistoryCard(SliceInfo info) {
        if (info == null) {
            mLayoutHistoryHeader.setVisibility(View.GONE);
            mCardLastSession.setVisibility(View.GONE);
            return;
        }

        mLayoutHistoryHeader.setVisibility(View.VISIBLE);
        mCardLastSession.setVisibility(View.VISIBLE);

        mTvHistoryIface.setText(String.format(
                "Interface: %s (%s) [DISCONNECTED]", info.getIface(), info.getSliceType()));

        long totalBytes = info.getTotalRx() + info.getTotalTx();
        mTvHistoryTotal.setText(String.format("Session Total: %s", formatBytes(totalBytes)));
        mTvHistorySplit.setText(String.format(
                "Rx: %s | Tx: %s", formatBytes(info.getTotalRx()), formatBytes(info.getTotalTx())));

        mLayoutHistoryAppsContainer.removeAllViews();
        List<AppUsage> apps = info.getAppUsages();

        if (apps == null || apps.isEmpty()) {
            TextView tvEmpty = new TextView(getContext());
            tvEmpty.setText("No active package traffic recorded in this session.");
            tvEmpty.setTextColor(Color.GRAY);
            tvEmpty.setTextSize(12);
            tvEmpty.setPadding(0, 16, 0, 0);
            mLayoutHistoryAppsContainer.addView(tvEmpty);
            return;
        }

        long sumAppBytes = 0;
        for (AppUsage app : apps) {
            sumAppBytes += app.getRxBytes() + app.getTxBytes();
        }

        LayoutInflater inflater = LayoutInflater.from(getContext());
        PackageManager pm = requireContext().getPackageManager();

        for (AppUsage app : apps) {
            View appRow = inflater.inflate(
                    R.layout.item_app_usage_row, mLayoutHistoryAppsContainer, false);

            ImageView ivIcon = appRow.findViewById(R.id.iv_app_icon);
            TextView tvName = appRow.findViewById(R.id.tv_app_name);
            TextView tvUid = appRow.findViewById(R.id.tv_app_uid);
            TextView tvVolume = appRow.findViewById(R.id.tv_app_volume);
            TextView tvPercentage = appRow.findViewById(R.id.tv_app_percentage);
            ProgressBar progress = appRow.findViewById(R.id.progress_app_share);

            tvName.setText(app.getAppName());
            tvUid.setText("UID: " + app.getUid());

            long appBytes = app.getRxBytes() + app.getTxBytes();
            tvVolume.setText(formatBytes(appBytes));

            int percentage = sumAppBytes > 0 ? (int) ((appBytes * 100) / sumAppBytes) : 0;
            tvPercentage.setText(percentage + "%");
            progress.setProgress(percentage);

            // Attempt to resolve app icon dynamically from packagelist
            try {
                String[] packages = pm.getPackagesForUid(app.getUid());
                if (packages != null && packages.length > 0) {
                    Drawable icon = pm.getApplicationIcon(packages[0]);
                    ivIcon.setImageDrawable(icon);
                    ivIcon.clearColorFilter();
                } else {
                    ivIcon.setImageResource(android.R.drawable.ic_menu_agenda);
                }
            } catch (Exception e) {
                Log.v(TAG, "Failed to resolve app icon for UID " + app.getUid());
                ivIcon.setImageResource(android.R.drawable.ic_menu_agenda);
            }

            mLayoutHistoryAppsContainer.addView(appRow);
        }
    }

    private void updateRealTimeCard(SliceInfo info) {
        Boolean running = mViewModel.getIsMonitorServiceRunning().getValue();
        boolean isRunning = running != null && running;
        if (!isRunning) {
            mTvRealTimeHeader.setVisibility(View.GONE);
            mCardRealTime.setVisibility(View.GONE);
            return;
        }

        if (info == null) {
            // Show waiting state
            mTvRealTimeIface.setText("Interface: N/A");
            mTvRealTimeIface.setTextColor(Color.GRAY);
            mTvRealTimeWaitingPlaceholder.setVisibility(View.VISIBLE);
            mLayoutRealTimeStatsContainer.setVisibility(View.GONE);
            return;
        }

        // Show active state
        mTvRealTimeWaitingPlaceholder.setVisibility(View.GONE);
        mLayoutRealTimeStatsContainer.setVisibility(View.VISIBLE);

        mTvRealTimeIface.setText(String.format(
                "Interface: %s (%s) [ACTIVE]", info.getIface(), info.getSliceType()));
        mTvRealTimeIface.setTextColor(Color.parseColor("#388E3C")); // Green

        long totalBytes = info.getTotalRx() + info.getTotalTx();
        mTvRealTimeTotal.setText(String.format("Total Traffic: %s", formatBytes(totalBytes)));
        mTvRealTimeSplit.setText(String.format(
                "Rx: %s | Tx: %s", formatBytes(info.getTotalRx()), formatBytes(info.getTotalTx())));

        mLayoutRealTimeAppsContainer.removeAllViews();
        List<AppUsage> apps = info.getAppUsages();

        if (apps == null || apps.isEmpty()) {
            TextView tvEmpty = new TextView(getContext());
            tvEmpty.setText("No active package traffic recorded yet.");
            tvEmpty.setTextColor(Color.GRAY);
            tvEmpty.setTextSize(12);
            tvEmpty.setPadding(0, 16, 0, 0);
            mLayoutRealTimeAppsContainer.addView(tvEmpty);
            return;
        }

        long sumAppBytes = 0;
        for (AppUsage app : apps) {
            sumAppBytes += app.getRxBytes() + app.getTxBytes();
        }

        LayoutInflater inflater = LayoutInflater.from(getContext());
        PackageManager pm = requireContext().getPackageManager();

        for (AppUsage app : apps) {
            View appRow = inflater.inflate(
                    R.layout.item_app_usage_row, mLayoutRealTimeAppsContainer, false);

            ImageView ivIcon = appRow.findViewById(R.id.iv_app_icon);
            TextView tvName = appRow.findViewById(R.id.tv_app_name);
            TextView tvUid = appRow.findViewById(R.id.tv_app_uid);
            TextView tvVolume = appRow.findViewById(R.id.tv_app_volume);
            TextView tvPercentage = appRow.findViewById(R.id.tv_app_percentage);
            ProgressBar progress = appRow.findViewById(R.id.progress_app_share);

            tvName.setText(app.getAppName());
            tvUid.setText("UID: " + app.getUid());

            long appBytes = app.getRxBytes() + app.getTxBytes();
            tvVolume.setText(formatBytes(appBytes));

            int percentage = sumAppBytes > 0 ? (int) ((appBytes * 100) / sumAppBytes) : 0;
            tvPercentage.setText(percentage + "%");
            progress.setProgress(percentage);

            try {
                String[] packages = pm.getPackagesForUid(app.getUid());
                if (packages != null && packages.length > 0) {
                    Drawable icon = pm.getApplicationIcon(packages[0]);
                    ivIcon.setImageDrawable(icon);
                    ivIcon.clearColorFilter();
                } else {
                    ivIcon.setImageResource(android.R.drawable.ic_menu_agenda);
                }
            } catch (Exception e) {
                ivIcon.setImageResource(android.R.drawable.ic_menu_agenda);
            }

            mLayoutRealTimeAppsContainer.addView(appRow);
        }
    }

    private boolean checkOverlayPermission() {
        return Settings.canDrawOverlays(getContext());
    }

    private boolean checkUsageStatsPermission() {
        AppOpsManager appOps = (AppOpsManager) getContext()
                .getSystemService(Context.APP_OPS_SERVICE);
        int mode = appOps.noteOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(), getContext().getPackageName());
        return mode == AppOpsManager.MODE_ALLOWED;
    }

    private void requestOverlayPermission() {
        Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getContext().getPackageName()));
        startActivity(intent);
    }

    private void requestUsageStatsPermission() {
        Intent intent = new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS);
        startActivity(intent);
    }

    private void showPermissionDialog(String title, String message, Runnable onConfirm) {
        new AlertDialog.Builder(getContext())
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("Go to Settings", (dialog, which) -> onConfirm.run())
                .setNegativeButton("Cancel", null)
                .show();
    }

    private String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        int exp = (int) (Math.log((double) bytes) / Math.log(1024));
        char pre = "KMGTPE".charAt(exp - 1);
        return String.format(Locale.getDefault(), "%.1f %cB", bytes / Math.pow(1024, exp), pre);
    }
}
