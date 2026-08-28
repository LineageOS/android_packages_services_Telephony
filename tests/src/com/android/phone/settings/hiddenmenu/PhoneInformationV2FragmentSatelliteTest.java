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

package com.android.phone.settings.hiddenmenu;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Resources;
import android.os.PersistableBundle;
import android.telephony.CarrierConfigManager;
import android.view.View;
import android.widget.Button;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.Collections;

@RunWith(AndroidJUnit4.class)
public class PhoneInformationV2FragmentSatelliteTest {

    @Mock
    private Context mContext;

    @Mock
    private Resources mResources;

    @Mock
    private PackageManager mPackageManager;

    @Mock
    private CarrierConfigManager mCarrierConfigManager;

    @Mock
    private Button mSatelliteEnableNonEmergencyModeButton;

    private PhoneInformationV2FragmentSatellite mFragment;

    private static final String TEST_PKG = "com.example.satellite.gateway";
    private static final String TEST_CLS =
            "com.example.satellite.gateway.SessionManagerReceiver";

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mFragment = new PhoneInformationV2FragmentSatellite();
        mFragment.setNonEmergencyModeButtonDependenciesForTesting(
                mSatelliteEnableNonEmergencyModeButton, mContext, 1);

        when(mContext.getResources()).thenReturn(mResources);
        when(mContext.getPackageManager()).thenReturn(mPackageManager);
        when(mContext.getSystemServiceName(CarrierConfigManager.class))
                .thenReturn(Context.CARRIER_CONFIG_SERVICE);
        when(mContext.getSystemService(Context.CARRIER_CONFIG_SERVICE))
                .thenReturn(mCarrierConfigManager);
    }

    @Test
    public void testUpdateNonEmergencyModeButtonVisibility_ShouldHide_ButtonGone() {
        PersistableBundle bundle = new PersistableBundle();
        bundle.putBoolean(CarrierConfigManager.KEY_SATELLITE_ESOS_SUPPORTED_BOOL, false);
        bundle.putBoolean(CarrierConfigManager.KEY_SATELLITE_ATTACH_SUPPORTED_BOOL, true);
        when(mCarrierConfigManager.getConfigForSubId(eq(1), any(), any())).thenReturn(bundle);

        mFragment.updateNonEmergencyModeButtonVisibility();

        verify(mSatelliteEnableNonEmergencyModeButton).setVisibility(View.GONE);
    }

    @Test
    public void testUpdateNonEmergencyModeButtonVisibility_ShouldShow_ButtonVisibleAndClickable() {
        PersistableBundle bundle = new PersistableBundle();
        bundle.putBoolean(CarrierConfigManager.KEY_SATELLITE_ESOS_SUPPORTED_BOOL, true);
        bundle.putBoolean(CarrierConfigManager.KEY_SATELLITE_ATTACH_SUPPORTED_BOOL, true);
        when(mCarrierConfigManager.getConfigForSubId(eq(1), any(), any())).thenReturn(bundle);

        when(mResources.getString(
                com.android.internal.R.string.config_satellite_gateway_service_package))
                .thenReturn(TEST_PKG);
        when(mResources.getString(
                com.android.internal.R.string
                        .config_satellite_carrier_roaming_non_emergency_session_class))
                .thenReturn(TEST_CLS);

        ResolveInfo resolveInfo = new ResolveInfo();
        resolveInfo.activityInfo = new ActivityInfo();
        resolveInfo.activityInfo.packageName = TEST_PKG;
        resolveInfo.activityInfo.name = TEST_CLS;
        when(mPackageManager.queryBroadcastReceivers(any(Intent.class), anyInt()))
                .thenReturn(Collections.singletonList(resolveInfo));

        mFragment.updateNonEmergencyModeButtonVisibility();

        verify(mSatelliteEnableNonEmergencyModeButton).setVisibility(View.VISIBLE);

        ArgumentCaptor<View.OnClickListener> clickCaptor =
                ArgumentCaptor.forClass(View.OnClickListener.class);
        verify(mSatelliteEnableNonEmergencyModeButton).setOnClickListener(clickCaptor.capture());

        // Trigger the click listener
        clickCaptor.getValue().onClick(mSatelliteEnableNonEmergencyModeButton);

        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mContext).sendBroadcast(intentCaptor.capture());

        Intent sentIntent = intentCaptor.getValue();
        assertEquals(TEST_PKG, sentIntent.getComponent().getPackageName());
        assertEquals(TEST_CLS, sentIntent.getComponent().getClassName());
    }
}
