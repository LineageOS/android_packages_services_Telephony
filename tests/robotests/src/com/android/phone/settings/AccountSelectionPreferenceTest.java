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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

import android.content.ComponentName;
import android.content.Context;
import android.os.UserHandle;
import android.telecom.PhoneAccount;
import android.telecom.PhoneAccountHandle;
import android.telecom.TelecomManager;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.robolectric.RuntimeEnvironment;

import java.util.ArrayList;
import java.util.List;

@RunWith(AndroidJUnit4.class)
public class AccountSelectionPreferenceTest {

    @Mock
    private AccountSelectionPreference.AccountSelectionListener mListener;

    private Context mContext;
    private AccountSelectionPreference mPreference;
    private TelecomManager mTelecomManager;
    @Before
    public void setUp() {
        MockitoAnnotations.openMocks(this);
        mContext = RuntimeEnvironment.getApplication();
        mTelecomManager = mContext.getSystemService(TelecomManager.class);

        mPreference = new AccountSelectionPreference(mContext);
        mPreference.setListener(mListener);
    }

    @Test
    public void testSetModel() {
        List<PhoneAccountHandle> accounts = new ArrayList<>();
        PhoneAccountHandle handle1 = new PhoneAccountHandle(
                new ComponentName("pkg", "cls"), "id1", UserHandle.of(0));
        PhoneAccountHandle handle2 = new PhoneAccountHandle(
                new ComponentName("pkg", "cls"), "id2", UserHandle.of(0));
        accounts.add(handle1);
        accounts.add(handle2);

        PhoneAccount account1 = PhoneAccount.builder(handle1, "Account 1").build();
        mTelecomManager.registerPhoneAccount(account1);

        PhoneAccount account2 = PhoneAccount.builder(handle2, "Account 2").build();
        mTelecomManager.registerPhoneAccount(account2);

        mPreference.setModel(mTelecomManager, accounts, handle1, "None");

        assertThat(mPreference.getEntries()).isNotNull();
        assertThat(mPreference.getEntries()).hasLength(3);
        assertThat(mPreference.getEntries()[0].toString()).isEqualTo("Account 1");
        assertThat(mPreference.getEntries()[1].toString()).isEqualTo("Account 2");
        assertThat(mPreference.getEntries()[2].toString()).isEqualTo("None");
    }

    @Test
    public void testOnPreferenceChange() {
        List<PhoneAccountHandle> accounts = new ArrayList<>();
        PhoneAccountHandle handle1 = new PhoneAccountHandle(
                new ComponentName("pkg", "cls"), "id1", UserHandle.of(0));
        accounts.add(handle1);

        PhoneAccount account1 = PhoneAccount.builder(handle1, "Account 1").build();
        mTelecomManager.registerPhoneAccount(account1);

        mPreference.setModel(mTelecomManager, accounts, null, "None");

        when(mListener.onAccountSelected(mPreference, handle1)).thenReturn(true);

        mPreference.onPreferenceChange(mPreference, "0");

        verify(mListener).onAccountSelected(mPreference, handle1);
        verify(mListener).onAccountChanged(mPreference);
    }
}
