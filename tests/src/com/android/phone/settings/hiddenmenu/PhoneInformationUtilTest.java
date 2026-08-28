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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Resources;
import android.os.PersistableBundle;
import android.telephony.AccessNetworkConstants;
import android.telephony.CarrierConfigManager;
import android.telephony.DataSpecificRegistrationInfo;
import android.telephony.NetworkRegistrationInfo;
import android.telephony.ServiceState;
import android.telephony.TelephonyManager;
import android.telephony.ims.ImsMmTelManager;
import android.telephony.ims.feature.MmTelFeature;
import android.telephony.ims.stub.ImsRegistrationImplBase;
import android.view.MenuItem;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import java.util.Collections;
import java.util.List;

import com.android.phone.R;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

@RunWith(AndroidJUnit4.class)
public class PhoneInformationUtilTest {

    @Mock
    private ImsMmTelManager mImsMmTelManager;

    @Mock
    private TelephonyManager mTelephonyManager;

    @Mock
    private Context mContext;

    @Mock
    private Resources mResources;

    @Mock
    private TextView mEndcAvailable;

    @Mock
    private TextView mDcnrRestricted;

    @Mock
    private TextView mNrAvailable;

    @Mock
    private TextView mNrState;

    @Mock
    private TextView mNrFrequency;

    @Mock
    private ServiceState mServiceState;

