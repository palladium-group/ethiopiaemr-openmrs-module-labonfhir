package org.openmrs.module.labonfhir.api.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.hl7.fhir.r4.model.CodeType;
import org.hl7.fhir.r4.model.Extension;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.junit.Test;
import org.openmrs.module.labonfhir.LabOnFhirConfig;

public class LabPaymentStatusExtensionUtilTest {
	
	private static final String EXTENSION_URL = LabOnFhirConfig.DEFAULT_PAYMENT_STATUS_EXTENSION_URL;
	
	@Test
	public void applyPendingPaymentStatus_addsExtensionWhenMissing() {
		ServiceRequest serviceRequest = new ServiceRequest();
		
		LabPaymentStatusExtensionUtil.applyPendingPaymentStatus(serviceRequest, EXTENSION_URL);
		
		assertEquals(1, serviceRequest.getExtension().size());
		Extension extension = serviceRequest.getExtensionByUrl(EXTENSION_URL);
		assertNotNull(extension);
		assertTrue(extension.getValue() instanceof CodeType);
		assertEquals(LabPaymentStatusExtensionUtil.PENDING_PAYMENT_STATUS, ((CodeType) extension.getValue()).getValue());
	}
	
	@Test
	public void applyPendingPaymentStatus_preservesPaidStatus() {
		ServiceRequest serviceRequest = new ServiceRequest();
		serviceRequest.addExtension().setUrl(EXTENSION_URL).setValue(new CodeType("PAID"));
		
		LabPaymentStatusExtensionUtil.applyPendingPaymentStatus(serviceRequest, EXTENSION_URL);
		
		assertEquals(1, serviceRequest.getExtension().size());
		Extension extension = serviceRequest.getExtensionByUrl(EXTENSION_URL);
		assertNotNull(extension);
		assertEquals("PAID", ((CodeType) extension.getValue()).getValue());
	}
	
	@Test
	public void applyPendingPaymentStatus_updatesPendingExtensionWithoutDuplicating() {
		ServiceRequest serviceRequest = new ServiceRequest();
		serviceRequest.addExtension().setUrl(EXTENSION_URL).setValue(new CodeType("POSTED"));
		
		LabPaymentStatusExtensionUtil.applyPendingPaymentStatus(serviceRequest, EXTENSION_URL);
		
		assertEquals(1, serviceRequest.getExtension().size());
		Extension extension = serviceRequest.getExtensionByUrl(EXTENSION_URL);
		assertNotNull(extension);
		assertEquals(LabPaymentStatusExtensionUtil.PENDING_PAYMENT_STATUS, ((CodeType) extension.getValue()).getValue());
	}
	
	@Test
	public void applyPaymentStatus_setsPaidValue() {
		ServiceRequest serviceRequest = new ServiceRequest();
		
		LabPaymentStatusExtensionUtil.applyPaymentStatus(serviceRequest, EXTENSION_URL, "PAID");
		
		Extension extension = serviceRequest.getExtensionByUrl(EXTENSION_URL);
		assertNotNull(extension);
		assertEquals("PAID", ((CodeType) extension.getValue()).getValue());
	}
	
	@Test
	public void applyPendingPaymentStatus_copiesRemotePaidOntoLocalServiceRequest() {
		ServiceRequest local = new ServiceRequest();
		ServiceRequest remote = new ServiceRequest();
		remote.addExtension().setUrl(EXTENSION_URL).setValue(new CodeType("PAID"));
		
		LabPaymentStatusExtensionUtil.applyPendingPaymentStatus(local, EXTENSION_URL, remote);
		
		assertEquals("PAID", ((CodeType) local.getExtensionByUrl(EXTENSION_URL).getValue()).getValue());
	}
	
	@Test
	public void applyPendingPaymentStatus_copiesRemoteExemptedOntoLocalServiceRequest() {
		ServiceRequest local = new ServiceRequest();
		ServiceRequest remote = new ServiceRequest();
		remote.addExtension().setUrl(EXTENSION_URL).setValue(new CodeType("EXEMPTED"));
		
		LabPaymentStatusExtensionUtil.applyPendingPaymentStatus(local, EXTENSION_URL, remote);
		
		assertEquals("EXEMPTED", ((CodeType) local.getExtensionByUrl(EXTENSION_URL).getValue()).getValue());
	}
	
	@Test
	public void applyPendingPaymentStatus_stampsPendingWhenRemoteMissing() {
		ServiceRequest local = new ServiceRequest();
		
		LabPaymentStatusExtensionUtil.applyPendingPaymentStatus(local, EXTENSION_URL, null);
		
		assertEquals(LabPaymentStatusExtensionUtil.PENDING_PAYMENT_STATUS,
		    ((CodeType) local.getExtensionByUrl(EXTENSION_URL).getValue()).getValue());
	}
	
	@Test
	public void applyPendingPaymentStatus_stampsPendingWhenRemoteStillPending() {
		ServiceRequest local = new ServiceRequest();
		ServiceRequest remote = new ServiceRequest();
		remote.addExtension().setUrl(EXTENSION_URL).setValue(new CodeType("PENDING"));
		
		LabPaymentStatusExtensionUtil.applyPendingPaymentStatus(local, EXTENSION_URL, remote);
		
		assertEquals(LabPaymentStatusExtensionUtil.PENDING_PAYMENT_STATUS,
		    ((CodeType) local.getExtensionByUrl(EXTENSION_URL).getValue()).getValue());
	}
}
