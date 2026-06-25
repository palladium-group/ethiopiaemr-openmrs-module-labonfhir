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

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

/**
 * Thread-local stack of bill line-item payment statuses taken immediately before Cashier
 * {@code IBillService.save}.
 */
public final class BillPaymentSnapshot {
	
	private static final ThreadLocal<Deque<Map<String, String>>> SNAPSHOT_STACK = ThreadLocal.withInitial(ArrayDeque::new);
	
	private BillPaymentSnapshot() {
	}
	
	public static void capture(Map<String, String> statuses) {
		Map<String, String> snapshot = statuses == null || statuses.isEmpty() ? Collections.emptyMap()
		        : new HashMap<>(statuses);
		SNAPSHOT_STACK.get().push(snapshot);
	}
	
	public static Map<String, String> getAndClear() {
		Deque<Map<String, String>> stack = SNAPSHOT_STACK.get();
		if (stack.isEmpty()) {
			return null;
		}
		return stack.pop();
	}
	
	public static void clear() {
		SNAPSHOT_STACK.remove();
	}
}
