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

package com.android.phone.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;

import android.content.Intent;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.TelephonyTestBase;
import com.android.internal.telephony.satellite.SatelliteController;
import com.android.phone.R;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.Mockito;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@RunWith(AndroidJUnit4.class)
public class SatelliteConfigViewerTest extends TelephonyTestBase {


    @Before
    public void setUp() throws Exception {
        super.setUp();
    }

    @After
    public void tearDown() throws Exception {
        super.tearDown();
    }

    @Test
    public void testOnCreate_withNullConfig() {
        SatelliteController mockController = SatelliteController.getInstance();
        // Return null/empty mocks to simulate no valid configuration available
        when(mockController.getPlmnSatelliteTechForCarrier(anyInt()))
                .thenReturn(null);
        when(mockController.isSatelliteSupportedViaCarrier(anyInt()))
                .thenReturn(false);
        when(mockController.getSatelliteDataSupportMode(anyInt()))
                .thenReturn(0);
        when(mockController.getCarrierRoamingNtnConnectType(anyInt()))
                .thenReturn(-1);
        when(mockController.isSatelliteEmergencyMessagingSupportedViaCarrier(anyInt()))
                .thenReturn(false);
        when(mockController.isSatelliteEntitlementSupported(anyInt()))
                .thenReturn(false);
        when(mockController.getSatelliteEntitlementServerUrl(anyInt()))
                .thenReturn(null);
        when(mockController.getSatelliteConnectionHysteresisTimeMillis(anyInt()))
                .thenReturn(0L);
        when(mockController.isSatelliteNetworkAttachControlledWithFplmn(anyInt()))
                .thenReturn(false);

        // Mock fallback values from controller
        when(mockController.getMaxAllowedDataMode()).thenReturn(1);
        Set<String> mockPlmns = new HashSet<>();
        mockPlmns.add("310260");
        when(mockController.getAllPlmnSet()).thenReturn(mockPlmns);

        Intent intent = new Intent(InstrumentationRegistry.getInstrumentation().getTargetContext(),
                SatelliteConfigViewer.class);
        intent.putExtra("key_sub_id", 1);

        try (ActivityScenario<SatelliteConfigViewer> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(activity -> {
                TextView plmnSatelliteConfigList =
                        activity.findViewById(R.id.plmn_satellite_config_list);
                TextView maxAllowedDataMode =
                        activity.findViewById(R.id.max_allowed_data_mode);
                TextView satelliteProviderPlmnList =
                        activity.findViewById(R.id.satelltie_provider_plmn_list);
                TextView attachSupported = activity.findViewById(R.id.attach_supported);
                TextView dataSupportMode = activity.findViewById(R.id.data_support_mode);
                TextView ntnConnectType = activity.findViewById(R.id.ntn_connect_type);
                TextView emergencyMessagingSupported =
                        activity.findViewById(R.id.emergency_messaging_supported);
                TextView entitlementSupported = activity.findViewById(R.id.entitlement_supported);
                TextView entitlementServerUrl = activity.findViewById(R.id.entitlement_server_url);
                TextView connectionHysteresisSec =
                        activity.findViewById(R.id.connection_hysteresis_sec);
                TextView fplmnFallbackEnabled =
                        activity.findViewById(R.id.fplmn_fallback_enabled);

                assertNotNull("plmnSatelliteConfigList is null", plmnSatelliteConfigList);
                assertNotNull("maxAllowedDataMode is null", maxAllowedDataMode);
                assertNotNull("satelliteProviderPlmnList is null", satelliteProviderPlmnList);
                assertNotNull("attachSupported is null", attachSupported);
                assertNotNull("dataSupportMode is null", dataSupportMode);
                assertNotNull("ntnConnectType is null", ntnConnectType);
                assertNotNull("emergencyMessagingSupported is null", emergencyMessagingSupported);
                assertNotNull("entitlementSupported is null", entitlementSupported);
                assertNotNull("entitlementServerUrl is null", entitlementServerUrl);
                assertNotNull("connectionHysteresisSec is null", connectionHysteresisSec);
                assertNotNull("fplmnFallbackEnabled is null", fplmnFallbackEnabled);

                // Config dependent fields should be simulated N/A or default empty states
                assertEquals("N/A", plmnSatelliteConfigList.getText().toString());
                assertEquals("false", attachSupported.getText().toString());
                assertEquals("0 (RESTRICTED)", dataSupportMode.getText().toString());
                assertEquals("-1 (UNKNOWN)", ntnConnectType.getText().toString());
                assertEquals("false", emergencyMessagingSupported.getText().toString());
                assertEquals("false", entitlementSupported.getText().toString());
                assertEquals("N/A", entitlementServerUrl.getText().toString());
                assertEquals("0 sec", connectionHysteresisSec.getText().toString());
                assertEquals("false", fplmnFallbackEnabled.getText().toString());

                // Fallback fields should show actual mocked values
                assertEquals("1 (SATELLITE_DATA_SUPPORT_BANDWIDTH_CONSTRAINED)",
                        maxAllowedDataMode.getText().toString());
                assertEquals("310260", satelliteProviderPlmnList.getText().toString());
            });
        }
    }

