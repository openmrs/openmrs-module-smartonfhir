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

import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Collection;

import com.nimbusds.jwt.JWTClaimsSet;
import lombok.extern.slf4j.Slf4j;
import org.openmrs.Provider;
import org.openmrs.User;
import org.openmrs.api.context.Context;
import org.openmrs.module.smartonfhir.model.SmartSession;
import org.openmrs.module.smartonfhir.util.SmartLaunchContextService;
import org.openmrs.module.smartonfhir.util.SmartLaunchTokens;
import org.openmrs.module.smartonfhir.util.SmartSecretKeyHolder;
import org.openmrs.module.smartonfhir.web.filter.AuthenticationByPassFilter;
import org.openmrs.module.smartonfhir.web.util.SmartLaunchTargets;
import org.openmrs.util.PrivilegeConstants;

@Slf4j
public class SmartAccessConfirmation extends HttpServlet {

	public static final String PATIENT_NAME = "patient";

	public static final String VISIT_NAME = "visit";

	public static final String FHIR_USER_NAME = "fhirUser";

	public void doGet(HttpServletRequest req, HttpServletResponse res) throws IOException {
		// The authorization server needs only the app token, so a session the bypass filter opened ends here.
		try {
			confirmAccess(req, res);
		}
		finally {
			AuthenticationByPassFilter.endBypassSession(req);
		}
	}

	private void confirmAccess(HttpServletRequest req, HttpServletResponse res) throws IOException {
		String token = req.getParameter("token");
		String launchId = req.getParameter("launch");

		if (token == null) {
			res.sendError(HttpServletResponse.SC_BAD_REQUEST);
			return;
		}
		String decodedUrl = SmartLaunchTargets.decodeLaunchTarget(token);

		// A token naming the user goes to this address, so it must be the authorization server's own.
		if (!SmartLaunchTargets.isAuthorizationServerAddress(decodedUrl)) {
			log.error("Refused to send a launch token to an address that is not the authorization server");
			res.sendError(HttpServletResponse.SC_BAD_REQUEST, "The launch target is not the authorization server");
			return;
		}

		User user = Context.getAuthenticatedUser();

		if (user == null) {
			// Not logged in yet, so hand control back with no app token and let the flow prompt.
			res.sendRedirect(decodedUrl.replace("{APP_TOKEN}", ""));
			return;
		}

		// Single use, and only by the user the handle was issued to.
		SmartSession smartSession = new SmartLaunchContextService().redeem(launchId,
		    SmartLaunchContextService.identify(user));

		if (smartSession == null) {
			res.sendError(HttpServletResponse.SC_BAD_REQUEST, "Unknown launch");
			return;
		}

		JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder().subject(SmartLaunchContextService.identify(user));

		if (smartSession.getPatientUuid() != null) {
			claims.claim(PATIENT_NAME, smartSession.getPatientUuid());
		}
		if (smartSession.getVisitUuid() != null) {
			claims.claim(VISIT_NAME, smartSession.getVisitUuid());
		}

		// Who is using the application, as a FHIR reference. SMART puts this in the id_token as fhirUser,
		// and only OpenMRS can work it out: Keycloak knows a username, and the resource it names is a
		// Practitioner keyed by the provider record behind that user's person.
		String fhirUser = fhirUserReference(user);

		if (fhirUser != null) {
			claims.claim(FHIR_USER_NAME, fhirUser);
		}

		String appToken = SmartLaunchTokens.sign(claims.build(), SmartSecretKeyHolder.getSecretKey());

		if (appToken == null) {
			res.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "Could not issue the launch token");
			return;
		}

		String encodedToken = URLEncoder.encode(appToken, StandardCharsets.UTF_8.name());

		res.sendRedirect(decodedUrl.replace("{APP_TOKEN}", encodedToken));
	}

	/**
	 * The {@code Practitioner} reference for a user, or null when there is no such resource.
	 * <p>
	 * A user is not a practitioner in OpenMRS; a person is, by having a provider record, and that
	 * record is what FHIR2 serves as a {@code Practitioner}. An account with no provider -- a clerk, a
	 * service account -- therefore has no resource to point at, and the claim is left out rather than
	 * pointed at something that would 404. Reading providers needs a privilege the launching clinician
	 * may not hold, so it runs under a proxy privilege removed immediately afterwards.
	 */
	private String fhirUserReference(User user) {
		if (user == null || user.getPerson() == null) {
			return null;
		}

		Context.addProxyPrivilege(PrivilegeConstants.GET_PROVIDERS);

		try {
			Collection<Provider> providers = Context.getProviderService().getProvidersByPerson(user.getPerson());

			for (Provider provider : providers) {
				if (!provider.getRetired() && provider.getUuid() != null) {
					return "Practitioner/" + provider.getUuid();
				}
			}

			return null;
		}
		catch (Exception e) {
			// A launch that works is worth more than a claim that is nice to have.
			log.warn("Could not resolve a Practitioner for {}; the launch will carry no fhirUser", user.getUsername(), e);
			return null;
		}
		finally {
			Context.removeProxyPrivilege(PrivilegeConstants.GET_PROVIDERS);
		}
	}
}
