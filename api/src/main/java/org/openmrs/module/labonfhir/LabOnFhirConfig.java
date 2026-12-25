package org.openmrs.module.labonfhir;

import static org.apache.commons.lang3.exception.ExceptionUtils.getStackTrace;

import javax.net.ssl.SSLContext;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.NoSuchAlgorithmException;
import java.security.cert.Certificate;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.apache.commons.lang.StringUtils;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.apache.http.conn.ssl.SSLConnectionSocketFactory;
import org.apache.http.ssl.SSLContextBuilder;
import org.hl7.fhir.r4.model.Practitioner;
import org.openmrs.api.AdministrationService;
import org.openmrs.module.fhir2.api.FhirPractitionerService;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;
import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Component;
import org.openmrs.util.ConfigUtil;

@Component
@Configuration
public class LabOnFhirConfig implements ApplicationContextAware {
	
	public static final String GP_LIS_URL = "ethiopiaemr-labonfhir.lisUrl";
	
	public static final String GP_LIS_USER_UUID = "ethiopiaemr-labonfhir.lisUserUuid";
	
	public static final String GP_KEYSTORE_PATH = "ethiopiaemr-labonfhir.keystorePath";
	
	public static final String ENV_KEYSTORE_PASSWORD = "LABONFHIR_KEYSTORE_PASSWORD";
	
	public static final String RUNTIME_KEYSTORE_PASSWORD = "ethiopiaemr-labonfhir.keystorepassword";
	
	public static final String GP_TRUSTSTORE_PATH = "ethiopiaemr-labonfhir.truststorePath";
	
	public static final String ENV_TRUSTSTORE_PASSWORD = "LABONFHIR_TRUSTSTORE_PASSWORD";
	
	public static final String RUNTIME_TRUSTSTORE_PASSWORD = "ethiopiaemr-labonfhir.truststorepassword";
	
	public static final String GP_ACTIVATE_FHIR_PUSH = "ethiopiaemr-labonfhir.activateFhirPush";
	
	private static final String TEMP_DEFAULT_LIS_URL = "https://testapi.openelisci.org:8444/hapi-fhir-jpaserver/fhir";
	
	public static final String GP_AUTH_TYPE = "ethiopiaemr-labonfhir.authType";
	
	public static final String GP_USER_NAME = "ethiopiaemr-labonfhir.username";
	
	public static final String ENV_PASSWORD = "LABONFHIR_PASSWORD";
	
	public static final String RUNTIME_PASSWORD = "ethiopiaemr-labonfhir.password";
	
	public static final String GP_PATIENT_IDENTIFIER_UUID = "ethiopiaemr-labonfhir.openmrsPatientIdentifier.uuid";
	
	public static final String GP_LIS_IDENTIFIER_SYSTEM_URL = "ethiopiaemr-labonfhir.lisIdentifierSystem.url";
	
	public static final String GP_ORDER_TEST_UUIDS = "ethiopiaemr-labonfhir.orderTestUuids";
	
	public static final String GP_LAB_UPDATE_TRIGGER_OBJECT = "ethiopiaemr-labonfhir.labUpdateTriggerObject";
	
	public static final String GP_ADD_OBS_AS_TASK_INPUT = "ethiopiaemr-labonfhir.addObsAsTaskInput";
	
	public static final String GP_FILTER_ORDER_BY_TEST_UUIDS = "ethiopiaemr-labonfhir.filterOrderBytestUuids";
	
	public static final String GP_FILTER_DEMO_DATA = "ethiopiaemr-labonfhir.filterDemoData";
	
	public static final String GP_PAYMENT_STATUS_EXTENSION_URL = "ethiopiaemr-labonfhir.paymentStatusExtensionUrl";
	
	public static final String GP_ADD_PAYMENT_STATUS_EXTENSION = "ethiopiaemr-labonfhir.addPaymentStatusExtension";
	
	public static final String GP_SYNC_LAB_PAYMENT_STATUS_TO_FHIR = "ethiopiaemr-labonfhir.syncLabPaymentStatusToFhir";
	
	// Comma-separated UUIDs of O3 (form-engine) special-order forms (pathology, GeneXpert, microbiology,
	// ...). When an order's encounter was created by one of these forms, its context observations are
	// pushed to the LIS as FHIR Observations linked via ServiceRequest.supportingInfo.
	public static final String GP_SPECIAL_ORDER_FORM_UUIDS = "ethiopiaemr-labonfhir.specialOrderFormUuids";
	
