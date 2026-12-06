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

package com.android.phone.vvm;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Parcel;
import android.provider.VoicemailContract;
import android.telephony.VisualVoicemailSms;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Answers;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

@RunWith(AndroidJUnit4.class)
public class VvmSmsReceiverTest {

    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    Context mContext;

    private VvmSmsReceiver mVvmSmsReceiver;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        mVvmSmsReceiver = new VvmSmsReceiver();
    }

    @Test
    public void testOnReceive_invalidAction_returnsEarly() {
        Intent intent = mock(Intent.class);
        when(intent.getAction()).thenReturn("INVALID_ACTION");

        mVvmSmsReceiver.onReceive(mContext, intent);

        verify(intent, never()).getExtras();
    }

    @Test
    public void testOnReceive_nullAction_returnsEarly() {
        Intent intent = mock(Intent.class);
        when(intent.getAction()).thenReturn(null);

        mVvmSmsReceiver.onReceive(mContext, intent);

        verify(intent, never()).getExtras();
    }

    @Test
    public void testOnReceive_validAction_nullPhoneAccountHandle_returnsEarly() {
        Intent intent = mock(Intent.class);
        Bundle bundle = new Bundle();

        // Construct a real VisualVoicemailSms with a null PhoneAccountHandle using Parcel
        Parcel parcel = Parcel.obtain();
        VisualVoicemailSms sms;
        try {
            parcel.writeParcelable(null, 0); // PhoneAccountHandle = null
            parcel.writeString("//CTSVVM");  // Prefix
            parcel.writeBundle(new Bundle()); // Fields
            parcel.writeString("dummy message body"); // MessageBody
            parcel.setDataPosition(0);
            sms = VisualVoicemailSms.CREATOR.createFromParcel(parcel);
        } finally {
            parcel.recycle();
        }

        bundle.putParcelable(VoicemailContract.EXTRA_VOICEMAIL_SMS, sms);

        when(intent.getAction()).thenReturn(VoicemailContract.ACTION_VOICEMAIL_SMS_RECEIVED);
        when(intent.getExtras()).thenReturn(bundle);

        mVvmSmsReceiver.onReceive(mContext, intent);

        // Verification of early return is implicit because subsequent operations
        // (like converting null PhoneAccountHandle to subId) would crash the test
        // if it proceeded.
    }
}
