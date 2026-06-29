/*
 * This Source Code Form is subject to the terms of the Mozilla Public License,
 * v. 2.0. If a copy of the MPL was not distributed with this file, You can
 * obtain one at http://mozilla.org/MPL/2.0/. OpenMRS is also distributed under
 * the terms of the Healthcare Disclaimer located at http://openmrs.org/license.
 *
 * Copyright (C) OpenMRS Inc. OpenMRS is a registered trademark and the OpenMRS
 * graphic logo is a trademark of OpenMRS Inc.
 */
package org.openmrs.module.labonfhir.api.payment;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Reflective access to KenyaEMR Cashier bill objects so labonfhir does not compile against
 * {@code kenyaemr.cashier-api}.
 */
public final class CashierBillReflection {
	
	private static final String TEST_ORDER_CLASS_NAME = "org.openmrs.TestOrder";
	
	private static final String TEST_ORDER_TYPE_NAME = "Test Order";
	
	private static final Method METHOD_NOT_FOUND;
	
	private static final ConcurrentHashMap<String, Method> METHOD_CACHE = new ConcurrentHashMap<>();
	
	static {
		try {
			METHOD_NOT_FOUND = CashierBillReflection.class.getDeclaredMethod("methodCacheSentinel");
			METHOD_NOT_FOUND.setAccessible(true);
		}
		catch (NoSuchMethodException e) {
			throw new ExceptionInInitializerError(e);
		}
	}
	
	private CashierBillReflection() {
	}
	
	public static boolean isBillSave(Method method, Object[] args) {
		return method != null && "save".equals(method.getName()) && isBillArgument(args);
	}
	
	public static boolean isBillArgument(Object[] args) {
		if (args == null || args.length == 0 || args[0] == null) {
			return false;
		}
		return hasMethod(args[0], "getLineItems");
	}
	
	public static Integer getBillId(Object bill) {
		Object id = invokeGetter(bill, "getId");
		if (id instanceof Integer) {
			return (Integer) id;
		}
		return null;
	}
	
	public static Map<String, String> captureLinePaymentStatuses(Object bill) {
		Map<String, String> statuses = new HashMap<>();
		for (Object lineItem : getLineItems(bill)) {
			String lineUuid = getLineUuid(lineItem);
			if (lineUuid != null) {
				statuses.put(lineUuid, getPaymentStatusCode(lineItem));
			}
		}
		return statuses;
	}
	
	@SuppressWarnings("unchecked")
	public static List<Object> getLineItems(Object bill) {
		if (bill == null) {
			return Collections.emptyList();
		}
		Object items = invokeGetter(bill, "getLineItems");
		if (items instanceof List) {
			return (List<Object>) items;
		}
		return Collections.emptyList();
	}
	
	public static String getLineUuid(Object lineItem) {
		Object uuid = invokeGetter(lineItem, "getUuid");
		return uuid == null ? null : uuid.toString();
	}
	
	public static String getPaymentStatusCode(Object lineItem) {
		Object status = invokeGetter(lineItem, "getPaymentStatus");
		if (status == null) {
			status = invokeGetter(lineItem, "getStatus");
		}
		return extractStatusCode(status);
	}
	
	static String extractStatusCode(Object status) {
		if (status == null) {
			return null;
		}
		if (status instanceof Enum) {
			return normalizeStatusString(((Enum<?>) status).name());
		}
		Object code = invokeGetter(status, "getCode");
		if (code != null) {
			return normalizeStatusString(code.toString());
		}
		Object name = invokeGetter(status, "getName");
		if (name != null) {
			return normalizeStatusString(name.toString());
		}
		return normalizeStatusString(status.toString());
	}
	
	private static String normalizeStatusString(String value) {
		if (value == null) {
			return null;
		}
		String code = value.trim();
		return code.isEmpty() ? null : code.toUpperCase();
	}
	
	public static boolean isPaidOrExempted(String paymentStatusCode) {
		if (paymentStatusCode == null) {
			return false;
		}
		String normalized = paymentStatusCode.trim().toUpperCase();
		return LabPaymentStatusConstants.PAYMENT_STATUS_PAID.equals(normalized)
		        || LabPaymentStatusConstants.PAYMENT_STATUS_EXEMPTED.equals(normalized);
	}
	
	public static boolean isLabTestOrder(Object order) {
		if (order == null) {
			return false;
		}
		if (TEST_ORDER_CLASS_NAME.equals(order.getClass().getName())) {
			return true;
		}
		Object orderType = invokeGetter(order, "getOrderType");
		if (orderType == null) {
			return false;
		}
		Object name = invokeGetter(orderType, "getName");
		return name != null && TEST_ORDER_TYPE_NAME.equalsIgnoreCase(name.toString());
	}
	
	public static String getOrderUuid(Object lineItem) {
		Object order = getOrder(lineItem);
		if (order == null) {
			return null;
		}
		Object uuid = invokeGetter(order, "getUuid");
		return uuid == null ? null : uuid.toString();
	}
	
	public static Object getOrder(Object lineItem) {
		return invokeGetter(lineItem, "getOrder");
	}
	
	public static boolean looksLikeBill(Object value) {
		return value != null && hasMethod(value, "getLineItems");
	}
	
	private static boolean hasMethod(Object target, String methodName) {
		return findMethod(target.getClass(), methodName) != null;
	}
	
	private static Object invokeGetter(Object target, String methodName) {
		if (target == null) {
			return null;
		}
		Method method = findMethod(target.getClass(), methodName);
		if (method == null) {
			return null;
		}
		try {
			return method.invoke(target);
		}
		catch (ReflectiveOperationException e) {
			return null;
		}
	}
	
	private static Method findMethod(Class<?> type, String methodName) {
		Method cached = METHOD_CACHE.computeIfAbsent(methodCacheKey(type, methodName), key -> {
			Method resolved = resolveMethod(type, methodName);
			return resolved != null ? resolved : METHOD_NOT_FOUND;
		});
		return cached == METHOD_NOT_FOUND ? null : cached;
	}
	
	private static Method resolveMethod(Class<?> type, String methodName) {
		Class<?> current = type;
		while (current != null) {
			try {
				Method method = current.getDeclaredMethod(methodName);
				method.setAccessible(true);
				return method;
			}
			catch (NoSuchMethodException e) {
				current = current.getSuperclass();
			}
		}
		return null;
	}
	
	private static String methodCacheKey(Class<?> type, String methodName) {
		return type.getName() + '#' + methodName;
	}
	
	private static void methodCacheSentinel() {
	}
}
