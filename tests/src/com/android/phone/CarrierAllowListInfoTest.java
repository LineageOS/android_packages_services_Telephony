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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;

import com.android.phone.utils.CarrierAllowListInfo;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;
import java.util.Locale;

@RunWith(AndroidJUnit4.class)
public class CarrierAllowListInfoTest {
    private Context mContext;
    private CarrierAllowListInfo mCarrierAllowListInfo;

    private static final String TEST_PKG_NAME = "com.test.carrier.app";
    private static final int TEST_CARRIER_ID_1 = 1000;
    private static final int TEST_CARRIER_ID_2 = 2000;

    // Lowercase SHA-256 string for testing case-normalization
    private static final String LOWERCASE_SHA256 =
            "2035bae39454dc27713a7a7b16c233a1a81a64a7434272234ea583939f48f6ac";
    private static final String UPPERCASE_SHA256 =
            "2035BAE39454DC27713A7A7B16C233A1A81A64A7434272234EA583939F48F6AC";

    private static final String TEST_JSON_WITH_LOWERCASE = "{\n"
            + "  \"" + TEST_PKG_NAME + "\": {\n"
            + "    \"carrierIds\": [" + TEST_CARRIER_ID_1 + ", " + TEST_CARRIER_ID_2 + "],\n"
            + "    \"callerSHA256Ids\": [\"" + LOWERCASE_SHA256 + "\"]\n"
            + "  }\n"
            + "}";

    @Before
    public void setUp() {
        mContext = InstrumentationRegistry.getTargetContext();
        mCarrierAllowListInfo = CarrierAllowListInfo.loadInstance(mContext);
    }

    @After
    public void tearDown() {
        // Reset the JSON content back to the default assets file
        if (mCarrierAllowListInfo != null) {
            mCarrierAllowListInfo.updateJsonForTest(null);
        }
    }

    @Test
    public void testParseJsonForCallerInfo_normalizesLowercaseSha256ToUppercase() {
        int result = mCarrierAllowListInfo.updateJsonForTest(TEST_JSON_WITH_LOWERCASE);
        assertEquals(0, result);

        List<String> shaList = mCarrierAllowListInfo.getShaIdList(TEST_PKG_NAME, TEST_CARRIER_ID_1);
        assertFalse("shaList should not be empty", shaList.isEmpty());
        assertEquals(1, shaList.size());
        assertEquals("Parsed SHA-256 must be normalized to uppercase",
                UPPERCASE_SHA256, shaList.get(0));

        // Test with second carrier ID
        List<String> shaList2 = mCarrierAllowListInfo.getShaIdList(
                TEST_PKG_NAME, TEST_CARRIER_ID_2);
        assertEquals(1, shaList2.size());
        assertEquals("Parsed SHA-256 must be normalized to uppercase",
                UPPERCASE_SHA256, shaList2.get(0));
    }

    @Test
    public void testGetShaIdList_invalidPackageOrCarrierId_returnsEmptyList() {
        mCarrierAllowListInfo.updateJsonForTest(TEST_JSON_WITH_LOWERCASE);

        List<String> invalidPkg = mCarrierAllowListInfo.getShaIdList(
                "com.invalid.pkg", TEST_CARRIER_ID_1);
        assertTrue(invalidPkg.isEmpty());

        List<String> invalidCarrierId = mCarrierAllowListInfo.getShaIdList(
                TEST_PKG_NAME, 99999);
        assertTrue(invalidCarrierId.isEmpty());
    }

    @Test
    public void testDefaultAssetJson_allSignaturesAreUppercase() {
        // Load default asset file
        mCarrierAllowListInfo.updateJsonForTest(null);

        String[] knownPackages = {
                "com.vzw.hss.myverizon",
                "com.google.android.apps.tycho",
                "com.comcast.mobile.mxs",
                "com.xfinity.digitalhome",
                "com.xfinity.digitalhome.debug",
                "com.xfinity.dh.xm.app",
                "com.tmobile.tmte",
                "com.tmobile.tuesdays",
                "com.tmobile.pr.mytmobile",
                "com.dish.wireless.carrierapp",
                "com.dish.wireless.boostone"
        };

        for (String pkg : knownPackages) {
            // Check for valid signatures for carrier ID 1, 1839, 1989, 2032, or 2518
            int[] testCarrierIds = {1, 1839, 1989, 2032, 2518};
            for (int cid : testCarrierIds) {
                List<String> shaList = mCarrierAllowListInfo.getShaIdList(pkg, cid);
                for (String sha : shaList) {
                    assertEquals("All SHA-256 signatures in default assets must be uppercase",
                            sha.toUpperCase(Locale.ROOT), sha);
                }
            }
        }
    }
}
