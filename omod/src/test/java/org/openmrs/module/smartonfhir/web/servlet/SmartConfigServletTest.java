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
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.when;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.openmrs.api.context.Context;
import org.openmrs.module.smartonfhir.util.SmartAccessTokenVerifierHolder;
import org.openmrs.module.smartonfhir.util.SmartOAuth2ConfigHolder;

/**
 * The discovery document is a contract, so these assert the JSON a client receives. An endpoint
 * stated in configuration is advertised; one that is not stated stays absent.
 */
@ExtendWith(MockitoExtension.class)
public class SmartConfigServletTest {

	private static final ObjectMapper MAPPER = new ObjectMapper();

	@Mock
	private HttpServletRequest request;

	@Mock
	private HttpServletResponse response;

	private Properties previousRuntimeProperties;

	@BeforeEach
	public void rememberTheRuntimeProperties() {
		previousRuntimeProperties = Context.getRuntimeProperties();
		SmartOAuth2ConfigHolder.reset();
		SmartAccessTokenVerifierHolder.reset();
	}

	@AfterEach
	public void restore() {
		Context.setRuntimeProperties(previousRuntimeProperties);
		SmartOAuth2ConfigHolder.reset();
		SmartAccessTokenVerifierHolder.reset();
	}

	@Test
	public void doGet_shouldNotAdvertiseIntrospectionWhenTheDeploymentHasNotStatedIt() throws Exception {
		Map<String, Object> document = serve(null);

		assertThat(document, not(hasKey("introspection_endpoint")));
		// A stated endpoint is still there, so the missing introspection_endpoint is not a document that failed.
		assertThat((String) document.get("token_endpoint"),
		    is("https://kc.example.org/realms/openmrs/protocol/openid-connect/token"));
	}

	@Test
	public void doGet_shouldAdvertiseIntrospectionWhenTheDeploymentStatesIt() throws Exception {
		Map<String, Object> document = serve(
		    "https://kc.example.org/realms/openmrs/protocol/openid-connect/token/introspect");

		assertThat((String) document.get("introspection_endpoint"),
		    is("https://kc.example.org/realms/openmrs/protocol/openid-connect/token/introspect"));
	}

	@Test
	public void doGet_shouldNotAdvertisePatientConfinement() throws Exception {
		List<String> capabilities = (List<String>) serve(null).get("capabilities");

		assertThat(capabilities, hasItem("launch-ehr"));
		assertThat(capabilities, not(hasItem("permission-patient")));
		assertThat(capabilities, not(hasItem("permission-user")));
	}

	@Test
	public void doGet_shouldAdvertiseThePatientContextForBothLaunches() throws Exception {
		List<String> capabilities = (List<String>) serve(null).get("capabilities");

		assertThat(capabilities, hasItem("context-ehr-patient"));
		assertThat(capabilities, hasItem("context-standalone-patient"));
	}

	@Test
	public void doGet_shouldAdvertiseTheEncounterContextOnlyForAnEhrLaunch() throws Exception {
		List<String> capabilities = (List<String>) serve(null).get("capabilities");

		assertThat(capabilities, hasItem("context-ehr-encounter"));
		assertThat(capabilities, not(hasItem("context-standalone-encounter")));
	}

	@Test
	public void doGet_shouldAdvertiseTheKeysOnceTheyCanBeFoundAfterStartup() throws Exception {
		// Discovery against a closed port fails at once, as it does while the authorization server is down.
		Properties properties = new Properties();
		properties.setProperty(SmartOAuth2ConfigHolder.ISSUER_PROPERTY, "http://127.0.0.1:1/realms/openmrs");
		properties.setProperty(SmartOAuth2ConfigHolder.AUDIENCE_PROPERTY, "https://openmrs.example.org");
		configure(properties);
		SmartConfigServlet servlet = new SmartConfigServlet();
		servlet.init();

		assertThat(get(servlet), not(hasKey("jwks_uri")));

		properties.setProperty(SmartOAuth2ConfigHolder.JWKS_URI_PROPERTY,
		    "http://127.0.0.1:1/realms/openmrs/protocol/openid-connect/certs");
		configure(properties);
		SmartAccessTokenVerifierHolder.reset();

		assertThat((String) get(servlet).get("jwks_uri"),
		    is("http://127.0.0.1:1/realms/openmrs/protocol/openid-connect/certs"));
	}

	@Test
	public void doGet_shouldAdvertiseTheIssuerExactlyAsConfiguredWithATrailingSlash() throws Exception {
		Properties properties = new Properties();
		properties.setProperty(SmartOAuth2ConfigHolder.ISSUER_PROPERTY, "https://kc.example.org/realms/openmrs/");
		properties.setProperty(SmartOAuth2ConfigHolder.AUDIENCE_PROPERTY, "https://openmrs.example.org/openmrs/ws/fhir2/R4");
		properties.setProperty(SmartOAuth2ConfigHolder.ADVERTISED_JWKS_URI_PROPERTY,
		    "https://kc.example.org/realms/openmrs/protocol/openid-connect/certs");
		configure(properties);
		SmartConfigServlet servlet = new SmartConfigServlet();
		servlet.init();

		Map<String, Object> document = get(servlet);

		assertThat((String) document.get("issuer"), is("https://kc.example.org/realms/openmrs/"));
		assertThat((String) document.get("token_endpoint"),
		    is("https://kc.example.org/realms/openmrs/protocol/openid-connect/token"));
	}

	private void configure(Properties properties) {
		Context.setRuntimeProperties(properties);
		SmartOAuth2ConfigHolder.reset();
	}

	private Map<String, Object> get(SmartConfigServlet servlet) throws Exception {
		StringWriter body = new StringWriter();
		when(response.getWriter()).thenReturn(new PrintWriter(body));
		servlet.doGet(request, response);
		return MAPPER.readValue(body.toString(), Map.class);
	}

	/**
	 * Serves the discovery document from the required properties, plus an introspection endpoint when
	 * one is given. The advertised JWKS URI is set so building it never reaches the network.
	 */
	private Map<String, Object> serve(String introspectionEndpoint) throws Exception {
		Properties properties = new Properties();
		properties.setProperty(SmartOAuth2ConfigHolder.ISSUER_PROPERTY, "https://kc.example.org/realms/openmrs");
		properties.setProperty(SmartOAuth2ConfigHolder.AUDIENCE_PROPERTY, "https://openmrs.example.org/openmrs/ws/fhir2/R4");
		properties.setProperty(SmartOAuth2ConfigHolder.ADVERTISED_JWKS_URI_PROPERTY,
		    "https://kc.example.org/realms/openmrs/protocol/openid-connect/certs");

		if (introspectionEndpoint != null) {
			properties.setProperty(SmartOAuth2ConfigHolder.INTROSPECTION_ENDPOINT_PROPERTY, introspectionEndpoint);
		}

		Context.setRuntimeProperties(properties);
		SmartOAuth2ConfigHolder.reset();

		StringWriter body = new StringWriter();
		when(response.getWriter()).thenReturn(new PrintWriter(body));

		SmartConfigServlet servlet = new SmartConfigServlet();
		servlet.init();
		servlet.doGet(request, response);

		return MAPPER.readValue(body.toString(), Map.class);
	}
}
