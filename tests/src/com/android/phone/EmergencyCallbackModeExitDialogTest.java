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

package com.android.phone;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

import android.os.Looper;

import androidx.test.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;

import com.android.internal.telephony.Phone;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Locale;

/**
 * Unit tests for {@link EmergencyCallbackModeExitDialog}.
 */
@RunWith(AndroidJUnit4.class)
public class EmergencyCallbackModeExitDialogTest {

    private Phone mMockPhone;
    private Phone mMockImsPhone;
    private TestEmergencyCallbackModeExitDialog mDialogActivity;
    private Locale mOriginalLocale;

    private class TestEmergencyCallbackModeExitDialog extends EmergencyCallbackModeExitDialog {
        TestEmergencyCallbackModeExitDialog() {
            attachBaseContext(InstrumentationRegistry.getTargetContext());
        }
    }

    @Before
    public void setUp() throws Exception {
        mOriginalLocale = Locale.getDefault();
        Locale.setDefault(Locale.US);

        if (Looper.myLooper() == null) {
            Looper.prepare();
        }
        mMockPhone = mock(Phone.class);
        mMockImsPhone = mock(Phone.class);
        mDialogActivity = new TestEmergencyCallbackModeExitDialog();
        mDialogActivity.mPhone = mMockPhone;
    }

    @After
    public void tearDown() throws Exception {
        if (mOriginalLocale != null) {
            Locale.setDefault(mOriginalLocale);
        }
    }

    @Test
    public void testGetDialogText_exitEcmBlockOthers() {
        mDialogActivity.mDialogType = EmergencyCallbackModeExitDialog.EXIT_ECM_BLOCK_OTHERS;

        // 5 minutes (300,000 ms) -> formatted as "5:00" in Locale.US
        CharSequence text = mDialogActivity.getDialogText(300000L);

        assertNotNull(text);
        assertTrue(text.toString().contains("5:00"));
    }

    @Test
    public void testGetDialogText_exitEcmDialog_withDataRestrictionHint() {
        mDialogActivity.mDialogType = EmergencyCallbackModeExitDialog.EXIT_ECM_DIALOG;
        doReturn(null).when(mMockPhone).getImsPhone();

        // 4 minutes 59 seconds (299,000 ms) -> formatted as "4:59" in Locale.US
        CharSequence text = mDialogActivity.getDialogText(299000L);

        assertNotNull(text);
        assertTrue(text.toString().contains("4:59"));
    }

    @Test
    public void testGetDialogText_exitEcmDialog_withoutDataRestrictionHint() {
        mDialogActivity.mDialogType = EmergencyCallbackModeExitDialog.EXIT_ECM_DIALOG;
        doReturn(mMockImsPhone).when(mMockPhone).getImsPhone();
        doReturn(true).when(mMockImsPhone).isInImsEcm();

        // 2 minutes 30 seconds (150,000 ms) -> formatted as "2:30" in Locale.US
        CharSequence text = mDialogActivity.getDialogText(150000L);

        assertNotNull(text);
        assertTrue(text.toString().contains("2:30"));
    }
}