	// Legacy single-form property. Still read as a fallback so upgrades keep working until the value is
	// moved into specialOrderFormUuids.
	public static final String GP_PATHOLOGY_FORM_UUID = "ethiopiaemr-labonfhir.pathologyFormUuid";
	
	public static final String DEFAULT_PAYMENT_STATUS_EXTENSION_URL = "https://palladiumethiopia.com/fhir/ext/payment-status";
	
	public static final String DEMO_PATIENT_ATTR = "demo_patient";
	
	public enum AuthType {
		SSL,
		BASIC
	}
	
	private static Log log = LogFactory.getLog(LabOnFhirConfig.class);
	
	private static ApplicationContext applicationContext;
	
	@Autowired
	@Qualifier("adminService")
	AdministrationService administrationService;
	
	@Autowired
	FhirPractitionerService practitionerService;
	
	public SSLConnectionSocketFactory sslConnectionSocketFactory() throws Exception {
		return new SSLConnectionSocketFactory(sslContext());
	}
	
	public SSLContext sslContext() throws Exception {
		SSLContextBuilder sslContextBuilder = SSLContextBuilder.create();
		try {
			if (administrationService.getGlobalProperty(GP_KEYSTORE_PATH) != null
			        && !administrationService.getGlobalProperty(GP_KEYSTORE_PATH).isEmpty()) {
				String keyPassword = getKeystorePassword();
				File truststoreFile = new File(administrationService.getGlobalProperty(GP_TRUSTSTORE_PATH));
				String truststorePassword = getTruststorePassword();
				
				KeyStore keystore = loadKeystore(administrationService.getGlobalProperty(GP_KEYSTORE_PATH));
				
				sslContextBuilder.loadKeyMaterial(keystore, keyPassword.toCharArray()).loadTrustMaterial(truststoreFile,
				    truststorePassword.toCharArray());
			}
		}
		catch (Exception e) {
			log.error("ERROR creating SSL Context: " + e.toString() + getStackTrace(e));
		}
		
		return sslContextBuilder.build();
	}
	
	public String getLisUrl() {
		//return GP_OPENELIS_URL
		String url = administrationService.getGlobalProperty(GP_LIS_URL);
		
		if (StringUtils.isBlank(url)) {
			url = TEMP_DEFAULT_LIS_URL;
		}
		
		return url;
	}
	
	public Boolean getActivateFhirPush() {
		String activatePush = administrationService.getGlobalProperty(GP_ACTIVATE_FHIR_PUSH, "true");
		return Boolean.valueOf(activatePush);
	}
	
	public String getLisUserUuid() {
		return administrationService.getGlobalProperty(GP_LIS_USER_UUID);
	}
	
	public String getLisUserName() {
		return ConfigUtil.getProperty(GP_USER_NAME);
	}
	
	public String getLisPassword() {
		return EnvOrRuntimeProperty.resolve(ENV_PASSWORD, RUNTIME_PASSWORD);
	}
	
	public String getKeystorePassword() {
		return EnvOrRuntimeProperty.resolve(ENV_KEYSTORE_PASSWORD, RUNTIME_KEYSTORE_PASSWORD);
	}
	
	public String getTruststorePassword() {
		return EnvOrRuntimeProperty.resolve(ENV_TRUSTSTORE_PASSWORD, RUNTIME_TRUSTSTORE_PASSWORD);
	}
	
	public String getPatientIdentifierUuid() {
		return administrationService.getGlobalProperty(GP_PATIENT_IDENTIFIER_UUID, "05a29f94-c0ed-11e2-94be-8c13b969e334");
	}
	
	public String getLisIdentifierSystemUrl() {
		return administrationService.getGlobalProperty(GP_LIS_IDENTIFIER_SYSTEM_URL,
		    "http://openelis-global.org/pat_nationalId");
	}
	
	public String getOrderTestUuids() {
		return administrationService.getGlobalProperty(GP_ORDER_TEST_UUIDS,
		    "160046AAAAAAAAAAAAAAAAAAAAAAAAAAAAAA,165254AAAAAAAAAAAAAAAAAAAAAAAAAAAAAA");
	}
	
	public String getLabUpdateTriggerObject() {
		return administrationService.getGlobalProperty(GP_LAB_UPDATE_TRIGGER_OBJECT, "Encounter");
	}
	
