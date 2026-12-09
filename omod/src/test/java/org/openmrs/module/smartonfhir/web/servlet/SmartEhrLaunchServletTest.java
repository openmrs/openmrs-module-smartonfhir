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

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import ca.uhn.fhir.rest.server.IServerAddressStrategy;
import com.nimbusds.jwt.JWTClaimsSet;
import org.apache.http.HttpStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.openmrs.Patient;
import org.openmrs.User;
import org.openmrs.Visit;
import org.openmrs.api.APIAuthenticationException;
import org.openmrs.api.PatientService;
import org.openmrs.api.VisitService;
import org.openmrs.api.context.Context;
import org.openmrs.module.smartonfhir.api.SmartAppService;
import org.openmrs.module.smartonfhir.model.SmartApp;
import org.openmrs.module.smartonfhir.model.SmartOAuth2Config;
import org.openmrs.module.smartonfhir.util.SmartLaunchTokens;
import org.openmrs.module.smartonfhir.util.SmartOAuth2ConfigHolder;
import org.openmrs.module.smartonfhir.util.SmartSecretKeyHolder;

/**
 * A launch handle is a redeemable credential, so one must not be issued for a context that does not
 * exist: the app would ask for the patient it was told about and be told there is none.
 */
@ExtendWith(MockitoExtension.class)
public class SmartEhrLaunchServletTest {

	private static final String PATIENT = "99f659f3-8182-4ffc-af5a-1466907d6d2d";

	private static final String VISIT = "6f9a2c9a-2ed9-4c92-9bbb-1a54bd0d9c0b";

	private static final String OTHER_PATIENT = "0b6e2c38-3a3c-4c1e-9f6e-2b8f0f4e7d11";

	private static final String CONFIRM_TARGET = "https://kc.example.org/realms/openmrs/login-actions/action-token?t=";

	private static final byte[] SECRET = new byte[32];

	static {
		Arrays.fill(SECRET, (byte) 7);
	}

	@Mock
	private HttpServletRequest request;

	@Mock
	private HttpServletResponse response;

	@Mock
	private PatientService patientService;

	@Mock
	private VisitService visitService;

	@Mock
	private IServerAddressStrategy addressStrategy;

	@Mock
	private SmartAppService smartAppService;

	private SmartApp patientApp;

	private SmartApp encounterApp;

	@Mock
	private HttpServletRequest confirmRequest;

	@Mock
	private HttpServletResponse confirmResponse;

	private User clinician;

	@BeforeEach
	public void registerTwoApps() {
		clinician = new User();
		clinician.setUsername("doctor");

		patientApp = new SmartApp();
		patientApp.setUuid("vitals");
		patientApp.setName("Vitals Review");
		patientApp.setLaunchUrl("https://vitals.example.org/launch.html");
		patientApp.setLaunchContext("patient");

		encounterApp = new SmartApp();
		encounterApp.setUuid("rounds");
		encounterApp.setName("Rounds");
		encounterApp.setLaunchUrl("https://rounds.example.org/launch.html");
		encounterApp.setLaunchContext("encounter");
	}

	@Test
	public void doGet_shouldRefuseALaunchForAPatientThatDoesNotExist() throws Exception {
		parameters("vitals", PATIENT, null);
		when(patientService.getPatientByUuid(PATIENT)).thenReturn(null);

		serve();

		verify(response).sendError(eq(HttpStatus.SC_BAD_REQUEST), anyString());
		// The point of the test: nothing was minted and nowhere was the browser sent.
		verify(response, never()).sendRedirect(anyString());
	}

	@Test
	public void doGet_shouldLaunchForAPatientThatExists() throws Exception {
		parameters("vitals", PATIENT, null);
		when(patientService.getPatientByUuid(PATIENT)).thenReturn(new Patient());
		when(addressStrategy.determineServerBase(any(), any()))
		        .thenReturn("https://openmrs.example.org/openmrs/ws/fhir2/R4");
		when(response.encodeRedirectURL(anyString())).thenAnswer(invocation -> invocation.getArgument(0));

		serve();

		ArgumentCaptor<String> target = ArgumentCaptor.forClass(String.class);
		verify(response).sendRedirect(target.capture());

		assertThat(target.getValue(), containsString("https://vitals.example.org/launch.html?iss="));
		assertThat(target.getValue(), containsString("&launch="));
	}

