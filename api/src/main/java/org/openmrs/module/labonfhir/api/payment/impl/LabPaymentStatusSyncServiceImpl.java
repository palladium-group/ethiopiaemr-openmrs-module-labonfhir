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
import org.openmrs.util.PrivilegeConstants;
import org.openmrs.module.labonfhir.FhirConfig;
import org.openmrs.module.labonfhir.LabOnFhirActivator;
import org.openmrs.module.labonfhir.LabOnFhirConfig;
import org.openmrs.module.labonfhir.api.payment.LabPaymentStatusConstants;
import org.openmrs.module.labonfhir.api.payment.LabPaymentStatusSyncService;
import org.openmrs.module.labonfhir.api.util.LabPaymentStatusExtensionUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.server.exceptions.PreconditionFailedException;
import ca.uhn.fhir.rest.server.exceptions.ResourceNotFoundException;
import ca.uhn.fhir.rest.server.exceptions.ResourceVersionConflictException;

@Component("labOnFhirLabPaymentStatusSyncService")
public class LabPaymentStatusSyncServiceImpl extends BaseOpenmrsService implements LabPaymentStatusSyncService {
	
	private static final int RETRY_DELAY_SECONDS = 30;
	
	private static final int SHUTDOWN_TIMEOUT_SECONDS = 5;
	
	private static volatile ScheduledExecutorService retryScheduler;
	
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
		
		scheduleAsync(() -> performSync(orderUuid, paymentStatusCode, false));
	}
	
	private void scheduleAsync(Runnable syncTask) {
		DaemonToken daemonToken = LabOnFhirActivator.getDaemonToken();
		if (daemonToken != null) {
			Daemon.runInDaemonThread(syncTask, daemonToken);
			return;
		}
		
		log.warn("DaemonToken not available; scheduling FHIR payment-status sync on background thread");
		getRetryScheduler().execute(() -> runInBackgroundSession(syncTask));
	}
	
	static void runInBackgroundSession(Runnable task) {
		Context.openSession();
		try {
			Context.addProxyPrivilege(PrivilegeConstants.GET_GLOBAL_PROPERTIES);
			try {
				task.run();
			}
			finally {
				Context.removeProxyPrivilege(PrivilegeConstants.GET_GLOBAL_PROPERTIES);
			}
		}
		finally {
			Context.closeSession();
		}
	}
	
	void performSync(String orderUuid, String paymentStatusCode, boolean isRetry) {
		performSync(orderUuid, paymentStatusCode, isRetry, false);
	}
	
	private void performSync(String orderUuid, String paymentStatusCode, boolean isRetry, boolean isVersionConflictRetry) {
		String extensionUrl = labOnFhirConfig.getPaymentStatusExtensionUrl();
		try {
			IGenericClient client = fhirConfig.getFhirClient();
			ServiceRequest serviceRequest = client.read().resource(ServiceRequest.class).withId(orderUuid).execute();
			if (serviceRequest == null) {
				handleMissingServiceRequest(orderUuid, paymentStatusCode, isRetry);
				return;
			}
			LabPaymentStatusExtensionUtil.applyPaymentStatus(serviceRequest, extensionUrl, paymentStatusCode);
			updateServiceRequest(client, serviceRequest, orderUuid);
			log.info("Updated remote LIS ServiceRequest/" + orderUuid + " payment-status to " + paymentStatusCode);
		}
		catch (ResourceNotFoundException e) {
			handleMissingServiceRequest(orderUuid, paymentStatusCode, isRetry);
		}
		catch (PreconditionFailedException | ResourceVersionConflictException e) {
			if (!isVersionConflictRetry) {
				log.warn("Remote LIS ServiceRequest/" + orderUuid
				        + " changed concurrently; re-reading and retrying payment-status update once");
				performSync(orderUuid, paymentStatusCode, isRetry, true);
				return;
			}
			log.warn("Remote LIS ServiceRequest/" + orderUuid
			        + " still in version conflict after retry; giving up payment-status update");
		}
		catch (Exception e) {
			log.error("Failed to update remote LIS ServiceRequest/" + orderUuid + " payment-status to " + paymentStatusCode,
			    e);
		}
	}
	
	private void updateServiceRequest(IGenericClient client, ServiceRequest serviceRequest, String orderUuid) {
		// The HAPI client sends If-Match from the resource id's version. Adding another If-Match header
		// makes the request carry two, which the proxy in front of the LIS rejects with 400.
		String versionId = resolveVersionId(serviceRequest);
		if (StringUtils.isNotBlank(versionId)) {
			serviceRequest.setId(serviceRequest.getIdElement().withVersion(versionId));
		} else {
			log.warn("Remote LIS ServiceRequest/" + orderUuid + " has no version id; updating without optimistic lock");
			serviceRequest.setId(serviceRequest.getIdElement().toVersionless());
		}
		client.update().resource(serviceRequest).execute();
	}
	
	static String resolveVersionId(ServiceRequest serviceRequest) {
		if (serviceRequest == null) {
			return null;
		}
		if (serviceRequest.getMeta() != null && StringUtils.isNotBlank(serviceRequest.getMeta().getVersionId())) {
			return serviceRequest.getMeta().getVersionId();
		}
		String versionIdPart = serviceRequest.getIdElement().getVersionIdPart();
		return StringUtils.isBlank(versionIdPart) ? null : versionIdPart;
	}
	
	private void handleMissingServiceRequest(String orderUuid, String paymentStatusCode, boolean isRetry) {
		if (isRetry) {
			log.warn(
			    "Remote LIS ServiceRequest/" + orderUuid + " still not found after retry; giving up payment-status update");
			return;
		}
		log.warn("Remote LIS ServiceRequest/" + orderUuid + " not found; scheduling one retry in " + RETRY_DELAY_SECONDS
		        + " seconds");
		getRetryScheduler().schedule(() -> scheduleAsync(() -> performSync(orderUuid, paymentStatusCode, true)),
		    RETRY_DELAY_SECONDS, TimeUnit.SECONDS);
	}
	
	public static void shutdownRetryScheduler() {
		ScheduledExecutorService scheduler = retryScheduler;
		if (scheduler == null) {
			return;
		}
		synchronized (LabPaymentStatusSyncServiceImpl.class) {
			scheduler = retryScheduler;
			if (scheduler == null) {
				return;
			}
			retryScheduler = null;
		}
		scheduler.shutdown();
		try {
			if (!scheduler.awaitTermination(SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
				scheduler.shutdownNow();
			}
		}
		catch (InterruptedException e) {
			scheduler.shutdownNow();
			Thread.currentThread().interrupt();
		}
	}
	
	private static ScheduledExecutorService getRetryScheduler() {
		ScheduledExecutorService scheduler = retryScheduler;
		if (scheduler != null && !scheduler.isShutdown()) {
			return scheduler;
		}
		synchronized (LabPaymentStatusSyncServiceImpl.class) {
			scheduler = retryScheduler;
			if (scheduler == null || scheduler.isShutdown()) {
				scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
					Thread thread = new Thread(runnable, "labonfhir-payment-sync-retry");
					thread.setDaemon(true);
					return thread;
				});
				retryScheduler = scheduler;
			}
		}
		return scheduler;
	}
}
