package org.openmrs.module.labonfhir;

import org.openmrs.api.context.Context;

/**
 * Reads a secret from an environment variable, then from an OpenMRS runtime property. Blank values
 * are treated as unset. The environment variable wins when both are set.
 */
final class EnvOrRuntimeProperty {
	
	private EnvOrRuntimeProperty() {
	}
	
	static String resolve(String envName, String runtimePropertyName) {
		return firstConfigured(System.getenv(envName), runtimeProperty(runtimePropertyName));
	}
	
	static String firstConfigured(String environmentValue, String runtimeValue) {
		String fromEnvironment = trimToNull(environmentValue);
		if (fromEnvironment != null) {
			return fromEnvironment;
		}
		return trimToNull(runtimeValue);
	}
	
	private static String runtimeProperty(String runtimePropertyName) {
		try {
			return Context.getRuntimeProperties().getProperty(runtimePropertyName);
		}
		catch (RuntimeException e) {
			return null;
		}
	}
	
	private static String trimToNull(String value) {
		if (value == null || value.trim().isEmpty()) {
			return null;
		}
		return value.trim();
	}
}
