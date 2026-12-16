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

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Properties;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openmrs.api.context.Context;
import org.openmrs.module.smartonfhir.SMARTonFHIRActivator;
import org.openmrs.module.smartonfhir.model.SmartOAuth2Config;

/**
 * Configuring this module through runtime properties, which is how a container does it, including
 * what a half-configured or mistyped deployment gets.
 */
public class SmartRuntimePropertyConfigTest {

	private static final String SECRET = Base64.getEncoder().encodeToString(new byte[32]);

	private Properties previousRuntimeProperties;

	@BeforeEach
	public void isolateConfiguration() {
		previousRuntimeProperties = Context.getRuntimeProperties();
		Context.setRuntimeProperties(new Properties());
		SmartOAuth2ConfigHolder.reset();
		SmartSecretKeyHolder.reset();
	}

	@AfterEach
	public void restore() {
		Context.setRuntimeProperties(previousRuntimeProperties);
		SmartOAuth2ConfigHolder.reset();
		SmartSecretKeyHolder.reset();
	}

	private void runtimeProperty(String key, String value) {
		Properties properties = Context.getRuntimeProperties();
		properties.setProperty(key, value);
		Context.setRuntimeProperties(properties);
		SmartOAuth2ConfigHolder.reset();
	}

	@Test
	public void getConfig_shouldBuildFromTheIssuerAndAudience() {
		runtimeProperty(SmartOAuth2ConfigHolder.ISSUER_PROPERTY, "https://kc.example.org/realms/openmrs");
		runtimeProperty(SmartOAuth2ConfigHolder.AUDIENCE_PROPERTY, "https://ehr.example.org/openmrs/ws/fhir2/R4");

		SmartOAuth2Config config = SmartOAuth2ConfigHolder.getConfig();

		assertThat(config, notNullValue());
		assertThat(config.getIssuer(), is("https://kc.example.org/realms/openmrs"));
		assertThat(config.getAudience(), is("https://ehr.example.org/openmrs/ws/fhir2/R4"));
	}

	/** An issuer without an audience would accept a token minted for another FHIR server. */
	@Test
	public void getConfig_shouldRefuseAnIssuerWithNoAudience() {
		runtimeProperty(SmartOAuth2ConfigHolder.ISSUER_PROPERTY, "https://kc.example.org/realms/openmrs");

		assertThat(SmartOAuth2ConfigHolder.getConfig(), nullValue());
	}

	/** Runtime properties change only on a restart, so reading them again would only repeat the log. */
	@Test
	public void getConfig_shouldNotReadAgainAfterAnUnusableConfiguration() {
		runtimeProperty(SmartOAuth2ConfigHolder.ISSUER_PROPERTY, "https://kc.example.org/realms/openmrs");
		assertThat(SmartOAuth2ConfigHolder.getConfig(), nullValue());

		Properties properties = Context.getRuntimeProperties();
		properties.setProperty(SmartOAuth2ConfigHolder.AUDIENCE_PROPERTY, "https://ehr.example.org/openmrs/ws/fhir2/R4");
		Context.setRuntimeProperties(properties);

		assertThat(SmartOAuth2ConfigHolder.getConfig(), nullValue());
	}

	@Test
	public void getConfig_shouldCarryTheOptionalPropertiesThrough() {
		runtimeProperty(SmartOAuth2ConfigHolder.ISSUER_PROPERTY, "https://kc.example.org/realms/openmrs");
		runtimeProperty(SmartOAuth2ConfigHolder.AUDIENCE_PROPERTY, "https://ehr.example.org/openmrs/ws/fhir2/R4");
		runtimeProperty(SmartOAuth2ConfigHolder.JWKS_URI_PROPERTY, "http://keycloak:8080/realms/openmrs/certs");
		runtimeProperty(SmartOAuth2ConfigHolder.ADVERTISED_JWKS_URI_PROPERTY, "https://kc.example.org/realms/openmrs/certs");
		runtimeProperty(SmartOAuth2ConfigHolder.USERNAME_CLAIM_PROPERTY, "sub");

		SmartOAuth2Config config = SmartOAuth2ConfigHolder.getConfig();

		assertThat(config.getJwksUri(), is("http://keycloak:8080/realms/openmrs/certs"));
		assertThat(config.getAdvertisedJwksUri(), is("https://kc.example.org/realms/openmrs/certs"));
		assertThat(config.getUsernameClaim(), is("sub"));
	}

