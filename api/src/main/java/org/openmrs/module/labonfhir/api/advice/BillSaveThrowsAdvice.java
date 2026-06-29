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

import org.openmrs.module.labonfhir.api.payment.BillPaymentSnapshot;
import org.openmrs.module.labonfhir.api.payment.CashierBillReflection;
import org.springframework.aop.ThrowsAdvice;

/**
 * Discards the pre-save payment snapshot when Cashier {@code IBillService.save} throws so a failed
 * save does not leave stale thread-local state for the next bill save.
 */
public class BillSaveThrowsAdvice implements ThrowsAdvice {
	
	public void afterThrowing(Method method, Object[] args, Object target, Throwable throwable) {
		if (CashierBillReflection.isBillSave(method, args)) {
			BillPaymentSnapshot.getAndClear();
		}
	}
}
