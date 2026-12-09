/*
 * This Source Code Form is subject to the terms of the Mozilla Public License,
 * v. 2.0. If a copy of the MPL was not distributed with this file, You can
 * obtain one at http://mozilla.org/MPL/2.0/. OpenMRS is also distributed under
 * the terms of the Healthcare Disclaimer located at http://openmrs.org/license.
 *
 * Copyright (C) OpenMRS Inc. OpenMRS is a registered trademark and the OpenMRS
 * graphic logo is a trademark of OpenMRS Inc.
 */
package org.openmrs.module.smartonfhir.web.resource;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasEntry;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import javax.servlet.http.HttpServletResponse;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openmrs.api.ValidationException;
import org.openmrs.api.context.Context;
import org.openmrs.module.smartonfhir.api.SmartAppService;
import org.openmrs.module.smartonfhir.model.SmartApp;
import org.openmrs.module.webservices.rest.SimpleObject;
import org.openmrs.module.webservices.rest.web.v1_0.controller.MainResourceControllerTest.Parameter;
import org.openmrs.module.webservices.rest.web.v1_0.controller.jupiter.RestControllerTestUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.HandlerExecutionChain;
import org.springframework.web.servlet.mvc.method.annotation.ExceptionHandlerExceptionResolver;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * The registry decides where a launch handle can be delivered, so which representation carries a
 * launch target and how a bad registration is answered are part of the resource's contract.
 */
public class SmartAppResourceTest extends RestControllerTestUtils {

	private static final String URI = "smartapp";

	@Autowired
	private ApplicationContext applicationContext;

	@Autowired
	private RequestMappingHandlerAdapter handlerAdapter;

	@Autowired
	private List<RequestMappingHandlerMapping> handlerMappings;

	private SmartApp live;

	@BeforeEach
	public void registerALiveAndARetiredApp() {
		SmartAppService service = Context.getService(SmartAppService.class);

		live = service.saveSmartApp(app("Vitals Review", "https://vitals.example.org/launch.html"));
		live.setClientId("vitals-review");
		service.saveSmartApp(live);

		service.retireSmartApp(service.saveSmartApp(app("Retired App", "https://retired.example.org/launch.html")),
		    "replaced");
	}

	@Test
	public void shouldLeaveTheLaunchTargetOutOfTheDefaultRepresentation() throws Exception {
		SimpleObject body = deserialize(handle(newGetRequest(URI + "/" + live.getUuid())));

		assertThat(body, hasEntry("launchContext", "patient"));
		assertThat(body, not(hasKey("launchUrl")));
		assertThat(body, not(hasKey("clientId")));
	}

	@Test
	public void shouldIncludeTheLaunchTargetInTheFullRepresentation() throws Exception {
		SimpleObject body = deserialize(handle(newGetRequest(URI + "/" + live.getUuid(), new Parameter("v", "full"))));

		assertThat(body, hasEntry("launchUrl", "https://vitals.example.org/launch.html"));
		assertThat(body, hasEntry("clientId", "vitals-review"));
	}

	@Test
	public void shouldListRetiredAppsOnlyWhenAskedForAll() throws Exception {
		assertThat(names(deserialize(handle(newGetRequest(URI)))), contains("Vitals Review"));
		assertThat(names(deserialize(handle(newGetRequest(URI, new Parameter("includeAll", "true"))))),
		    containsInAnyOrder("Vitals Review", "Retired App"));
	}

	@Test
	public void shouldAnswerARefusedRegistrationAsABadRequest() {
		assertThrows(ValidationException.class, () -> handle(newPostRequest(URI, javascriptLaunchUrl())));
	}

	/** Left to BaseRestController's handler, which names the refused field for the client. */
	@Test
	public void shouldAnswerARefusedRegistrationWithTheRefusedField() throws Exception {
		MockHttpServletRequest request = newPostRequest(URI, javascriptLaunchUrl());
		MockHttpServletResponse response = handleThroughExceptionResolution(request);

		assertThat(response.getStatus(), is(HttpServletResponse.SC_BAD_REQUEST));
		Map<String, Object> error = deserialize(response).get("error");
		assertThat(error, hasEntry("code", "webservices.rest.error.invalid.submission"));
		Map<String, List<Map<String, Object>>> fieldErrors = (Map<String, List<Map<String, Object>>>) error
		        .get("fieldErrors");
		assertThat(fieldErrors.get("launchUrl"),
		    contains(allOf(hasEntry("code", (Object) "smartonfhir.app.error.launchUrlNotHttp"),
		        hasEntry("message", (Object) "A SMART app's launch URL must be an http or https URL"))));
	}

	@Test
	public void shouldAnswerRenamingAnAppToAHeldNameAsABadRequest() {
		SimpleObject posted = new SimpleObject().add("name", "Retired App");

		assertThrows(ValidationException.class, () -> handle(newPostRequest(URI + "/" + live.getUuid(), posted)));
	}

	/** Resolves a thrown exception the way the DispatcherServlet's default resolver does. */
	private MockHttpServletResponse handleThroughExceptionResolution(MockHttpServletRequest request) throws Exception {
		Exception thrown = assertThrows(Exception.class, () -> handle(request));

		Object handler = null;
		for (RequestMappingHandlerMapping mapping : handlerMappings) {
			HandlerExecutionChain chain = mapping.getHandler(request);
			if (chain != null) {
				handler = chain.getHandler();
				break;
			}
		}

		ExceptionHandlerExceptionResolver resolver = new ExceptionHandlerExceptionResolver();
		resolver.setApplicationContext(applicationContext);
		resolver.setMessageConverters(handlerAdapter.getMessageConverters());
		resolver.afterPropertiesSet();

		MockHttpServletResponse response = new MockHttpServletResponse();
		assertThat(resolver.resolveException(request, response, handler, thrown), notNullValue());
		return response;
	}

	private SimpleObject javascriptLaunchUrl() {
		return new SimpleObject().add("name", "Growth Chart").add("launchUrl", "javascript:alert(1)").add("launchContext",
		    "patient");
	}

	private SmartApp app(String name, String launchUrl) {
		SmartApp app = new SmartApp();
		app.setName(name);
		app.setLaunchUrl(launchUrl);
		app.setLaunchContext("patient");
		return app;
	}

	private List<Object> names(SimpleObject body) {
		List<Map<String, Object>> results = body.get("results");
		return results.stream().map(result -> result.get("display")).collect(Collectors.toList());
	}
}
