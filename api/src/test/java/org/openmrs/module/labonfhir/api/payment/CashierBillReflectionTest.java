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
	public void isLabTestOrder_matchesOrderTypeNameCaseInsensitively() {
		assertTrue(CashierBillReflection.isLabTestOrder(new FakeOrderWithTypeName("test order")));
		assertTrue(CashierBillReflection.isLabTestOrder(new FakeOrderWithTypeName("TEST ORDER")));
	}
	
	@Test
	public void captureLinePaymentStatuses_readsLineStatuses() {
		TestOrder order = new TestOrder();
		order.setUuid("order-1");
		FakeBill bill = new FakeBill(Collections.singletonList(new FakeLineItem("line-1", "PENDING", order)));
		assertEquals("PENDING", CashierBillReflection.captureLinePaymentStatuses(bill).get("line-1"));
	}
	
	@Test
	public void getPaymentStatusCode_fallsBackToGetStatusWhenPaymentStatusMissing() {
		FakeStatusOnlyLineItem lineItem = new FakeStatusOnlyLineItem("exempted");
		assertEquals("EXEMPTED", CashierBillReflection.getPaymentStatusCode(lineItem));
	}
	
	@Test
	public void getPaymentStatusCode_prefersGetPaymentStatusOverGetStatus() {
		FakeLineItemWithBothStatuses lineItem = new FakeLineItemWithBothStatuses("PENDING", "PAID");
		assertEquals("PENDING", CashierBillReflection.getPaymentStatusCode(lineItem));
	}
	
	@Test
	public void getPaymentStatusCode_usesEnumNameWhenToStringDiffers() {
		FakeEnumLineItem lineItem = new FakeEnumLineItem(FakePaymentStatus.PAID);
		assertEquals("PAID", CashierBillReflection.getPaymentStatusCode(lineItem));
	}
	
	@Test
	public void extractStatusCode_usesGetCodeWhenPresent() {
		assertEquals("EXEMPTED", CashierBillReflection.extractStatusCode(new FakeCodedStatus("exempted")));
	}
	
	@Test
	public void extractStatusCode_normalizesHumanReadableToString() {
		assertEquals("PAID", CashierBillReflection.extractStatusCode(new FakeToStringStatus("Paid")));
	}
	
	@Test
	public void repeatedReflectionCalls_useCachedMethods() {
		TestOrder order = new TestOrder();
		order.setUuid("order-1");
		FakeLineItem lineItem = new FakeLineItem("line-1", "PENDING", order);
		
		assertEquals("PENDING", CashierBillReflection.getPaymentStatusCode(lineItem));
		assertEquals("PENDING", CashierBillReflection.getPaymentStatusCode(lineItem));
		assertEquals("order-1", CashierBillReflection.getOrderUuid(lineItem));
	}
	
	static final class SaveHolder {
		
		public void save(Object bill) {
		}
	}
	
	static final class FakeOrderWithTypeName {
		
		private final FakeOrderType orderType;
		
		FakeOrderWithTypeName(String orderTypeName) {
			this.orderType = new FakeOrderType(orderTypeName);
		}
		
		public FakeOrderType getOrderType() {
			return orderType;
		}
	}
	
	static final class FakeOrderType {
		
		private final String name;
		
		FakeOrderType(String name) {
			this.name = name;
		}
		
		public String getName() {
			return name;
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
	
	static final class FakeStatusOnlyLineItem {
		
		private final String status;
		
		FakeStatusOnlyLineItem(String status) {
			this.status = status;
		}
		
		public String getStatus() {
			return status;
		}
	}
	
	static final class FakeLineItemWithBothStatuses {
		
		private final String paymentStatus;
		
		private final String status;
		
		FakeLineItemWithBothStatuses(String paymentStatus, String status) {
			this.paymentStatus = paymentStatus;
			this.status = status;
		}
		
		public String getPaymentStatus() {
			return paymentStatus;
		}
		
		public String getStatus() {
			return status;
		}
	}
	
	enum FakePaymentStatus {
		
		PAID {
			
			@Override
			public String toString() {
				return "Paid";
			}
		}
	}
	
	static final class FakeEnumLineItem {
		
		private final FakePaymentStatus paymentStatus;
		
		FakeEnumLineItem(FakePaymentStatus paymentStatus) {
			this.paymentStatus = paymentStatus;
		}
		
		public FakePaymentStatus getPaymentStatus() {
			return paymentStatus;
		}
	}
	
	static final class FakeCodedStatus {
		
		private final String code;
		
		FakeCodedStatus(String code) {
			this.code = code;
		}
		
		public String getCode() {
			return code;
		}
		
		@Override
		public String toString() {
			return "Ignored";
		}
	}
	
	static final class FakeToStringStatus {
		
		private final String label;
		
		FakeToStringStatus(String label) {
			this.label = label;
		}
		
		@Override
		public String toString() {
			return label;
		}
	}
}
