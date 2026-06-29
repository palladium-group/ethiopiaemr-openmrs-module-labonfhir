package org.openmrs.module.labonfhir.api.advice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.Test;
import org.openmrs.Order;
import org.openmrs.OrderType;
import org.openmrs.TestOrder;
import org.openmrs.module.labonfhir.api.payment.LabPaymentStatusConstants;

public class BillSaveAfterAdviceTest {
	
	private static final String LINE_UUID = "line-item-uuid";
	
	private static final String ORDER_UUID = "lab-order-uuid";
	
	@Test
	public void shouldSync_whenLineItemTransitionsToPaid() {
		Map<String, String> before = Collections.singletonMap(LINE_UUID, "PENDING");
		Object bill = billWithLine(testOrderLine(LINE_UUID, "PAID"));
		
		List<BillSaveAfterAdvice.PaymentStatusTransition> transitions = BillSaveAfterAdvice
		        .findPaymentStatusTransitions(before, bill);
		
		assertEquals(1, transitions.size());
		assertEquals(ORDER_UUID, transitions.get(0).orderUuid);
		assertEquals(LabPaymentStatusConstants.PAYMENT_STATUS_PAID, transitions.get(0).paymentStatusCode);
	}
	
	@Test
	public void shouldSync_whenNewBillLineItemAlreadyPaidOnFirstSave() {
		Map<String, String> before = Collections.emptyMap();
		Object bill = billWithLine(testOrderLine(LINE_UUID, "PAID"));
		
		List<BillSaveAfterAdvice.PaymentStatusTransition> transitions = BillSaveAfterAdvice
		        .findPaymentStatusTransitions(before, bill);
		
		assertEquals(1, transitions.size());
		assertEquals(ORDER_UUID, transitions.get(0).orderUuid);
		assertEquals(LabPaymentStatusConstants.PAYMENT_STATUS_PAID, transitions.get(0).paymentStatusCode);
	}
	
	@Test
	public void shouldNotSync_whenAlreadyPaid() {
		Map<String, String> before = Collections.singletonMap(LINE_UUID, "PAID");
		Object bill = billWithLine(testOrderLine(LINE_UUID, "PAID"));
		
		List<BillSaveAfterAdvice.PaymentStatusTransition> transitions = BillSaveAfterAdvice
		        .findPaymentStatusTransitions(before, bill);
		
		assertTrue(transitions.isEmpty());
	}
	
	@Test
	public void shouldNotSync_forNonTestOrder() {
		Map<String, String> before = Collections.singletonMap(LINE_UUID, "PENDING");
		Object bill = billWithLine(genericOrderLine(LINE_UUID, "PAID"));
		
		List<BillSaveAfterAdvice.PaymentStatusTransition> transitions = BillSaveAfterAdvice
		        .findPaymentStatusTransitions(before, bill);
		
		assertTrue(transitions.isEmpty());
	}
	
	@Test
	public void shouldSync_whenLineItemTransitionsToExempted() {
		Map<String, String> before = Collections.singletonMap(LINE_UUID, "POSTED");
		Object bill = billWithLine(testOrderLine(LINE_UUID, "EXEMPTED"));
		
		List<BillSaveAfterAdvice.PaymentStatusTransition> transitions = BillSaveAfterAdvice
		        .findPaymentStatusTransitions(before, bill);
		
		assertEquals(1, transitions.size());
		assertEquals(LabPaymentStatusConstants.PAYMENT_STATUS_EXEMPTED, transitions.get(0).paymentStatusCode);
	}
	
	@Test
	public void shouldDetectTransition_forOrderTypeNamedTestOrder() {
		Map<String, String> before = Collections.singletonMap(LINE_UUID, "PENDING");
		Object bill = billWithLine(orderTypeLine(LINE_UUID, "PAID", "Test Order"));
		
		List<BillSaveAfterAdvice.PaymentStatusTransition> transitions = BillSaveAfterAdvice
		        .findPaymentStatusTransitions(before, bill);
		
		assertEquals(1, transitions.size());
	}
	
	private static Object billWithLine(Object lineItem) {
		return new FakeBill(Collections.singletonList(lineItem));
	}
	
	private static Object testOrderLine(String lineUuid, String status) {
		return new FakeLineItem(lineUuid, status, testOrder(ORDER_UUID));
	}
	
	private static Object genericOrderLine(String lineUuid, String status) {
		Order order = new Order();
		order.setUuid("drug-order-uuid");
		return new FakeLineItem(lineUuid, status, order);
	}
	
	private static Object orderTypeLine(String lineUuid, String status, String orderTypeName) {
		Order order = new Order();
		order.setUuid(ORDER_UUID);
		OrderType orderType = new OrderType();
		orderType.setName(orderTypeName);
		order.setOrderType(orderType);
		return new FakeLineItem(lineUuid, status, order);
	}
	
	private static TestOrder testOrder(String uuid) {
		TestOrder order = new TestOrder();
		order.setUuid(uuid);
		return order;
	}
	
	static final class FakeBill {
		
		private final List<Object> lineItems;
		
		FakeBill(List<Object> lineItems) {
			this.lineItems = lineItems;
		}
		
		public List<Object> getLineItems() {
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
