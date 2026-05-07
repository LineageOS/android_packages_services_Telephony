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

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.android.phone.R;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;

@RunWith(AndroidJUnit4.class)
public class TextViewPreferenceTest {

    private Context mContext;
    private TextViewPreference mPreference;
    private View mView;

    @Before
    public void setUp() {
        mContext = RuntimeEnvironment.getApplication();
        mPreference = new TextViewPreference(mContext);
        mView = LayoutInflater.from(mContext).inflate(R.layout.text_view_preference, null);
        mPreference.onBindView(mView);
    }

    @Test
    public void testSetTitle_CharSequence() {
        mPreference.setTitle("Test Title");

        TextView textView = mView.findViewById(R.id.text);
        assertThat(textView.getText().toString()).isEqualTo("Test Title");
    }

    @Test
    public void testSetTitle_ResourceId() {
        mPreference.setTitle(android.R.string.ok);

        TextView textView = mView.findViewById(R.id.text);
        assertThat(textView.getText().toString())
                .isEqualTo(mContext.getString(android.R.string.ok));
    }
}