	/** Blank is how an unset environment variable arrives, and it must not count as configuration. */
	@Test
	public void getConfig_shouldTreatBlankPropertiesAsAbsent() {
		runtimeProperty(SmartOAuth2ConfigHolder.ISSUER_PROPERTY, "   ");
		runtimeProperty(SmartOAuth2ConfigHolder.AUDIENCE_PROPERTY, "");

		assertThat(SmartOAuth2ConfigHolder.getConfig(), nullValue());
	}

	/** Setting a property empty is the only way the image unsets it, so the default must stand. */
	@Test
	public void getConfig_shouldKeepTheDefaultsForBlankOptionalProperties() {
		runtimeProperty(SmartOAuth2ConfigHolder.ISSUER_PROPERTY, "https://kc.example.org/realms/openmrs");
		runtimeProperty(SmartOAuth2ConfigHolder.AUDIENCE_PROPERTY, "https://openmrs.example.org/ws/fhir2/R4");
		runtimeProperty(SmartOAuth2ConfigHolder.USERNAME_CLAIM_PROPERTY, "");
		runtimeProperty(SmartOAuth2ConfigHolder.AUTHORIZATION_ENDPOINT_PROPERTY, "  ");

		SmartOAuth2Config config = SmartOAuth2ConfigHolder.getConfig();

		assertEquals("preferred_username", config.getUsernameClaim());
		assertThat(config.getAuthorizationEndpoint(), nullValue());
	}

	@Test
	public void getConfig_shouldTakeTheEndpointsAndClockSkewFromProperties() {
		runtimeProperty(SmartOAuth2ConfigHolder.ISSUER_PROPERTY, "https://kc.example.org/realms/openmrs");
		runtimeProperty(SmartOAuth2ConfigHolder.AUDIENCE_PROPERTY, "https://openmrs.example.org/ws/fhir2/R4");
		runtimeProperty(SmartOAuth2ConfigHolder.AUTHORIZATION_ENDPOINT_PROPERTY, "https://kc.example.org/auth");
		runtimeProperty(SmartOAuth2ConfigHolder.TOKEN_ENDPOINT_PROPERTY, "https://kc.example.org/token");
		runtimeProperty(SmartOAuth2ConfigHolder.INTROSPECTION_ENDPOINT_PROPERTY, "https://kc.example.org/introspect");
		runtimeProperty(SmartOAuth2ConfigHolder.REVOCATION_ENDPOINT_PROPERTY, "https://kc.example.org/revoke");
		runtimeProperty(SmartOAuth2ConfigHolder.REGISTRATION_ENDPOINT_PROPERTY, "https://kc.example.org/register");
		runtimeProperty(SmartOAuth2ConfigHolder.END_SESSION_ENDPOINT_PROPERTY, "https://kc.example.org/logout");
		runtimeProperty(SmartOAuth2ConfigHolder.CLOCK_SKEW_PROPERTY, "90");

		SmartOAuth2Config config = SmartOAuth2ConfigHolder.getConfig();

		assertThat(config.getAuthorizationEndpoint(), is("https://kc.example.org/auth"));
		assertThat(config.getTokenEndpoint(), is("https://kc.example.org/token"));
		assertThat(config.getIntrospectionEndpoint(), is("https://kc.example.org/introspect"));
		assertThat(config.getRevocationEndpoint(), is("https://kc.example.org/revoke"));
		assertThat(config.getRegistrationEndpoint(), is("https://kc.example.org/register"));
		assertThat(config.getEndSessionEndpoint(), is("https://kc.example.org/logout"));
		assertThat(config.getAllowedClockSkewSeconds(), is(90));
	}

