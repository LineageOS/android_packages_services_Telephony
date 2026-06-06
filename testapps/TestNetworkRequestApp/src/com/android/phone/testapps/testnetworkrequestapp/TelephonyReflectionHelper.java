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

import android.net.LinkProperties;
import android.net.Network;
import android.telephony.TelephonyManager;
import android.telephony.data.TrafficDescriptor;
import android.util.Log;

import androidx.annotation.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Helper class to isolate reflection logic for Telephony internal APIs. */
public class TelephonyReflectionHelper {
    private static final String TAG = "TelephonyReflection";
    private static final String ANDROID_OS_UUID = "befc50fb-e187-4233-9672-f383b004b40b";

    // Reflection Cache
    private static Method sGetPhoneMethod;
    private static Field sDataNetworkListField;
    private static Field sNetworkAgentField;
    private static Method sGetNetworkMethod;
    private static Method sGetDataProfileMethod;
    private static Method sGetApnMethod;
    private static Method sGetTdMethod;
    private static Field sSliceInfoField;
    private static boolean sInitialized = false;

    /** Initializes reflection for Telephony internal APIs. */
    public static synchronized void initReflection() {
        if (sInitialized) return;
        try {
            Class<?> pfClass = Class.forName("com.android.internal.telephony.PhoneFactory");
            sGetPhoneMethod = pfClass.getMethod("getPhone", int.class);

            Class<?> dncClass =
                    Class.forName("com.android.internal.telephony.data.DataNetworkController");
            sDataNetworkListField = dncClass.getDeclaredField("mDataNetworkList");
            sDataNetworkListField.setAccessible(true);

            Class<?> dnClass = Class.forName("com.android.internal.telephony.data.DataNetwork");
            sNetworkAgentField = dnClass.getDeclaredField("mNetworkAgent");
            sNetworkAgentField.setAccessible(true);
            sGetDataProfileMethod = dnClass.getMethod("getDataProfile");
            sSliceInfoField = dnClass.getDeclaredField("mNetworkSliceInfo");
            sSliceInfoField.setAccessible(true);

            // DataProfile is in android.telephony.data
            Class<?> dpClass = Class.forName("android.telephony.data.DataProfile");
            sGetApnMethod = dpClass.getMethod("getApn");
            sGetTdMethod = dpClass.getMethod("getTrafficDescriptor");

            // NetworkAgent is in android.net
            Class<?> agentClass = Class.forName("android.net.NetworkAgent");
            sGetNetworkMethod = agentClass.getMethod("getNetwork");

            sInitialized = true;
            Log.d(TAG, "Reflection initialized successfully");
        } catch (Exception e) {
            Log.e(TAG, "Failed to initialize reflection: " + e.getMessage());
        }
    }

