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

package com.android.services.telephony;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;

import android.content.ComponentName;
import android.content.Context;
import android.os.Bundle;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.telecom.Connection;
import android.telecom.PhoneAccountHandle;
import android.telecom.TelecomManager;
import android.telephony.ims.ImsCallProfile;

import androidx.test.runner.AndroidJUnit4;

import com.android.TelephonyTestBase;
import com.android.ims.ImsCall;
import com.android.internal.telephony.PhoneConstants;
import com.android.internal.telephony.flags.Flags;
import com.android.internal.telephony.imsphone.ImsPhoneConnection;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;

@RunWith(AndroidJUnit4.class)
public class PstnIncomingCallNotifierTest extends TelephonyTestBase {

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock private ImsPhoneConnection mImsPhoneConnection;
    @Mock private ImsCall mImsCall;
    @Mock private TelecomManager mTelecomManager;

    private PstnIncomingCallNotifier mNotifier;
    private static final PhoneAccountHandle HANDLE =
            new PhoneAccountHandle(new ComponentName("test", "test"), "1");

    @Before
    public void setUp() throws Exception {
        super.setUp();
        doReturn(1).when(mPhone).getSubId();
        doReturn(PhoneConstants.PHONE_TYPE_IMS).when(mPhone).getPhoneType();
        doReturn(mContext).when(mPhone).getContext();

        doReturn(Context.TELECOM_SERVICE).when(mContext)
                .getSystemServiceName(TelecomManager.class);
        doReturn(mTelecomManager).when(mContext)
                .getSystemService(Context.TELECOM_SERVICE);

        doReturn(PhoneConstants.PHONE_TYPE_IMS).when(mImsPhoneConnection).getPhoneType();
        doReturn(mImsCall).when(mImsPhoneConnection).getImsCall();
        doReturn(TelecomManager.PRESENTATION_ALLOWED).when(mImsPhoneConnection)
                .getNumberPresentation();
        doReturn("1234567890").when(mImsPhoneConnection).getAddress();

        mNotifier = new PstnIncomingCallNotifier(mPhone);
    }

    @After
    public void tearDown() throws Exception {
        mNotifier = null;
        super.tearDown();
    }

    @Test
    @EnableFlags(Flags.FLAG_PROPAGATE_SIP_INVITE_EXTRAS_SYNCHRONOUSLY)
    public void testSendIncomingCallIntent_synchronizesSipInviteExtras_whenFlagEnabled() {
        ImsCallProfile profile = new ImsCallProfile();
        String sipInviteFields = "test_sip_invite_field_data";
        profile.setCallExtra(ImsCallProfile.EXTRA_ADDITIONAL_SIP_INVITE_FIELDS, sipInviteFields);
        doReturn(profile).when(mImsCall).getCallProfile();

        mNotifier.sendIncomingCallIntent(mImsPhoneConnection, HANDLE);

        ArgumentCaptor<Bundle> extrasCaptor = ArgumentCaptor.forClass(Bundle.class);
        verify(mTelecomManager).addNewIncomingCall(eq(HANDLE), extrasCaptor.capture());
        Bundle extras = extrasCaptor.getValue();
        assertNotNull(extras);
        assertEquals(sipInviteFields, extras.getString(Connection.EXTRA_SIP_INVITE));
    }

    @Test
    @DisableFlags(Flags.FLAG_PROPAGATE_SIP_INVITE_EXTRAS_SYNCHRONOUSLY)
    public void testSendIncomingCallIntent_doesNotSynchronizeSipInviteExtras_whenFlagDisabled() {
        ImsCallProfile profile = new ImsCallProfile();
        String sipInviteFields = "test_sip_invite_field_data";
        profile.setCallExtra(ImsCallProfile.EXTRA_ADDITIONAL_SIP_INVITE_FIELDS, sipInviteFields);
        doReturn(profile).when(mImsCall).getCallProfile();

        mNotifier.sendIncomingCallIntent(mImsPhoneConnection, HANDLE);

        ArgumentCaptor<Bundle> extrasCaptor = ArgumentCaptor.forClass(Bundle.class);
        verify(mTelecomManager).addNewIncomingCall(eq(HANDLE), extrasCaptor.capture());
        Bundle extras = extrasCaptor.getValue();
        assertNotNull(extras);
        assertNull(extras.getString(Connection.EXTRA_SIP_INVITE));
    }
}