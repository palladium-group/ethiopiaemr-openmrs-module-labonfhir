package org.openmrs.module.labonfhir.api.event;

import javax.jms.Message;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.server.exceptions.ResourceNotFoundException;
import ca.uhn.fhir.model.api.Include;
import ca.uhn.fhir.rest.api.server.IBundleProvider;
import ca.uhn.fhir.rest.param.TokenAndListParam;
import ca.uhn.fhir.rest.param.TokenParam;

import org.hl7.fhir.instance.model.api.IBaseResource;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Condition;
import org.hl7.fhir.r4.model.ContactPoint;
import org.hl7.fhir.r4.model.HumanName;
import org.hl7.fhir.r4.model.Observation;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Practitioner;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.Resource;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.hl7.fhir.r4.model.Task;
import org.openmrs.Diagnosis;
import org.openmrs.Encounter;
import org.openmrs.Obs;
import org.openmrs.PersonAttribute;
import org.openmrs.Provider;
import org.openmrs.ProviderAttribute;
import org.openmrs.api.DiagnosisService;
import org.openmrs.api.context.Context;
import org.openmrs.api.context.Daemon;
import org.openmrs.event.EventListener;
import org.openmrs.module.DaemonToken;
import org.openmrs.module.fhir2.FhirConstants;
import org.openmrs.module.fhir2.api.FhirLocationService;
import org.openmrs.module.fhir2.api.FhirPractitionerService;
import org.openmrs.module.fhir2.api.FhirTaskService;
import org.openmrs.module.fhir2.api.translators.DiagnosisTranslator;
import org.openmrs.module.fhir2.api.translators.ObservationTranslator;
import org.openmrs.module.fhir2.api.util.FhirUtils;
import org.openmrs.module.labonfhir.FhirConfig;
import org.openmrs.module.labonfhir.LabOnFhirConfig;
import org.openmrs.module.labonfhir.api.model.FailedTask;
import org.openmrs.module.labonfhir.api.service.LabOnFhirService;
import org.openmrs.module.labonfhir.api.util.LabPaymentStatusExtensionUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.openmrs.module.fhir2.api.search.param.TaskSearchParams;

public abstract class LabCreationListener implements EventListener {
	
	private static final Logger log = LoggerFactory.getLogger(LabCreationListener.class);
	
	// Static lock to prevent parallel threads from creating race conditions at the LIS
	private static final Object syncLock = new Object();
	
	// OpenMRS person-attribute type names holding the patient's emergency contact
	// (next of kin). Matched by name, mirroring how the LIS matches "Telephone contact".
	private static final String NEXT_OF_KIN_NAME_ATTRIBUTE = "Next of kin name";
	
	private static final String NEXT_OF_KIN_PHONE_ATTRIBUTE = "Next of kin contact";
	
	// The User Management "Phone number" writes the requester phone to the provider attribute
	// "Provider Telephone" on every create AND edit; it only writes the person attribute
	// "Telephone contact" when a brand-new person is created. So read the provider attribute
	// first (canonical) and fall back to the person attribute.
	private static final String PROVIDER_PHONE_ATTRIBUTE = "Provider Telephone";
	
	private static final String PROVIDER_PHONE_PERSON_FALLBACK = "Telephone contact";
	
	private DaemonToken daemonToken;
	
	@Autowired
	@Qualifier("labOrderFhirConfig")
	private FhirConfig fhirConfig;
	
	@Autowired
	private LabOnFhirConfig config;
	
	@Autowired
	@Qualifier("fhirR4")
	private FhirContext ctx;
	
	@Autowired
	FhirLocationService fhirLocationService;
	
	@Autowired
	private FhirTaskService fhirTaskService;
	
	@Autowired
	private LabOnFhirService labOnFhirService;
	
	@Autowired
	private FhirPractitionerService practitionerService;
	
	@Autowired
	private DiagnosisTranslator diagnosisTranslator;
	
	@Autowired
	private ObservationTranslator observationTranslator;
	
	public DaemonToken getDaemonToken() {
		return daemonToken;
	}
	
	public void setDaemonToken(DaemonToken daemonToken) {
		this.daemonToken = daemonToken;
	}
	