	@Test
	public void getConfig_shouldReadTheVerifierSettingsFromProperties() {
		runtimeProperty(SmartOAuth2ConfigHolder.ISSUER_PROPERTY, "https://kc.example.org/realms/openmrs");
		runtimeProperty(SmartOAuth2ConfigHolder.AUDIENCE_PROPERTY, "https://openmrs.example.org/ws/fhir2/R4");
		runtimeProperty(SmartOAuth2ConfigHolder.SIGNATURE_ALGORITHMS_PROPERTY, "ES256 ES384");
		runtimeProperty(SmartOAuth2ConfigHolder.DISCOVERY_TIMEOUT_PROPERTY, "3");
		runtimeProperty(SmartOAuth2ConfigHolder.JWKS_CACHE_PROPERTY, "600");

		SmartOAuth2Config config = SmartOAuth2ConfigHolder.getConfig();

		assertNotNull(config);
		assertEquals("ES256 ES384", config.getSignatureAlgorithms());
		assertEquals(3, config.getDiscoveryTimeoutSeconds());
		assertEquals(600, config.getJwksCacheSeconds());
	}

	/** Refused rather than coerced, as the clock skew is, so a default cannot stand in silence. */
	@Test
	public void getConfig_shouldRefuseATimeoutThatIsNotANumber() {
		runtimeProperty(SmartOAuth2ConfigHolder.ISSUER_PROPERTY, "https://kc.example.org/realms/openmrs");
		runtimeProperty(SmartOAuth2ConfigHolder.AUDIENCE_PROPERTY, "https://openmrs.example.org/ws/fhir2/R4");
		runtimeProperty(SmartOAuth2ConfigHolder.DISCOVERY_TIMEOUT_PROPERTY, "ten");
		runtimeProperty(SmartOAuth2ConfigHolder.JWKS_CACHE_PROPERTY, "a while");

		SmartOAuth2Config config = SmartOAuth2ConfigHolder.getConfig();

		assertEquals(10, config.getDiscoveryTimeoutSeconds(), "the default must stand");
		assertEquals(0, config.getJwksCacheSeconds(), "the default must stand");
	}

	/** Coercing this would leave a deployment believing it had widened the window it accepts. */
	@Test
	public void getConfig_shouldRefuseAClockSkewThatIsNotANumber() {
		runtimeProperty(SmartOAuth2ConfigHolder.ISSUER_PROPERTY, "https://kc.example.org/realms/openmrs");
		runtimeProperty(SmartOAuth2ConfigHolder.AUDIENCE_PROPERTY, "https://openmrs.example.org/ws/fhir2/R4");
		runtimeProperty(SmartOAuth2ConfigHolder.CLOCK_SKEW_PROPERTY, "a minute or so");

		assertThat(SmartOAuth2ConfigHolder.getConfig().getAllowedClockSkewSeconds(), is(10));
	}

	/** A timeout of zero waits forever, holding the lock every request for a verifier waits on. */
	@Test
	public void getConfig_shouldRefuseSecondsBelowTheirMinimum() {
		runtimeProperty(SmartOAuth2ConfigHolder.ISSUER_PROPERTY, "https://kc.example.org/realms/openmrs");
		runtimeProperty(SmartOAuth2ConfigHolder.AUDIENCE_PROPERTY, "https://openmrs.example.org/ws/fhir2/R4");
		runtimeProperty(SmartOAuth2ConfigHolder.DISCOVERY_TIMEOUT_PROPERTY, "0");
		runtimeProperty(SmartOAuth2ConfigHolder.CLOCK_SKEW_PROPERTY, "-5");
		runtimeProperty(SmartOAuth2ConfigHolder.JWKS_CACHE_PROPERTY, "-1");

		SmartOAuth2Config config = SmartOAuth2ConfigHolder.getConfig();

		assertEquals(10, config.getDiscoveryTimeoutSeconds(), "the default must stand");
		assertEquals(10, config.getAllowedClockSkewSeconds(), "the default must stand");
		assertEquals(0, config.getJwksCacheSeconds(), "the default must stand");
	}

	@Test
	public void getConfig_shouldAcceptSecondsAtTheirMinimum() {
		runtimeProperty(SmartOAuth2ConfigHolder.ISSUER_PROPERTY, "https://kc.example.org/realms/openmrs");
		runtimeProperty(SmartOAuth2ConfigHolder.AUDIENCE_PROPERTY, "https://openmrs.example.org/ws/fhir2/R4");
		runtimeProperty(SmartOAuth2ConfigHolder.DISCOVERY_TIMEOUT_PROPERTY, "1");
		runtimeProperty(SmartOAuth2ConfigHolder.CLOCK_SKEW_PROPERTY, "0");

		SmartOAuth2Config config = SmartOAuth2ConfigHolder.getConfig();

		assertEquals(1, config.getDiscoveryTimeoutSeconds());
		assertEquals(0, config.getAllowedClockSkewSeconds());
	}