    /** Gets detailed Traffic Descriptor info for a network. */
    public static String getDetailedTdInfo(
            TelephonyManager tm,
            @Nullable Network network,
            @Nullable LinkProperties lp,
            Map<String, String> ifaceToApnMap) {
        initReflection(); // Ensure initialized

        if (network == null) {
            return "[N/A]";
        }
        List<String> tdList = new ArrayList<>();
        int targetNetId = network.getNetId();

        // 1. DNN from interface mapping (PreciseDataConnectionState)
        String dnn =
                (lp != null && lp.getInterfaceName() != null)
                        ? ifaceToApnMap.get(lp.getInterfaceName())
                        : null;
        if (dnn != null) {
            tdList.add("DNN=" + dnn);
        }

        // 2. Deep reflection into Phone process
        if (sGetPhoneMethod != null && sDataNetworkListField != null) {
            try {
                int phoneCount = tm.getActiveModemCount();
                for (int i = 0; i < phoneCount; i++) {
                    Object phone = sGetPhoneMethod.invoke(null, i);
                    if (phone == null) {
                        continue;
                    }

                    Method getDncMethod = phone.getClass().getMethod("getDataNetworkController");
                    Object dnc = getDncMethod.invoke(phone);
                    if (dnc == null) {
                        continue;
                    }

                    List<?> dataNetworks = (List<?>) sDataNetworkListField.get(dnc);
                    if (dataNetworks == null) {
                        continue;
                    }

                    for (Object dn : dataNetworks) {
                        if (dn == null) {
                            continue;
                        }
                        Object agent = sNetworkAgentField.get(dn);
                        if (agent != null) {
                            Network dnNet = (Network) sGetNetworkMethod.invoke(agent);
                            if (dnNet != null && dnNet.getNetId() == targetNetId) {
                                Object dp = sGetDataProfileMethod.invoke(dn);
                                if (dp != null) {
                                    if (dnn == null && sGetApnMethod != null) {
                                        String internalApn = (String) sGetApnMethod.invoke(dp);
                                        if (internalApn != null) {
                                            tdList.add("DNN=" + internalApn + "*");
                                        }
                                    }

                                    if (sGetTdMethod != null) {
                                        TrafficDescriptor td =
                                                (TrafficDescriptor) sGetTdMethod.invoke(dp);
                                        if (td != null) {
                                            if (td.getOsAppId() != null) {
                                                tdList.add(
                                                        "OS_APP=" + parseOsAppId(td.getOsAppId()));
                                            }
                                            int cc = td.getConnectionCapability();
                                            if (cc
                                                    != TrafficDescriptor
                                                            .CONNECTION_CAPABILITY_UNKNOWN) {
                                                tdList.add("CONN_CAP=0x" + Integer.toHexString(cc));
                                            }
                                        }
                                    }
                                }

                                // 3. Slice Info extraction
                                if (sSliceInfoField != null) {
                                    Object sliceInfo = sSliceInfoField.get(dn);
                                    if (sliceInfo != null) {
                                        tdList.add("SLICE=" + sliceInfo.toString());
                                    }
                                }

                                Log.d(TAG, "Extracted TD for NetId " + targetNetId + ": " + tdList);
                                return tdList.toString();
                            }
                        }
                    }
                }
            } catch (Exception e) {
                Log.v(
                        TAG,
                        "Reflection attempt failed for NetId "
                                + targetNetId
                                + ": "
                                + e.getMessage());
            }
        }

        return tdList.isEmpty() ? "[N/A]" : tdList.toString();
    }

    /** Parses raw OsAppId bytes to a human-readable OS/App string format. */
    public static String parseOsAppId(byte[] osAppId) {
        if (osAppId == null || osAppId.length < 16) {
            return bytesToHex(osAppId);
        }

        try {
            // 1. Extract 16-byte OS UUID
            byte[] osUuidBytes = java.util.Arrays.copyOfRange(osAppId, 0, 16);
            java.nio.ByteBuffer bb = java.nio.ByteBuffer.wrap(osUuidBytes);
            java.util.UUID osUuid = new java.util.UUID(bb.getLong(), bb.getLong());

            String osName;
            if (osUuid.toString().equalsIgnoreCase(ANDROID_OS_UUID)) {
                osName = "Android";
            } else {
                osName = osUuid.toString().substring(0, 8) + "...";
            }

            // 2. Extract App ID string
            String appId = "";
            if (osAppId.length > 16) {
                byte[] appIdBytes = java.util.Arrays.copyOfRange(osAppId, 16, osAppId.length);
                int start = 0;
                // Check if the first byte is a length indicator matching the payload length
                if (appIdBytes[0] > 0 && appIdBytes[0] < appIdBytes.length) {
                    start = 1;
                }
                appId =
                        new String(
                                        appIdBytes,
                                        start,
                                        appIdBytes.length - start,
                                        java.nio.charset.StandardCharsets.UTF_8)
                                .trim();
            }

            return osName + " / " + (appId.isEmpty() ? "N/A" : appId);
        } catch (Exception e) {
            return bytesToHex(osAppId);
        }
    }

    private static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}
