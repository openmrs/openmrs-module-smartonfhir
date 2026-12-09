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

import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

import lombok.extern.slf4j.Slf4j;
import org.openmrs.api.context.Context;
import org.openmrs.module.smartonfhir.model.SmartOAuth2Config;

/**
 * Loads {@link SmartOAuth2Config} from the {@code smart.*} runtime properties. There is
 * deliberately no default: which authorization server to trust is a deployment decision.
 */
@Slf4j
public class SmartOAuth2ConfigHolder {

	/**
	 * The reference application's image turns {@code OMRS_EXTRA_SMART_ISSUER} into
	 * {@code smart.issuer}, so a container is configured from its environment.
	 */
	public static final String ISSUER_PROPERTY = "smart.issuer";

	public static final String AUDIENCE_PROPERTY = "smart.audience";

	public static final String JWKS_URI_PROPERTY = "smart.jwks.uri";

	public static final String ADVERTISED_JWKS_URI_PROPERTY = "smart.advertised.jwks.uri";

	public static final String USERNAME_CLAIM_PROPERTY = "smart.username.claim";

	public static final String CLOCK_SKEW_PROPERTY = "smart.allowed.clock.skew.seconds";

	public static final String AUTHORIZATION_ENDPOINT_PROPERTY = "smart.authorization.endpoint";

	public static final String TOKEN_ENDPOINT_PROPERTY = "smart.token.endpoint";

	public static final String INTROSPECTION_ENDPOINT_PROPERTY = "smart.introspection.endpoint";

	public static final String REVOCATION_ENDPOINT_PROPERTY = "smart.revocation.endpoint";

	public static final String REGISTRATION_ENDPOINT_PROPERTY = "smart.registration.endpoint";

	public static final String END_SESSION_ENDPOINT_PROPERTY = "smart.end.session.endpoint";

	public static final String SIGNATURE_ALGORITHMS_PROPERTY = "smart.signature.algorithms";

	public static final String DISCOVERY_TIMEOUT_PROPERTY = "smart.discovery.timeout.seconds";

	public static final String JWKS_CACHE_PROPERTY = "smart.jwks.cache.seconds";

	private static volatile SmartOAuth2Config config;

	private static volatile boolean loadAttempted = false;

	/**
	 * @return the configuration, or null if none could be loaded. Callers must treat null as "SMART
	 *         support is not configured" and refuse to serve, rather than falling back to anything.
	 */
	public static SmartOAuth2Config getConfig() {
		if (!loadAttempted) {
			synchronized (SmartOAuth2ConfigHolder.class) {
				if (!loadAttempted) {
					load();
					// Latched on success only, so an unusable configuration is read again on the next lookup.
					loadAttempted = config != null;
				}
			}
		}

		return config;
	}

	/** Discards the cached configuration so the next read reloads it. */
	public static synchronized void reset() {
		config = null;
		loadAttempted = false;
	}

	private static void load() {
		final SmartOAuth2Config candidate = new SmartOAuth2Config();
		final List<String> applied = applyRuntimeProperties(candidate);

		if (!candidate.isUsable()) {
			if (applied.isEmpty()) {
				log.warn("SMART on FHIR is not configured: set at least {} and {} in the runtime properties. Until "
				        + "they exist, SMART endpoints will refuse requests rather than trust an unconfigured "
				        + "authorization server.",
				    ISSUER_PROPERTY, AUDIENCE_PROPERTY);
			} else {
				// An issuer without an audience would accept a token minted for another FHIR server.
				log.error("SMART on FHIR has {}, and needs both. Set the missing one as {} or {}.", describe(candidate),
				    ISSUER_PROPERTY, AUDIENCE_PROPERTY);
			}

			return;
		}

		config = candidate;

		log.info("SMART on FHIR configured for issuer {} and audience {}, from {}", candidate.getIssuer(),
		    candidate.getAudience(), String.join(", ", applied));
	}