	/** In milliseconds this would overflow an int, to zero or below, which waits forever or throws. */
	@Test
	public void getConfig_shouldRefuseADiscoveryTimeoutAboveItsMaximum() {
		runtimeProperty(SmartOAuth2ConfigHolder.ISSUER_PROPERTY, "https://kc.example.org/realms/openmrs");
		runtimeProperty(SmartOAuth2ConfigHolder.AUDIENCE_PROPERTY, "https://openmrs.example.org/ws/fhir2/R4");
		runtimeProperty(SmartOAuth2ConfigHolder.DISCOVERY_TIMEOUT_PROPERTY, "2147484");

		assertEquals(10, SmartOAuth2ConfigHolder.getConfig().getDiscoveryTimeoutSeconds(), "the default must stand");
	}

	@Test
	public void getConfig_shouldAcceptADiscoveryTimeoutAtItsMaximum() {
		runtimeProperty(SmartOAuth2ConfigHolder.ISSUER_PROPERTY, "https://kc.example.org/realms/openmrs");
		runtimeProperty(SmartOAuth2ConfigHolder.AUDIENCE_PROPERTY, "https://openmrs.example.org/ws/fhir2/R4");
		runtimeProperty(SmartOAuth2ConfigHolder.DISCOVERY_TIMEOUT_PROPERTY, "2147483");

		assertEquals(2147483, SmartOAuth2ConfigHolder.getConfig().getDiscoveryTimeoutSeconds());
	}

	/**
	 * These names are what the distro's OMRS_EXTRA_* variables become, so renaming one breaks
	 * deployments.
	 */
	@Test
	public void getConfig_shouldReadThePropertyNamesTheDistroSets() {
		runtimeProperty("smart.issuer", "https://kc.example.org/realms/openmrs");
		runtimeProperty("smart.audience", "https://openmrs.example.org/ws/fhir2/R4");
		runtimeProperty("smart.jwks.uri", "http://keycloak:8080/certs");
		runtimeProperty("smart.advertised.jwks.uri", "https://kc.example.org/certs");
		runtimeProperty("smart.username.claim", "sub");
		runtimeProperty("smart.allowed.clock.skew.seconds", "30");
		runtimeProperty("smart.authorization.endpoint", "https://kc.example.org/auth");
		runtimeProperty("smart.token.endpoint", "https://kc.example.org/token");
		runtimeProperty("smart.introspection.endpoint", "https://kc.example.org/introspect");
		runtimeProperty("smart.revocation.endpoint", "https://kc.example.org/revoke");
		runtimeProperty("smart.registration.endpoint", "https://kc.example.org/register");
		runtimeProperty("smart.end.session.endpoint", "https://kc.example.org/logout");
		runtimeProperty("smart.signature.algorithms", "ES256");
		runtimeProperty("smart.discovery.timeout.seconds", "4");
		runtimeProperty("smart.jwks.cache.seconds", "600");

		SmartOAuth2Config config = SmartOAuth2ConfigHolder.getConfig();

		assertNotNull(config);
		assertEquals("https://kc.example.org/realms/openmrs", config.getIssuer());
		assertEquals("https://openmrs.example.org/ws/fhir2/R4", config.getAudience());
		assertEquals("http://keycloak:8080/certs", config.getJwksUri());
		assertEquals("https://kc.example.org/certs", config.getAdvertisedJwksUri());
		assertEquals("sub", config.getUsernameClaim());
		assertEquals(30, config.getAllowedClockSkewSeconds());
		assertEquals("https://kc.example.org/auth", config.getAuthorizationEndpoint());
		assertEquals("https://kc.example.org/token", config.getTokenEndpoint());
		assertEquals("https://kc.example.org/introspect", config.getIntrospectionEndpoint());
		assertEquals("https://kc.example.org/revoke", config.getRevocationEndpoint());
		assertEquals("https://kc.example.org/register", config.getRegistrationEndpoint());
		assertEquals("https://kc.example.org/logout", config.getEndSessionEndpoint());
		assertEquals("ES256", config.getSignatureAlgorithms());
		assertEquals(4, config.getDiscoveryTimeoutSeconds());
		assertEquals(600, config.getJwksCacheSeconds());
	}