	@Override
	public void onMessage(Message message) {
		log.trace("Received message {}", message);
		
		Daemon.runInDaemonThread(() -> {
			try {
				processMessage(message);
			}
			catch (Exception e) {
				log.error("Failed to process message in daemon thread", e);
			}
		}, daemonToken);
	}
	
	public abstract void processMessage(Message message);
	
	public Bundle createLabBundle(Task task) {
		TokenAndListParam uuid = new TokenAndListParam().addAnd(new TokenParam(task.getIdElement().getIdPart()));
		HashSet<Include> includes = new HashSet<>();
		includes.add(new Include("Task:patient"));
		includes.add(new Include("Task:owner"));
		includes.add(new Include("Task:encounter"));
		includes.add(new Include("Task:based-on"));
		
		IBundleProvider labBundle = fhirTaskService
		        .searchForTasks(new TaskSearchParams(null, null, null, null, null, uuid, null, null, includes));
		
		Bundle transactionBundle = new Bundle();
		transactionBundle.setType(Bundle.BundleType.TRANSACTION);
		List<IBaseResource> labResources = labBundle.getAllResources();
		if (!task.getLocation().isEmpty()) {
			labResources.add(fhirLocationService.get(FhirUtils.referenceToId(task.getLocation().getReference()).get()));
		}
		boolean practitionerIncluded = false;
		for (IBaseResource r : labResources) {
			if (((Resource) r).fhirType().equals(FhirConstants.PRACTITIONER)) {
				practitionerIncluded = true;
			}
		}
		if (!practitionerIncluded) {
			labResources.add(
			    practitionerService.get(FhirUtils.referenceToId(task.getOwner().getReference()).get()).setActive(true));
		}
		
		// Deduplication. Ensures a single bundle doesn't contain the same resource twice.
		Map<String, Resource> uniqueResources = new LinkedHashMap<>();
		for (IBaseResource r : labResources) {
			Resource resource = (Resource) r;
			uniqueResources.put(resource.fhirType() + "/" + resource.getIdElement().getIdPart(), resource);
		}
		
		boolean addPaymentStatusExtension = config.addPaymentStatusExtension();
		String paymentStatusExtensionUrl = config.getPaymentStatusExtensionUrl();
		
		// Carry the visit's diagnoses in the same transaction bundle and link them to
		// the order via ServiceRequest.reasonReference (the FHIR-standard order-to-
		// diagnosis link), so the LIS can show which diagnoses the labs were ordered for.
		List<Condition> referringDiagnoses = getReferringDiagnoses(task);
		for (Condition diagnosis : referringDiagnoses) {
			uniqueResources.put(diagnosis.fhirType() + "/" + diagnosis.getIdElement().getIdPart(), diagnosis);
		}
		
		// For special orders (pathology, GeneXpert, microbiology, ...), carry the order-form context
		// Observations so the LIS can attach them to the case. Inserted into uniqueResources (same
		// dedupe map as every other entry) so a duplicate Observation UUID cannot produce two
		// PUT Observation/{id} transaction entries.
		List<Observation> specialOrderContextObservations = getSpecialOrderContextObservations(task);
		for (Observation observation : specialOrderContextObservations) {
			uniqueResources.put(FhirConstants.OBSERVATION + "/" + observation.getIdElement().getIdPart(), observation);
		}
		
		for (Resource resource : uniqueResources.values()) {
			if (resource instanceof ServiceRequest) {
				ServiceRequest serviceRequest = (ServiceRequest) resource;
				addDiagnosisReasonReferences(serviceRequest, referringDiagnoses);
				addSupportingInfoReferences(serviceRequest, specialOrderContextObservations);
				if (addPaymentStatusExtension) {
					String serviceRequestId = serviceRequest.getIdElement().getIdPart();
					ServiceRequest remoteServiceRequest = readRemoteServiceRequest(serviceRequestId);
					LabPaymentStatusExtensionUtil.applyPendingPaymentStatus(serviceRequest, paymentStatusExtensionUrl,
					    remoteServiceRequest);
				}
			}
			if (resource instanceof Patient) {
				addEmergencyContact((Patient) resource);
			}
			if (resource instanceof Practitioner) {
				addProviderPhone((Practitioner) resource);
			}
			Bundle.BundleEntryComponent component = transactionBundle.addEntry();
			component.setResource(resource);
			component.getRequest().setMethod(Bundle.HTTPVerb.PUT)
			        .setUrl(resource.fhirType() + "/" + resource.getIdElement().getIdPart());
		}
		
		return transactionBundle;
	}
	
