/*
 * This Source Code Form is subject to the terms of the Mozilla Public License,
 * v. 2.0. If a copy of the MPL was not distributed with this file, You can
 * obtain one at http://mozilla.org/MPL/2.0/. OpenMRS is also distributed under
 * the terms of the Healthcare Disclaimer located at http://openmrs.org/license.
 *
 * Copyright (C) OpenMRS Inc. OpenMRS is a registered trademark and the OpenMRS
 * graphic logo is a trademark of OpenMRS Inc.
 */
package org.openmrs.module.smartonfhir.api.validator;

import java.util.Locale;

import org.apache.commons.lang3.StringUtils;
import org.openmrs.annotation.Handler;
import org.openmrs.module.smartonfhir.api.dao.SmartAppDao;
import org.openmrs.module.smartonfhir.model.SmartApp;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.validation.Errors;
import org.springframework.validation.ValidationUtils;
import org.springframework.validation.Validator;

/**
 * Refuses a registration a launch could not use, when it is saved rather than when a clinician
 * chooses it. Core runs it on every save with the session's flush mode set to manual, so looking up
 * the name does not flush the edit being checked.
 */
@Handler(supports = { SmartApp.class }, order = 50)
public class SmartAppValidator implements Validator {

	@Autowired
	private SmartAppDao dao;

	@Override
	public boolean supports(Class<?> c) {
		return SmartApp.class.isAssignableFrom(c);
	}

	@Override
	public void validate(Object target, Errors errors) {
		SmartApp app = (SmartApp) target;

		ValidationUtils.rejectIfEmptyOrWhitespace(errors, "name", "smartonfhir.app.error.nameRequired");
		ValidationUtils.rejectIfEmptyOrWhitespace(errors, "launchUrl", "smartonfhir.app.error.launchUrlRequired");

		if (StringUtils.isNotBlank(app.getLaunchUrl()) && !isHttpUrl(app.getLaunchUrl())) {
			errors.rejectValue("launchUrl", "smartonfhir.app.error.launchUrlNotHttp");
		}

		if (!"patient".equals(app.getLaunchContext()) && !"encounter".equals(app.getLaunchContext())) {
			errors.rejectValue("launchContext", "smartonfhir.app.error.launchContextInvalid");
		}

		if (StringUtils.isNotBlank(app.getName())) {
			String name = app.getName().trim();
			SmartApp holder = dao.getByName(name);

			if (holder != null && !holder.getUuid().equals(app.getUuid())) {
				// Says when the holder is retired, since the default list a caller reads hides it.
				errors.rejectValue("name",
				    holder.getRetired() ? "smartonfhir.app.error.nameHeldByRetired" : "smartonfhir.app.error.nameHeld",
				    new Object[] { name }, null);
			}
		}
	}

	private boolean isHttpUrl(String value) {
		String lower = value.trim().toLowerCase(Locale.ROOT);
		return lower.startsWith("http://") || lower.startsWith("https://");
	}
}