	/**
	 * Form UUIDs whose encounter observations should be pushed as special-order context (pathology,
	 * GeneXpert, microbiology, ...). Combines {@link #GP_SPECIAL_ORDER_FORM_UUIDS} with the legacy
	 * {@link #GP_PATHOLOGY_FORM_UUID} so existing deployments keep working after the rename.
	 */
	public List<String> getSpecialOrderFormUuids() {
		Set<String> uuids = new LinkedHashSet<>();
		addCommaSeparatedUuids(uuids, administrationService.getGlobalProperty(GP_SPECIAL_ORDER_FORM_UUIDS, ""));
		addCommaSeparatedUuids(uuids, administrationService.getGlobalProperty(GP_PATHOLOGY_FORM_UUID, ""));
		return new ArrayList<>(uuids);
	}
	
	private void addCommaSeparatedUuids(Set<String> target, String raw) {
		if (StringUtils.isBlank(raw)) {
			return;
		}
		for (String part : raw.split(",")) {
			String trimmed = part.trim();
			if (!trimmed.isEmpty()) {
				target.add(trimmed);
			}
		}
	}
	
	public Boolean filterOrderByTestUuuids() {
		String filterOrders = administrationService.getGlobalProperty(GP_FILTER_ORDER_BY_TEST_UUIDS, "false");
		return Boolean.valueOf(filterOrders);
	}
	
	public Boolean addObsAsTaskInput() {
		String addObsAsTaskInPut = administrationService.getGlobalProperty(GP_ADD_OBS_AS_TASK_INPUT, "false");
		return Boolean.valueOf(addObsAsTaskInPut);
	}
	
	public Boolean filterDemoData() {
		String filterDemoData = administrationService.getGlobalProperty(GP_FILTER_DEMO_DATA, "true");
		return Boolean.valueOf(filterDemoData);
	}
	
	public String getPaymentStatusExtensionUrl() {
		String configuredUrl = administrationService.getGlobalProperty(GP_PAYMENT_STATUS_EXTENSION_URL,
		    DEFAULT_PAYMENT_STATUS_EXTENSION_URL);
		if (StringUtils.isBlank(configuredUrl)) {
			return DEFAULT_PAYMENT_STATUS_EXTENSION_URL;
		}
		return configuredUrl.trim();
	}
	
	public Boolean addPaymentStatusExtension() {
		String addExtension = administrationService.getGlobalProperty(GP_ADD_PAYMENT_STATUS_EXTENSION, "true");
		return Boolean.valueOf(addExtension);
	}
	
	public Boolean syncLabPaymentStatusToFhir() {
		String syncEnabled = administrationService.getGlobalProperty(GP_SYNC_LAB_PAYMENT_STATUS_TO_FHIR, "true");
		return Boolean.valueOf(syncEnabled);
	}
	
	public AuthType getAuthType() {
		String authTypeGp = administrationService.getGlobalProperty(GP_AUTH_TYPE);
		switch (authTypeGp.toUpperCase()) {
			case "BASIC":
				return AuthType.BASIC;
			case "SSL":
				return AuthType.SSL;
			default:
				return AuthType.BASIC;
		}
	}
	
	public boolean isLisEnabled() {
		return StringUtils.isNotBlank(getLisUrl());
	}
	
	public Practitioner getLisPractitioner() {
		return practitionerService.get(getLisUserUuid());
	}
	
	private KeyStore loadKeystore(String filePath) {
		InputStream is = null;
		KeyStore keystore = null;
		
		try {
			File file = new File(administrationService.getGlobalProperty(GP_KEYSTORE_PATH));
			is = new FileInputStream(file);
			keystore = KeyStore.getInstance(KeyStore.getDefaultType());
			
			String password = getKeystorePassword();
			
			keystore.load(is, password.toCharArray());
			
			Enumeration<String> enumeration = keystore.aliases();
			while (enumeration.hasMoreElements()) {
				String alias = enumeration.nextElement();
				log.info("alias name: " + alias);
				Certificate certificate = keystore.getCertificate(alias);
				log.info(certificate.toString());
			}
			
		}
		catch (java.security.cert.CertificateException e) {
			e.printStackTrace();
		}
		catch (NoSuchAlgorithmException e) {
			e.printStackTrace();
		}
		catch (FileNotFoundException e) {
			e.printStackTrace();
		}
		catch (KeyStoreException e) {
			e.printStackTrace();
		}
		catch (IOException e) {
			e.printStackTrace();
		}
		finally {
			if (null != is)
				try {
					is.close();
				}
				catch (IOException e) {
					// TODO Auto-generated catch block
					e.printStackTrace();
				}
		}
		
		return keystore;
	}
	
	@Override
	public void setApplicationContext(ApplicationContext applicationContext) throws BeansException {
		this.applicationContext = applicationContext;
	}
}
