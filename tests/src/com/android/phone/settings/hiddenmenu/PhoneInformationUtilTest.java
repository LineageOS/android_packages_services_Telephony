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

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

import android.telephony.ims.ImsMmTelManager;
import android.telephony.ims.feature.MmTelFeature;
import android.telephony.ims.stub.ImsRegistrationImplBase;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

@RunWith(AndroidJUnit4.class)
public class PhoneInformationUtilTest {

    @Mock
    private ImsMmTelManager mImsMmTelManager;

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
}
