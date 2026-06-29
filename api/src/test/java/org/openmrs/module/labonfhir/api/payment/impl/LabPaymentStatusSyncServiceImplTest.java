package org.openmrs.module.labonfhir.api.payment.impl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;

import org.hl7.fhir.r4.model.CodeType;
import org.hl7.fhir.r4.model.Extension;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.openmrs.module.labonfhir.FhirConfig;
import org.openmrs.module.labonfhir.LabOnFhirConfig;
import org.openmrs.module.labonfhir.api.payment.LabPaymentStatusConstants;

import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.gclient.IRead;
import ca.uhn.fhir.rest.gclient.IReadExecutable;
import ca.uhn.fhir.rest.gclient.IReadTyped;
import ca.uhn.fhir.rest.gclient.IUpdate;
import ca.uhn.fhir.rest.gclient.IUpdateTyped;
import ca.uhn.fhir.rest.server.exceptions.PreconditionFailedException;
import ca.uhn.fhir.rest.server.exceptions.ResourceNotFoundException;

public class LabPaymentStatusSyncServiceImplTest {
	
	private static final String ORDER_UUID = "lab-order-uuid";
	
	private static final String EXTENSION_URL = LabOnFhirConfig.DEFAULT_PAYMENT_STATUS_EXTENSION_URL;
	
	@Mock
	private IGenericClient fhirClient;
	
	private LabPaymentStatusSyncServiceImpl service;
	
	private FakeLabOnFhirConfig labOnFhirConfig;
	
	private FakeFhirConfig fhirConfig;
	
	@Before
	public void setUp() throws Exception {
		org.mockito.MockitoAnnotations.openMocks(this);
		service = new LabPaymentStatusSyncServiceImpl();
		labOnFhirConfig = new FakeLabOnFhirConfig();
		fhirConfig = new FakeFhirConfig();
		fhirConfig.setFhirClient(fhirClient);
		inject(service, "labOnFhirConfig", labOnFhirConfig);
		inject(service, "fhirConfig", fhirConfig);
	}
	
	@Test
	public void syncPaymentStatus_skipsWhenOrderUuidBlank() throws Exception {
		service.syncPaymentStatus("  ", LabPaymentStatusConstants.PAYMENT_STATUS_PAID);
		
		verify(fhirClient, never()).read();
	}
	
	@Test
	public void syncPaymentStatus_skipsWhenUnsupportedStatus() throws Exception {
		service.syncPaymentStatus(ORDER_UUID, "PENDING");
		
		verify(fhirClient, never()).read();
	}
	
	@Test
	public void syncPaymentStatus_skipsWhenToggleOff() throws Exception {
		labOnFhirConfig.setSyncEnabled(false);
		
		service.syncPaymentStatus(ORDER_UUID, LabPaymentStatusConstants.PAYMENT_STATUS_PAID);
		
		verify(fhirClient, never()).read();
	}
	
	@Test
	public void performSync_updatesRemoteServiceRequestOnSuccess() throws Exception {
		ServiceRequest serviceRequest = new ServiceRequest();
		serviceRequest.setId(ORDER_UUID);
		serviceRequest.getMeta().setVersionId("3");
		stubRead(serviceRequest);
		IUpdateTyped updateTyped = stubUpdate("3");
		
		service.performSync(ORDER_UUID, LabPaymentStatusConstants.PAYMENT_STATUS_PAID, false);
		
		Extension extension = serviceRequest.getExtensionByUrl(EXTENSION_URL);
		assertNotNull(extension);
		assertEquals("PAID", ((CodeType) extension.getValue()).getValue());
		verify(updateTyped).withAdditionalHeader("If-Match", "W/\"3\"");
		verify(updateTyped).execute();
	}
	
	@Test
	public void resolveVersionId_usesIdElementWhenMetaVersionMissing() {
		ServiceRequest serviceRequest = new ServiceRequest();
		serviceRequest.setId(ORDER_UUID + "/_history/7");
		
		assertEquals("7", LabPaymentStatusSyncServiceImpl.resolveVersionId(serviceRequest));
	}
	
	@Test
	public void performSync_retriesOnceAfterVersionConflict() throws Exception {
		ServiceRequest staleRequest = new ServiceRequest();
		staleRequest.setId(ORDER_UUID);
		staleRequest.getMeta().setVersionId("2");
		ServiceRequest freshRequest = new ServiceRequest();
		freshRequest.setId(ORDER_UUID);
		freshRequest.getMeta().setVersionId("4");
		stubReadSequence(staleRequest, freshRequest);
		IUpdateTyped updateTyped = stubUpdateWithVersions("2", "4");
		when(updateTyped.execute()).thenThrow(new PreconditionFailedException("stale version")).thenReturn(null);
		
		service.performSync(ORDER_UUID, LabPaymentStatusConstants.PAYMENT_STATUS_PAID, false);
		
		Extension extension = freshRequest.getExtensionByUrl(EXTENSION_URL);
		assertNotNull(extension);
		assertEquals("PAID", ((CodeType) extension.getValue()).getValue());
		verify(updateTyped, times(2)).execute();
	}
	
	@Test
	public void performSync_givesUpAfterRepeatedVersionConflict() throws Exception {
		ServiceRequest serviceRequest = new ServiceRequest();
		serviceRequest.setId(ORDER_UUID);
		serviceRequest.getMeta().setVersionId("2");
		stubReadSequence(serviceRequest, serviceRequest);
		IUpdateTyped updateTyped = stubUpdate("2");
		when(updateTyped.execute()).thenThrow(new PreconditionFailedException("stale version"));
		
		service.performSync(ORDER_UUID, LabPaymentStatusConstants.PAYMENT_STATUS_PAID, false);
		
		verify(updateTyped, times(2)).execute();
	}
	
