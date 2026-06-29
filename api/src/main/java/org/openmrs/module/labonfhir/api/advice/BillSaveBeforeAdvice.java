/*
 * This Source Code Form is subject to the terms of the Mozilla Public License,
 * v. 2.0. If a copy of the MPL was not distributed with this file, You can
 * obtain one at http://mozilla.org/MPL/2.0/. OpenMRS is also distributed under
 * the terms of the Healthcare Disclaimer located at http://openmrs.org/license.
 *
 * Copyright (C) OpenMRS Inc. OpenMRS is a registered trademark and the OpenMRS
 * graphic logo is a trademark of OpenMRS Inc.
 */
package org.openmrs.module.labonfhir.api.advice;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Map;

import org.openmrs.api.context.Context;
import org.openmrs.module.labonfhir.api.payment.BillPaymentSnapshot;
import org.openmrs.module.labonfhir.api.payment.BillPaymentSnapshotService;
import org.openmrs.module.labonfhir.api.payment.CashierBillReflection;
import org.springframework.aop.MethodBeforeAdvice;

/**
 * Captures bill line-item payment statuses before Cashier {@code IBillService.save} so
 * {@link BillSaveAfterAdvice} can detect transitions to PAID or EXEMPTED.
 */
public class BillSaveBeforeAdvice implements MethodBeforeAdvice {
	
	@Override
	public void before(Method method, Object[] args, Object target) throws Throwable {
		if (!CashierBillReflection.isBillSave(method, args)) {
			return;
		}
		Object incomingBill = args[0];
		Integer billId = CashierBillReflection.getBillId(incomingBill);
		if (billId == null) {
			// New bill: treat all line items as unpaid in the before snapshot so a single save
			// that creates and pays in one step still syncs to FHIR.
			BillPaymentSnapshot.capture(Collections.emptyMap());
			return;
		}
		Map<String, String> persistedStatuses = loadPersistedLineItemStatuses(billId);
		if (persistedStatuses.isEmpty()) {
			BillPaymentSnapshot.capture(CashierBillReflection.captureLinePaymentStatuses(incomingBill));
		} else {
			BillPaymentSnapshot.capture(persistedStatuses);
		}
	}
	
	private static Map<String, String> loadPersistedLineItemStatuses(Integer billId) {
		try {
			BillPaymentSnapshotService snapshotService = Context.getService(BillPaymentSnapshotService.class);
			if (snapshotService == null) {
				return java.util.Collections.emptyMap();
			}
			return snapshotService.loadPersistedLineItemStatuses(billId);
		}
		catch (RuntimeException e) {
			return java.util.Collections.emptyMap();
		}
	}
}
