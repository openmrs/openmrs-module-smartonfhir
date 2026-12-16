/*
 * This Source Code Form is subject to the terms of the Mozilla Public License,
 * v. 2.0. If a copy of the MPL was not distributed with this file, You can
 * obtain one at http://mozilla.org/MPL/2.0/. OpenMRS is also distributed under
 * the terms of the Healthcare Disclaimer located at http://openmrs.org/license.
 *
 * Copyright (C) OpenMRS Inc. OpenMRS is a registered trademark and the OpenMRS
 * graphic logo is a trademark of OpenMRS Inc.
 */
package org.openmrs.module.smartonfhir.web.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import javax.servlet.http.HttpServletRequest;

import ca.uhn.fhir.rest.server.IServerAddressStrategy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.openmrs.api.context.Context;
import org.openmrs.module.fhir2.web.util.FhirVersionUtils;
import org.openmrs.module.fhir2.web.util.FhirVersionUtils.FhirVersion;

/** The address is sent to the app as {@code iss}, and the app sends the clinician's token there. */
@ExtendWith(MockitoExtension.class)
public class FhirBaseAddressStrategyTest {

	private static final String UNVERSIONED = "https://openmrs.example.org/openmrs/ws/fhir2/";

	@Mock
	private HttpServletRequest request;

	@Mock
	private IServerAddressStrategy addressStrategy;

	@Test
	public void getFhirBaseUrl_shouldAppendAVersionFhir2Serves() {
		assertEquals(UNVERSIONED + "R3", baseUrlFor("R3"));
		assertEquals(UNVERSIONED + "R4", baseUrlFor("R4"));
	}

	@Test
	public void getFhirBaseUrl_shouldDefaultToR4ForAnyOtherVersion() {
		assertEquals(UNVERSIONED + "R4", baseUrlFor(null));
		assertEquals(UNVERSIONED + "R4", baseUrlFor("../../x"));
		assertEquals(UNVERSIONED + "R4", baseUrlFor("r3"));
	}

	@Test
	public void getFhirBaseUrl_shouldAskFhir2AsIfAddressedToTheFhirApi() {
		assertEquals(FhirVersion.R3, versionFhir2ReadsFor("R3"));
		assertEquals(FhirVersion.R4, versionFhir2ReadsFor(null));
	}

	private FhirVersion versionFhir2ReadsFor(String fhirVersion) {
		when(request.getContextPath()).thenReturn("/openmrs");
		Mockito.clearInvocations(addressStrategy);

		baseUrlFor(fhirVersion);

		ArgumentCaptor<HttpServletRequest> asked = ArgumentCaptor.forClass(HttpServletRequest.class);
		verify(addressStrategy).determineServerBase(any(), asked.capture());
		return FhirVersionUtils.getFhirVersion(asked.getValue());
	}

	private String baseUrlFor(String fhirVersion) {
		when(addressStrategy.determineServerBase(any(), any())).thenReturn(UNVERSIONED);
		when(request.getParameter("fhirVersion")).thenReturn(fhirVersion);

		try (MockedStatic<Context> context = Mockito.mockStatic(Context.class)) {
			context.when(() -> Context.getRegisteredComponent("openmrsFhirAddressStrategy", IServerAddressStrategy.class))
			        .thenReturn(addressStrategy);

			return new FhirBaseAddressStrategy().getFhirBaseUrl(request);
		}
	}
}
