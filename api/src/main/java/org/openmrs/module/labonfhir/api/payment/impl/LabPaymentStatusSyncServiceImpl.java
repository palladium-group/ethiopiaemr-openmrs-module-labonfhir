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

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.apache.commons.lang.StringUtils;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.openmrs.api.context.Context;
import org.openmrs.api.context.Daemon;
import org.openmrs.api.impl.BaseOpenmrsService;
import org.openmrs.module.DaemonToken;
import org.openmrs.module.labonfhir.FhirConfig;
import org.openmrs.module.labonfhir.LabOnFhirActivator;
import org.openmrs.module.labonfhir.LabOnFhirConfig;
import org.openmrs.module.labonfhir.api.payment.LabPaymentStatusConstants;
import org.openmrs.module.labonfhir.api.payment.LabPaymentStatusSyncService;
import org.openmrs.module.labonfhir.api.util.LabPaymentStatusExtensionUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.server.exceptions.ResourceNotFoundException;

@Component("labOnFhirLabPaymentStatusSyncService")
public class LabPaymentStatusSyncServiceImpl extends BaseOpenmrsService implements LabPaymentStatusSyncService {
	
	private static final int RETRY_DELAY_SECONDS = 30;
	
	private static final ScheduledExecutorService RETRY_SCHEDULER = Executors.newSingleThreadScheduledExecutor(runnable -> {
		Thread thread = new Thread(runnable, "labonfhir-payment-sync-retry");
		thread.setDaemon(true);
		return thread;
	});
	
	protected final Log log = LogFactory.getLog(getClass());
	
	@Autowired
	private LabOnFhirConfig labOnFhirConfig;
	
	@Autowired
	private FhirConfig fhirConfig;
	
	@Override
	public void syncPaymentStatus(String orderUuid, String paymentStatusCode) {
		if (StringUtils.isBlank(orderUuid)) {
			log.warn("Skipping lab payment-status FHIR sync: order UUID is blank");
			return;
		}
		if (!LabPaymentStatusConstants.PAYMENT_STATUS_PAID.equals(paymentStatusCode)
		        && !LabPaymentStatusConstants.PAYMENT_STATUS_EXEMPTED.equals(paymentStatusCode)) {
			log.warn("Skipping lab payment-status FHIR sync for order " + orderUuid + ": unsupported status "
			        + paymentStatusCode);
			return;
		}
		if (!Boolean.TRUE.equals(labOnFhirConfig.syncLabPaymentStatusToFhir())) {
			return;
		}
		
		DaemonToken daemonToken = LabOnFhirActivator.getDaemonToken();
		if (daemonToken == null) {
			performSync(orderUuid, paymentStatusCode, false);
			return;
		}
		
		Daemon.runInDaemonThread(() -> performSync(orderUuid, paymentStatusCode, false), daemonToken);
	}
	
	private void performSync(String orderUuid, String paymentStatusCode, boolean isRetry) {
		String extensionUrl = labOnFhirConfig.getPaymentStatusExtensionUrl();
		try {
			IGenericClient client = fhirConfig.getFhirClient();
			ServiceRequest serviceRequest = client.read().resource(ServiceRequest.class).withId(orderUuid).execute();
			if (serviceRequest == null) {
				handleMissingServiceRequest(orderUuid, paymentStatusCode, isRetry);
				return;
			}
			LabPaymentStatusExtensionUtil.applyPaymentStatus(serviceRequest, extensionUrl, paymentStatusCode);
			client.update().resource(serviceRequest).execute();
			log.info("Updated remote LIS ServiceRequest/" + orderUuid + " payment-status to " + paymentStatusCode);
		}
		catch (ResourceNotFoundException e) {
			handleMissingServiceRequest(orderUuid, paymentStatusCode, isRetry);
		}
		catch (Exception e) {
			log.error("Failed to update remote LIS ServiceRequest/" + orderUuid + " payment-status to " + paymentStatusCode,
			    e);
		}
	}
	
	private void handleMissingServiceRequest(String orderUuid, String paymentStatusCode, boolean isRetry) {
		if (isRetry) {
			log.warn(
			    "Remote LIS ServiceRequest/" + orderUuid + " still not found after retry; giving up payment-status update");
			return;
		}
		log.warn("Remote LIS ServiceRequest/" + orderUuid + " not found; scheduling one retry in " + RETRY_DELAY_SECONDS
		        + " seconds");
		DaemonToken daemonToken = LabOnFhirActivator.getDaemonToken();
		RETRY_SCHEDULER.schedule(() -> {
			if (daemonToken == null) {
				Context.openSession();
				try {
					performSync(orderUuid, paymentStatusCode, true);
				}
				finally {
					Context.closeSession();
				}
			} else {
				Daemon.runInDaemonThread(() -> performSync(orderUuid, paymentStatusCode, true), daemonToken);
			}
		}, RETRY_DELAY_SECONDS, TimeUnit.SECONDS);
	}
}
