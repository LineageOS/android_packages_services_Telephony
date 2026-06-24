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

package com.android.phone.security;

import static android.content.Intent.ACTION_USER_LOCKSCREEN_KNOWLEDGE_FACTOR_CHANGED;
import static android.telephony.TelephonyManager.SIM_PIN_ENROLLMENT_STATUS_PLATFORM_MANAGED;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.os.UserHandle;
import android.os.UserManager;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.testing.AndroidTestingRunner;

import com.android.internal.os.BackgroundThread;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Answers;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

@RunWith(AndroidTestingRunner.class)
public class LockscreenRemovalReceiverTest {
    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    Context mContext;

    @Mock KeyguardManager mKeyguardManager;

    @Mock UserManager mUserManager;

    @Mock SubscriptionManager mSubscriptionManager;

    @Mock TelephonyManager mTelephonyManager;

    @Mock TelephonyManager mSubTelephonyManager;

    @Mock SubscriptionInfo mSubscriptionInfo;

    UserHandle mUserHandle = new UserHandle(0);

    LockscreenRemovalReceiver mReceiver;

    private <T> void mockContextSystemService(Class<T> clazz, T obj) {
        when(mContext.getSystemServiceName(eq(clazz))).thenReturn(clazz.getSimpleName());
        when(mContext.getSystemService(clazz.getSimpleName())).thenReturn(obj);
    }

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);

        mockContextSystemService(KeyguardManager.class, mKeyguardManager);
        mockContextSystemService(UserManager.class, mUserManager);
        mockContextSystemService(SubscriptionManager.class, mSubscriptionManager);
        mockContextSystemService(TelephonyManager.class, mTelephonyManager);

        mReceiver = new LockscreenRemovalReceiver();

        when(mUserManager.getMainUser()).thenReturn(mUserHandle);
        when(mKeyguardManager.isDeviceSecure(eq(0))).thenReturn(false);

        when(mSubscriptionInfo.getSubscriptionId()).thenReturn(1);
        when(mTelephonyManager.createForSubscriptionId(1)).thenReturn(mSubTelephonyManager);
        when(mSubTelephonyManager.getSimAutoPinManagementEnrollmentStatus())
                .thenReturn(SIM_PIN_ENROLLMENT_STATUS_PLATFORM_MANAGED);

        when(mSubscriptionManager.getActiveSubscriptionInfoList())
                .thenReturn(List.of(mSubscriptionInfo));
        when(mContext.getApplicationContext()).thenReturn(mContext);
    }

    private void waitForBackgroundThread() {
        final CompletableFuture<Object> future = new CompletableFuture<>();
        BackgroundThread.getHandler().post(() -> future.complete(new Object()));
        try {
            future.get();
        } catch (InterruptedException | ExecutionException ignore) {
        }
    }

    @Test
    @RequiresFlagsEnabled(android.security.Flags.FLAG_AUTO_SIM_PIN_MANAGEMENT)
    public void testOnReceive_onlyEmbeddedSims() {
        when(mSubscriptionInfo.isEmbedded()).thenReturn(true);

        Intent intent = new Intent(ACTION_USER_LOCKSCREEN_KNOWLEDGE_FACTOR_CHANGED);
        mReceiver.onReceive(mContext, intent);

        waitForBackgroundThread();
        verify(mSubTelephonyManager, never()).unenrollSimFromAutoPinManagement(any(), any());
    }

    @Test
    @RequiresFlagsEnabled(android.security.Flags.FLAG_AUTO_SIM_PIN_MANAGEMENT)
    public void testOnReceive_physicalSim() {
        when(mSubscriptionInfo.isEmbedded()).thenReturn(false);

        Intent intent = new Intent(ACTION_USER_LOCKSCREEN_KNOWLEDGE_FACTOR_CHANGED);
        mReceiver.onReceive(mContext, intent);

        waitForBackgroundThread();
        verify(mSubTelephonyManager, times(1)).unenrollSimFromAutoPinManagement(any(), any());
    }

    @Test
    @RequiresFlagsEnabled(android.security.Flags.FLAG_AUTO_SIM_PIN_MANAGEMENT)
    public void testOnReceive_incorrectAction() {
        when(mSubscriptionInfo.isEmbedded()).thenReturn(false);

        Intent intent = new Intent(Intent.ACTION_IDLE_MAINTENANCE_END);
        mReceiver.onReceive(mContext, intent);

        waitForBackgroundThread();
        verify(mSubTelephonyManager, never()).unenrollSimFromAutoPinManagement(any(), any());
    }

    @Test
    @RequiresFlagsEnabled(android.security.Flags.FLAG_AUTO_SIM_PIN_MANAGEMENT)
    public void testOnReceive_lockscreenAdded() {
        when(mSubscriptionInfo.isEmbedded()).thenReturn(false);
        when(mKeyguardManager.isDeviceSecure(eq(0))).thenReturn(true);

        Intent intent = new Intent(Intent.ACTION_USER_LOCKSCREEN_KNOWLEDGE_FACTOR_CHANGED);
        mReceiver.onReceive(mContext, intent);

        waitForBackgroundThread();
        verify(mSubTelephonyManager, never()).unenrollSimFromAutoPinManagement(any(), any());
    }
}
