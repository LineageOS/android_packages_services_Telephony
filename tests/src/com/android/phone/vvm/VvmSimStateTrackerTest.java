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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.telecom.PhoneAccountHandle;
import android.telephony.ServiceState;
import android.telephony.TelephonyCallback;
import android.telephony.TelephonyManager;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;

@RunWith(AndroidJUnit4.class)
public class VvmSimStateTrackerTest {

    @Mock
    private Context mContext;
    @Mock
    private TelephonyManager mTelephonyManager;
    @Mock
    private TelephonyManager mSubTelephonyManager;
    @Mock
    private ServiceState mServiceState;

    private PhoneAccountHandle mPhoneAccountHandle;
    private VvmSimStateTracker mTracker;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        clearStaticState();

        mPhoneAccountHandle = new PhoneAccountHandle(
                new ComponentName("com.android.phone", "VvmSimStateTrackerTest"), "1");

        when(mContext.getSystemServiceName(TelephonyManager.class))
                .thenReturn(Context.TELEPHONY_SERVICE);
        when(mContext.getSystemService(Context.TELEPHONY_SERVICE))
                .thenReturn(mTelephonyManager);
        when(mTelephonyManager.createForPhoneAccountHandle(mPhoneAccountHandle))
                .thenReturn(mSubTelephonyManager);
        when(mSubTelephonyManager.getServiceState()).thenReturn(mServiceState);

        mTracker = new VvmSimStateTracker();

        // Try to set boot completed to true, in case it's not set.
        try {
            android.os.SystemProperties.set("sys.boot_completed", "true");
        } catch (Exception e) {
            // Ignore if we don't have permission, hope it is already true.
        }
    }

    @After
    public void tearDown() throws Exception {
        clearStaticState();
    }

    private void clearStaticState() throws Exception {
        Field listenersField = VvmSimStateTracker.class.getDeclaredField("sListeners");
        listenersField.setAccessible(true);
        Map<?, ?> listeners = (Map<?, ?>) listenersField.get(null);
        if (listeners != null) {
            listeners.clear();
        }

        Field preBootField = VvmSimStateTracker.class.getDeclaredField("sPreBootHandles");
        preBootField.setAccessible(true);
        Set<?> preBootHandles = (Set<?>) preBootField.get(null);
        if (preBootHandles != null) {
            preBootHandles.clear();
        }
    }

    private void callOnCarrierConfigChanged(
            Context context, PhoneAccountHandle handle) throws Exception {
        Method method = VvmSimStateTracker.class.getDeclaredMethod(
                "onCarrierConfigChanged", Context.class, PhoneAccountHandle.class);
        method.setAccessible(true);
        method.invoke(mTracker, context, handle);
    }

    @Test
    public void testCarrierConfigChanged_OutOfService_RegistersListener() throws Exception {
        // Setup: Out of service
        when(mServiceState.getState()).thenReturn(ServiceState.STATE_OUT_OF_SERVICE);

        // Action: Carrier config changed
        callOnCarrierConfigChanged(mContext, mPhoneAccountHandle);

        // Verify: Callback is registered
        verify(mSubTelephonyManager).registerTelephonyCallback(
                eq(TelephonyManager.INCLUDE_LOCATION_DATA_NONE),
                any(Executor.class),
                any(TelephonyCallback.class));
    }

    @Test
    public void testCarrierConfigChanged_MultipleTimes_OutOfService_UnregistersPreviousListeners()
            throws Exception {
        // Setup: Out of service
        when(mServiceState.getState()).thenReturn(ServiceState.STATE_OUT_OF_SERVICE);

        // Action: Carrier config changed 3 times
        callOnCarrierConfigChanged(mContext, mPhoneAccountHandle);
        callOnCarrierConfigChanged(mContext, mPhoneAccountHandle);
        callOnCarrierConfigChanged(mContext, mPhoneAccountHandle);

        // Verify: registerTelephonyCallback called 3 times
        ArgumentCaptor<TelephonyCallback> callbackCaptor =
                ArgumentCaptor.forClass(TelephonyCallback.class);
        verify(mSubTelephonyManager, times(3)).registerTelephonyCallback(
                eq(TelephonyManager.INCLUDE_LOCATION_DATA_NONE),
                any(Executor.class),
                callbackCaptor.capture());

        java.util.List<TelephonyCallback> registeredCallbacks = callbackCaptor.getAllValues();
        assertEquals(3, registeredCallbacks.size());
        TelephonyCallback callback1 = registeredCallbacks.get(0);
        TelephonyCallback callback2 = registeredCallbacks.get(1);
        TelephonyCallback callback3 = registeredCallbacks.get(2);

        // Verify: unregisterTelephonyCallback called for callback1 and callback2, but NOT callback3
        verify(mTelephonyManager).unregisterTelephonyCallback(eq(callback1));
        verify(mTelephonyManager).unregisterTelephonyCallback(eq(callback2));
        verify(mTelephonyManager, never()).unregisterTelephonyCallback(eq(callback3));
    }

    @Test
    public void testCarrierConfigChanged_InService_DoesNotRegisterListener() throws Exception {
        // Setup: In service
        when(mServiceState.getState()).thenReturn(ServiceState.STATE_IN_SERVICE);

        // Action: Carrier config changed
        callOnCarrierConfigChanged(mContext, mPhoneAccountHandle);

        // Verify: Callback is NOT registered
        verify(mSubTelephonyManager, never()).registerTelephonyCallback(
                anyInt(),
                any(Executor.class),
                any(TelephonyCallback.class));
    }

    @Test
    public void testCarrierConfigChanged_InService_SendsConnected() throws Exception {
        // Setup: In service
        when(mServiceState.getState()).thenReturn(ServiceState.STATE_IN_SERVICE);

        // Action: Carrier config changed
        callOnCarrierConfigChanged(mContext, mPhoneAccountHandle);

        // Verify: startService is called (via RemoteVvmTaskManager)
        verify(mContext).startService(any(Intent.class));
    }

    @Test
    public void testServiceGoesInService_UnregistersListener() throws Exception {
        // Setup: Out of service
        when(mServiceState.getState()).thenReturn(ServiceState.STATE_OUT_OF_SERVICE);

        // Action: Carrier config changed -> registers listener
        callOnCarrierConfigChanged(mContext, mPhoneAccountHandle);

        // Capture the registered callback
        ArgumentCaptor<TelephonyCallback> callbackCaptor =
                ArgumentCaptor.forClass(TelephonyCallback.class);
        verify(mSubTelephonyManager).registerTelephonyCallback(
                eq(TelephonyManager.INCLUDE_LOCATION_DATA_NONE),
                any(Executor.class),
                callbackCaptor.capture());

        TelephonyCallback callback = callbackCaptor.getValue();
        assertTrue(callback instanceof TelephonyCallback.ServiceStateListener);
        TelephonyCallback.ServiceStateListener serviceStateListener =
                (TelephonyCallback.ServiceStateListener) callback;

        // Simulate going in service
        ServiceState inServiceState = mock(ServiceState.class);
        when(inServiceState.getState()).thenReturn(ServiceState.STATE_IN_SERVICE);

        serviceStateListener.onServiceStateChanged(inServiceState);

        // Verify: unregister is called
        verify(mTelephonyManager).unregisterTelephonyCallback(eq(callback));
        // Verify: startService is called (connected event sent)
        verify(mContext).startService(any(Intent.class));
    }
}
