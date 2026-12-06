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

package com.android.phone.testapps.testnetworkrequestapp

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkTemplate
import android.net.TrafficStats
import android.os.Process
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.util.Log

data class AppUsage(
    val uid: Int,
    val appName: String,
    val packageName: String,
    val rxBytes: Long,
    val txBytes: Long,
    val sliceType: String
)
data class SliceInfo(
    val iface: String,
    val sliceType: String,
    val totalRx: Long,
    val totalTx: Long,
    val appUsages: List<AppUsage>
)

fun isSlicingNetwork(nc: NetworkCapabilities): Boolean {
    return nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_PRIORITIZE_UNIFIED_COMMUNICATIONS) ||
           nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_PRIORITIZE_LATENCY) ||
           nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_PRIORITIZE_BANDWIDTH) ||
           nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_ENTERPRISE)
}

fun getSliceType(nc: NetworkCapabilities): String {
    val types = mutableListOf<String>()
    if (nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_PRIORITIZE_LATENCY)) {
        types.add("Low Latency")
    }
    if (nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_PRIORITIZE_BANDWIDTH)) {
        types.add("High Bandwidth")
    }
    if (nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_ENTERPRISE)) {
        types.add("Enterprise")
    }
    if (nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_PRIORITIZE_UNIFIED_COMMUNICATIONS)) {
        types.add("Unified Comm")
    }
    return if (types.isEmpty()) "Unknown" else types.joinToString("+")
}

class SliceDataCollector(private val context: Context) {
    private val TAG = "SliceDataCollector"
    private val nsm = context.getSystemService(NetworkStatsManager::class.java)
    private val pm = context.packageManager
    private val cm = context.getSystemService(ConnectivityManager::class.java)

    fun collectSliceUsage(
        iface: String,
        sliceType: String,
        startTime: Long,
        endTime: Long,
        sessionUidMap: MutableMap<Int, String>,
        subId: Int = -1
    ): SliceInfo {
        Log.d(
            TAG,
            "collectSliceUsage: iface=$iface, sliceType=$sliceType, " +
            "startTime=$startTime, endTime=$endTime, subId=$subId"
        )
        val totalRx = TrafficStats.getRxBytes(iface)
        val totalTx = TrafficStats.getTxBytes(iface)
        val appUsages = mutableListOf<AppUsage>()

        if (nsm == null) {
            Log.e(TAG, "collectSliceUsage: NetworkStatsManager is null")
            return SliceInfo(iface, sliceType, totalRx, totalTx, appUsages)
        }

        try {
            Log.d(TAG, "collectSliceUsage: Forcing network stats update")
            nsm.forceUpdate()
        } catch (e: Exception) {
            Log.e(TAG, "collectSliceUsage: forceUpdate failed", e)
        }

        try {
            val builder = NetworkTemplate.Builder(NetworkTemplate.MATCH_MOBILE)
                .setDefaultNetworkStatus(NetworkStats.Bucket.DEFAULT_NETWORK_NO)

            if (subId != -1) {
                val tm = context.getSystemService(TelephonyManager::class.java)
                val specificTm = tm?.createForSubscriptionId(subId)
                val subscriberId = specificTm?.subscriberId
                if (subscriberId != null) {
                    builder.setSubscriberIds(setOf(subscriberId))
                    Log.d(
                        TAG,
                        "collectSliceUsage: Scoping template to subscriberId " +
                        "$subscriberId for subId $subId"
                    )
                }
            }

            val template = builder.build()
            val stats = nsm.querySummary(template, startTime, endTime)
            val uidUsageMap = mutableMapOf<Int, LongArray>()

            if (stats != null) {
                val bucket = NetworkStats.Bucket()
                while (stats.hasNextBucket()) {
                    stats.getNextBucket(bucket)
                    val uid = bucket.uid
                    if (uid >= Process.FIRST_APPLICATION_UID) {
                        // Connectivity is a mainline module, and getActiveNetworkForUid is a
                        // hidden API. We use reflection to access it as it is not directly
                        // linkable from platform APIs.
                        // Note: getActiveNetworkForUid only returns the currently active
                        // network for the UID. If a UID was using the slice but switched
                        // back to the default network before the poll or before the final
                        // flush (after disconnect), its stats might be missed. This is a
                        // known limitation of the polling heuristic.
                        val activeNetForUid = try {
                            val method = cm?.javaClass?.getMethod(
                                "getActiveNetworkForUid",
                                java.lang.Integer.TYPE
                            )
                            method?.invoke(cm, uid) as? Network
                        } catch (e: Exception) {
                            Log.e(
                                TAG,
                                "Failed to get active network for UID $uid via reflection",
                                e
                            )
                            null
                        }

                        val lp = activeNetForUid?.let { cm?.getLinkProperties(it) }
                        val uidIface = lp?.interfaceName

                        if (uidIface == iface) {
                            val nc = cm?.getNetworkCapabilities(activeNetForUid)
                            if (nc != null && isSlicingNetwork(nc)) {
                                val detectedSliceType = getSliceType(nc)
                                sessionUidMap[uid] = detectedSliceType
                            }
                        }

                        if (sessionUidMap.containsKey(uid)) {
                            val current = uidUsageMap.getOrDefault(uid, LongArray(2))
                            current[0] += bucket.rxBytes
                            current[1] += bucket.txBytes
                            uidUsageMap[uid] = current
                        }
                    }
                }
                stats.close()
            }

            for ((uid, usage) in uidUsageMap) {
                if (usage[0] > 0 || usage[1] > 0) {
                    val packages = pm.getPackagesForUid(uid)
                    val appName = getAppName(uid)
                    val detectedSliceType = sessionUidMap[uid] ?: "Unknown"

                    Log.d(
                        TAG,
                        "collectSliceUsage (Raw): UID=$uid, AppName=$appName, " +
                        "Pkgs=${packages?.joinToString()}, Rx=${usage[0]}, Tx=${usage[1]}, " +
                        "SliceType=$detectedSliceType"
                    )

                    appUsages.add(
                        AppUsage(
                            uid,
                            appName,
                            packages?.firstOrNull() ?: "",
                            usage[0],
                            usage[1],
                            detectedSliceType
                        )
                    )
                }
            }

        } catch (e: Exception) {
            Log.e(TAG, "Failed to query network stats for slice $iface", e)
        }

        return SliceInfo(iface, sliceType, totalRx, totalTx, appUsages)
    }

    private fun getAppName(uid: Int): String {
        val packages = pm.getPackagesForUid(uid)
        return if (!packages.isNullOrEmpty()) {
            try {
                val appInfo = pm.getApplicationInfo(packages[0], 0)
                pm.getApplicationLabel(appInfo).toString()
            } catch (e: Exception) {
                "Unknown ($uid)"
            }
        } else {
            "Unknown ($uid)"
        }
    }
}
