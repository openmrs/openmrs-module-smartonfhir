/*
 * This Source Code Form is subject to the terms of the Mozilla Public License,
 * v. 2.0. If a copy of the MPL was not distributed with this file, You can
 * obtain one at http://mozilla.org/MPL/2.0/. OpenMRS is also distributed under
 * the terms of the Healthcare Disclaimer located at http://openmrs.org/license.
 *
 * Copyright (C) OpenMRS Inc. OpenMRS is a registered trademark and the OpenMRS
 * graphic logo is a trademark of OpenMRS Inc.
 */
package org.openmrs.module.smartonfhir.api.impl;

import java.util.List;

import lombok.Setter;
import org.openmrs.api.impl.BaseOpenmrsService;
import org.openmrs.module.smartonfhir.api.SmartAppService;
import org.openmrs.module.smartonfhir.api.dao.SmartAppDao;
import org.openmrs.module.smartonfhir.model.SmartApp;
import org.springframework.transaction.annotation.Transactional;

@Setter
@Transactional
public class SmartAppServiceImpl extends BaseOpenmrsService implements SmartAppService {

	private SmartAppDao dao;

	@Override
	@Transactional(readOnly = true)
	public SmartApp getSmartAppByUuid(String uuid) {
		return uuid == null || uuid.isBlank() ? null : dao.getByUuid(uuid.trim());
	}

	@Override
	@Transactional(readOnly = true)
	public List<SmartApp> getSmartApps(boolean includeRetired) {
		return dao.getAll(includeRetired);
	}

	@Override
	public SmartApp saveSmartApp(SmartApp app) {
		return dao.saveOrUpdate(app);
	}

	@Override
	public SmartApp retireSmartApp(SmartApp app, String reason) {
		app.setRetired(true);
		app.setRetireReason(reason);
		return dao.saveOrUpdate(app);
	}

	@Override
	public void purgeSmartApp(SmartApp app) {
		dao.delete(app);
	}
}
