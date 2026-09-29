package org.openmrs.module.labonfhir.api.event;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import javax.jms.Message;

import org.hl7.fhir.r4.model.Observation;
import org.hl7.fhir.r4.model.Resource;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.junit.Before;
import org.junit.Test;
import org.openmrs.Encounter;
import org.openmrs.Form;
import org.openmrs.Obs;
import org.openmrs.module.fhir2.FhirConstants;
import org.openmrs.module.fhir2.api.translators.ObservationTranslator;

/**
 * Unit tests for special-order context observation collection and the createLabBundle pattern that
 * inserts them into the shared resource-dedupe map and links them via
 * ServiceRequest.supportingInfo.
 */
public class LabCreationListenerTest {
	
	private static final String FORM_UUID = "a1b2c3d4-1111-4a2b-8c3d-0e1f2a3b4c5d";
	
	private static final String OTHER_SPECIAL_FORM_UUID = "b2c3d4e5-2222-4b3c-9d4e-1f2a3b4c5d6e";
	
	private LabCreationListener listener;
	
	private ObservationTranslator observationTranslator;
	
	@Before
	public void setUp() throws Exception {
		observationTranslator = mock(ObservationTranslator.class);
		listener = new LabCreationListener() {
			
			@Override
			public void processMessage(Message message) {
				// no-op for tests
			}
		};
		setField(listener, "observationTranslator", observationTranslator);
	}
	
	@Test
	public void resolvesContextObservationsForConfiguredSpecialOrderForm() {
		Encounter encounter = specialOrderEncounterWith(FORM_UUID, contextObs("obs-specimen-site"),
		    contextObs("obs-clinical-history"));
		
		List<Observation> observations = listener.getSpecialOrderContextObservations(encounter,
		    Arrays.asList(FORM_UUID, OTHER_SPECIAL_FORM_UUID));
		
		assertEquals("both context observations should be resolved", 2, observations.size());
		assertTrue(observations.stream().anyMatch(o -> "obs-specimen-site".equals(o.getIdElement().getIdPart())));
		assertTrue(observations.stream().anyMatch(o -> "obs-clinical-history".equals(o.getIdElement().getIdPart())));
	}
	
	@Test
	public void noOpWhenEncounterFormIsNotAConfiguredSpecialOrderForm() {
		Encounter encounter = specialOrderEncounterWith(FORM_UUID, contextObs("obs-1"));
		
		List<Observation> observations = listener.getSpecialOrderContextObservations(encounter,
		    Collections.singletonList(OTHER_SPECIAL_FORM_UUID));
		
		assertTrue("no observations for a non-special-order form", observations.isEmpty());
	}
	
	@Test
	public void specialOrderObservationsAreDedupedInResourceMap() {
		Encounter encounter = specialOrderEncounterWith(FORM_UUID, contextObs("obs-specimen-site"),
		    contextObs("obs-clinical-history"));
		List<Observation> observations = listener.getSpecialOrderContextObservations(encounter,
		    Collections.singletonList(FORM_UUID));
		
		Map<String, Resource> uniqueResources = new LinkedHashMap<>();
		// Simulate an Observation already present in the bundle under the same id.
		Observation preexisting = new Observation();
		preexisting.setId("obs-specimen-site");
		uniqueResources.put(FhirConstants.OBSERVATION + "/obs-specimen-site", preexisting);
		
		for (Observation observation : observations) {
			uniqueResources.put(FhirConstants.OBSERVATION + "/" + observation.getIdElement().getIdPart(), observation);
		}
		
		long observationEntries = uniqueResources.values().stream().filter(r -> r instanceof Observation).count();
		assertEquals("duplicate Observation UUID must collapse to a single map entry", 2, observationEntries);
		assertEquals("later insert wins for the shared key", observations.get(0),
		    uniqueResources.get(FhirConstants.OBSERVATION + "/obs-specimen-site"));
	}
	
	@Test
	public void linksContextObservationsViaSupportingInfo() {
		List<Observation> observations = Arrays.asList(observation("obs-specimen-site"),
		    observation("obs-clinical-history"));
		ServiceRequest serviceRequest = new ServiceRequest();
		serviceRequest.setId("sr-1");
		
		listener.addSupportingInfoReferences(serviceRequest, observations);
		
		assertEquals("both observations should be linked via supportingInfo", 2, serviceRequest.getSupportingInfo().size());
		assertTrue(serviceRequest.getSupportingInfo().stream()
		        .anyMatch(ref -> "Observation/obs-specimen-site".equals(ref.getReference())));
		assertTrue(serviceRequest.getSupportingInfo().stream()
		        .anyMatch(ref -> "Observation/obs-clinical-history".equals(ref.getReference())));
	}
	
	private Encounter specialOrderEncounterWith(String formUuid, Obs... observations) {
		Form form = new Form();
		form.setUuid(formUuid);
		Encounter encounter = mock(Encounter.class);
		when(encounter.getForm()).thenReturn(form);
		when(encounter.getObs()).thenReturn(new LinkedHashSet<>(Arrays.asList(observations)));
		return encounter;
	}
	
	private Obs contextObs(String obsUuid) {
		Obs obs = mock(Obs.class);
		lenient().when(obs.getVoided()).thenReturn(false);
		lenient().when(observationTranslator.toFhirResource(obs)).thenReturn(observation(obsUuid));
		return obs;
	}
	
	private Observation observation(String obsUuid) {
		Observation observation = new Observation();
		observation.setId(obsUuid);
		return observation;
	}
	
	private static void setField(Object target, String fieldName, Object value) throws Exception {
		Class<?> type = target.getClass();
		while (type != null) {
			try {
				Field field = type.getDeclaredField(fieldName);
				field.setAccessible(true);
				field.set(target, value);
				return;
			}
			catch (NoSuchFieldException e) {
				type = type.getSuperclass();
			}
		}
		throw new NoSuchFieldException(fieldName);
	}
}
