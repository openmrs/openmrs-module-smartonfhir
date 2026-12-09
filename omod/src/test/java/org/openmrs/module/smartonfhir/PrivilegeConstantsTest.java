/*
 * This Source Code Form is subject to the terms of the Mozilla Public License,
 * v. 2.0. If a copy of the MPL was not distributed with this file, You can
 * obtain one at http://mozilla.org/MPL/2.0/. OpenMRS is also distributed under
 * the terms of the Healthcare Disclaimer located at http://openmrs.org/license.
 *
 * Copyright (C) OpenMRS Inc. OpenMRS is a registered trademark and the OpenMRS
 * graphic logo is a trademark of OpenMRS Inc.
 */
package org.openmrs.module.smartonfhir;

import static org.junit.jupiter.api.Assertions.assertTrue;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;

import java.io.File;
import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.openmrs.module.smartonfhir.util.PrivilegeConstants;
import org.w3c.dom.Document;
import org.w3c.dom.NodeList;

/**
 * A privilege the service demands but config.xml never creates is one nobody can hold, so the
 * constants and the module configuration have to name the same strings. config.xml is parsed, so a
 * name inside a comment or under an element other than {@code /module/privilege} does not count.
 */
public class PrivilegeConstantsTest {

	@Test
	public void everyConstantIsDeclaredInConfigXml() throws Exception {
		DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
		// The DOCTYPE names a DTD on the web, which a build must not need to reach.
		factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
		Document config = factory.newDocumentBuilder().parse(new File("src/main/resources/config.xml"));
		NodeList names = (NodeList) XPathFactory.newInstance().newXPath().evaluate("/module/privilege/name", config,
		    XPathConstants.NODESET);

		Set<String> declared = new HashSet<>();
		for (int i = 0; i < names.getLength(); i++) {
			declared.add(names.item(i).getTextContent().trim());
		}

		for (String privilege : new String[] { PrivilegeConstants.GET_SMART_APPS, PrivilegeConstants.MANAGE_SMART_APPS }) {
			assertTrue(declared.contains(privilege),
			    "config.xml declares no privilege named '" + privilege + "', so nothing can grant it");
		}
	}
}
