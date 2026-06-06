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
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.android.internal.telephony.Phone;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.shadows.ShadowPackageManager;

@RunWith(AndroidJUnit4.class)
public class VoicemailProviderListPreferenceTest {

    @Mock
    private Phone mPhone;

    private Context mContext;
    private VoicemailProviderListPreference mPreference;
    private ShadowPackageManager mShadowPackageManager;

    @Before
    public void setUp() {
        MockitoAnnotations.openMocks(this);
        mContext = RuntimeEnvironment.getApplication();
        mShadowPackageManager = shadowOf(mContext.getPackageManager());
        when(mPhone.getContext()).thenReturn(mContext);

        mPreference = new VoicemailProviderListPreference(mContext, null);
    }

    @Test
    public void testInit_AddsDefaultProvider() {
        mPreference.init(mPhone, new Intent());

        assertThat(mPreference.getEntries()).isNotNull();
        assertThat(mPreference.getEntries()).hasLength(1);
        assertThat(mPreference.getEntryValues()[0].toString())
                .isEqualTo(VoicemailProviderListPreference.DEFAULT_KEY);
    }

    @Test
    public void testInit_AddsDiscoveredProviders() {
        Intent intent = new Intent(VoicemailSettingsActivity.ACTION_CONFIGURE_VOICEMAIL);

        ResolveInfo ri = new ResolveInfo();
        ri.activityInfo = new ActivityInfo();
        ri.activityInfo.packageName = "com.test.vm";
        ri.activityInfo.name = "TestVmProvider";
        ri.activityInfo.applicationInfo = new ApplicationInfo();
        ri.activityInfo.applicationInfo.packageName = "com.test.vm";
        ri.activityInfo.nonLocalizedLabel = "Test VM";

        mShadowPackageManager.addResolveInfoForIntent(intent, ri);

        mPreference.init(mPhone, new Intent());

        assertThat(mPreference.getEntries()).hasLength(2);
        assertThat(mPreference.getEntries()[1].toString()).isEqualTo("Test VM");
        assertThat(mPreference.getEntryValues()[1].toString()).isEqualTo("TestVmProvider");
    }
}