	/** Parameters after the fragment would reach the app's router, not its launch page's query. */
	@Test
	public void doGet_shouldPutTheLaunchParametersBeforeAFragmentInTheLaunchUrl() throws Exception {
		patientApp.setLaunchUrl("https://vitals.example.org/launch.html?mode=ehr#/start");
		parameters("vitals", PATIENT, null);
		when(patientService.getPatientByUuid(PATIENT)).thenReturn(new Patient());
		when(addressStrategy.determineServerBase(any(), any()))
		        .thenReturn("https://openmrs.example.org/openmrs/ws/fhir2/R4");
		when(response.encodeRedirectURL(anyString())).thenAnswer(invocation -> invocation.getArgument(0));

		serve();

		ArgumentCaptor<String> target = ArgumentCaptor.forClass(String.class);
		verify(response).sendRedirect(target.capture());

		assertThat(target.getValue(), startsWith("https://vitals.example.org/launch.html?mode=ehr&iss="));
		assertThat(target.getValue(), endsWith("#/start"));
	}

	/** An encounter launch stands for a visit, so that is what has to exist. */
	@Test
	public void doGet_shouldRefuseAnEncounterLaunchForAVisitThatDoesNotExist() throws Exception {
		parameters("rounds", null, VISIT);
		when(visitService.getVisitByUuid(VISIT)).thenReturn(null);

		serve();

		verify(response).sendError(eq(HttpStatus.SC_BAD_REQUEST), anyString());
		verify(response, never()).sendRedirect(anyString());
	}

	@Test
	public void doGet_shouldLaunchForAVisitThatExists() throws Exception {
		parameters("rounds", null, VISIT);
		when(visitService.getVisitByUuid(VISIT)).thenReturn(visitOf(PATIENT));
		when(addressStrategy.determineServerBase(any(), any()))
		        .thenReturn("https://openmrs.example.org/openmrs/ws/fhir2/R4");
		when(response.encodeRedirectURL(anyString())).thenAnswer(invocation -> invocation.getArgument(0));

		serve();

		verify(response).sendRedirect(anyString());
	}

	@Test
	public void doGet_shouldLaunchForAVisitOfThePatientNamed() throws Exception {
		parameters("rounds", PATIENT, VISIT);
		when(visitService.getVisitByUuid(VISIT)).thenReturn(visitOf(PATIENT));
		when(addressStrategy.determineServerBase(any(), any()))
		        .thenReturn("https://openmrs.example.org/openmrs/ws/fhir2/R4");
		when(response.encodeRedirectURL(anyString())).thenAnswer(invocation -> invocation.getArgument(0));

		serve();

		verify(response).sendRedirect(anyString());
	}

	/** The chart the clinician launched from names the patient, so the app must not open on another. */
	@Test
	public void doGet_shouldRefuseAnEncounterLaunchForAVisitOfAnotherPatient() throws Exception {
		parameters("rounds", PATIENT, VISIT);
		when(visitService.getVisitByUuid(VISIT)).thenReturn(visitOf(OTHER_PATIENT));

		serve();

		verify(response).sendError(eq(HttpStatus.SC_BAD_REQUEST), anyString());
		verify(response, never()).sendRedirect(anyString());
	}

	/**
	 * A launch hands the app the clinician's own access, so someone who may not read the context is
	 * refused rather than given a handle nobody could have used.
	 */
	@Test
	public void doGet_shouldRefuseALaunchWhenTheContextCannotBeRead() throws Exception {
		parameters("vitals", PATIENT, null);
		when(patientService.getPatientByUuid(PATIENT)).thenThrow(new APIAuthenticationException("no privilege"));

		serve();

		verify(response).sendError(eq(HttpStatus.SC_FORBIDDEN), anyString());
		verify(response, never()).sendRedirect(anyString());
	}

