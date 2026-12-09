/*
 * This Source Code Form is subject to the terms of the Mozilla Public License,
 * v. 2.0. If a copy of the MPL was not distributed with this file, You can
 * obtain one at http://mozilla.org/MPL/2.0/. OpenMRS is also distributed under
 * the terms of the Healthcare Disclaimer located at http://openmrs.org/license.
 *
 * Copyright (C) OpenMRS Inc. OpenMRS is a registered trademark and the OpenMRS
 * graphic logo is a trademark of OpenMRS Inc.
 */
package org.openmrs.module.smartonfhir.web.servlet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import java.util.Properties;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.openmrs.api.context.Context;

/**
 * The token reaches this servlet through a session bypass, so what it forwards, and to whom, is the
 * whole of its job.
 */
@ExtendWith(MockitoExtension.class)
public class SmartPatientSelectionServletTest {

	private static final String TOKEN = "a+b/c=d&e";

	@Mock
	private HttpServletRequest request;

	@Mock
	private HttpServletResponse response;

	private boolean authenticated;

	private Properties runtimeProperties;

	@BeforeEach
	public void setUp() {
		authenticated = true;
		runtimeProperties = new Properties();
		lenient().when(request.getContextPath()).thenReturn("/openmrs");
	}

	@Test
	public void doGet_shouldRefuseARequestWithNoToken() throws Exception {
		when(request.getParameter("token")).thenReturn(" ");

		serve();

		verify(response).sendError(eq(HttpServletResponse.SC_BAD_REQUEST), anyString());
		verify(response, never()).sendRedirect(anyString());
	}

	@Test
	public void doGet_shouldRefuseATokenThatAuthenticatedNobody() throws Exception {
		authenticated = false;
		when(request.getParameter("token")).thenReturn(TOKEN);

		serve();

		verify(response).sendError(eq(HttpServletResponse.SC_UNAUTHORIZED), anyString());
		verify(response, never()).sendRedirect(anyString());
	}

	@Test
	public void doGet_shouldForwardTheTokenEncodedToThePickerWithoutTheSessionId() throws Exception {
		when(request.getParameter("token")).thenReturn(TOKEN);

		assertEquals("/openmrs/spa/smart/select-patient?token=a%2Bb%2Fc%3Dd%26e", serve());
		verify(response, never()).encodeRedirectURL(anyString());
	}

	@Test
	public void doGet_shouldPassTheAppNameThrough() throws Exception {
		when(request.getParameter("token")).thenReturn(TOKEN);
		when(request.getParameter("appName")).thenReturn("Vitals & Trends");

		assertEquals("/openmrs/spa/smart/select-patient?token=a%2Bb%2Fc%3Dd%26e&appName=Vitals+%26+Trends", serve());
	}

	@Test
	public void doGet_shouldUseTheConfiguredRouteWhateverItsCase() throws Exception {
		when(request.getParameter("token")).thenReturn(TOKEN);
		runtimeProperties.setProperty("SMART.LAUNCH.PATIENTSELECTIONROUTE", " /spa/custom/picker ");

		assertEquals("/openmrs/spa/custom/picker?token=a%2Bb%2Fc%3Dd%26e", serve());
	}

	/** Returns where the browser was sent, or null if it was not. */
	private String serve() throws Exception {
		try (MockedStatic<Context> context = Mockito.mockStatic(Context.class)) {
			context.when(Context::isAuthenticated).thenReturn(authenticated);
			context.when(Context::getRuntimeProperties).thenReturn(runtimeProperties);

			new SmartPatientSelectionServlet().doGet(request, response);
		}

		ArgumentCaptor<String> target = ArgumentCaptor.forClass(String.class);
		verify(response, Mockito.atMost(1)).sendRedirect(target.capture());
		return target.getAllValues().isEmpty() ? null : target.getValue();
	}
}
