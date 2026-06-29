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
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.openmrs.api.context.Context;
import org.openmrs.module.labonfhir.api.payment.BillPaymentSnapshot;
import org.openmrs.module.labonfhir.api.payment.CashierBillReflection;
import org.openmrs.module.labonfhir.api.payment.LabPaymentStatusConstants;
import org.openmrs.module.labonfhir.api.payment.LabPaymentStatusSyncService;
import org.springframework.aop.AfterReturningAdvice;

/**
 * After Cashier {@code IBillService.save}, syncs lab order payment-status to remote LIS FHIR when a
 * lab order line item transitions to PAID or EXEMPTED.
 */
public class BillSaveAfterAdvice implements AfterReturningAdvice {
	
	private static final Log log = LogFactory.getLog(BillSaveAfterAdvice.class);
	
	@Override
	public void afterReturning(Object returnValue, Method method, Object[] args, Object target) throws Throwable {
		if (!CashierBillReflection.isBillSave(method, args)) {
			return;
		}
		
		try {
			Object savedBill = resolveSavedBill(returnValue, args);
			if (savedBill == null) {
				return;
			}
			
			Map<String, String> beforeStatuses = BillPaymentSnapshot.getAndClear();
			if (beforeStatuses == null) {
				return;
			}
			
			List<PaymentStatusTransition> transitions = findPaymentStatusTransitions(beforeStatuses, savedBill);
			if (transitions.isEmpty()) {
				return;
			}
			
			log.info("Detected " + transitions.size() + " lab order payment-status transition(s) to sync to FHIR");
			
			LabPaymentStatusSyncService syncService = Context.getService(LabPaymentStatusSyncService.class);
			if (syncService == null) {
				log.warn("LabPaymentStatusSyncService not available; skipping FHIR payment-status sync");
				return;
			}
			
			for (PaymentStatusTransition transition : transitions) {
				try {
					syncService.syncPaymentStatus(transition.orderUuid, transition.paymentStatusCode);
				}
				catch (Exception e) {
					log.error("FHIR payment-status sync failed for order " + transition.orderUuid, e);
				}
			}
		}
		catch (Exception e) {
			log.error("Failed to process bill payment-status transitions", e);
		}
	}
	
	private static Object resolveSavedBill(Object returnValue, Object[] args) {
		if (CashierBillReflection.looksLikeBill(returnValue)) {
			return returnValue;
		}
		if (CashierBillReflection.isBillArgument(args)) {
			return args[0];
		}
		return null;
	}
	
	static List<PaymentStatusTransition> findPaymentStatusTransitions(Map<String, String> beforeStatuses, Object savedBill) {
		if (beforeStatuses == null || savedBill == null) {
			return Collections.emptyList();
		}
		
		List<PaymentStatusTransition> transitions = new ArrayList<>();
		for (Object lineItem : CashierBillReflection.getLineItems(savedBill)) {
			String lineUuid = CashierBillReflection.getLineUuid(lineItem);
			if (lineUuid == null) {
				continue;
			}
			
			String afterStatus = CashierBillReflection.getPaymentStatusCode(lineItem);
			if (!CashierBillReflection.isPaidOrExempted(afterStatus)) {
				continue;
			}
			
			String beforeStatus = beforeStatuses.get(lineUuid);
			if (CashierBillReflection.isPaidOrExempted(beforeStatus)) {
				continue;
			}
			
			if (!CashierBillReflection.isLabTestOrder(CashierBillReflection.getOrder(lineItem))) {
				continue;
			}
			
			String orderUuid = CashierBillReflection.getOrderUuid(lineItem);
			if (orderUuid == null) {
				continue;
			}
			
			String statusCode = LabPaymentStatusConstants.PAYMENT_STATUS_EXEMPTED.equals(afterStatus)
			        ? LabPaymentStatusConstants.PAYMENT_STATUS_EXEMPTED
			        : LabPaymentStatusConstants.PAYMENT_STATUS_PAID;
			transitions.add(new PaymentStatusTransition(orderUuid, statusCode));
		}
		return transitions;
	}
	
	static final class PaymentStatusTransition {
		
		final String orderUuid;
		
		final String paymentStatusCode;
		
		PaymentStatusTransition(String orderUuid, String paymentStatusCode) {
			this.orderUuid = orderUuid;
			this.paymentStatusCode = paymentStatusCode;
		}
	}
}