	/**
	 * The startup line is how a deployment sees which of its keys took, so a refused one must not
	 * appear.
	 */
	@Test
	public void getConfig_shouldLogOnlyThePropertiesItApplied() {
		runtimeProperty(SmartOAuth2ConfigHolder.ISSUER_PROPERTY, "https://kc.example.org/realms/openmrs");
		runtimeProperty(SmartOAuth2ConfigHolder.AUDIENCE_PROPERTY, "https://openmrs.example.org/ws/fhir2/R4");
		runtimeProperty(SmartOAuth2ConfigHolder.TOKEN_ENDPOINT_PROPERTY, "https://kc.example.org/token");
		runtimeProperty(SmartOAuth2ConfigHolder.DISCOVERY_TIMEOUT_PROPERTY, "0");
		runtimeProperty(SmartOAuth2ConfigHolder.JWKS_CACHE_PROPERTY, "600");

		List<String> messages = new ArrayList<>();
		AbstractAppender appender = new AbstractAppender("capture", null, null, true, Property.EMPTY_ARRAY) {

			@Override
			public void append(LogEvent event) {
				messages.add(event.getMessage().getFormattedMessage());
			}
		};
		appender.start();
		Logger logger = (Logger) LogManager.getLogger(SmartOAuth2ConfigHolder.class);
		Level previousLevel = logger.getLevel();
		logger.addAppender(appender);
		logger.setLevel(Level.INFO);
		try {
			SmartOAuth2ConfigHolder.getConfig();
		}
		finally {
			logger.removeAppender(appender);
			logger.setLevel(previousLevel);
		}

		assertThat(messages,
		    hasItem(endsWith("from smart.issuer, smart.audience, smart.token.endpoint, smart.jwks.cache.seconds")));
		assertThat(messages, hasItem(startsWith("Ignoring smart.discovery.timeout.seconds=0: it is below the minimum")));
	}

	@Test
	public void getSecretKey_shouldDecodeTheLaunchSecretFromProperties() {
		runtimeProperty("smart.launch.secret", " " + SECRET + " ");

		assertThat(SmartSecretKeyHolder.getSecretKey(), is(new byte[32]));
	}

	@Test
	public void getSecretKey_shouldGiveNullForASecretThatIsNotBase64() {
		runtimeProperty("smart.launch.secret", "not base64!");

		assertThat(SmartSecretKeyHolder.getSecretKey(), nullValue());
	}

	@Test
	public void getSecretKey_shouldGiveNullWhenNoSecretIsSet() {
		assertThat(SmartSecretKeyHolder.getSecretKey(), nullValue());
	}

	@Test
	public void getSecretKey_shouldNotDecodeAgainAfterAnInvalidSecret() {
		runtimeProperty(SmartSecretKeyHolder.SECRET_RUNTIME_PROPERTY, "not base64!");
		assertThat(SmartSecretKeyHolder.getSecretKey(), nullValue());

		runtimeProperty(SmartSecretKeyHolder.SECRET_RUNTIME_PROPERTY, SECRET);

		assertThat(SmartSecretKeyHolder.getSecretKey(), nullValue());
	}

	@Test
	public void started_shouldResolveTheConfiguration() {
		runtimeProperty(SmartOAuth2ConfigHolder.ISSUER_PROPERTY, "https://kc.example.org/realms/openmrs");
		runtimeProperty(SmartOAuth2ConfigHolder.AUDIENCE_PROPERTY, "https://openmrs.example.org/ws/fhir2/R4");
		new SMARTonFHIRActivator().started();

		Context.setRuntimeProperties(new Properties());

		SmartOAuth2Config config = SmartOAuth2ConfigHolder.getConfig();
		assertNotNull(config);
		assertEquals("https://kc.example.org/realms/openmrs", config.getIssuer());
	}

	@Test
	public void started_shouldResolveTheLaunchSecret() {
		runtimeProperty(SmartSecretKeyHolder.SECRET_RUNTIME_PROPERTY, SECRET);
		new SMARTonFHIRActivator().started();

		Context.setRuntimeProperties(new Properties());

		assertThat(SmartSecretKeyHolder.getSecretKey(), is(new byte[32]));
	}
}
