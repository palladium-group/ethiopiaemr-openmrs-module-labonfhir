package org.openmrs.module.labonfhir.api.advice;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Map;

import org.junit.After;
import org.junit.Test;
import org.openmrs.module.labonfhir.api.payment.BillPaymentSnapshot;

public class BillSaveBeforeAdviceTest {
	
	private final BillSaveBeforeAdvice advice = new BillSaveBeforeAdvice();
	
	@After
	public void tearDown() {
		BillPaymentSnapshot.clear();
	}
	
	@Test
	public void before_capturesInMemoryStatusesForNewBill() throws Throwable {
		Object lineItem = new FakeLineItem("line-1", "PENDING");
		Object bill = new FakeBill(null, Collections.singletonList(lineItem));
		Method save = SaveHolder.class.getMethod("save", Object.class);
		
		advice.before(save, new Object[] { bill }, new SaveHolder());
		
		Map<String, String> snapshot = BillPaymentSnapshot.getAndClear();
		assertNotNull(snapshot);
		org.junit.Assert.assertEquals("PENDING", snapshot.get("line-1"));
	}
	
	@Test
	public void before_ignoresNonSaveMethods() throws Throwable {
		Method getter = FakeBill.class.getMethod("getLineItems");
		advice.before(getter, new Object[] { new FakeBill(null, Collections.emptyList()) }, new SaveHolder());
		assertNull(BillPaymentSnapshot.getAndClear());
	}
	
	static final class SaveHolder {
		
		public Object save(Object bill) {
			return bill;
		}
	}
	
	static final class FakeBill {
		
		private final Integer id;
		
		private final java.util.List<Object> lineItems;
		
		FakeBill(Integer id, java.util.List<Object> lineItems) {
			this.id = id;
			this.lineItems = lineItems;
		}
		
		public Integer getId() {
			return id;
		}
		
		public java.util.List<Object> getLineItems() {
			return lineItems;
		}
	}
	
	static final class FakeLineItem {
		
		private final String uuid;
		
		private final String paymentStatus;
		
		FakeLineItem(String uuid, String paymentStatus) {
			this.uuid = uuid;
			this.paymentStatus = paymentStatus;
		}
		
		public String getUuid() {
			return uuid;
		}
		
		public String getPaymentStatus() {
			return paymentStatus;
		}
	}
}
