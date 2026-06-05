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

import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.graphics.Color;
import java.util.Locale;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

public class ActiveNetworksFragment extends Fragment {
    private NetworkViewModel mViewModel;
    private RequestAdapter mAdapter;

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_active_networks, container, false);

        mViewModel = new ViewModelProvider(requireActivity()).get(NetworkViewModel.class);

        RecyclerView rvSessions = view.findViewById(R.id.rv_sessions);
        rvSessions.setLayoutManager(new LinearLayoutManager(getContext()));
        mAdapter = new RequestAdapter();
        rvSessions.setAdapter(mAdapter);

        mViewModel
                .getFilteredSystemNetworks()
                .observe(getViewLifecycleOwner(), networks -> mAdapter.setSystemItems(networks));

        mViewModel
                .getLiveSliceInfo()
                .observe(getViewLifecycleOwner(), info -> mAdapter.setSliceStats(info));

        return view;
    }

    private interface OnItemClickListener {
        void onReleaseClick(Models.SystemNetworkItem item);

        void onPingClick(Models.SystemNetworkItem item);

        void onHttpClick(Models.SystemNetworkItem item);
    }

    private class RequestAdapter extends RecyclerView.Adapter<RequestViewHolder>
            implements OnItemClickListener {
        private List<Models.SystemNetworkItem> mItems = new ArrayList<>();
        private SliceInfo mCurrentSliceStats = null;

        void setSliceStats(SliceInfo info) {
            this.mCurrentSliceStats = info;
            if (info != null) {
                for (int i = 0; i < mItems.size(); i++) {
                    Models.SystemNetworkItem item = mItems.get(i);
                    if (item.linkProperties != null
                            && item.linkProperties.getInterfaceName() != null
                            && item.linkProperties.getInterfaceName().equals(info.getIface())) {
                        notifyItemChanged(i);
                        break;
                    }
                }
            } else {
                notifyDataSetChanged();
            }
        }

        private boolean isSlicingNetwork(Models.SystemNetworkItem item) {
            if (item == null) return false;
            if (item.capabilities != null) {
                NetworkCapabilities nc = item.capabilities;
                return nc.hasCapability(
                                NetworkCapabilities
                                        .NET_CAPABILITY_PRIORITIZE_UNIFIED_COMMUNICATIONS)
                        || nc.hasCapability(
                                NetworkCapabilities.NET_CAPABILITY_PRIORITIZE_LATENCY)
                        || nc.hasCapability(
                                NetworkCapabilities.NET_CAPABILITY_PRIORITIZE_BANDWIDTH)
                        || nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_ENTERPRISE);
            }
            if (item.sessionController != null) {
                List<Integer> caps = item.sessionController.getCapabilities();
                if (caps != null) {
                    return caps.contains(
                                    NetworkCapabilities
                                            .NET_CAPABILITY_PRIORITIZE_UNIFIED_COMMUNICATIONS)
                            || caps.contains(
                                    NetworkCapabilities.NET_CAPABILITY_PRIORITIZE_LATENCY)
                            || caps.contains(
                                    NetworkCapabilities.NET_CAPABILITY_PRIORITIZE_BANDWIDTH)
                            || caps.contains(NetworkCapabilities.NET_CAPABILITY_ENTERPRISE);
                }
            }
            return false;
        }

        private String formatBytes(long bytes) {
            if (bytes < 1024) return bytes + " B";
            int exp = (int) (Math.log((double) bytes) / Math.log(1024));
            char pre = "KMGTPE".charAt(exp - 1);
            return String.format(Locale.getDefault(), "%.1f %cB", bytes / Math.pow(1024, exp), pre);
        }

        void setSystemItems(List<Models.SystemNetworkItem> items) {
            this.mItems = items;
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public RequestViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v =
                    LayoutInflater.from(parent.getContext())
                            .inflate(R.layout.item_capability, parent, false);
            return new RequestViewHolder(v, this);
        }

        @Override
        public void onBindViewHolder(@NonNull RequestViewHolder holder, int position) {
            Models.SystemNetworkItem item = mItems.get(position);
            holder.mItem = item;

            if (item.network != null) {
                holder.mTvNetId.setText("NetId: " + item.network.getNetId());
            } else {
                holder.mTvNetId.setText("NetId: PENDING");
            }

            if (item.linkProperties != null) {
                holder.mTvInterface.setText("Iface: " + item.linkProperties.getInterfaceName());
            } else {
                holder.mTvInterface.setText("Iface: N/A");
            }

            List<String> capNames = new java.util.ArrayList<>();
            int repCap = -1;
            if (item.capabilities != null) {
                if (item.capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                    capNames.add("INTERNET");
                    repCap = NetworkCapabilities.NET_CAPABILITY_INTERNET;
                }
                if (item.capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_IMS)) {
                    capNames.add("IMS");
                    if (repCap == -1) repCap = NetworkCapabilities.NET_CAPABILITY_IMS;
                }
                if (item.capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_MMS)) {
                    capNames.add("MMS");
                    if (repCap == -1) repCap = NetworkCapabilities.NET_CAPABILITY_MMS;
                }
                if (item.capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_SUPL)) {
                    capNames.add("SUPL");
                    if (repCap == -1) repCap = NetworkCapabilities.NET_CAPABILITY_SUPL;
                }
                if (item.capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_DUN)) {
                    capNames.add("DUN");
                    if (repCap == -1) repCap = NetworkCapabilities.NET_CAPABILITY_DUN;
                }
                if (item.capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_FOTA)) {
                    capNames.add("FOTA");
                    if (repCap == -1) repCap = NetworkCapabilities.NET_CAPABILITY_FOTA;
                }
                if (item.capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_CBS)) {
                    capNames.add("CBS");
                    if (repCap == -1) repCap = NetworkCapabilities.NET_CAPABILITY_CBS;
                }
                if (item.capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_RCS)) {
                    capNames.add("RCS");
                    if (repCap == -1) repCap = NetworkCapabilities.NET_CAPABILITY_RCS;
                }
                if (item.capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_XCAP)) {
                    capNames.add("XCAP");
                    if (repCap == -1) repCap = NetworkCapabilities.NET_CAPABILITY_XCAP;
                }
                if (item.capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_EIMS)) {
                    capNames.add("EIMS");
                    if (repCap == -1) repCap = NetworkCapabilities.NET_CAPABILITY_EIMS;
                }
                if (item.capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_MCX)) {
                    capNames.add("MCX");
                    if (repCap == -1) repCap = NetworkCapabilities.NET_CAPABILITY_MCX;
                }
                if (item.capabilities.hasCapability(
                        NetworkCapabilities.NET_CAPABILITY_ENTERPRISE)) {
                    capNames.add("ENTERPRISE");
                    if (repCap == -1) {
                        repCap = NetworkCapabilities.NET_CAPABILITY_ENTERPRISE;
                    }
                }
                if (item.capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VSIM)) {
                    capNames.add("VSIM");
                    if (repCap == -1) repCap = NetworkCapabilities.NET_CAPABILITY_VSIM;
                }
                if (item.capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_BIP)) {
                    capNames.add("BIP");
                    if (repCap == -1) repCap = NetworkCapabilities.NET_CAPABILITY_BIP;
                }
                if (item.capabilities.hasCapability(
                        NetworkCapabilities.NET_CAPABILITY_PRIORITIZE_LATENCY)) {
                    capNames.add("PRIORITIZE_LATENCY");
                    if (repCap == -1) {
                        repCap = NetworkCapabilities.NET_CAPABILITY_PRIORITIZE_LATENCY;
                    }
                }
                if (item.capabilities.hasCapability(
                        NetworkCapabilities.NET_CAPABILITY_PRIORITIZE_BANDWIDTH)) {
                    capNames.add("PRIORITIZE_BANDWIDTH");
                    if (repCap == -1) {
                        repCap = NetworkCapabilities.NET_CAPABILITY_PRIORITIZE_BANDWIDTH;
                    }
                }
                if (item.capabilities.hasCapability(
                        NetworkCapabilities.NET_CAPABILITY_PRIORITIZE_UNIFIED_COMMUNICATIONS)) {
                    capNames.add("PRIORITIZE_UNIFIED_COMMUNICATIONS");
                    if (repCap == -1) {
                        repCap =
                                NetworkCapabilities
                                        .NET_CAPABILITY_PRIORITIZE_UNIFIED_COMMUNICATIONS;
                    }
                }

                if (capNames.isEmpty()) {
                    holder.mTvCapName.setText("UNKNOWN");
                } else {
                    holder.mTvCapName.setText(String.join("/", capNames));
                }

                switch (repCap) {
                    case NetworkCapabilities.NET_CAPABILITY_INTERNET ->
                            holder.mIvCapIcon.setImageResource(R.drawable.ic_cap_internet);
                    case NetworkCapabilities.NET_CAPABILITY_MMS ->
                            holder.mIvCapIcon.setImageResource(R.drawable.ic_cap_mms);
                    case NetworkCapabilities.NET_CAPABILITY_SUPL ->
                            holder.mIvCapIcon.setImageResource(R.drawable.ic_cap_supl);
                    case NetworkCapabilities.NET_CAPABILITY_DUN ->
                            holder.mIvCapIcon.setImageResource(R.drawable.ic_cap_dun);
                    case NetworkCapabilities.NET_CAPABILITY_FOTA ->
                            holder.mIvCapIcon.setImageResource(R.drawable.ic_cap_fota);
                    case NetworkCapabilities.NET_CAPABILITY_IMS ->
                            holder.mIvCapIcon.setImageResource(R.drawable.ic_cap_ims);
                    case NetworkCapabilities.NET_CAPABILITY_CBS ->
                            holder.mIvCapIcon.setImageResource(R.drawable.ic_cap_cbs);
                    case NetworkCapabilities.NET_CAPABILITY_RCS ->
                            holder.mIvCapIcon.setImageResource(R.drawable.ic_cap_rcs);
                    case NetworkCapabilities.NET_CAPABILITY_PRIORITIZE_LATENCY ->
                            holder.mIvCapIcon.setImageResource(R.drawable.ic_cap_latency);
                    case NetworkCapabilities.NET_CAPABILITY_PRIORITIZE_BANDWIDTH ->
                            holder.mIvCapIcon.setImageResource(R.drawable.ic_cap_bandwidth);
                    case NetworkCapabilities.NET_CAPABILITY_ENTERPRISE ->
                            holder.mIvCapIcon.setImageResource(R.drawable.ic_cap_enterprise);
                    case NetworkCapabilities.NET_CAPABILITY_EIMS ->
                            holder.mIvCapIcon.setImageResource(R.drawable.ic_cap_eims);
                    case NetworkCapabilities.NET_CAPABILITY_MCX ->
                            holder.mIvCapIcon.setImageResource(R.drawable.ic_cap_mcx);
                    case NetworkCapabilities.NET_CAPABILITY_VSIM ->
                            holder.mIvCapIcon.setImageResource(R.drawable.ic_cap_vsim);
                    case NetworkCapabilities.NET_CAPABILITY_BIP ->
                            holder.mIvCapIcon.setImageResource(R.drawable.ic_cap_bip);
                    case NetworkCapabilities.NET_CAPABILITY_XCAP ->
                            holder.mIvCapIcon.setImageResource(R.drawable.ic_cap_xcap);
                    case NetworkCapabilities.NET_CAPABILITY_PRIORITIZE_UNIFIED_COMMUNICATIONS ->
                            holder.mIvCapIcon.setImageResource(R.drawable.ic_cap_unified);
                    default ->
                            holder.mIvCapIcon.setImageResource(
                                    android.R.drawable.ic_menu_info_details);
                }

                List<String> transNames = new java.util.ArrayList<>();
                boolean isIwlan = false;
                if (item.linkProperties != null && item.linkProperties.getInterfaceName() != null) {
                    String iface = item.linkProperties.getInterfaceName();
                    if (iface.startsWith("iwlan") || iface.startsWith("ipsec")) {
                        isIwlan = true;
                    }
                }
                if (item.capabilities.hasTransport(5)) {
                    isIwlan = true;
                }

                if (isIwlan) {
                    transNames.add("IWLAN");
                } else {
                    if (item.capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                        transNames.add("CELLULAR");
                    }
                    if (item.capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                        transNames.add("WIFI");
                    }
                }

                if (transNames.isEmpty()) {
                    transNames.add("UNKNOWN");
                }
                holder.mTvStatus.setText(String.join("/", transNames));
            } else if (item.sessionController != null) {
                List<Integer> caps = item.sessionController.getCapabilities();
                holder.mTvCapName.setText(mViewModel.getReadableCaps(caps));
                holder.mTvStatus.setText("PENDING");
                holder.mIvCapIcon.setImageResource(android.R.drawable.ic_menu_info_details);
            } else {
                holder.mTvCapName.setText("N/A");
                holder.mTvStatus.setText("N/A");
                holder.mIvCapIcon.setImageResource(android.R.drawable.ic_menu_info_details);
            }

            holder.mLayoutExpansion.setVisibility(item.isExpanded ? View.VISIBLE : View.GONE);
            holder.mIvArrow.setImageResource(
                    item.isExpanded ? R.drawable.ic_chevron_up : R.drawable.ic_chevron_down);

            holder.itemView.setOnClickListener(
                    v -> {
                        item.isExpanded = !item.isExpanded;
                        notifyItemChanged(holder.getAdapterPosition());
                    });

            String td = item.tdInfo;
            if (td != null && !td.equals("[N/A]")) {
                String dnn = extractField(td, "DNN=");
                String osAppId = extractField(td, "OS_APP=");
                String connCap = extractField(td, "CONN_CAP=");

                updateRow(holder.mLayoutDnn, holder.mTvDnnValue, dnn);
                updateRow(holder.mLayoutOsappid, holder.mTvOsappidValue, osAppId);
                updateRow(holder.mLayoutConnCap, holder.mTvConnCapValue, connCap);

                if (dnn == null && osAppId == null && connCap == null) {
                    holder.mLayoutDnn.setVisibility(View.VISIBLE);
                    holder.mTvDnnValue.setText("Raw: " + td);
                }
            } else {
                holder.mLayoutDnn.setVisibility(View.VISIBLE);
                holder.mTvDnnValue.setText("N/A");
                holder.mLayoutOsappid.setVisibility(View.GONE);
                holder.mLayoutConnCap.setVisibility(View.GONE);
            }

            StringBuilder sb = new StringBuilder();

            if (item.isOwnRequest) {
                String sessionId = null;
                if (item.sessionController != null) {
                    sessionId = item.sessionController.getSessionId();
                } else if (item.network != null) {
                    sessionId = mViewModel.findSessionIdByNetwork(item.network);
                }
                if (sessionId != null) {
                    NetworkSessionController controller = mViewModel.findSessionById(sessionId);
                    if (controller != null) {
                        String logs = controller.getJoinedLogs().getValue();
                        if (logs != null && !logs.isEmpty()) {
                            sb.append(logs);
                        }
                        if (item.showTerminal) {
                            holder.mLayoutTerminal.setVisibility(View.VISIBLE);
                        } else {
                            holder.mLayoutTerminal.setVisibility(View.GONE);
                        }
                    }
                }
            } else {
                holder.mLayoutTerminal.setVisibility(View.GONE);
            }

            holder.mTvLog.setText(sb.toString());
            holder.mTvLog.post(
                    () -> {
                        if (holder.mTvLog.getLayout() != null) {
                            int scrollAmount =
                                    holder.mTvLog
                                                    .getLayout()
                                                    .getLineTop(holder.mTvLog.getLineCount())
                                            - holder.mTvLog.getHeight();
                            if (scrollAmount > 0) {
                                holder.mTvLog.scrollTo(0, scrollAmount);
                            }
                        }
                    });

            if (item.isOwnRequest) {
                holder.mLayoutNetworkControls.setVisibility(View.VISIBLE);
                holder.mBtnRelease.setVisibility(View.VISIBLE);

                holder.mBtnPing.setVisibility(View.VISIBLE);
                holder.mBtnHttp.setVisibility(View.VISIBLE);

                boolean isConnected = item.network != null;
                holder.mBtnPing.setEnabled(isConnected);
                holder.mBtnHttp.setEnabled(isConnected);
            } else {
                holder.mLayoutNetworkControls.setVisibility(View.GONE);
                holder.mBtnRelease.setVisibility(View.GONE);
                holder.mBtnPing.setVisibility(View.GONE);
                holder.mBtnHttp.setVisibility(View.GONE);
            }

            // Slicing Monitor Consumers Integration
            holder.mLayoutConsumersList.removeAllViews();
            holder.mLayoutSliceConsumersSection.setVisibility(View.GONE);

            if (isSlicingNetwork(item)) {
                holder.mLayoutSliceConsumersSection.setVisibility(View.VISIBLE);

                Boolean running = mViewModel.getIsMonitorServiceRunning().getValue();
                boolean isRunning = running != null && running;

                if (!isRunning) {
                    holder.mLayoutMonitorCta.setVisibility(View.VISIBLE);
                    holder.mLayoutConsumersList.setVisibility(View.GONE);
                    holder.mBtnMonitorCta.setOnClickListener(v -> mViewModel.startSliceMonitor());
                } else {
                    holder.mLayoutMonitorCta.setVisibility(View.GONE);
                    holder.mLayoutConsumersList.setVisibility(View.VISIBLE);

                    String cardIface = item.linkProperties != null
                            ? item.linkProperties.getInterfaceName() : null;
                    boolean isActiveStatsForThisIface = cardIface != null
                            && mCurrentSliceStats != null
                            && cardIface.equals(mCurrentSliceStats.getIface());

                    if (isActiveStatsForThisIface) {
                        List<AppUsage> apps = mCurrentSliceStats.getAppUsages();
                        if (apps != null && !apps.isEmpty()) {
                            long sumAppBytes = 0;
                            for (AppUsage app : apps) {
                                sumAppBytes += app.getRxBytes() + app.getTxBytes();
                            }

                            LayoutInflater inflater = LayoutInflater.from(
                                    holder.itemView.getContext());
                            PackageManager pm = holder.itemView.getContext().getPackageManager();

                            for (AppUsage app : apps) {
                                View appRow = inflater.inflate(
                                        R.layout.item_app_usage_row,
                                        holder.mLayoutConsumersList,
                                        false);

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

                                int percentage = sumAppBytes > 0
                                        ? (int) ((appBytes * 100) / sumAppBytes) : 0;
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

                                holder.mLayoutConsumersList.addView(appRow);
                            }
                        } else {
                            TextView tvEmpty = new TextView(holder.itemView.getContext());
                            tvEmpty.setText(
                                    "Active monitoring. Waiting for slice package traffic...");
                            tvEmpty.setTextColor(Color.GRAY);
                            tvEmpty.setTextSize(12);
                            tvEmpty.setPadding(0, 8, 0, 8);
                            holder.mLayoutConsumersList.addView(tvEmpty);
                        }
                    } else {
                        TextView tvWaiting = new TextView(holder.itemView.getContext());
                        tvWaiting.setText(
                                "Active monitoring. Waiting for active slice interface...");
                        tvWaiting.setTextColor(Color.GRAY);
                        tvWaiting.setTextSize(12);
                        tvWaiting.setPadding(0, 8, 0, 8);
                        holder.mLayoutConsumersList.addView(tvWaiting);
                    }
                }
            }
        }

        @Override
        public void onReleaseClick(Models.SystemNetworkItem item) {
            String sessionId = getSessionId(item);
            if (sessionId != null) {
                mViewModel.removeSession(sessionId);
            }
        }

        @Override
        public void onPingClick(Models.SystemNetworkItem item) {
            String sessionId = getSessionId(item);
            if (sessionId != null) {
                item.showTerminal = true;
                int position = mItems.indexOf(item);
                if (position != -1) {
                    notifyItemChanged(position);
                }
                mViewModel.dispatchPingTest(sessionId);
            }
        }

        @Override
        public void onHttpClick(Models.SystemNetworkItem item) {
            String sessionId = getSessionId(item);
            if (sessionId != null) {
                item.showTerminal = true;
                int position = mItems.indexOf(item);
                if (position != -1) {
                    notifyItemChanged(position);
                }
                mViewModel.dispatchHttpTest(sessionId);
            }
        }

        private String getSessionId(Models.SystemNetworkItem item) {
            if (item.sessionController != null) {
                return item.sessionController.getSessionId();
            } else if (item.network != null) {
                return mViewModel.findSessionIdByNetwork(item.network);
            }
            return null;
        }

        @Override
        public int getItemCount() {
            return mItems.size();
        }
    }

    private static class RequestViewHolder extends RecyclerView.ViewHolder {
        private final ImageView mIvCapIcon;
        private final TextView mTvCapName;
        private final TextView mTvNetId;
        private final TextView mTvInterface;
        private final TextView mTvStatus;
        private final ImageView mIvArrow;
        private final View mLayoutExpansion;
        private final TextView mTvLog;
        private final Button mBtnRelease;
        private final Button mBtnPing;
        private final Button mBtnHttp;
        private final View mLayoutNetworkControls;
        private final View mLayoutTerminal;

        private final View mLayoutDnn;
        private final TextView mTvDnnValue;
        private final View mLayoutOsappid;
        private final TextView mTvOsappidValue;
        private final View mLayoutConnCap;
        private final TextView mTvConnCapValue;

        // Slice monitor view fields
        private final View mLayoutSliceConsumersSection;
        private final LinearLayout mLayoutConsumersList;
        private final View mLayoutMonitorCta;
        private final Button mBtnMonitorCta;

        Models.SystemNetworkItem mItem;

        RequestViewHolder(View v, OnItemClickListener listener) {
            super(v);
            mIvCapIcon = v.findViewById(R.id.iv_cap_icon);
            mTvCapName = v.findViewById(R.id.tv_cap_name);
            mTvNetId = v.findViewById(R.id.tv_net_id);
            mTvInterface = v.findViewById(R.id.tv_interface);
            mTvStatus = v.findViewById(R.id.tv_status);
            mIvArrow = v.findViewById(R.id.iv_arrow);
            mLayoutExpansion = v.findViewById(R.id.layout_expansion);
            mTvLog = v.findViewById(R.id.tv_terminal_log);
            mTvLog.setMovementMethod(android.text.method.ScrollingMovementMethod.getInstance());
            mTvLog.setOnTouchListener(
                    (view, event) -> {
                        view.getParent().requestDisallowInterceptTouchEvent(true);
                        return false;
                    });
            mBtnRelease = v.findViewById(R.id.btn_release);
            mBtnPing = v.findViewById(R.id.btn_ping);
            mBtnHttp = v.findViewById(R.id.btn_http);
            mLayoutNetworkControls = v.findViewById(R.id.layout_network_controls_section);
            mLayoutTerminal = v.findViewById(R.id.layout_terminal);

            mLayoutDnn = v.findViewById(R.id.layout_dnn);
            mTvDnnValue = v.findViewById(R.id.tv_dnn_value);
            mLayoutOsappid = v.findViewById(R.id.layout_osappid);
            mTvOsappidValue = v.findViewById(R.id.tv_osappid_value);
            mLayoutConnCap = v.findViewById(R.id.layout_conn_cap);
            mTvConnCapValue = v.findViewById(R.id.tv_conn_cap_value);

            // Bind slice monitor overlay views
            mLayoutSliceConsumersSection = v.findViewById(R.id.layout_slice_consumers_section);
            mLayoutConsumersList = v.findViewById(R.id.layout_consumers_list);
            mLayoutMonitorCta = v.findViewById(R.id.layout_monitor_cta);
            mBtnMonitorCta = v.findViewById(R.id.btn_monitor_cta);

            mBtnRelease.setOnClickListener(
                    view -> {
                        if (mItem != null) {
                            listener.onReleaseClick(mItem);
                        }
                    });
            mBtnPing.setOnClickListener(
                    view -> {
                        if (mItem != null) {
                            listener.onPingClick(mItem);
                        }
                    });
            mBtnHttp.setOnClickListener(
                    view -> {
                        if (mItem != null) {
                            listener.onHttpClick(mItem);
                        }
                    });
        }
    }

    private static String extractField(String td, String prefix) {
        int start = td.indexOf(prefix);
        if (start == -1) return null;
        start += prefix.length();
        int end = td.indexOf(",", start);
        if (end == -1) {
            end = td.indexOf("]", start);
        }
        if (end == -1) {
            end = td.length();
        }
        String value = td.substring(start, end).trim();
        return value.isEmpty() ? null : value;
    }

    private static void updateRow(View layout, TextView textView, String value) {
        if (value != null) {
            layout.setVisibility(View.VISIBLE);
            textView.setText(value);
        } else {
            layout.setVisibility(View.GONE);
        }
    }
}
