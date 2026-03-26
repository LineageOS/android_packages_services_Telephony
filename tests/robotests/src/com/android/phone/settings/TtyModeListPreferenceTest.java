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

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.os.PersistableBundle;
import android.provider.Settings;
import android.telecom.TelecomManager;
import android.telephony.CarrierConfigManager;
import android.telephony.SubscriptionManager;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.android.phone.PhoneGlobals;
import com.android.phone.PhoneInterfaceManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.shadows.ShadowCarrierConfigManager;

import java.lang.reflect.Field;

@RunWith(AndroidJUnit4.class)
public class TtyModeListPreferenceTest {

    private Context mContext;
    @Mock
    private PhoneInterfaceManager mPhoneInterfaceManager;
    @Mock
    private PhoneGlobals mPhoneGlobals;
    private ShadowCarrierConfigManager mShadowCarrierConfigManager;

    private TtyModeListPreference mPreference;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.openMocks(this);
        mContext = RuntimeEnvironment.getApplication();
        mShadowCarrierConfigManager = shadowOf(
                mContext.getSystemService(CarrierConfigManager.class));

        // Mock PhoneGlobals.getInstance() via reflection for fallback testing
        Field instanceField = PhoneGlobals.class.getDeclaredField("sMe");
        instanceField.setAccessible(true);
        instanceField.set(null, mPhoneGlobals);
        mPhoneGlobals.phoneMgr = mock(PhoneInterfaceManager.class);

        // Use an anonymous subclass to inject the mock PhoneInterfaceManager
        mPreference =
                new TtyModeListPreference(mContext, null) {
                    @Override
                    protected PhoneInterfaceManager getPhoneInterfaceManager() {
                        return mPhoneInterfaceManager;
                    }
                };

        when(mPhoneInterfaceManager.isRttSupported(anyInt())).thenReturn(false);
    }

    @Test
    public void testInit_LoadsSetting() {
        Settings.Secure.putInt(mContext.getContentResolver(),
                Settings.Secure.PREFERRED_TTY_MODE, TelecomManager.TTY_MODE_FULL);

        mPreference.init();

        assertThat(mPreference.getValue())
                .isEqualTo(Integer.toString(TelecomManager.TTY_MODE_FULL));
    }

    @Test
    public void testOnPreferenceChange_UpdatesSetting() {
        mPreference.init();

        mPreference.onPreferenceChange(mPreference, Integer.toString(TelecomManager.TTY_MODE_HCO));

        int settingsTtyMode = Settings.Secure.getInt(mContext.getContentResolver(),
                Settings.Secure.PREFERRED_TTY_MODE, -1);
        assertThat(settingsTtyMode).isEqualTo(TelecomManager.TTY_MODE_HCO);
    }

    @Test
    public void testInit_HidesHcoVcoWhenRttSupported() {
        when(mPhoneInterfaceManager.isRttSupported(anyInt())).thenReturn(true);
        PersistableBundle config = new PersistableBundle();
        config.putBoolean(CarrierConfigManager.KEY_HIDE_TTY_HCO_VCO_WITH_RTT_BOOL, true);
        mShadowCarrierConfigManager.setConfigForSubId(
                SubscriptionManager.getDefaultVoiceSubscriptionId(), config);

        mPreference.init();

        // Should only have 2 entries (OFF and FULL)
        assertThat(mPreference.getEntries()).hasLength(2);
    }

    @Test
    public void testInit_ShowsAllModesWhenHcoVcoNotHiddenByConfig() {
        // Arrange: RTT supported but config says DO NOT hide
        when(mPhoneInterfaceManager.isRttSupported(anyInt())).thenReturn(true);
        PersistableBundle config = new PersistableBundle();
        config.putBoolean(CarrierConfigManager.KEY_HIDE_TTY_HCO_VCO_WITH_RTT_BOOL, false);
        mShadowCarrierConfigManager.setConfigForSubId(
                SubscriptionManager.getDefaultVoiceSubscriptionId(), config);

        // Act
        mPreference.init();

        // Assert: Should have all 4 entries (OFF, FULL, HCO, VCO)
        assertThat(mPreference.getEntries()).hasLength(4);
    }

    @Test
    public void testInit_UsesInjectedPhoneInterfaceManager() {
        // Arrange
        when(mPhoneInterfaceManager.isRttSupported(anyInt())).thenReturn(true);
        PersistableBundle config = new PersistableBundle();
        config.putBoolean(CarrierConfigManager.KEY_HIDE_TTY_HCO_VCO_WITH_RTT_BOOL, true);
        mShadowCarrierConfigManager.setConfigForSubId(
                SubscriptionManager.getDefaultVoiceSubscriptionId(), config);

        // Act
        mPreference.init();

        // Assert: Verify that the mock was used to trigger the "hide" logic
        assertThat(mPreference.getEntries()).hasLength(2);
    }

    @Test
    public void testInit_FallsBackToPhoneGlobalsByDefault() {
        // Arrange: Use a regular instance that doesn't override the getter
        TtyModeListPreference normalPreference = new TtyModeListPreference(mContext, null);

        when(mPhoneGlobals.phoneMgr.isRttSupported(anyInt())).thenReturn(true);
        PersistableBundle config = new PersistableBundle();
        config.putBoolean(CarrierConfigManager.KEY_HIDE_TTY_HCO_VCO_WITH_RTT_BOOL, true);
        mShadowCarrierConfigManager.setConfigForSubId(
                SubscriptionManager.getDefaultVoiceSubscriptionId(), config);

        // Act
        normalPreference.init();

        // Assert: Should still hide entries if fallback works
        assertThat(normalPreference.getEntries()).hasLength(2);
    }
}
