/*
 * This Source Code Form is subject to the terms of the Mozilla Public License,
 * v. 2.0. If a copy of the MPL was not distributed with this file, You can
 * obtain one at http://mozilla.org/MPL/2.0/. OpenMRS is also distributed under
 * the terms of the Healthcare Disclaimer located at http://openmrs.org/license.
 *
 * Copyright (C) OpenMRS Inc. OpenMRS is a registered trademark and the OpenMRS
 * graphic logo is a trademark of OpenMRS Inc.
 */
package org.openmrs.module.labonfhir.api.util;

import org.hl7.fhir.r4.model.CodeType;
import org.hl7.fhir.r4.model.Extension;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.openmrs.module.labonfhir.api.payment.LabPaymentStatusConstants;

public final class LabPaymentStatusExtensionUtil {
	
	public static final String PENDING_PAYMENT_STATUS = "PENDING";
	
	private LabPaymentStatusExtensionUtil() {
	}
	
	public static void applyPendingPaymentStatus(ServiceRequest serviceRequest, String extensionUrl) {
		Extension existing = serviceRequest.getExtensionByUrl(extensionUrl);
		if (existing != null && existing.getValue() instanceof CodeType) {
			String current = ((CodeType) existing.getValue()).getValue();
			if (LabPaymentStatusConstants.PAYMENT_STATUS_PAID.equalsIgnoreCase(current)
			        || LabPaymentStatusConstants.PAYMENT_STATUS_EXEMPTED.equalsIgnoreCase(current)) {
				return;
			}
		}
		applyPaymentStatus(serviceRequest, extensionUrl, PENDING_PAYMENT_STATUS);
	}
	
	public static void applyPaymentStatus(ServiceRequest serviceRequest, String extensionUrl, String statusCode) {
		String normalizedStatus = statusCode == null ? null : statusCode.trim().toUpperCase();
		Extension existing = serviceRequest.getExtensionByUrl(extensionUrl);
		if (existing != null) {
			existing.setValue(new CodeType(normalizedStatus));
		} else {
			serviceRequest.addExtension().setUrl(extensionUrl).setValue(new CodeType(normalizedStatus));
		}
	}
}
