/*
 * This Source Code Form is subject to the terms of the Mozilla Public License,
 * v. 2.0. If a copy of the MPL was not distributed with this file, You can
 * obtain one at http://mozilla.org/MPL/2.0/. OpenMRS is also distributed under
 * the terms of the Healthcare Disclaimer located at http://openmrs.org/license.
 *
 * Copyright (C) OpenMRS Inc. OpenMRS is a registered trademark and the OpenMRS
 * graphic logo is a trademark of OpenMRS Inc.
 */
package org.openmrs.module.labonfhir.api.payment.impl;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.hibernate.FlushMode;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.openmrs.api.impl.BaseOpenmrsService;
import org.openmrs.module.labonfhir.api.payment.BillPaymentSnapshotService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

@Component("labOnFhirBillPaymentSnapshotService")
public class BillPaymentSnapshotServiceImpl extends BaseOpenmrsService implements BillPaymentSnapshotService {
	
	private static final Log log = LogFactory.getLog(BillPaymentSnapshotServiceImpl.class);
	
	@Autowired
	@Qualifier("sessionFactory")
	private SessionFactory sessionFactory;
	
	@Override
	public Map<String, String> loadPersistedLineItemStatuses(Integer billId) {
		if (billId == null || sessionFactory == null) {
			return Collections.emptyMap();
		}
		Session session = sessionFactory.getCurrentSession();
		FlushMode originalFlushMode = session.getHibernateFlushMode();
		session.setHibernateFlushMode(FlushMode.MANUAL);
		try {
			Map<String, String> statuses = queryLineItemStatuses(session, "payment_status", billId);
			if (!statuses.isEmpty()) {
				return statuses;
			}
			return queryLineItemStatuses(session, "status", billId);
		}
		catch (RuntimeException e) {
			log.warn("Unable to load persisted payment statuses for bill id " + billId, e);
			return Collections.emptyMap();
		}
		finally {
			session.setHibernateFlushMode(originalFlushMode);
		}
	}
	
	private Map<String, String> queryLineItemStatuses(Session session, String statusColumn, Integer billId) {
		try {
			@SuppressWarnings("unchecked")
			List<Object[]> rows = session
			        .createNativeQuery("SELECT uuid, " + statusColumn
			                + " FROM cashier_bill_line_item WHERE bill_id = :billId AND voided = 0")
			        .setParameter("billId", billId).list();
			Map<String, String> statuses = new HashMap<>();
			for (Object[] row : rows) {
				if (row[0] != null && row[1] != null) {
					statuses.put(row[0].toString(), row[1].toString().trim().toUpperCase());
				}
			}
			return statuses;
		}
		catch (RuntimeException e) {
			log.debug("Payment status column '" + statusColumn + "' unavailable for bill id " + billId, e);
			return Collections.emptyMap();
		}
	}
}
