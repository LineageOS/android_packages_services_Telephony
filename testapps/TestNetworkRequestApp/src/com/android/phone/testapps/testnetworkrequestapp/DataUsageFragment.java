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

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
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
import java.util.Locale;

public class DataUsageFragment extends Fragment {
    private NetworkViewModel mViewModel;
    private DataUsageAdapter mAdapter;

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_data_usage, container, false);

        mViewModel = new ViewModelProvider(requireActivity()).get(NetworkViewModel.class);

        RecyclerView rvUsage = view.findViewById(R.id.rv_data_usage);
        View tvNoData = view.findViewById(R.id.tv_no_data);
        rvUsage.setLayoutManager(new LinearLayoutManager(getContext()));
        mAdapter = new DataUsageAdapter();
        rvUsage.setAdapter(mAdapter);

        view.findViewById(R.id.btn_refresh_usage)
                .setOnClickListener(
                        v -> {
                            mViewModel.fetchAppDataUsage();
                        });

        mViewModel
                .getAppDataUsage()
                .observe(
                        getViewLifecycleOwner(),
                        usage -> {
                            mAdapter.setItems(usage);
                            if (usage.isEmpty()) {
                                tvNoData.setVisibility(View.VISIBLE);
                                rvUsage.setVisibility(View.GONE);
                            } else {
                                tvNoData.setVisibility(View.GONE);
                                rvUsage.setVisibility(View.VISIBLE);
                            }
                        });

        mViewModel
                .getSelectedSlot()
                .observe(
                        getViewLifecycleOwner(),
                        slot -> {
                            mViewModel.fetchAppDataUsage();
                        });

        mViewModel.fetchAppDataUsage();

        return view;
    }

    private static class DataUsageAdapter extends RecyclerView.Adapter<UsageViewHolder> {
        private List<AppUsageItem> mItems = new ArrayList<>();

        void setItems(List<AppUsageItem> items) {
            this.mItems = items;
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public UsageViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v =
                    LayoutInflater.from(parent.getContext())
                            .inflate(R.layout.item_data_usage, parent, false);
            return new UsageViewHolder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull UsageViewHolder holder, int position) {
            AppUsageItem item = mItems.get(position);
            holder.mTvAppName.setText(item.appName);
            holder.mTvPackageName.setText(item.packageName);
            holder.mTvDefaultUsage.setText(formatBytes(item.defaultUsage));
            holder.mTvNonDefaultUsage.setText(formatBytes(item.nonDefaultUsage));

            try {
                android.content.pm.PackageManager pm =
                        holder.itemView.getContext().getPackageManager();
                android.graphics.drawable.Drawable icon = pm.getApplicationIcon(item.packageName);
                holder.mIvAppIcon.setImageDrawable(icon);
                holder.mIvAppIcon.clearColorFilter(); // Show full color app icon
            } catch (Exception e) {
                holder.mIvAppIcon.setImageResource(android.R.drawable.ic_menu_agenda);
                holder.mIvAppIcon.setColorFilter(
                        holder.itemView.getContext().getColor(R.color.colorPrimary),
                        android.graphics.PorterDuff.Mode.SRC_IN);
            }
        }

        @Override
        public int getItemCount() {
            return mItems.size();
        }

        private String formatBytes(long bytes) {
            if (bytes < 1024) return bytes + " B";
            int exp = (int) (Math.log((double) bytes) / Math.log(1024));
            char pre = "KMGTPE".charAt(exp - 1);
            return String.format(Locale.getDefault(), "%.1f %cB", bytes / Math.pow(1024, exp), pre);
        }
    }

    private static class UsageViewHolder extends RecyclerView.ViewHolder {
        private final ImageView mIvAppIcon;
        private final TextView mTvAppName;
        private final TextView mTvPackageName;
        private final TextView mTvDefaultUsage;
        private final TextView mTvNonDefaultUsage;

        UsageViewHolder(View v) {
            super(v);
            mIvAppIcon = v.findViewById(R.id.iv_app_icon);
            mTvAppName = v.findViewById(R.id.tv_app_name);
            mTvPackageName = v.findViewById(R.id.tv_package_name);
            mTvDefaultUsage = v.findViewById(R.id.tv_default_usage);
            mTvNonDefaultUsage = v.findViewById(R.id.tv_non_default_usage);
        }
    }

    public static class AppUsageItem {
        public String appName;
        public String packageName;
        public long defaultUsage;
        public long nonDefaultUsage;

        public AppUsageItem(
                String appName, String packageName, long defaultUsage, long nonDefaultUsage) {
            this.appName = appName;
            this.packageName = packageName;
            this.defaultUsage = defaultUsage;
            this.nonDefaultUsage = nonDefaultUsage;
        }
    }
}