	/**
	 * For special orders (pathology, GeneXpert, microbiology, ...), resolve the order-form context
	 * Observations that the O3 form-engine recorded on the order's encounter. Callers insert them into
	 * the transaction's resource-dedupe map and link them to the order via
	 * {@link ServiceRequest#addSupportingInfo(Reference)}. Gated by the configured special-order form
	 * UUIDs ({@link LabOnFhirConfig#GP_SPECIAL_ORDER_FORM_UUIDS}) so ordinary lab orders are
	 * unaffected. Returns an empty list when unconfigured, when the order's encounter form is not
	 * listed, or on any failure (never blocks the order push).
	 */
	List<Observation> getSpecialOrderContextObservations(Task task) {
		List<String> specialOrderFormUuids = config.getSpecialOrderFormUuids();
		if (specialOrderFormUuids.isEmpty()) {
			return new ArrayList<>();
		}
		try {
			if (task.getEncounter() == null || task.getEncounter().getReference() == null) {
				return new ArrayList<>();
			}
			String encounterUuid = FhirUtils.referenceToId(task.getEncounter().getReference()).orElse(null);
			if (encounterUuid == null) {
				return new ArrayList<>();
			}
			Encounter encounter = Context.getEncounterService().getEncounterByUuid(encounterUuid);
			return getSpecialOrderContextObservations(encounter, specialOrderFormUuids);
		}
		catch (Exception e) {
			log.warn("Could not resolve special-order context observations for task {}", task.getIdElement().getIdPart(), e);
			return new ArrayList<>();
		}
	}
	
	/**
	 * Context-free core of {@link #getSpecialOrderContextObservations(Task)}: given the
	 * already-resolved order encounter, translate its (non-voided) context Observations.
	 * Package-private for unit testing. Returns an empty list unless the encounter was created by one
	 * of the configured special- order forms.
	 */
	List<Observation> getSpecialOrderContextObservations(Encounter encounter, Collection<String> specialOrderFormUuids) {
		List<Observation> contextObservations = new ArrayList<>();
		if (encounter == null || encounter.getForm() == null || specialOrderFormUuids == null
		        || specialOrderFormUuids.isEmpty() || !specialOrderFormUuids.contains(encounter.getForm().getUuid())) {
			return contextObservations;
		}
		
		for (Obs obs : encounter.getObs()) {
			if (obs.getVoided() != null && obs.getVoided()) {
				continue;
			}
			Observation observation = observationTranslator.toFhirResource(obs);
			if (observation != null && observation.getIdElement().getIdPart() != null) {
				contextObservations.add(observation);
			}
		}
		return contextObservations;
	}
	
	void addSupportingInfoReferences(ServiceRequest serviceRequest, List<Observation> observations) {
		for (Observation observation : observations) {
			String reference = FhirConstants.OBSERVATION + "/" + observation.getIdElement().getIdPart();
			boolean alreadyLinked = serviceRequest.getSupportingInfo().stream()
			        .anyMatch(ref -> reference.equals(ref.getReference()));
			if (!alreadyLinked) {
				serviceRequest.addSupportingInfo(new Reference(reference).setType(FhirConstants.OBSERVATION));
			}
		}
	}
	
