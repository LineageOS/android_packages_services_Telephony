/*
 * Copyright (C) 2022 The Android Open Source Project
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

package com.android.phone;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.ComponentName;
import android.os.PersistableBundle;
import android.os.UserHandle;
import android.platform.test.flag.junit.SetFlagsRule;
import android.telecom.PhoneAccountHandle;
import android.telephony.CarrierConfigManager;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;

import androidx.test.runner.AndroidJUnit4;

import com.android.TelephonyTestBase;
import com.android.internal.telephony.PhoneFactory;
import com.android.internal.telephony.flags.Flags;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.stubbing.Answer;

@RunWith(AndroidJUnit4.class)
public class PhoneUtilsTest extends TelephonyTestBase {
    @Mock
    private SubscriptionManager mMockSubscriptionManager;
    @Mock
    private SubscriptionInfo mMockSubscriptionInfo;
    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private final int mPhoneAccountHandleIdInteger = 123;
    private final String mPhoneAccountHandleIdString = "123";
    private static final ComponentName PSTN_CONNECTION_SERVICE_COMPONENT = new ComponentName(
            "com.android.phone", "com.android.services.telephony.TelephonyConnectionService");
    private PhoneAccountHandle mPhoneAccountHandleTest = new PhoneAccountHandle(
            PSTN_CONNECTION_SERVICE_COMPONENT, mPhoneAccountHandleIdString);

    @Before
    public void setUp() throws Exception {
        super.setUp();
        when(mMockSubscriptionManager.getActiveSubscriptionInfo(
                eq(mPhoneAccountHandleIdInteger))).thenReturn(mMockSubscriptionInfo);
        when(mPhone.getSubId()).thenReturn(mPhoneAccountHandleIdInteger);

        CarrierConfigManager mockConfigManager =
                mContext.getSystemService(CarrierConfigManager.class);
        doAnswer((Answer<Void>) invocation -> {
            int subId = (int) invocation.getArguments()[0];
            PersistableBundle config = (PersistableBundle) invocation.getArguments()[1];
            if (config != null) {
                mContext.getCarrierConfig(subId).putAll(config);
            }
            return null;
        }).when(mockConfigManager).overrideConfig(anyInt(), any());

        doAnswer((Answer<Void>) invocation -> {
            int subId = (int) invocation.getArguments()[0];
            PersistableBundle config = (PersistableBundle) invocation.getArguments()[1];
            if (config != null) {
                mContext.getCarrierConfig(subId).putAll(config);
            }
            return null;
        }).when(mockConfigManager).overrideConfig(anyInt(), any(), anyBoolean());
        mSetFlagsRule.enableFlags(Flags.FLAG_ALLOW_SKIP_PASSWORD_VALIDATION_FOR_CALL_BARRING);
    }

    @Test
    public void testIsPhoneAccountActive() throws Exception {
        assertTrue(PhoneUtils.isPhoneAccountActive(
                mMockSubscriptionManager, mPhoneAccountHandleTest));
    }

    @Test
    public void testGetPhoneForPhoneAccountHandle() throws Exception {
        assertEquals(mPhone, PhoneUtils.getPhoneForPhoneAccountHandle(
                mPhoneAccountHandleTest));
    }

    @Test
    public void testMakePstnPhoneAccountHandleWithPrefix() throws Exception {
        PhoneAccountHandle phoneAccountHandleTest = new PhoneAccountHandle(
                PSTN_CONNECTION_SERVICE_COMPONENT, mPhoneAccountHandleIdString);
        assertEquals(phoneAccountHandleTest, PhoneUtils.makePstnPhoneAccountHandleWithId(
                mPhoneAccountHandleIdString, null));
    }

    @Test
    public void testMakePstnPhoneAccountHandleWithPrefixForAnotherUser() throws Exception {
        UserHandle userHandle = new UserHandle(10);
        PhoneAccountHandle phoneAccountHandleTest = new PhoneAccountHandle(
                PSTN_CONNECTION_SERVICE_COMPONENT, mPhoneAccountHandleIdString, userHandle);
        assertEquals(phoneAccountHandleTest, PhoneUtils.makePstnPhoneAccountHandleWithId(
                mPhoneAccountHandleIdString, userHandle));
    }

    @Test
    public void testRequiresPasswordForCallBarring_returnsFalse() {
        CarrierConfigManager configManager = mContext.getSystemService(CarrierConfigManager.class);
        PersistableBundle bundle = new PersistableBundle();
        bundle.putBoolean(CarrierConfigManager.KEY_CALL_BARRING_REQUIRES_PASSWORD_BOOL, false);
        configManager.overrideConfig(mPhoneAccountHandleIdInteger, bundle);

        assertFalse(PhoneUtils.requiresPasswordForCallBarring(mPhoneAccountHandleIdInteger));
    }

    @Test
    public void testRequiresPasswordForCallBarring_returnsTrue() {
        CarrierConfigManager configManager = mContext.getSystemService(CarrierConfigManager.class);
        PersistableBundle bundle = new PersistableBundle();
        bundle.putBoolean(CarrierConfigManager.KEY_CALL_BARRING_REQUIRES_PASSWORD_BOOL, true);
        configManager.overrideConfig(mPhoneAccountHandleIdInteger, bundle);

        assertTrue(PhoneUtils.requiresPasswordForCallBarring(mPhoneAccountHandleIdInteger));
    }

    @Test
    public void testRequiresPasswordForCallBarring_flagDisabled_returnsTrue() {
        mSetFlagsRule.disableFlags(Flags.FLAG_ALLOW_SKIP_PASSWORD_VALIDATION_FOR_CALL_BARRING);

        CarrierConfigManager configManager = mContext.getSystemService(CarrierConfigManager.class);
        PersistableBundle bundle = new PersistableBundle();
        bundle.putBoolean(CarrierConfigManager.KEY_CALL_BARRING_REQUIRES_PASSWORD_BOOL, false);
        configManager.overrideConfig(mPhoneAccountHandleIdInteger, bundle);

        // Should return true regardless of the bundle value because the flag is disabled
        assertTrue(PhoneUtils.requiresPasswordForCallBarring(mPhoneAccountHandleIdInteger));
    }

    @Test
    public void testRequiresPasswordForCallBarring_defaultTrue() {
        mContext.getCarrierConfig(mPhoneAccountHandleIdInteger).clear();

        // No value set in bundle
        assertTrue(PhoneUtils.requiresPasswordForCallBarring(mPhoneAccountHandleIdInteger));
    }

    @Test
    public void testRegisterIccStatus_validPhoneId() {
        PhoneUtils.registerIccStatus(null, 1, 0);
        verify(mMockIccCard).registerForNetworkLocked(eq(null), eq(1), eq(mPhone));
    }

    @Test
    public void testRegisterIccStatus_invalidPhoneId_ignored() {
        int invalidPhoneId = PhoneFactory.getPhones().length;
        PhoneUtils.registerIccStatus(null, 1, invalidPhoneId);
        verify(mMockIccCard, never()).registerForNetworkLocked(any(), anyInt(), any());

        PhoneUtils.registerIccStatus(null, 1, -1);
        verify(mMockIccCard, never()).registerForNetworkLocked(any(), anyInt(), any());
    }

    @Test
    public void testUnregisterIccStatus_validPhoneId() {
        PhoneUtils.unregisterIccStatus(null, 0);
        verify(mMockIccCard).unregisterForNetworkLocked(eq(null));
    }

    @Test
    public void testUnregisterIccStatus_invalidPhoneId_ignored() {
        int invalidPhoneId = PhoneFactory.getPhones().length;
        PhoneUtils.unregisterIccStatus(null, invalidPhoneId);
        verify(mMockIccCard, never()).unregisterForNetworkLocked(any());

        PhoneUtils.unregisterIccStatus(null, -1);
        verify(mMockIccCard, never()).unregisterForNetworkLocked(any());
    }

    @Test
    public void testGetUssdDialogTitle_withCarrierName() {
        when(mPhone.getCarrierName()).thenReturn("Test Carrier");
        // app (PhoneGlobals) can be simulated via mContext resources for simple string fetching
        String title = PhoneUtils.getUssdDialogTitle(PhoneGlobals.getInstance(), mPhone);
        // Verify it contains carrier name
        assertTrue(title.contains("Test Carrier"));
    }

    @Test
    public void testGetUssdDialogTitle_withEmptyCarrierName() {
        when(mPhone.getCarrierName()).thenReturn("");
        String title = PhoneUtils.getUssdDialogTitle(PhoneGlobals.getInstance(), mPhone);
        // Verify it returns default title
        assertEquals(mContext.getResources().getString(
                R.string.default_carrier_mmi_msg_title), title);
    }

    @Test
    public void testGetUssdDialogTitle_withNullPhone() {
        String title = PhoneUtils.getUssdDialogTitle(PhoneGlobals.getInstance(), null);
        // Verify it returns default title
        assertEquals(mContext.getResources().getString(
                R.string.default_carrier_mmi_msg_title), title);
    }
}
