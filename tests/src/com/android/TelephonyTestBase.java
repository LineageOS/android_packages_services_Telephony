/*
 * Copyright (C) 2016 The Android Open Source Project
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
 * limitations under the License
 */

package com.android;

import static org.junit.Assert.assertNotNull;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doReturn;

import android.content.ContextWrapper;
import android.content.res.Resources;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.TestLooperManager;
import android.telephony.ServiceState;
import android.telephony.SubscriptionManager;
import android.util.Log;

import androidx.test.InstrumentationRegistry;

import com.android.internal.telephony.GsmCdmaPhone;
import com.android.internal.telephony.HalVersion;
import com.android.internal.telephony.IccCard;
import com.android.internal.telephony.IccCardConstants;
import com.android.internal.telephony.Phone;
import com.android.internal.telephony.PhoneConfigurationManager;
import com.android.internal.telephony.PhoneFactory;
import com.android.internal.telephony.ServiceStateTracker;
import com.android.internal.telephony.data.DataConfigManager;
import com.android.internal.telephony.data.DataNetworkController;
import com.android.internal.telephony.emergency.EmergencyStateTracker;
import com.android.internal.telephony.metrics.MetricsCollector;
import com.android.internal.telephony.metrics.PersistAtomsStorage;
import com.android.internal.telephony.satellite.SatelliteController;
import com.android.internal.telephony.util.WorkerThread;
import com.android.phone.PhoneGlobals;
import com.android.phone.PhoneInterfaceManager;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

/**
 * Helper class to load Mockito Resources into Telephony unit tests.
 */
public class TelephonyTestBase {
    @Rule public final MockitoRule mocks = MockitoJUnit.rule();

    protected TestContext mContext;
    @Mock protected PhoneGlobals mPhoneGlobals;
    @Mock protected GsmCdmaPhone mPhone;
    @Mock protected DataNetworkController mDataNetworkController;
    @Mock protected IccCard mMockIccCard;
    @Mock private MetricsCollector mMetricsCollector;

    private HandlerThread mTestHandlerThread;
    protected Looper mTestLooper;
    protected TestLooperManager mLooperManager;

    private final HashMap<InstanceKey, Object> mOldInstances = new HashMap<>();
    private final LinkedList<InstanceKey> mInstanceKeys = new LinkedList<>();

    @Before
    public void setUp() throws Exception {
        WorkerThread.reset();
        SubscriptionManager.clearCaches();
        if (Looper.myLooper() == null) {
            Looper.prepare();
        }

        doCallRealMethod().when(mPhoneGlobals).getBaseContext();
        doCallRealMethod().when(mPhoneGlobals).getResources();
        doCallRealMethod().when(mPhoneGlobals).getSystemService(Mockito.anyString());
        doCallRealMethod().when(mPhoneGlobals).getSystemService(Mockito.any(Class.class));
        doCallRealMethod().when(mPhoneGlobals).getSystemServiceName(Mockito.any(Class.class));
        doReturn(mPhoneGlobals).when(mPhoneGlobals).getApplicationContext();

        mContext = spy(new TestContext());
        replaceInstance(ContextWrapper.class, "mBase", mPhoneGlobals, mContext);

        Resources resources = InstrumentationRegistry.getTargetContext().getResources();
        assertNotNull(resources);
        doReturn(resources).when(mContext).getResources();

        ServiceStateTracker sst = Mockito.mock(ServiceStateTracker.class);
        ServiceState ss = Mockito.mock(ServiceState.class);
        doReturn(ss).when(sst).getServiceState();
        doReturn(IccCardConstants.State.UNKNOWN).when(mMockIccCard).getState();

        configureMockPhone(mPhone, sst, ss, mDataNetworkController);
        // Preserve original behavior for primary mock phone to call real getServiceState()
        doCallRealMethod().when(mPhone).getServiceState();

        int numPhones = 1;
        try {
            Phone[] realPhones = PhoneFactory.getPhones();
            if (realPhones != null) {
                numPhones = realPhones.length;
            }
        } catch (IllegalStateException e) {
            // PhoneFactory defaults not made yet, default to 1
        }
        Phone[] mockPhones = new Phone[numPhones];
        mockPhones[0] = mPhone;
        for (int i = 1; i < numPhones; i++) {
            GsmCdmaPhone secondaryMock = Mockito.mock(GsmCdmaPhone.class);
            configureMockPhone(secondaryMock, sst, ss, mDataNetworkController);
            mockPhones[i] = secondaryMock;
        }



        replaceInstance(PhoneFactory.class, "sMadeDefaults", null, true);
        replaceInstance(PhoneFactory.class, "sPhone", null, mPhone);
        replaceInstance(PhoneFactory.class, "sPhones", null, mockPhones);
        replaceInstance(PhoneGlobals.class, "sMe", null, mPhoneGlobals);
        replaceInstance(PhoneFactory.class, "sMetricsCollector", null, mMetricsCollector);
        replaceInstance(SatelliteController.class, "sInstance", null,
                Mockito.mock(SatelliteController.class));
        replaceInstance(EmergencyStateTracker.class,
                "INSTANCE", null,
                Mockito.mock(EmergencyStateTracker.class));

        doReturn(Mockito.mock(PersistAtomsStorage.class)).when(mMetricsCollector).getAtomsStorage();

        doReturn(mDataNetworkController).when(mPhone).getDataNetworkController();
        doReturn(Collections.emptyList()).when(mDataNetworkController)
                .getInternetDataDisallowedReasons();
        doReturn(Mockito.mock(DataConfigManager.class)).when(mDataNetworkController)
                .getDataConfigManager();

        mPhoneGlobals.phoneMgr = Mockito.mock(PhoneInterfaceManager.class);
    }