	/** The patient an encounter app is given is the visit's own, which the request need not name. */
	@Test
	public void doGet_shouldEmitALaunchTheAccessConfirmationRedeemsForTheSameClinician() throws Exception {
		parameters("rounds", null, VISIT);
		when(visitService.getVisitByUuid(VISIT)).thenReturn(visitOf(PATIENT));

		JWTClaimsSet claims = launchAndRedeem("https://rounds.example.org/launch.html");

		assertEquals("doctor", claims.getSubject());
		assertEquals(PATIENT, claims.getClaim(SmartAccessConfirmation.PATIENT_NAME));
		assertEquals(VISIT, claims.getClaim(SmartAccessConfirmation.VISIT_NAME));
	}

	/** A patient app's launch resolves no visit, so a visitId sent with it must not reach the token. */
	@Test
	public void doGet_shouldLeaveAVisitOutOfAPatientLaunch() throws Exception {
		parameters("vitals", PATIENT, VISIT);
		when(patientService.getPatientByUuid(PATIENT)).thenReturn(new Patient());

		JWTClaimsSet claims = launchAndRedeem("https://vitals.example.org/launch.html");

		assertEquals(PATIENT, claims.getClaim(SmartAccessConfirmation.PATIENT_NAME));
		assertNull(claims.getClaim(SmartAccessConfirmation.VISIT_NAME));
	}

	/** Launches through the servlet, then redeems the handle as the access confirmation would. */
	private JWTClaimsSet launchAndRedeem(String appLaunchUrl) throws Exception {
		when(addressStrategy.determineServerBase(any(), any()))
		        .thenReturn("https://openmrs.example.org/openmrs/ws/fhir2/R4");
		when(response.encodeRedirectURL(anyString())).thenAnswer(invocation -> invocation.getArgument(0));

		SmartOAuth2Config config = new SmartOAuth2Config();
		config.setIssuer("https://kc.example.org/realms/openmrs");

		try (MockedStatic<SmartSecretKeyHolder> secret = Mockito.mockStatic(SmartSecretKeyHolder.class);
		        MockedStatic<SmartOAuth2ConfigHolder> oauth2Config = Mockito.mockStatic(SmartOAuth2ConfigHolder.class)) {
			secret.when(SmartSecretKeyHolder::getSecretKey).thenReturn(SECRET);
			oauth2Config.when(SmartOAuth2ConfigHolder::getConfig).thenReturn(config);

			serve();

			ArgumentCaptor<String> target = ArgumentCaptor.forClass(String.class);
			verify(response).sendRedirect(target.capture());
			String prefix = appLaunchUrl + "?iss="
			        + URLEncoder.encode("https://openmrs.example.org/openmrs/ws/fhir2/R4", StandardCharsets.UTF_8.name())
			        + "&launch=";
			assertTrue(target.getValue().startsWith(prefix), target.getValue());
			String launch = URLDecoder.decode(target.getValue().substring(prefix.length()), StandardCharsets.UTF_8.name());
			assertNotEquals(PATIENT, launch);

			when(confirmRequest.getParameter("launch")).thenReturn(launch);
			when(confirmRequest.getParameter("token"))
			        .thenReturn(URLEncoder.encode(CONFIRM_TARGET + "{APP_TOKEN}", StandardCharsets.UTF_8.name()));

			try (MockedStatic<Context> context = Mockito.mockStatic(Context.class)) {
				context.when(Context::getAuthenticatedUser).thenReturn(clinician);
				new SmartAccessConfirmation().doGet(confirmRequest, confirmResponse);
			}

			ArgumentCaptor<String> redirect = ArgumentCaptor.forClass(String.class);
			verify(confirmResponse).sendRedirect(redirect.capture());
			verify(confirmResponse, never()).sendError(anyInt(), anyString());

			String appToken = URLDecoder.decode(redirect.getValue().substring(CONFIRM_TARGET.length()),
			    StandardCharsets.UTF_8.name());
			JWTClaimsSet claims = SmartLaunchTokens.verify(appToken, SECRET);
			assertNotNull(claims);
			return claims;
		}
	}

	@Test
	public void doGet_shouldRefuseALaunchWithNoAuthenticatedUser() throws Exception {
		clinician = null;

		serve();

		verify(response).sendError(eq(HttpStatus.SC_UNAUTHORIZED), anyString());
		verify(response, never()).sendRedirect(anyString());
	}

