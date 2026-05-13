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

import android.app.Application;
import android.app.usage.NetworkStats;
import android.app.usage.NetworkStatsManager;
import android.content.pm.PackageManager;
import android.net.NetworkTemplate;
import android.telephony.TelephonyManager;
import android.util.Log;

import androidx.lifecycle.MutableLiveData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Repository for fetching data usage statistics. */
public class NetworkStatsRepository {
    private static final String TAG = "NetworkStatsRepo";
    private final Application mApplication;
    private final NetworkStatsManager mNsm;
    private final TelephonyManager mTm;
    private final ExecutorService mExecutor = Executors.newSingleThreadExecutor();

    private final Map<Integer, Long> mBaselineDefault = new HashMap<>();
    private final Map<Integer, Long> mBaselineNonDefault = new HashMap<>();

    public NetworkStatsRepository(Application application) {
        this.mApplication = application;
        this.mNsm = application.getSystemService(NetworkStatsManager.class);
        this.mTm = application.getSystemService(TelephonyManager.class);
    }

    /** Fetches app data usage. */
    public void fetchAppDataUsage(
            int subId,
            long appStartTime,
            MutableLiveData<List<DataUsageFragment.AppUsageItem>> liveData) {
        mExecutor.execute(
                () -> {
                    List<DataUsageFragment.AppUsageItem> usageList = new ArrayList<>();
                    if (mNsm == null) return;

                    mNsm.forceUpdate();

                    if (subId == -1) {
                        liveData.postValue(usageList);
                        return;
                    }

                    try {
                        long endTime = System.currentTimeMillis();
                        long startTime = appStartTime;

                        NetworkTemplate template = null;
                        TelephonyManager specificTm = mTm.createForSubscriptionId(subId);
                        String subscriberId = specificTm.getSubscriberId();
                        Log.d(TAG, "SubscriberId: " + subscriberId + " for subId: " + subId);

                        if (subscriberId != null) {
                            template =
                                    new NetworkTemplate.Builder(NetworkTemplate.MATCH_MOBILE)
                                            .setSubscriberIds(Set.of(subscriberId))
                                            .build();
                        }

                        if (template == null) {
                            liveData.postValue(usageList);
                            return;
                        }

                        NetworkStats stats = mNsm.querySummary(template, startTime, endTime);
                        NetworkStats.Bucket bucket = new NetworkStats.Bucket();

                        Map<Integer, Long> defaultUsageMap = new HashMap<>();
                        Map<Integer, Long> nonDefaultUsageMap = new HashMap<>();

                        while (stats.hasNextBucket()) {
                            stats.getNextBucket(bucket);
                            int uid = bucket.getUid();
                            long bytes = bucket.getRxBytes() + bucket.getTxBytes();

                            if (bucket.getDefaultNetworkStatus()
                                    == NetworkStats.Bucket.DEFAULT_NETWORK_YES) {
                                defaultUsageMap.put(
                                        uid, defaultUsageMap.getOrDefault(uid, 0L) + bytes);
                            } else if (bucket.getDefaultNetworkStatus()
                                    == NetworkStats.Bucket.DEFAULT_NETWORK_NO) {
                                nonDefaultUsageMap.put(
                                        uid, nonDefaultUsageMap.getOrDefault(uid, 0L) + bytes);
                            }
                        }
                        stats.close();

                        PackageManager pm = mApplication.getPackageManager();

                        Set<Integer> allUids = new HashSet<>();
                        allUids.addAll(defaultUsageMap.keySet());
                        allUids.addAll(nonDefaultUsageMap.keySet());

                        for (int uid : allUids) {
                            String appName = "UID: " + uid;
                            String packageName = "uid." + uid;
                            String[] packages = pm.getPackagesForUid(uid);
                            if (packages != null && packages.length > 0) {
                                packageName = packages[0];
                                try {
                                    appName =
                                            pm.getApplicationLabel(
                                                            pm.getApplicationInfo(packageName, 0))
                                                    .toString();
                                } catch (Exception e) {
                                    Log.v(
                                            TAG,
                                            "Failed to get app label for "
                                                    + packageName
                                                    + ": "
                                                    + e.getMessage());
                                }
                            }

                            long defUsage = defaultUsageMap.getOrDefault(uid, 0L);
                            long nonDefUsage = nonDefaultUsageMap.getOrDefault(uid, 0L);

                            // Initialize baseline on first query
                            if (!mBaselineDefault.containsKey(uid)) {
                                mBaselineDefault.put(uid, defUsage);
                            }
                            if (!mBaselineNonDefault.containsKey(uid)) {
                                mBaselineNonDefault.put(uid, nonDefUsage);
                            }

                            long defDelta = defUsage - mBaselineDefault.getOrDefault(uid, 0L);
                            long nonDefDelta =
                                    nonDefUsage - mBaselineNonDefault.getOrDefault(uid, 0L);

                            if (defDelta > 0 || nonDefDelta > 0) {
                                usageList.add(
                                        new DataUsageFragment.AppUsageItem(
                                                appName, packageName, defDelta, nonDefDelta));
                            }
                        }

                        liveData.postValue(usageList);

                    } catch (Exception e) {
                        Log.e(TAG, "Failed to query real network stats", e);
                        liveData.postValue(usageList);
                    }
                });
    }
}