    @After
    public void tearDown() throws Exception {
        WorkerThread.reset();
        SubscriptionManager.clearCaches();
        // Ensure there are no static references to handlers after test completes.
        PhoneConfigurationManager.unregisterAllMultiSimConfigChangeRegistrants();
        cleanupTestLooper();
        restoreInstances();
    }

    protected void setupTestLooper() {
        mTestHandlerThread = new HandlerThread("TestHandlerThread");
        mTestHandlerThread.start();
        mTestLooper = mTestHandlerThread.getLooper();
        mLooperManager = new TestLooperManager(mTestLooper);
    }

    private void cleanupTestLooper() {
        mTestLooper = null;
        if (mLooperManager != null) {
            mLooperManager.release();
            mLooperManager = null;
        }
        if (mTestHandlerThread != null) {
            mTestHandlerThread.quit();
            try {
                mTestHandlerThread.join();
            } catch (InterruptedException ex) {
                Log.w("TelephonyTestBase", "HandlerThread join interrupted", ex);
            }
            mTestHandlerThread = null;
        }
    }

    protected void processOneMessage() {
        var msg = mLooperManager.next();
        mLooperManager.execute(msg);
        mLooperManager.recycle(msg);
    }

    protected void processAllMessages() {
        for (var msg = mLooperManager.poll(); msg != null && msg.getTarget() != null;) {
            mLooperManager.execute(msg);
            mLooperManager.recycle(msg);
        }
    }

    protected final boolean waitForExecutorAction(Executor executor, long timeoutMillis) {
        final CountDownLatch lock = new CountDownLatch(1);
        executor.execute(() -> {
            lock.countDown();
        });
        while (lock.getCount() > 0) {
            try {
                return lock.await(timeoutMillis, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                // do nothing
            }
        }
        return true;
    }

    protected final void waitForHandlerAction(Handler h, long timeoutMillis) {
        final CountDownLatch lock = new CountDownLatch(1);
        h.post(lock::countDown);
        while (lock.getCount() > 0) {
            try {
                lock.await(timeoutMillis, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                // do nothing
            }
        }
    }

    protected final void waitForHandlerActionDelayed(Handler h, long timeoutMillis, long delayMs) {
        final CountDownLatch lock = new CountDownLatch(1);
        h.postDelayed(lock::countDown, delayMs);
        while (lock.getCount() > 0) {
            try {
                lock.await(timeoutMillis, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                // do nothing
            }
        }
    }

    protected void waitForMs(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Log.e("TelephonyTestBase", "InterruptedException while waiting: " + e);
        }
    }

    protected synchronized void replaceInstance(final Class c, final String instanceName,
            final Object obj, final Object newValue)
            throws Exception {
        Field field = c.getDeclaredField(instanceName);
        field.setAccessible(true);

        InstanceKey key = new InstanceKey(c, instanceName, obj);
        if (!mOldInstances.containsKey(key)) {
            mOldInstances.put(key, field.get(obj));
            mInstanceKeys.add(key);
        }
        field.set(obj, newValue);
    }

    private synchronized void restoreInstances() throws Exception {
        Iterator<InstanceKey> it = mInstanceKeys.descendingIterator();

        while (it.hasNext()) {
            InstanceKey key = it.next();
            Field field = key.mClass.getDeclaredField(key.mInstName);
            field.setAccessible(true);
            field.set(key.mObj, mOldInstances.get(key));
        }

        mInstanceKeys.clear();
        mOldInstances.clear();
    }

    private static class InstanceKey {
        public final Class mClass;
        public final String mInstName;
        public final Object mObj;
        InstanceKey(final Class c, final String instName, final Object obj) {
            mClass = c;
            mInstName = instName;
            mObj = obj;
        }

        @Override
        public int hashCode() {
            return (mClass.getName().hashCode() * 31 + mInstName.hashCode()) * 31;
        }

        @Override
        public boolean equals(Object obj) {
            if (obj == null || obj.getClass() != getClass()) {
                return false;
            }

            InstanceKey other = (InstanceKey) obj;
            return (other.mClass == mClass && other.mInstName.equals(mInstName)
                    && other.mObj == mObj);
        }
    }

    private void configureMockPhone(Phone mockPhone, ServiceStateTracker sst,
            ServiceState ss, DataNetworkController dnc)
            throws Exception {
        doReturn(mContext).when(mockPhone).getContext();
        doReturn(dnc).when(mockPhone).getDataNetworkController();
        doReturn(sst).when(mockPhone).getServiceStateTracker();
        doReturn(ss).when(mockPhone).getServiceState();
        doReturn(mMockIccCard).when(mockPhone).getIccCard();
        doReturn(HalVersion.UNKNOWN).when(mockPhone).getHalVersion(Mockito.anyInt());
        replaceInstance(Handler.class, "mLooper", mockPhone, Looper.myLooper());
    }

    protected TestContext getTestContext() {
        return mContext;
    }
}
