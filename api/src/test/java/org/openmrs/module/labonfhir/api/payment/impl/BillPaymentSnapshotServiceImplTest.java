package org.openmrs.module.labonfhir.api.payment.impl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.hibernate.FlushMode;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.query.NativeQuery;
import org.junit.Before;
import org.junit.Test;

public class BillPaymentSnapshotServiceImplTest {
	
	private static final Integer BILL_ID = 42;
	
	private BillPaymentSnapshotServiceImpl service;
	
	private FlushMode flushMode;
	
	private final Map<String, List<Object[]>> queryResults = new HashMap<>();
	
	private Session session;
	
	private SessionFactory sessionFactory;
	
	@Before
	public void setUp() throws Exception {
		service = new BillPaymentSnapshotServiceImpl();
		flushMode = FlushMode.AUTO;
		session = newSessionProxy();
		sessionFactory = newSessionFactoryProxy(session);
		inject(service, "sessionFactory", sessionFactory);
	}
	
	@Test
	public void loadPersistedLineItemStatuses_returnsEmptyWhenBillIdNull() {
		assertTrue(service.loadPersistedLineItemStatuses(null).isEmpty());
	}
	
	@Test
	public void loadPersistedLineItemStatuses_returnsEmptyWhenSessionFactoryNull() throws Exception {
		inject(service, "sessionFactory", null);
		
		assertTrue(service.loadPersistedLineItemStatuses(BILL_ID).isEmpty());
	}
	
	@Test
	public void loadPersistedLineItemStatuses_readsPaymentStatusColumn() {
		queryResults.put("payment_status", Collections.singletonList(new Object[] { "line-1", "PENDING" }));
		
		Map<String, String> statuses = service.loadPersistedLineItemStatuses(BILL_ID);
		
		assertEquals("PENDING", statuses.get("line-1"));
		assertEquals(FlushMode.AUTO, flushMode);
	}
	
	@Test
	public void loadPersistedLineItemStatuses_fallsBackToStatusColumn() {
		queryResults.put("payment_status", Collections.emptyList());
		queryResults.put(", status", Collections.singletonList(new Object[] { "line-2", "paid" }));
		
		Map<String, String> statuses = service.loadPersistedLineItemStatuses(BILL_ID);
		
		assertEquals("PAID", statuses.get("line-2"));
	}
	
	@Test
	public void loadPersistedLineItemStatuses_returnsEmptyWhenQueriesFail() {
		queryResults.put("payment_status", null);
		
		assertTrue(service.loadPersistedLineItemStatuses(BILL_ID).isEmpty());
		assertEquals(FlushMode.AUTO, flushMode);
	}
	
	@SuppressWarnings("unchecked")
	private Session newSessionProxy() {
		return (Session) Proxy.newProxyInstance(Session.class.getClassLoader(), new Class<?>[] { Session.class },
		    (proxy, method, args) -> {
			    String name = method.getName();
			    if ("getHibernateFlushMode".equals(name)) {
				    return flushMode;
			    }
			    if ("setHibernateFlushMode".equals(name)) {
				    flushMode = (FlushMode) args[0];
				    return null;
			    }
			    if ("createNativeQuery".equals(name)) {
				    String sql = (String) args[0];
				    return newNativeQueryProxy(sql);
			    }
			    Class<?> returnType = method.getReturnType();
			    if (returnType.equals(boolean.class)) {
				    return false;
			    }
			    if (returnType.equals(int.class)) {
				    return 0;
			    }
			    if (returnType.equals(long.class)) {
				    return 0L;
			    }
			    return null;
		    });
	}
	
	private SessionFactory newSessionFactoryProxy(Session currentSession) {
		return (SessionFactory) Proxy.newProxyInstance(SessionFactory.class.getClassLoader(),
		    new Class<?>[] { SessionFactory.class }, (proxy, method, args) -> {
			    if ("getCurrentSession".equals(method.getName())) {
				    return currentSession;
			    }
			    Class<?> returnType = method.getReturnType();
			    if (returnType.equals(boolean.class)) {
				    return false;
			    }
			    if (returnType.equals(int.class)) {
				    return 0;
			    }
			    if (returnType.equals(long.class)) {
				    return 0L;
			    }
			    return null;
		    });
	}
	
	@SuppressWarnings("unchecked")
	private NativeQuery<Object[]> newNativeQueryProxy(String sql) {
		return (NativeQuery<Object[]>) Proxy.newProxyInstance(NativeQuery.class.getClassLoader(),
		    new Class<?>[] { NativeQuery.class }, (proxy, method, args) -> {
			    if ("setParameter".equals(method.getName())) {
				    return proxy;
			    }
			    if ("list".equals(method.getName())) {
				    for (Map.Entry<String, List<Object[]>> entry : queryResults.entrySet()) {
					    if (sql.contains(entry.getKey())) {
						    if (entry.getValue() == null) {
							    throw new RuntimeException("table missing");
						    }
						    return entry.getValue();
					    }
				    }
				    return Collections.emptyList();
			    }
			    return null;
		    });
	}
	
	private static void inject(Object target, String fieldName, Object value) throws Exception {
		Field field = target.getClass().getDeclaredField(fieldName);
		field.setAccessible(true);
		field.set(target, value);
	}
}