	/**
	 * Resolves the diagnoses recorded during the order's visit as FHIR encounter-diagnosis
	 * {@link Condition}s. OpenMRS commonly records the diagnosis and places the lab order in different
	 * encounters of the same visit, so diagnoses are gathered at the visit level (falling back to the
	 * order's own encounter when it has no visit). Any failure is treated as "no diagnoses" rather than
	 * blocking the order push.
	 */
	List<Condition> getReferringDiagnoses(Task task) {
		List<Condition> diagnoses = new ArrayList<>();
		try {
			if (task.getEncounter() == null || task.getEncounter().getReference() == null) {
				return diagnoses;
			}
			String encounterUuid = FhirUtils.referenceToId(task.getEncounter().getReference()).orElse(null);
			if (encounterUuid == null) {
				return diagnoses;
			}
			Encounter orderEncounter = Context.getEncounterService().getEncounterByUuid(encounterUuid);
			if (orderEncounter == null) {
				return diagnoses;
			}
			DiagnosisService diagnosisService = Context.getService(DiagnosisService.class);
			List<Diagnosis> visitDiagnoses = orderEncounter.getVisit() != null
			        ? diagnosisService.getDiagnosesByVisit(orderEncounter.getVisit(), false, false)
			        : diagnosisService.getDiagnosesByEncounter(orderEncounter, false, false);
			Map<String, Condition> uniqueDiagnoses = new LinkedHashMap<>();
			for (Diagnosis diagnosis : visitDiagnoses) {
				Condition condition = diagnosisTranslator.toFhirResource(diagnosis);
				if (condition != null && condition.getIdElement().getIdPart() != null) {
					uniqueDiagnoses.put(condition.getIdElement().getIdPart(), condition);
				}
			}
			diagnoses.addAll(uniqueDiagnoses.values());
		}
		catch (Exception e) {
			log.warn("Could not resolve referring diagnoses for task {}", task.getIdElement().getIdPart(), e);
		}
		return diagnoses;
	}
	
	private void addDiagnosisReasonReferences(ServiceRequest serviceRequest, List<Condition> diagnoses) {
		for (Condition diagnosis : diagnoses) {
			String reference = FhirConstants.CONDITION + "/" + diagnosis.getIdElement().getIdPart();
			boolean alreadyLinked = serviceRequest.getReasonReference().stream()
			        .anyMatch(ref -> reference.equals(ref.getReference()));
			if (!alreadyLinked) {
				serviceRequest.addReasonReference(new Reference(reference).setType(FhirConstants.CONDITION));
			}
		}
	}
	
	/**
	 * Adds the patient's emergency contact (next of kin) to the pushed Patient as a standard FHIR
	 * Patient.contact (name + phone), read from the OpenMRS person attributes. Patient.contact is the
	 * FHIR-standard place for an emergency contact and is what the LIS reads. No-op when neither name
	 * nor phone is recorded, or on any failure.
	 */
	void addEmergencyContact(Patient fhirPatient) {
		try {
			org.openmrs.Patient omrsPatient = Context.getPatientService()
			        .getPatientByUuid(fhirPatient.getIdElement().getIdPart());
			if (omrsPatient == null) {
				return;
			}
			String contactName = attributeValue(omrsPatient, NEXT_OF_KIN_NAME_ATTRIBUTE);
			String contactPhone = attributeValue(omrsPatient, NEXT_OF_KIN_PHONE_ATTRIBUTE);
			if (contactName == null && contactPhone == null) {
				return;
			}
			Patient.ContactComponent contact = new Patient.ContactComponent();
			if (contactName != null) {
				contact.setName(new HumanName().setText(contactName).setFamily(contactName));
			}
			if (contactPhone != null) {
				contact.addTelecom(
				    new ContactPoint().setSystem(ContactPoint.ContactPointSystem.PHONE).setValue(contactPhone));
			}
			fhirPatient.addContact(contact);
		}
		catch (Exception e) {
			log.warn("Could not add emergency contact for patient {}", fhirPatient.getIdElement().getIdPart(), e);
		}
	}
	
	private String attributeValue(org.openmrs.Patient omrsPatient, String attributeTypeName) {
		PersonAttribute attribute = omrsPatient.getAttribute(attributeTypeName);
		if (attribute == null || attribute.getValue() == null || attribute.getValue().trim().isEmpty()) {
			return null;
		}
		return attribute.getValue().trim();
	}
	
