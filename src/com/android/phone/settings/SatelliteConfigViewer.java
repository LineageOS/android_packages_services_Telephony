/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.phone.settings;

import static android.telephony.SubscriptionManager.INVALID_SUBSCRIPTION_ID;
import static android.telephony.SubscriptionManager.getDefaultSubscriptionId;

import android.annotation.ArrayRes;
import android.annotation.NonNull;
import android.app.ActionBar;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.Resources;
import android.os.Bundle;
import android.util.Log;
import android.view.MenuItem;
import android.widget.TextView;

import com.android.internal.telephony.flags.FeatureFlagsImpl;
import com.android.internal.telephony.satellite.SatelliteConfig;
import com.android.internal.telephony.satellite.SatelliteConfig.PlmnConfig;
import com.android.internal.telephony.satellite.SatelliteController;
import com.android.phone.R;
import com.android.phone.satellite.accesscontrol.SatelliteAccessConfigurationParser;
import com.android.phone.satellite.accesscontrol.SatelliteAccessController;

import java.io.File;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class SatelliteConfigViewer extends Activity {
    private static final String TAG = SatelliteConfigViewer.class.getSimpleName();

    private TextView mStarlinkVersion;
    private TextView mSkyloVersion;
    private TextView mServiceType;
    private TextView mMaxAllowedDataMode;
    private TextView mSatelliteProviderPlmnList;
    private TextView mAllowAccess;
    private TextView mCountryCodes;
    private TextView mSizeOfSats2;
    private TextView mConfigAccessJson;
    private TextView mPlmnSatelliteConfigList;
    private TextView mAttachSupported;
    private TextView mDataSupportMode;
    private TextView mNtnConnectType;
    private TextView mEmergencyMessagingSupported;
    private TextView mEntitlementSupported;
    private TextView mEntitlementServerUrl;
    private TextView mConnectionHysteresisSec;
    private TextView mFplmnFallbackEnabled;

    private SatelliteController mSatelliteController;
    private SatelliteAccessController mSatelliteAccessController;

    private int mSubId = INVALID_SUBSCRIPTION_ID;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.satellite_config_viewer);
        Log.d(TAG, "SatelliteConfigViewer: onCreate");

        ActionBar actionBar = getActionBar();
        if (actionBar != null) {
            actionBar.setDisplayHomeAsUpEnabled(true);
        }

        Intent intentRadioInfo = getIntent();
        mSubId = intentRadioInfo.getIntExtra("mSubId", getDefaultSubscriptionId());
        Log.d(TAG, "SatelliteConfigViewer: mSubId: " + mSubId);

        mStarlinkVersion = (TextView) findViewById(R.id.starlink_version);
        mServiceType = (TextView) findViewById(R.id.svc_type);
        mMaxAllowedDataMode = (TextView) findViewById(R.id.max_allowed_data_mode);
        mSatelliteProviderPlmnList = (TextView) findViewById(R.id.satelltie_provider_plmn_list);
        mPlmnSatelliteConfigList =
                (TextView) findViewById(R.id.plmn_satellite_config_list);
        mAttachSupported = (TextView) findViewById(R.id.attach_supported);
        mDataSupportMode = (TextView) findViewById(R.id.data_support_mode);
        mNtnConnectType = (TextView) findViewById(R.id.ntn_connect_type);
        mEmergencyMessagingSupported =
                (TextView) findViewById(R.id.emergency_messaging_supported);
        mEntitlementSupported = (TextView) findViewById(R.id.entitlement_supported);
        mEntitlementServerUrl = (TextView) findViewById(R.id.entitlement_server_url);
        mConnectionHysteresisSec =
                (TextView) findViewById(R.id.connection_hysteresis_sec);
        mFplmnFallbackEnabled = (TextView) findViewById(R.id.fplmn_fallback_enabled);

        mSkyloVersion = (TextView) findViewById(R.id.skylo_version);
        mAllowAccess = (TextView) findViewById(R.id.allow_access);
        mCountryCodes = (TextView) findViewById(R.id.country_codes);
        mSizeOfSats2 = (TextView) findViewById(R.id.size_of_sats2);
        mConfigAccessJson = (TextView) findViewById(R.id.config_json);

        mSatelliteController = SatelliteController.getInstance();
        mSatelliteAccessController = SatelliteAccessController.getOrCreateInstance(
                getApplicationContext(), new FeatureFlagsImpl());

        mStarlinkVersion.setText(getSatelliteConfigVersionForStarlink());
        mSatelliteProviderPlmnList.setText(getSatelliteProviderPlmnList());
        mServiceType.setText(getSatelliteCarrierConfigUpdateData());

        mPlmnSatelliteConfigList.setText(getPlmnSatelliteTechForCarrier(mSubId));
        mMaxAllowedDataMode.setText(getMaxAllowedDataMode());
        mAttachSupported.setText(getAttachSupported());
        mDataSupportMode.setText(getDataSupportMode());
        mNtnConnectType.setText(getNtnConnectType());
        mEmergencyMessagingSupported.setText(getEmergencyMessagingSupported());
        mEntitlementSupported.setText(getEntitlementSupported());
        mEntitlementServerUrl.setText(getSatelliteEntitlementServerUrl());
        mConnectionHysteresisSec.setText(getConnectionHysteresisSec());
        mFplmnFallbackEnabled.setText(getFplmnFallbackEnabled());

        mSkyloVersion.setText(getSatelliteConfigVersionForSkylo());
        mAllowAccess.setText(getSatelliteAllowAccess());
        mCountryCodes.setText(getSatelliteConfigCountryCodes());
        mSizeOfSats2.setText(getSatelliteS2SatFileSize(getApplicationContext()));
        mConfigAccessJson.setText(
                getSatelliteConfigJsonFile(getApplicationContext()));
    }

    private String getSatelliteConfigVersionForStarlink() {
        logd("getSatelliteConfigVersionForStarlink");
        int versionForStarlink = 0;
        if (mSatelliteController.getSatelliteConfig() != null) {
            versionForStarlink =
                    mSatelliteController.getSatelliteConfig().getSatelliteConfigDataVersion();
        }
        return Integer.toString(versionForStarlink);
    }

    private String getSatelliteConfigVersionForSkylo() {
        logd("getSatelliteConfigVersionForSkylo");
        return Integer.toString(mSatelliteAccessController.getSatelliteAccessConfigVersion());
    }

    private String getMaxAllowedDataMode() {
        logd("getMaxAllowedDataMode");
        int max_allowed_data_mode = mSatelliteController.getMaxAllowedDataMode();
        switch (max_allowed_data_mode) {
            case 0:
                return max_allowed_data_mode + " (SATELLITE_DATA_SUPPORT_ONLY_RESTRICTED)";
            case 1:
                return max_allowed_data_mode + " (SATELLITE_DATA_SUPPORT_BANDWIDTH_CONSTRAINED)";
            case 2:
                return max_allowed_data_mode + " (SATELLITE_DATA_SUPPORT_ALL)";
            default:
                return "Not ready to show mSatelliteController.getMaxAllowedDataMode()";
        }
    }

    private String getSatelliteProviderPlmnList() {
        logd("getSatelliteProviderPlmnList");
        return String.join(", ", mSatelliteController.getAllPlmnSet());
    }

    private String getSatelliteCarrierConfigUpdateData() {
        logd("getSatelliteCarrierConfigUpdateData");
        HashMap<String, List<Integer>> mapPlmnServiceType = new HashMap<>();
        List<String> plmnList = mSatelliteController.getSatellitePlmnsForCarrier(mSubId);
        for (String plmn : plmnList) {
            List<Integer> listServiceType =
                    mSatelliteController.getSupportedSatelliteServicesForPlmn(mSubId, plmn);
            mapPlmnServiceType.put(plmn, listServiceType);
        }
        logd("getSatelliteCarrierConfigUpdateData: " + "subId: " + mSubId + ": "
                + mapPlmnServiceType);
        return "subId: " + mSubId + ": " + mapPlmnServiceType;
    }

    private String getSatelliteAllowAccess() {
        logd("getSatelliteAllowAccess");
        return Boolean.toString(mSatelliteAccessController.isSatelliteAllowAccessControl());
    }

    private String getSatelliteConfigCountryCodes() {
        logd("getSatelliteConfigCountryCodes");
        List<String> countryCodes = mSatelliteAccessController.getSatelliteCountryCodes();
        if (countryCodes == null || countryCodes.isEmpty()) {
            return "N/A";
        }
        return String.join(",", countryCodes);
    }

    private String getSatelliteConfigJsonFile(Context context) {
        logd("getSatelliteConfigJsonFile");

        File jsonFile = mSatelliteAccessController.getSatelliteAccessConfigFile();
        if (jsonFile == null) {
            loge("getSatelliteConfigJsonFile: satellite access config json file is null");
            return "satellite access config json file is not ready";
        }
        return SatelliteAccessConfigurationParser
                .readJsonStringFromFile(jsonFile.getAbsolutePath());
    }

    private String getSatelliteS2SatFileSize(Context context) {
        logd("getSatelliteS2SatFileSize");
        File s2CellFile = mSatelliteAccessController.getSatelliteS2CellFile();
        if (s2CellFile == null) {
            loge("getSatelliteS2SatFileSize: s2satFile is null");
            return "s2satFile is null";
        }
        return Long.toString(s2CellFile.length());
    }

    @NonNull
    private static String[] readStringArrayFromOverlayConfig(
            @NonNull Context context, @ArrayRes int id) {
        String[] strArray = null;
        try {
            strArray = context.getResources().getStringArray(id);
        } catch (Resources.NotFoundException ex) {
            loge("readStringArrayFromOverlayConfig: id= " + id + ", ex=" + ex);
        }
        if (strArray == null) {
            strArray = new String[0];
        }
        return strArray;
    }

    @Override
    public boolean onOptionsItemSelected(@androidx.annotation.NonNull MenuItem item) {
        switch (item.getItemId()) {
            case android.R.id.home:
                finish();
                return true;
            default:
                return super.onOptionsItemSelected(item);
        }
    }



    private String getPlmnSatelliteTechForCarrier(int subId) {
        Map<String, List<Integer>> plmnTechMap =
                mSatelliteController.getPlmnSatelliteTechForCarrier(subId);
        if (plmnTechMap == null || plmnTechMap.isEmpty()) {
            return "N/A";
        }
        return plmnTechMap.keySet().stream()
                .map(plmn -> {
                    int connectType = mSatelliteController
                            .getCarrierRoamingNtnConnectTypeForPlmn(subId, plmn);
                    int handoverType = mSatelliteController
                            .getEmergencyCallToSatelliteHandoverTypeForPlmn(subId, plmn);
                    return String.format("[%s / Connect: %s / Handover: %s]",
                            plmn,
                            ntnConnectTypeToString(connectType),
                            ntnHandoverTypeToString(handoverType));
                })
                .collect(Collectors.joining(", "));
    }

    private String ntnConnectTypeToString(int type) {
        return switch (type) {
            case 0 -> "0 (AUTO)";
            case 1 -> "1 (MANUAL)";
            case 2 -> "2 (HYBRID)";
            default -> type + " (UNKNOWN)";
        };
    }

    private String ntnHandoverTypeToString(int type) {
        return switch (type) {
            case 0 -> "0 (UNKNOWN)";
            case 1 -> "1 (SOS)";
            case 2 -> "2 (T911)";
            default -> type + " (UNKNOWN)";
        };
    }

    private String getAttachSupported() {
        return Boolean.toString(mSatelliteController.isSatelliteSupportedViaCarrier(mSubId));
    }

    private String getDataSupportMode() {
        int mode = mSatelliteController.getSatelliteDataSupportMode(mSubId);
        return switch (mode) {
            case 0 -> "0 (RESTRICTED)";
            case 1 -> "1 (BANDWIDTH_CONSTRAINED)";
            case 2 -> "2 (ALL)";
            default -> mode + " (UNKNOWN)";
        };
    }

    private String getNtnConnectType() {
        int type = mSatelliteController.getCarrierRoamingNtnConnectType(mSubId);
        return ntnConnectTypeToString(type);
    }

    private String getEmergencyMessagingSupported() {
        return Boolean.toString(mSatelliteController
                .isSatelliteEmergencyMessagingSupportedViaCarrier(mSubId));
    }

    private String getEntitlementSupported() {
        return Boolean.toString(mSatelliteController.isSatelliteEntitlementSupported(mSubId));
    }

    private String getSatelliteEntitlementServerUrl() {
        String url = mSatelliteController.getSatelliteEntitlementServerUrl(mSubId);
        return (url != null && !url.isEmpty()) ? url : "N/A";
    }

    private String getConnectionHysteresisSec() {
        long hysteresisMs = mSatelliteController.getSatelliteConnectionHysteresisTimeMillis(mSubId);
        return Long.toString(hysteresisMs / 1000L) + " sec";
    }

    private String getFplmnFallbackEnabled() {
        return Boolean.toString(mSatelliteController
                .isSatelliteNetworkAttachControlledWithFplmn(mSubId));
    }

    private static void logd(@NonNull String log) {
        Log.d(TAG, log);
    }

    private static void loge(@NonNull String log) {
        Log.e(TAG, log);
    }
}
