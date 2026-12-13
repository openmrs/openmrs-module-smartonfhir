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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

import java.util.Arrays;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.openmrs.Person;
import org.openmrs.Provider;
import org.openmrs.User;
import org.openmrs.api.APIException;
import org.openmrs.api.ProviderService;
import org.openmrs.api.context.Context;
import org.openmrs.util.PrivilegeConstants;

/** The fhirUser claim must name a Practitioner FHIR2 can serve for the signed-in account. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
public class SmartFhirUserTest {

	@Mock
	private ProviderService providerService;

	private MockedStatic<Context> context;

	private User user;

	@BeforeEach
	public void setUp() {
		context = mockStatic(Context.class);
		context.when(Context::getProviderService).thenReturn(providerService);

		user = new User();
		user.setUsername("clinician");
		user.setPerson(new Person());
	}

	@AfterEach
	public void restore() {
		context.close();
	}

	@Test
	public void reference_shouldNameTheActiveProvider() {
		givenProvidersIncludingRetired(provider("retired-uuid", true), provider("active-uuid", false));
		givenActiveProviders(provider("active-uuid", false));

		assertEquals("Practitioner/active-uuid", SmartFhirUser.reference(user));
		assertTheProxyPrivilegeWasRemoved();
	}

	@Test
	public void reference_shouldNameTheAccountWhenItsOnlyProviderIsRetired() {
		givenProvidersIncludingRetired(provider("retired-uuid", true));
		givenActiveProviders();

		assertEquals("Practitioner/" + user.getUuid(), SmartFhirUser.reference(user));
		assertTheProxyPrivilegeWasRemoved();
	}

	@Test
	public void reference_shouldNameTheAccountWhenItHasNoProvider() {
		givenActiveProviders();

		assertEquals("Practitioner/" + user.getUuid(), SmartFhirUser.reference(user));
		assertTheProxyPrivilegeWasRemoved();
	}

	@Test
	public void reference_shouldNameNoOneWhenTheProvidersCannotBeRead() {
		// The account's uuid would be a second identity for a clinician who has a provider.
		when(providerService.getProvidersByPerson(any(Person.class), anyBoolean()))
		        .thenThrow(new APIException("database down"));

		assertNull(SmartFhirUser.reference(user));
		assertTheProxyPrivilegeWasRemoved();
	}

	@Test
	public void reference_shouldNameTheAccountWhenItHasNoPerson() {
		user.setPerson(null);

		assertEquals("Practitioner/" + user.getUuid(), SmartFhirUser.reference(user));
		context.verify(() -> Context.addProxyPrivilege(PrivilegeConstants.GET_PROVIDERS), never());
	}

	@Test
	public void reference_shouldNameNoOneWithoutAUser() {
		assertNull(SmartFhirUser.reference(null));
	}

	private void givenProvidersIncludingRetired(Provider... providers) {
		when(providerService.getProvidersByPerson(user.getPerson(), true)).thenReturn(Arrays.asList(providers));
	}

	private void givenActiveProviders(Provider... providers) {
		when(providerService.getProvidersByPerson(user.getPerson(), false)).thenReturn(Arrays.asList(providers));
	}

	private static Provider provider(String uuid, boolean retired) {
		Provider provider = new Provider();
		provider.setUuid(uuid);
		provider.setRetired(retired);
		return provider;
	}

	private void assertTheProxyPrivilegeWasRemoved() {
		context.verify(() -> Context.addProxyPrivilege(PrivilegeConstants.GET_PROVIDERS), times(1));
		context.verify(() -> Context.removeProxyPrivilege(PrivilegeConstants.GET_PROVIDERS), times(1));
	}
}