	/**
	 * Adds the ordering provider's (requester's) phone to the pushed Practitioner as
	 * Practitioner.telecom (PHONE, use=WORK). Reads the "Provider Telephone" provider attribute (what
	 * User Management writes on every create/edit), falling back to the person "Telephone contact"
	 * attribute (only set when a new person is created). The LIS captures telecom into the provider
	 * record and shows it as the requester phone. No-op when no phone is set or on failure.
	 */
	void addProviderPhone(Practitioner fhirPractitioner) {
		try {
			Provider provider = Context.getProviderService().getProviderByUuid(fhirPractitioner.getIdElement().getIdPart());
			if (provider == null) {
				return;
			}
			String phone = null;
			for (ProviderAttribute attribute : provider.getActiveAttributes()) {
				if (attribute.getAttributeType() != null
				        && PROVIDER_PHONE_ATTRIBUTE.equalsIgnoreCase(attribute.getAttributeType().getName())
				        && attribute.getValueReference() != null && !attribute.getValueReference().trim().isEmpty()) {
					phone = attribute.getValueReference().trim();
					break;
				}
			}
			if (phone == null && provider.getPerson() != null) {
				PersonAttribute personPhone = provider.getPerson().getAttribute(PROVIDER_PHONE_PERSON_FALLBACK);
				if (personPhone != null && personPhone.getValue() != null && !personPhone.getValue().trim().isEmpty()) {
					phone = personPhone.getValue().trim();
				}
			}
			if (phone == null) {
				return;
			}
			boolean alreadyHasPhone = fhirPractitioner.getTelecom().stream()
			        .anyMatch(t -> ContactPoint.ContactPointSystem.PHONE.equals(t.getSystem()));
			if (alreadyHasPhone) {
				return;
			}
			fhirPractitioner.addTelecom(new ContactPoint().setSystem(ContactPoint.ContactPointSystem.PHONE)
			        .setUse(ContactPoint.ContactPointUse.WORK).setValue(phone));
		}
		catch (Exception e) {
			log.warn("Could not add requester phone for practitioner {}", fhirPractitioner.getIdElement().getIdPart(), e);
		}
	}
	
	ServiceRequest readRemoteServiceRequest(String serviceRequestId) {
		if (serviceRequestId == null) {
			return null;
		}
		try {
			IGenericClient client = fhirConfig.getFhirClient();
			return client.read().resource(ServiceRequest.class).withId(serviceRequestId).execute();
		}
		catch (ResourceNotFoundException e) {
			return null;
		}
		catch (Exception e) {
			log.warn("Could not read remote ServiceRequest/{} before bundle push; defaulting payment status to PENDING",
			    serviceRequestId, e);
			return null;
		}
	}
	
	protected void sendTask(Task task) {
		if (task != null && config.getActivateFhirPush()) {
			//  Force sequential processing
			synchronized (syncLock) {
				Bundle labBundle = createLabBundle(task);
				try {
					fhirConfig.getFhirClient().transaction().withBundle(labBundle).execute();
					log.info("Successfully sent Lab Task {} to OpenELIS", task.getIdElement().getIdPart());
				}
				catch (Exception e) {
					String fullError = buildFullErrorMessage(e);
					saveFailedTask(task.getIdElement().getIdPart(), truncateForDb(fullError, 255));
					log.error("Failed to send Task with UUID " + task.getIdElement().getIdPart() + ". Error: " + fullError);
				}
			}
		}
	}
	
	private void saveFailedTask(String taskUuid, String error) {
		FailedTask failedTask = new FailedTask();
		failedTask.setError(error);
		failedTask.setIsSent(false);
		failedTask.setTaskUuid(taskUuid);
		labOnFhirService.saveOrUpdateFailedTask(failedTask);
	}
	
	private String buildFullErrorMessage(Throwable t) {
		StringBuilder sb = new StringBuilder();
		while (t != null) {
			if (sb.length() > 0) {
				sb.append(" | Caused by: ");
			}
			String msg = t.getMessage();
			sb.append(msg != null ? msg : t.getClass().getSimpleName());
			t = t.getCause();
		}
		return sb.toString();
	}
	
	private String truncateForDb(String s, int maxLength) {
		if (s == null) {
			return null;
		}
		return s.length() <= maxLength ? s : s.substring(0, maxLength);
	}
}