    @Test
    public void testOnCreate_withValidConfig() {
        SatelliteController mockController = SatelliteController.getInstance();

        // Mock PLMN configurations from controller map
        Map<String, List<Integer>> mockPlmnTechMap = new HashMap<>();
        List<Integer> techs = new ArrayList<>();
        techs.add(1); // NT_RADIO_TECHNOLOGY_LTE
        mockPlmnTechMap.put("310260", techs);

        when(mockController.getPlmnSatelliteTechForCarrier(anyInt()))
                .thenReturn(mockPlmnTechMap);
        when(mockController.getCarrierRoamingNtnConnectTypeForPlmn(anyInt(), eq("310260")))
                .thenReturn(0);
        when(mockController.getEmergencyCallToSatelliteHandoverTypeForPlmn(anyInt(), eq("310260")))
                .thenReturn(1);

        // Mock other controller-level fallback APIs
        when(mockController.isSatelliteSupportedViaCarrier(anyInt()))
                .thenReturn(true);
        when(mockController.getSatelliteDataSupportMode(anyInt()))
                .thenReturn(2);
        when(mockController.getCarrierRoamingNtnConnectType(anyInt()))
                .thenReturn(0);
        when(mockController.isSatelliteEmergencyMessagingSupportedViaCarrier(anyInt()))
                .thenReturn(false);
        when(mockController.isSatelliteEntitlementSupported(anyInt()))
                .thenReturn(true);
        when(mockController.getSatelliteEntitlementServerUrl(anyInt()))
                .thenReturn("https://test.url");
        when(mockController.getSatelliteConnectionHysteresisTimeMillis(anyInt()))
                .thenReturn(30000L); // 30 sec = 30000 ms
        when(mockController.isSatelliteNetworkAttachControlledWithFplmn(anyInt()))
                .thenReturn(true);

        Intent intent = new Intent(InstrumentationRegistry.getInstrumentation().getTargetContext(),
                SatelliteConfigViewer.class);
        intent.putExtra("key_sub_id", 1);

        try (ActivityScenario<SatelliteConfigViewer> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(activity -> {
                TextView plmnConnectHandoverType =
                        activity.findViewById(R.id.plmn_satellite_config_list);
                TextView attachSupported = activity.findViewById(R.id.attach_supported);
                TextView dataSupportMode = activity.findViewById(R.id.data_support_mode);
                TextView ntnConnectType = activity.findViewById(R.id.ntn_connect_type);
                TextView emergencyMessagingSupported =
                        activity.findViewById(R.id.emergency_messaging_supported);
                TextView entitlementSupported = activity.findViewById(R.id.entitlement_supported);
                TextView entitlementServerUrl = activity.findViewById(R.id.entitlement_server_url);
                TextView connectionHysteresisSec =
                        activity.findViewById(R.id.connection_hysteresis_sec);
                TextView fplmnFallbackEnabled =
                        activity.findViewById(R.id.fplmn_fallback_enabled);

                assertNotNull("plmnConnectHandoverType is null", plmnConnectHandoverType);
                assertNotNull("attachSupported is null", attachSupported);
                assertNotNull("dataSupportMode is null", dataSupportMode);
                assertNotNull("ntnConnectType is null", ntnConnectType);
                assertNotNull("emergencyMessagingSupported is null", emergencyMessagingSupported);
                assertNotNull("entitlementSupported is null", entitlementSupported);
                assertNotNull("entitlementServerUrl is null", entitlementServerUrl);
                assertNotNull("connectionHysteresisSec is null", connectionHysteresisSec);
                assertNotNull("fplmnFallbackEnabled is null", fplmnFallbackEnabled);

                assertEquals("[310260 / Connect: 0 (AUTO) / Handover: 1 (SOS)]",
                        plmnConnectHandoverType.getText().toString());
                assertEquals("true", attachSupported.getText().toString());
                assertEquals("2 (ALL)", dataSupportMode.getText().toString());
                assertEquals("0 (AUTO)", ntnConnectType.getText().toString());
                assertEquals("false", emergencyMessagingSupported.getText().toString());
                assertEquals("true", entitlementSupported.getText().toString());
                assertEquals("https://test.url", entitlementServerUrl.getText().toString());
                assertEquals("30 sec", connectionHysteresisSec.getText().toString());
                assertEquals("true", fplmnFallbackEnabled.getText().toString());
            });
        }
    }
}
