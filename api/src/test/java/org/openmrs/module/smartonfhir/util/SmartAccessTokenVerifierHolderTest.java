/*
 * This Source Code Form is subject to the terms of the Mozilla Public License,
 * v. 2.0. If a copy of the MPL was not distributed with this file, You can
 * obtain one at http://mozilla.org/MPL/2.0/. OpenMRS is also distributed under
 * the terms of the Healthcare Disclaimer located at http://openmrs.org/license.
 *
 * Copyright (C) OpenMRS Inc. OpenMRS is a registered trademark and the OpenMRS
 * graphic logo is a trademark of OpenMRS Inc.
 */
package org.openmrs.module.smartonfhir.util;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Properties;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openmrs.api.context.Context;

class SmartAccessTokenVerifierHolderTest {

	private Properties previousRuntimeProperties;

	@BeforeEach
	void rememberTheRuntimeProperties() {
		previousRuntimeProperties = Context.getRuntimeProperties();
		SmartOAuth2ConfigHolder.reset();
		SmartAccessTokenVerifierHolder.reset();
	}

	@AfterEach
	void restore() {
		Context.setRuntimeProperties(previousRuntimeProperties == null ? new Properties() : previousRuntimeProperties);
		SmartOAuth2ConfigHolder.reset();
		SmartAccessTokenVerifierHolder.reset();
	}

	@Test
	void shouldNotRetryAFailedBuildOnTheNextRequest() throws Exception {
		configure(null);
		assertNull(SmartAccessTokenVerifierHolder.getVerifier());

		// Now buildable, but the failure still stands, so this request does not wait on another attempt.
		configure("http://127.0.0.1:1/certs");
		assertNull(SmartAccessTokenVerifierHolder.getVerifier());
	}

	@Test
	void shouldBuildOnceTheFailureIsCleared() throws Exception {
		configure(null);
		assertNull(SmartAccessTokenVerifierHolder.getVerifier());

		configure("http://127.0.0.1:1/certs");
		SmartAccessTokenVerifierHolder.reset();
		assertNotNull(SmartAccessTokenVerifierHolder.getVerifier());
	}

	@Test
	void shouldRefuseAJwksLocationThatIsNotHttp() throws Exception {
		configure("file:///etc/certs.json");

		assertNull(SmartAccessTokenVerifierHolder.getVerifier());
	}

	@ValueSource(ints = { 1, 44 })
	@ParameterizedTest(name = "still builds with a JWKS cache of {0} seconds")
	void shouldRaiseACacheLifetimeTooShortForTheKeyCache(int seconds) throws Exception {
		configure("http://127.0.0.1:1/certs", SmartOAuth2ConfigHolder.JWKS_CACHE_PROPERTY, String.valueOf(seconds));

		assertNotNull(SmartAccessTokenVerifierHolder.getVerifier());
	}

	/**
	 * An issuer that is not a URL cannot be discovered, so without a JWKS URI no verifier can be built.
	 */
	private void configure(String jwksUri, String... extraProperties) {
		Properties properties = new Properties();
		properties.setProperty(SmartOAuth2ConfigHolder.ISSUER_PROPERTY, "not-a-url");
		properties.setProperty(SmartOAuth2ConfigHolder.AUDIENCE_PROPERTY, "https://openmrs.example.org");

		if (jwksUri != null) {
			properties.setProperty(SmartOAuth2ConfigHolder.JWKS_URI_PROPERTY, jwksUri);
		}

		for (int i = 0; i < extraProperties.length; i += 2) {
			properties.setProperty(extraProperties[i], extraProperties[i + 1]);
		}

		Context.setRuntimeProperties(properties);
		SmartOAuth2ConfigHolder.reset();
	}
}
