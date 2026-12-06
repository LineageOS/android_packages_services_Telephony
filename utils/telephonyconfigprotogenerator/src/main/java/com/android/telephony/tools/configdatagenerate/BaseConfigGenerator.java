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

import com.android.internal.telephony.TelephonyConfigData;
import com.beust.jcommander.ParameterException;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Abstract base class for configuration generators.
 *
 * <p>This class defines abstracts for parsing XML config data and building protobuf.
 * Subclasses should implement the {@link #parse(Document)} method to extract data from XML
 * and the {@link #build(TelephonyConfigData.TelephonyConfigProto.Builder)} method to
 * populate the protobuf builder.
 */
public abstract class BaseConfigGenerator {

    /**
     * Parse the document and load the data.
     *
     * @param doc the input document.
     */
    public abstract void parse(Document doc);

    /**
     * Build the configuration data into the main builder.
     *
     * @param builder The main TelephonyConfigProto builder.
     */
    public abstract void build(TelephonyConfigData.TelephonyConfigProto.Builder builder);

    /**
     * Helper to get a direct child element by tag name.
     *
     * @param parent the parent element.
     * @param tagName the tag name to search for.
     * @return the child element, or null if not found.
     */
    static Element getDirectChildElement(Element parent, String tagName) {
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (node instanceof Element && node.getNodeName().equals(tagName)) {
                return (Element) node;
            }
        }
        return null;
    }

    /**
     * Helper to get all direct child elements by tag name.
     *
     * @param parent the parent element.
     * @param tagName the tag name to search for.
     * @return the list of child elements.
     */
    static List<Element> getDirectChildElements(Element parent, String tagName) {
        List<Element> result = new ArrayList<>();
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (node instanceof Element && node.getNodeName().equals(tagName)) {
                result.add((Element) node);
            }
        }
        return result;
    }

    /**
     * Parses all direct child elements with the given tag name.
     *
     * @param parent the parent element.
     * @param tagName the tag name of the child elements.
     * @param parser the function to parse the string content into type T.
     * @param validator the predicate to validate each parsed value (optional).
     * @param isRequired if true, throws ParameterException if no matching tags are found.
     * @return the list of parsed values.
     * @throws ParameterException if a required tag is missing or if parsing/validation fails.
     */
    private static <T> List<T> parseElements(
            Element parent,
            String tagName,
            Function<String, T> parser,
            Predicate<T> validator,
            boolean isRequired) throws ParameterException {
        List<Element> children = getDirectChildElements(parent, tagName);
        if (children.isEmpty()) {
            if (isRequired) {
                throw new ParameterException("Required tag <" + tagName + "> is missing");
            }
            return new ArrayList<>();
        }

        List<T> values = new ArrayList<>();
        for (Element child : children) {
            String content = child.getTextContent().trim();
            try {
                T value = parser.apply(content);
                if (validator != null && !validator.test(value)) {
                    throw new ParameterException(
                            "Invalid validated value for tag <" + tagName + ">: " + content);
                }
                values.add(value);
            } catch (Exception e) {
                if (e instanceof ParameterException) {
                    throw (ParameterException) e;
                }
                throw new ParameterException(
                        "Invalid value for tag <" + tagName + ">: " + content, e);
            }
        }
        return values;
    }

    /**
     * Parses and returns a single value from a direct child element.
     *
     * <p>Example:
     * <pre>
     * Integer value = getParsedValue(
     *         parent, "my_int_tag", Integer::parseInt, val -> val > 0, true);
     * </pre>
     *
     * @param parent the parent element.
     * @param tagName the tag name of the child element.
     * @param parser the function to parse the string content into type T.
     * @param validator the predicate to validate the parsed value (optional).
     * @param isRequired if true, throws ParameterException if the tag is missing.
     * @return the parsed value, or null if the tag is optional and missing.
     * @throws ParameterException if the tag is missing (and required), if there are multiple
     *                            matching tags, or if parsing/validation fails.
     */
    static <T> T getParsedValue(
            Element parent,
            String tagName,
            Function<String, T> parser,
            Predicate<T> validator,
            boolean isRequired) throws ParameterException {
        List<T> values = parseElements(parent, tagName, parser, validator, isRequired);
        if (values.isEmpty()) {
            System.out.println("└ " + tagName + ": missing");
            return null;
        }
        if (values.size() > 1) {
            throw new ParameterException("Expected single tag <" + tagName + ">, but found "
                    + values.size());
        }
        T val = values.get(0);
        System.out.println("└ " + tagName + ": " + val);
        return val;
    }

    /**
     * Parses and returns a list of values from direct child elements.
     *
     * <p>Example:
     * <pre>
     * List&lt;String&gt; values = getParsedValues(parent, "my_string_tag", s -> s, null, false);
     * </pre>
     *
     * @param parent the parent element.
     * @param tagName the tag name of the child elements.
     * @param parser the function to parse the string content into type T.
     * @param validator the predicate to validate each parsed value (optional).
     * @param isRequired if true, throws ParameterException if no matching tags are found.
     * @return the list of parsed values, or an empty list if none found and not required.
     * @throws ParameterException if no tags are found (and required), or if
     *                            parsing/validation fails.
     */
    static <T> List<T> getParsedValues(
            Element parent,
            String tagName,
            Function<String, T> parser,
            Predicate<T> validator,
            boolean isRequired) throws ParameterException {
        List<T> values = parseElements(parent, tagName, parser, validator, isRequired);
        if (values.isEmpty()) {
            System.out.println("└ " + tagName + ": missing");
        } else {
            System.out.println("└ " + tagName + "s: " + values);
        }
        return values;
    }

    /**
     * Parses and returns an array of primitive integers from direct child elements.
     *
     * <p>Example:
     * <pre>
     * int[] values = getParsedIntArray(parent, "service", Util::isValidService, true);
     * </pre>
     *
     * @param parent the parent element.
     * @param tagName the tag name of the child elements.
     * @param validator the predicate to validate each integer (optional).
     * @param isRequired if true, throws ParameterException if no matching tags are found.
     * @return the array of parsed integers.
     * @throws ParameterException if no tags are found (and required), or if
     *                            parsing/validation fails.
     */
    static int[] getParsedIntArray(
            Element parent,
            String tagName,
            Predicate<Integer> validator,
            boolean isRequired) throws ParameterException {
        List<Integer> values = getParsedValues(
                parent, tagName, Integer::parseInt, validator, isRequired);
        return values.stream().mapToInt(Integer::intValue).toArray();
    }
}