    @Mock
    private CarrierConfigManager mCarrierConfigManager;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
    }

    @Test
    public void testIsVolteServiceAvailable_Available() {
        when(mImsMmTelManager.isAvailable(
                eq(MmTelFeature.MmTelCapabilities.CAPABILITY_TYPE_VOICE),
                eq(ImsRegistrationImplBase.REGISTRATION_TECH_LTE))).thenReturn(true);

        assertTrue(PhoneInformationUtil.isVolteServiceAvailable(mImsMmTelManager));
    }

    @Test
    public void testIsVolteServiceAvailable_Unavailable() {
        when(mImsMmTelManager.isAvailable(
                eq(MmTelFeature.MmTelCapabilities.CAPABILITY_TYPE_VOICE),
                eq(ImsRegistrationImplBase.REGISTRATION_TECH_LTE))).thenReturn(false);

        assertFalse(PhoneInformationUtil.isVolteServiceAvailable(mImsMmTelManager));
    }

    @Test
    public void testIsVonrServiceAvailable_Available() {
        when(mImsMmTelManager.isAvailable(
                eq(MmTelFeature.MmTelCapabilities.CAPABILITY_TYPE_VOICE),
                eq(ImsRegistrationImplBase.REGISTRATION_TECH_NR))).thenReturn(true);

        assertTrue(PhoneInformationUtil.isVonrServiceAvailable(mImsMmTelManager));
    }

    @Test
    public void testIsCrossSimCallingAvailable_Available() {
        when(mImsMmTelManager.isAvailable(
                eq(MmTelFeature.MmTelCapabilities.CAPABILITY_TYPE_VOICE),
                eq(ImsRegistrationImplBase.REGISTRATION_TECH_CROSS_SIM))).thenReturn(true);

        assertTrue(PhoneInformationUtil.isCrossSimCallingAvailable(mImsMmTelManager));
    }

    @Test
    public void testIsWfcServiceAvailable_Available() {
        when(mImsMmTelManager.isAvailable(
                        eq(MmTelFeature.MmTelCapabilities.CAPABILITY_TYPE_VOICE),
                        eq(ImsRegistrationImplBase.REGISTRATION_TECH_IWLAN)))
                .thenReturn(true);

        assertTrue(PhoneInformationUtil.isWfcServiceAvailable(mImsMmTelManager));
    }

    @Test
    public void testIsImsCapabilityAvailable_Exception() {
        doThrow(new RuntimeException("Test Exception"))
                .when(mImsMmTelManager)
                .isAvailable(anyInt(), anyInt());

        assertFalse(PhoneInformationUtil.isVolteServiceAvailable(mImsMmTelManager));
    }

    @Test
    public void testIsVideoServiceAvailable_Looping_NR_Available() {
        // Mocking: LTE, IWLAN, Cross-SIM unavailable, NR available.
        when(mImsMmTelManager.isAvailable(
                eq(MmTelFeature.MmTelCapabilities.CAPABILITY_TYPE_VIDEO),
                eq(ImsRegistrationImplBase.REGISTRATION_TECH_LTE))).thenReturn(false);
        when(mImsMmTelManager.isAvailable(
                eq(MmTelFeature.MmTelCapabilities.CAPABILITY_TYPE_VIDEO),
                eq(ImsRegistrationImplBase.REGISTRATION_TECH_IWLAN))).thenReturn(false);
        when(mImsMmTelManager.isAvailable(
                eq(MmTelFeature.MmTelCapabilities.CAPABILITY_TYPE_VIDEO),
                eq(ImsRegistrationImplBase.REGISTRATION_TECH_CROSS_SIM))).thenReturn(false);
        when(mImsMmTelManager.isAvailable(
                eq(MmTelFeature.MmTelCapabilities.CAPABILITY_TYPE_VIDEO),
                eq(ImsRegistrationImplBase.REGISTRATION_TECH_NR))).thenReturn(true);

        assertTrue(PhoneInformationUtil.isVideoServiceAvailable(mImsMmTelManager));
    }

    @Test
    public void testToggleData_Connected_Disables() {
        when(mTelephonyManager.getDataState()).thenReturn(TelephonyManager.DATA_CONNECTED);

        PhoneInformationUtil.toggleData(mTelephonyManager);

        verify(mTelephonyManager).setDataEnabled(false);
    }

    @Test
    public void testToggleData_Disconnected_Enables() {
        when(mTelephonyManager.getDataState()).thenReturn(TelephonyManager.DATA_DISCONNECTED);

        PhoneInformationUtil.toggleData(mTelephonyManager);

        verify(mTelephonyManager).setDataEnabled(true);
    }

    @Test
    public void testToggleData_Null_NoOp() {
        PhoneInformationUtil.toggleData(null);
    }

    private void mockContextStrings() {
        when(mContext.getResources()).thenReturn(mResources);

        when(mResources.getString(R.string.radio_info_ims_reg_status_registered))
                .thenReturn("Registered");
        when(mResources.getString(R.string.radio_info_ims_reg_status_not_registered))
                .thenReturn("Not Registered");
        when(mResources.getString(R.string.radio_info_ims_feature_status_available))
                .thenReturn("Available");
        when(mResources.getString(R.string.radio_info_ims_feature_status_unavailable))
                .thenReturn("Unavailable");
        when(mResources.getString(eq(R.string.radio_info_ims_reg_status), any()))
                .thenAnswer(invocation -> {
                    Object[] args = invocation.getArguments();
                    if (args[1] instanceof Object[]) {
                        Object[] formatArgs = (Object[]) args[1];
                        return String.format("%s|%s|%s|%s|%s|%s|%s",
                                formatArgs[0], formatArgs[1], formatArgs[2],
                                formatArgs[3], formatArgs[4], formatArgs[5],
                                formatArgs[6]);
                    } else {
                        return String.format("%s|%s|%s|%s|%s|%s|%s",
                                args[1], args[2], args[3], args[4], args[5],
                                args[6], args[7]);
                    }
                });
    }

    @Test
    public void testFormatImsStatus_AllAvailable_Registered() {
        mockContextStrings();

        String result = PhoneInformationUtil.formatImsStatus(
                mContext,
                true, // registered
                true, // volte
                true, // vonr
                true, // crossSim
                true, // wfc
                true, // vt
                true  // ut
        );

        assertEquals("Registered|Available|Available|Available|Available|Available|Available",
                result);
    }

    @Test
    public void testFormatImsStatus_AllUnavailable_NotRegistered() {
        mockContextStrings();

        String result = PhoneInformationUtil.formatImsStatus(
                mContext,
                false, // registered
                false, // volte
                false, // vonr
                false, // crossSim
                false, // wfc
                false, // vt
                false  // ut
        );

        assertEquals(
                "Not Registered|Unavailable|Unavailable|Unavailable|Unavailable|Unavailable"
                        + "|Unavailable",
                result);
    }

    @Test
    public void testFormatImsStatus_UtUnknown() {
        mockContextStrings();

        String result = PhoneInformationUtil.formatImsStatus(
                mContext,
                true, // registered
                true, // volte
                false, // vonr
                true, // crossSim
                false, // wfc
                true, // vt
                null  // ut (unknown)
        );

        assertEquals("Registered|Available|Unavailable|Available|Unavailable|Available|...",
                result);
    }

    @Test
    public void testUpdateNrStatsUi_Active() {
        NetworkRegistrationInfo nri = new NetworkRegistrationInfo(
                NetworkRegistrationInfo.DOMAIN_PS,
                AccessNetworkConstants.TRANSPORT_TYPE_WWAN,
                NetworkRegistrationInfo.REGISTRATION_STATE_HOME,
                TelephonyManager.NETWORK_TYPE_LTE,
                0, // rejectCause
                false, // emergencyOnly
                null, // availableServices
                null, // cellIdentity
                null, // rplmn
                8, // maxDataCalls
                true, // isDcNrRestricted
                false, // isNrAvailable
                true, // isEnDcAvailable
                null // vopsSupportInfo
        );

        when(mServiceState.getNetworkRegistrationInfo(
                eq(NetworkRegistrationInfo.DOMAIN_PS),
                eq(AccessNetworkConstants.TRANSPORT_TYPE_WWAN)))
                .thenReturn(nri);
        when(mServiceState.getNrState()).thenReturn(NetworkRegistrationInfo.NR_STATE_CONNECTED);
        when(mServiceState.getNrFrequencyRange()).thenReturn(ServiceState.FREQUENCY_RANGE_MMWAVE);

        PhoneInformationUtil.updateNrStatsUi(
                mServiceState,
                mEndcAvailable,
                mDcnrRestricted,
                mNrAvailable,
                mNrState,
                mNrFrequency,
                "TestTag"
        );

        verify(mEndcAvailable).setText("true");
        verify(mDcnrRestricted).setText("true");
        verify(mNrAvailable).setText("false");
        verify(mNrState).setText("CONNECTED");
        verify(mNrFrequency).setText("MMWAVE");
    }

    @Test
    public void testUpdateNrStatsUi_NullServiceState_ClearsUi() {
        PhoneInformationUtil.updateNrStatsUi(
                null,
                mEndcAvailable,
                mDcnrRestricted,
                mNrAvailable,
                mNrState,
                mNrFrequency,
                "TestTag"
        );

        verify(mEndcAvailable).setText("");
        verify(mDcnrRestricted).setText("");
        verify(mNrAvailable).setText("");
        verify(mNrState).setText("");
        verify(mNrFrequency).setText("");
    }

    @Test
    public void testCreateViewAdnListener_StartsActivity() {
        MenuItem.OnMenuItemClickListener listener =
                PhoneInformationUtil.createViewAdnListener(mContext);
        MenuItem mockItem = mock(MenuItem.class);

        boolean handled = listener.onMenuItemClick(mockItem);

        assertTrue(handled);
        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mContext).startActivityAsUser(intentCaptor.capture(),
                eq(android.os.UserHandle.CURRENT));

        Intent intent = intentCaptor.getValue();
        assertEquals(Intent.ACTION_VIEW, intent.getAction());
        assertEquals("com.android.phone", intent.getComponent().getPackageName());
        assertEquals("com.android.phone.SimContacts",
                intent.getComponent().getClassName());
    }

    @Test
    public void testShouldHideNonEmergencyMode_NullCarrierConfig_ReturnsTrue() {
        when(mContext.getSystemServiceName(CarrierConfigManager.class))
                .thenReturn(Context.CARRIER_CONFIG_SERVICE);
        when(mContext.getSystemService(Context.CARRIER_CONFIG_SERVICE)).thenReturn(null);

        assertTrue(PhoneInformationUtil.shouldHideNonEmergencyMode(mContext, 1));
    }

    @Test
    public void testShouldHideNonEmergencyMode_EsosNotSupported_ReturnsTrue() {
        when(mContext.getSystemServiceName(CarrierConfigManager.class))
                .thenReturn(Context.CARRIER_CONFIG_SERVICE);
        when(mContext.getSystemService(Context.CARRIER_CONFIG_SERVICE))
                .thenReturn(mCarrierConfigManager);
        PersistableBundle bundle = new PersistableBundle();
        bundle.putBoolean(CarrierConfigManager.KEY_SATELLITE_ESOS_SUPPORTED_BOOL, false);
        bundle.putBoolean(CarrierConfigManager.KEY_SATELLITE_ATTACH_SUPPORTED_BOOL, true);
        when(mCarrierConfigManager.getConfigForSubId(eq(1), any(), any())).thenReturn(bundle);

        assertTrue(PhoneInformationUtil.shouldHideNonEmergencyMode(mContext, 1));
    }

    @Test
    public void testShouldHideNonEmergencyMode_AttachNotSupported_ReturnsTrue() {
        when(mContext.getSystemServiceName(CarrierConfigManager.class))
                .thenReturn(Context.CARRIER_CONFIG_SERVICE);
        when(mContext.getSystemService(Context.CARRIER_CONFIG_SERVICE))
                .thenReturn(mCarrierConfigManager);
        PersistableBundle bundle = new PersistableBundle();
        bundle.putBoolean(CarrierConfigManager.KEY_SATELLITE_ESOS_SUPPORTED_BOOL, true);
        bundle.putBoolean(CarrierConfigManager.KEY_SATELLITE_ATTACH_SUPPORTED_BOOL, false);
        when(mCarrierConfigManager.getConfigForSubId(eq(1), any(), any())).thenReturn(bundle);

        assertTrue(PhoneInformationUtil.shouldHideNonEmergencyMode(mContext, 1));
    }
}
