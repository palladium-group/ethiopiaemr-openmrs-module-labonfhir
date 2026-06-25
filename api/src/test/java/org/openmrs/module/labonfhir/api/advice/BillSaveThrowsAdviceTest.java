package org.openmrs.module.labonfhir.api.advice;

import static org.junit.Assert.assertNull;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Map;

import org.junit.After;
import org.junit.Test;
import org.openmrs.module.labonfhir.api.payment.BillPaymentSnapshot;

public class BillSaveThrowsAdviceTest {
	
	private final BillSaveThrowsAdvice advice = new BillSaveThrowsAdvice();
	
	@After
	public void tearDown() {
		BillPaymentSnapshot.clear();
	}
	
	@Test
	public void afterThrowing_discardsSnapshotForFailedBillSave() throws Exception {
		BillPaymentSnapshot.capture(Collections.singletonMap("line-1", "PENDING"));
		Method save = SaveHolder.class.getMethod("save", Object.class);
		
		advice.afterThrowing(save, new Object[] { new FakeBill() }, new SaveHolder(), new RuntimeException("save failed"));
		
		assertNull(BillPaymentSnapshot.getAndClear());
	}
	
	static final class SaveHolder {
		
		public void save(Object bill) {
		}
	}
	
	static final class FakeBill {
		
		public java.util.List<Object> getLineItems() {
			return Collections.emptyList();
		}
	}
}
