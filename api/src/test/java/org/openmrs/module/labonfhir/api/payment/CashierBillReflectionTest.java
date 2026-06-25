package org.openmrs.module.labonfhir.api.payment;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Method;
import java.util.Collections;

import org.junit.Test;
import org.openmrs.TestOrder;

public class CashierBillReflectionTest {
	
	@Test
	public void isBillSave_matchesSaveWithBillLikeArgument() throws Exception {
		FakeBill bill = new FakeBill(Collections.singletonList(new FakeLineItem("line", "PENDING", new TestOrder())));
		Method save = SaveHolder.class.getMethod("save", Object.class);
		assertTrue(CashierBillReflection.isBillSave(save, new Object[] { bill }));
	}
	
	@Test
	public void isBillSave_rejectsNonSaveMethod() throws Exception {
		Method getter = FakeBill.class.getMethod("getLineItems");
		assertFalse(CashierBillReflection.isBillSave(getter, new Object[] { new FakeBill(Collections.emptyList()) }));
	}
	
	@Test
	public void isLabTestOrder_matchesTestOrderClassName() {
		assertTrue(CashierBillReflection.isLabTestOrder(new TestOrder()));
	}
	
	@Test
	public void captureLinePaymentStatuses_readsLineStatuses() {
		TestOrder order = new TestOrder();
		order.setUuid("order-1");
		FakeBill bill = new FakeBill(Collections.singletonList(new FakeLineItem("line-1", "PENDING", order)));
		assertEquals("PENDING", CashierBillReflection.captureLinePaymentStatuses(bill).get("line-1"));
	}
	
	static final class SaveHolder {
		
		public void save(Object bill) {
		}
	}
	
	static final class FakeBill {
		
		private final java.util.List<Object> lineItems;
		
		FakeBill(java.util.List<Object> lineItems) {
			this.lineItems = lineItems;
		}
		
		public java.util.List<Object> getLineItems() {
			return lineItems;
		}
	}
	
	static final class FakeLineItem {
		
		private final String uuid;
		
		private final String paymentStatus;
		
		private final Object order;
		
		FakeLineItem(String uuid, String paymentStatus, Object order) {
			this.uuid = uuid;
			this.paymentStatus = paymentStatus;
			this.order = order;
		}
		
		public String getUuid() {
			return uuid;
		}
		
		public String getPaymentStatus() {
			return paymentStatus;
		}
		
		public Object getOrder() {
			return order;
		}
	}
}