	@Test
	public void shutdownRetryScheduler_isIdempotent() {
		LabPaymentStatusSyncServiceImpl.shutdownRetryScheduler();
		LabPaymentStatusSyncServiceImpl.shutdownRetryScheduler();
	}
	
	@Test
	public void performSync_doesNotUpdateWhenServiceRequestMissingOnRetry() throws Exception {
		stubReadNotFound();
		
		service.performSync(ORDER_UUID, LabPaymentStatusConstants.PAYMENT_STATUS_PAID, true);
		
		verify(fhirClient, never()).update();
	}
	
	@Test
	public void performSync_doesNotUpdateWhenServiceRequestMissingInitially() throws Exception {
		stubReadNotFound();
		
		service.performSync(ORDER_UUID, LabPaymentStatusConstants.PAYMENT_STATUS_EXEMPTED, false);
		
		verify(fhirClient, never()).update();
	}
	
	@SuppressWarnings("unchecked")
	private void stubReadSequence(ServiceRequest first, ServiceRequest second) {
		IRead read = mock(IRead.class);
		IReadTyped<ServiceRequest> readTyped = mock(IReadTyped.class);
		IReadExecutable<ServiceRequest> readExecutable = mock(IReadExecutable.class);
		when(fhirClient.read()).thenReturn(read);
		when(read.resource(ServiceRequest.class)).thenReturn(readTyped);
		when(readTyped.withId(ORDER_UUID)).thenReturn(readExecutable);
		when(readExecutable.execute()).thenReturn(first, second);
	}
	
	@SuppressWarnings("unchecked")
	private void stubRead(ServiceRequest serviceRequest) {
		IRead read = mock(IRead.class);
		IReadTyped<ServiceRequest> readTyped = mock(IReadTyped.class);
		IReadExecutable<ServiceRequest> readExecutable = mock(IReadExecutable.class);
		when(fhirClient.read()).thenReturn(read);
		when(read.resource(ServiceRequest.class)).thenReturn(readTyped);
		when(readTyped.withId(ORDER_UUID)).thenReturn(readExecutable);
		when(readExecutable.execute()).thenReturn(serviceRequest);
	}
	
	@SuppressWarnings("unchecked")
	private void stubReadNotFound() {
		IRead read = mock(IRead.class);
		IReadTyped<ServiceRequest> readTyped = mock(IReadTyped.class);
		IReadExecutable<ServiceRequest> readExecutable = mock(IReadExecutable.class);
		when(fhirClient.read()).thenReturn(read);
		when(read.resource(ServiceRequest.class)).thenReturn(readTyped);
		when(readTyped.withId(ORDER_UUID)).thenReturn(readExecutable);
		when(readExecutable.execute()).thenThrow(new ResourceNotFoundException("ServiceRequest/" + ORDER_UUID));
	}
	
	private IUpdateTyped stubUpdate() {
		return stubUpdate(null);
	}
	
	private IUpdateTyped stubUpdate(String versionId) {
		IUpdate update = mock(IUpdate.class);
		IUpdateTyped updateTyped = mock(IUpdateTyped.class);
		when(fhirClient.update()).thenReturn(update);
		when(update.resource(any(ServiceRequest.class))).thenReturn(updateTyped);
		if (versionId != null) {
			when(updateTyped.withAdditionalHeader(eq("If-Match"), eq("W/\"" + versionId + "\""))).thenReturn(updateTyped);
		}
		return updateTyped;
	}
	
	private IUpdateTyped stubUpdateWithVersions(String firstVersionId, String secondVersionId) {
		IUpdate update = mock(IUpdate.class);
		IUpdateTyped updateTyped = mock(IUpdateTyped.class);
		when(fhirClient.update()).thenReturn(update);
		when(update.resource(any(ServiceRequest.class))).thenReturn(updateTyped);
		when(updateTyped.withAdditionalHeader(eq("If-Match"), eq("W/\"" + firstVersionId + "\""))).thenReturn(updateTyped);
		when(updateTyped.withAdditionalHeader(eq("If-Match"), eq("W/\"" + secondVersionId + "\""))).thenReturn(updateTyped);
		return updateTyped;
	}
	
	private static void inject(Object target, String fieldName, Object value) throws Exception {
		Field field = target.getClass().getDeclaredField(fieldName);
		field.setAccessible(true);
		field.set(target, value);
	}
	
	static final class FakeLabOnFhirConfig extends LabOnFhirConfig {
		
		private boolean syncEnabled = true;
		
		void setSyncEnabled(boolean syncEnabled) {
			this.syncEnabled = syncEnabled;
		}
		
		@Override
		public Boolean syncLabPaymentStatusToFhir() {
			return syncEnabled;
		}
		
		@Override
		public String getPaymentStatusExtensionUrl() {
			return EXTENSION_URL;
		}
	}
	
	static final class FakeFhirConfig extends FhirConfig {
		
		private IGenericClient fhirClient;
		
		void setFhirClient(IGenericClient fhirClient) {
			this.fhirClient = fhirClient;
		}
		
		@Override
		public IGenericClient getFhirClient() {
			return fhirClient;
		}
	}
}
