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

package com.android.telephony.tools.configdatagenerate;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.beust.jcommander.ParameterException;

import org.junit.Before;
import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.io.InputStream;
import java.util.Arrays;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;

public class BaseConfigGeneratorTest {

    private Document mDoc;
    private Element mSatelliteConfig;
    private Element mFirstCarrierService;
    private Element mSecondCarrierCapability;

    @Before
    public void setUp() throws Exception {
        // Load the predefined sample_config.xml from resources
        InputStream is = getClass().getClassLoader().getResourceAsStream("sample_config.xml");
        if (is == null) {
            throw new RuntimeException("Failed to find sample_config.xml in resources");
        }
        mDoc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(is);
        Element root = mDoc.getDocumentElement();
        mSatelliteConfig = BaseConfigGenerator.getDirectChildElement(root, "satelliteconfig");

        List<Element> carrierServices = BaseConfigGenerator.getDirectChildElements(
                mSatelliteConfig, "carriersupportedservices");
        mFirstCarrierService = carrierServices.get(0);

        // Second carrier (1839) has multiple services (3, 6) under providercapability
        Element secondCarrierService = carrierServices.get(1);
        mSecondCarrierCapability = BaseConfigGenerator.getDirectChildElement(
                secondCarrierService, "providercapability");
    }

    @Test
    public void testGetParsedValue_string_success() throws Exception {
        // entitlement_server_url is a string in the first carrier service
        String val = BaseConfigGenerator.getParsedValue(
                mFirstCarrierService, "entitlement_server_url", s -> s, null, false);
        assertEquals("https://entitlement.example.com", val);
    }

    @Test
    public void testGetParsedValue_integer_success() throws Exception {
        // version is 2 in satelliteconfig
        Integer val = BaseConfigGenerator.getParsedValue(
                mSatelliteConfig, "version", Integer::parseInt, null, false);
        assertEquals(Integer.valueOf(2), val);
    }

    @Test
    public void testGetParsedValue_boolean_success() throws Exception {
        // attach_supported is true in the first carrier service
        Boolean val = BaseConfigGenerator.getParsedValue(
                mFirstCarrierService, "attach_supported", Boolean::parseBoolean, null, false);
        assertTrue(val);
    }

    @Test
    public void testGetParsedValue_optional_missing() throws Exception {
        String val = BaseConfigGenerator.getParsedValue(
                mFirstCarrierService, "missing_tag", s -> s, null, false);
        assertNull(val);
    }

    @Test
    public void testGetParsedValue_required_missing_throws() throws Exception {
        try {
            BaseConfigGenerator.getParsedValue(
                    mFirstCarrierService, "missing_tag", s -> s, null, true);
            fail("Expected ParameterException");
        } catch (ParameterException e) {
            assertTrue(e.getMessage().contains("Required tag <missing_tag> is missing"));
        }
    }

    @Test
    public void testGetParsedValue_invalid_format_throws() throws Exception {
        // Programmatically modify the DOM to set an invalid integer value
        Element versionEl = BaseConfigGenerator.getDirectChildElement(mSatelliteConfig, "version");
        versionEl.setTextContent("not_an_int");

        try {
            BaseConfigGenerator.getParsedValue(
                    mSatelliteConfig, "version", Integer::parseInt, null, false);
            fail("Expected ParameterException");
        } catch (ParameterException e) {
            assertTrue(e.getMessage().contains("Invalid value for tag <version>"));
        }
    }

    @Test
    public void testGetParsedValue_validation_pass() throws Exception {
        // version is 2, which is > 0
        Integer val = BaseConfigGenerator.getParsedValue(
                mSatelliteConfig, "version", Integer::parseInt, v -> v > 0, false);
        assertEquals(Integer.valueOf(2), val);
    }

    @Test
    public void testGetParsedValue_validation_fail_throws() throws Exception {
        // version is 2, which is NOT > 5
        try {
            BaseConfigGenerator.getParsedValue(
                    mSatelliteConfig, "version", Integer::parseInt, v -> v > 5, false);
            fail("Expected ParameterException");
        } catch (ParameterException e) {
            assertTrue(e.getMessage().contains("Invalid validated value for tag <version>"));
        }
    }

    @Test
    public void testGetParsedValue_duplicate_tags_throws() throws Exception {
        // Programmatically add a duplicate <version> tag to mSatelliteConfig
        Element duplicateVersion = mDoc.createElement("version");
        duplicateVersion.setTextContent("3");
        mSatelliteConfig.appendChild(duplicateVersion);

        try {
            BaseConfigGenerator.getParsedValue(
                    mSatelliteConfig, "version", Integer::parseInt, null, false);
            fail("Expected ParameterException");
        } catch (ParameterException e) {
            assertTrue(e.getMessage().contains("Expected single tag <version>, but found 2"));
        }
    }

    @Test
    public void testGetParsedValues_string_success() throws Exception {
        // carrier_roaming_config has multiple device_satellite_plmn tags (310210, 311220)
        Element roamingConfig = BaseConfigGenerator.getDirectChildElement(
                mSatelliteConfig, "carrier_roaming_config");

        List<String> values = BaseConfigGenerator.getParsedValues(
                roamingConfig, "device_satellite_plmn", s -> s, null, false);
        assertEquals(Arrays.asList("310210", "311220"), values);
    }

    @Test
    public void testGetParsedIntArray() throws Exception {
        // mSecondCarrierCapability has multiple service tags (3, 6)
        int[] arr = BaseConfigGenerator.getParsedIntArray(
                mSecondCarrierCapability, "service", null, false);
        assertArrayEquals(new int[]{3, 6}, arr);
    }

    @Test
    public void testGetParsedIntArray_required_missing_throws() throws Exception {
        try {
            BaseConfigGenerator.getParsedIntArray(
                    mSecondCarrierCapability, "missing_tag", null, true);
            fail("Expected ParameterException");
        } catch (ParameterException e) {
            assertTrue(e.getMessage().contains("Required tag <missing_tag> is missing"));
        }
    }
}
