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
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasEntry;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openmrs.api.context.Context;
import org.openmrs.module.smartonfhir.api.SmartAppService;
import org.openmrs.module.smartonfhir.model.SmartApp;
import org.openmrs.module.webservices.rest.SimpleObject;
import org.openmrs.module.webservices.rest.web.response.IllegalRequestException;
import org.openmrs.module.webservices.rest.web.v1_0.controller.MainResourceControllerTest.Parameter;
import org.openmrs.module.webservices.rest.web.v1_0.controller.jupiter.RestControllerTestUtils;

/**
 * The registry decides where a launch handle can be delivered, so which representation carries a
 * launch target and how a bad registration is answered are part of the resource's contract.
 */
public class SmartAppResourceTest extends RestControllerTestUtils {

	private static final String URI = "smartapp";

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

	/** IllegalRequestException is what the REST module answers with a 400. */
	@Test
	public void shouldAnswerARefusedRegistrationAsABadRequest() {
		SimpleObject posted = new SimpleObject().add("name", "Growth Chart").add("launchUrl", "javascript:alert(1)")
		        .add("launchContext", "patient");

		assertThrows(IllegalRequestException.class, () -> handle(newPostRequest(URI, posted)));
	}

	@Test
	public void shouldAnswerRenamingAnAppToAHeldNameAsABadRequest() {
		SimpleObject posted = new SimpleObject().add("name", "Retired App");

		assertThrows(IllegalRequestException.class, () -> handle(newPostRequest(URI + "/" + live.getUuid(), posted)));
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