	@Test
	public void doGet_shouldRefuseAnEncounterLaunchWithNoVisit() throws Exception {
		parameters("rounds", PATIENT, null);

		serve();

		verify(response).sendError(eq(HttpStatus.SC_BAD_REQUEST), anyString());
		verify(response, never()).sendRedirect(anyString());
	}

	@Test
	public void doGet_shouldRefuseALaunchForAUserWithNoIdentity() throws Exception {
		clinician = new User();
		parameters("vitals", PATIENT, null);
		when(patientService.getPatientByUuid(PATIENT)).thenReturn(new Patient());
		when(addressStrategy.determineServerBase(any(), any()))
		        .thenReturn("https://openmrs.example.org/openmrs/ws/fhir2/R4");

		serve();

		verify(response).sendError(eq(HttpStatus.SC_INTERNAL_SERVER_ERROR), anyString());
		verify(response, never()).sendRedirect(anyString());
	}

	@Test
	public void doGet_shouldRefuseALaunchWithNoAppId() throws Exception {
		parameters(" ", PATIENT, null);

		serve();

		verify(response).sendError(eq(HttpStatus.SC_BAD_REQUEST), anyString());
		verify(response, never()).sendRedirect(anyString());
	}

	@Test
	public void doGet_shouldRefuseALaunchForAnAppThatIsNotRegistered() throws Exception {
		parameters("not-registered", PATIENT, null);

		serve();

		verify(response).sendError(eq(HttpStatus.SC_NOT_FOUND), anyString());
		verify(response, never()).sendRedirect(anyString());
	}

	@Test
	public void doGet_shouldRefuseALaunchForARetiredApp() throws Exception {
		patientApp.setRetired(true);
		parameters("vitals", PATIENT, null);
		lenient().when(patientService.getPatientByUuid(PATIENT)).thenReturn(new Patient());
		lenient().when(addressStrategy.determineServerBase(any(), any()))
		        .thenReturn("https://openmrs.example.org/openmrs/ws/fhir2/R4");
		lenient().when(response.encodeRedirectURL(anyString())).thenAnswer(invocation -> invocation.getArgument(0));

		serve();

		verify(response).sendError(eq(HttpStatus.SC_NOT_FOUND), anyString());
		verify(response, never()).sendRedirect(anyString());
	}

	@Test
	public void doGet_shouldRefuseALaunchWhenTheRegistryCannotBeRead() throws Exception {
		parameters("vitals", PATIENT, null);
		when(smartAppService.getSmartAppByUuid("vitals")).thenThrow(new APIAuthenticationException("no privilege"));

		serve();

		verify(response).sendError(eq(HttpStatus.SC_FORBIDDEN), anyString());
		verify(response, never()).sendRedirect(anyString());
	}

	private Visit visitOf(String patientUuid) {
		Patient patient = new Patient();
		patient.setUuid(patientUuid);
		Visit visit = new Visit();
		visit.setPatient(patient);
		return visit;
	}

	/** Stubs every parameter the servlet reads, so no test leaves one to strict-stub complaints. */
	private void parameters(String appId, String patientId, String visitId) {
		lenient().when(smartAppService.getSmartAppByUuid("vitals")).thenReturn(patientApp);
		lenient().when(smartAppService.getSmartAppByUuid("rounds")).thenReturn(encounterApp);
		when(request.getParameter("appId")).thenReturn(appId);
		when(request.getParameter("patientId")).thenReturn(patientId);
		when(request.getParameter("visitId")).thenReturn(visitId);
	}

	private void serve() throws Exception {
		try (MockedStatic<Context> context = Mockito.mockStatic(Context.class)) {
			context.when(() -> Context.getService(SmartAppService.class)).thenReturn(smartAppService);
			context.when(Context::getAuthenticatedUser).thenReturn(clinician);
			context.when(Context::getPatientService).thenReturn(patientService);
			context.when(Context::getVisitService).thenReturn(visitService);
			context.when(() -> Context.getRegisteredComponent("openmrsFhirAddressStrategy", IServerAddressStrategy.class))
			        .thenReturn(addressStrategy);

			new SmartEhrLaunchServlet().doGet(request, response);
		}
	}
}