	/**
	 * Reads every key from the runtime properties, leaving the model's own defaults where one is
	 * absent.
	 *
	 * @return the names of the properties that were applied, for logging
	 */
	private static List<String> applyRuntimeProperties(SmartOAuth2Config target) {
		final Properties properties = Context.getRuntimeProperties();
		final List<String> applied = new ArrayList<>();

		applyText(properties, ISSUER_PROPERTY, target::setIssuer, applied);
		applyText(properties, AUDIENCE_PROPERTY, target::setAudience, applied);
		applyText(properties, JWKS_URI_PROPERTY, target::setJwksUri, applied);
		applyText(properties, ADVERTISED_JWKS_URI_PROPERTY, target::setAdvertisedJwksUri, applied);
		applyText(properties, USERNAME_CLAIM_PROPERTY, target::setUsernameClaim, applied);
		applyText(properties, SIGNATURE_ALGORITHMS_PROPERTY, target::setSignatureAlgorithms, applied);
		applyText(properties, AUTHORIZATION_ENDPOINT_PROPERTY, target::setAuthorizationEndpoint, applied);
		applyText(properties, TOKEN_ENDPOINT_PROPERTY, target::setTokenEndpoint, applied);
		applyText(properties, INTROSPECTION_ENDPOINT_PROPERTY, target::setIntrospectionEndpoint, applied);
		applyText(properties, REVOCATION_ENDPOINT_PROPERTY, target::setRevocationEndpoint, applied);
		applyText(properties, REGISTRATION_ENDPOINT_PROPERTY, target::setRegistrationEndpoint, applied);
		applyText(properties, END_SESSION_ENDPOINT_PROPERTY, target::setEndSessionEndpoint, applied);
		applySeconds(properties, CLOCK_SKEW_PROPERTY, 0, Integer.MAX_VALUE, target::setAllowedClockSkewSeconds,
		    target::getAllowedClockSkewSeconds, applied);
		// Multiplied into an int of milliseconds, where zero waits forever and a higher maximum overflows.
		applySeconds(properties, DISCOVERY_TIMEOUT_PROPERTY, 1, Integer.MAX_VALUE / 1000, target::setDiscoveryTimeoutSeconds,
		    target::getDiscoveryTimeoutSeconds, applied);
		applySeconds(properties, JWKS_CACHE_PROPERTY, 0, Integer.MAX_VALUE, target::setJwksCacheSeconds,
		    target::getJwksCacheSeconds, applied);

		return applied;
	}

	/** Applies a property that is set and not blank, since blank is how an unset variable arrives. */
	private static void applyText(Properties properties, String property, Consumer<String> setter, List<String> applied) {
		final String text = trimmed(properties.getProperty(property));

		if (text != null) {
			setter.accept(text);
			applied.add(property);
		}
	}

	/**
	 * Applies a whole number of seconds from {@code minimum} to {@code maximum}. Any other value is
	 * logged and refused rather than coerced, so a deployment is told that the default still stands.
	 */
	private static void applySeconds(Properties properties, String property, int minimum, int maximum, IntConsumer setter,
	        IntSupplier currentValue, List<String> applied) {
		final String text = trimmed(properties.getProperty(property));

		if (text == null) {
			return;
		}

		final int seconds;
		try {
			seconds = Integer.parseInt(text);
		}
		catch (NumberFormatException e) {
			log.error("Ignoring {}={}: it is not a whole number of seconds, so the default of {} stands", property, text,
			    currentValue.getAsInt());
			return;
		}

		if (seconds < minimum) {
			log.error("Ignoring {}={}: it is below the minimum of {}, so the default of {} stands", property, seconds,
			    minimum, currentValue.getAsInt());
			return;
		}

		if (seconds > maximum) {
			log.error("Ignoring {}={}: it is above the maximum of {}, so the default of {} stands", property, seconds,
			    maximum, currentValue.getAsInt());
			return;
		}

		setter.accept(seconds);
		applied.add(property);
	}

	private static String describe(SmartOAuth2Config config) {
		if (config.getIssuer() != null) {
			return "an issuer but no audience";
		}

		return config.getAudience() != null ? "an audience but no issuer" : "neither an issuer nor an audience";
	}

	private static String trimmed(String value) {
		return value == null || value.isBlank() ? null : value.trim();
	}
}
