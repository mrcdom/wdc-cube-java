package br.com.wdc.store.test.repository;

import static org.junit.Assert.assertEquals;

import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.ExternalResource;

import br.com.wdc.store.domain.purchase.PurchaseCriteria;
import br.com.wdc.store.domain.purchase.PurchaseRepository;
import br.com.wdc.store.domain.purchaseitem.PurchaseItemRepository;
import br.com.wdc.store.test.util.ResetDatabaseRule;
import br.com.wdc.store.test.util.Statements;
import br.com.wdc.store.test.util.TestEnvironment;

public class PurchaseRepositoryTest extends AbstractPurchaseRepositoryTest {

	@ClassRule
	public static TestEnvironment env = new TestEnvironment(TestEnvironment.Mode.LOCAL);

	@Rule
	public ExternalResource resetDb = new ResetDatabaseRule(env);

	/** A page that is there takes one statement: its rows and its total. */
	@Test
	public void fetchPage_inRange_isOneStatement() {
		var ran = Statements.of(() -> repo().fetchPage(new PurchaseCriteria(), 1, 1));
		assertEquals(ran.sql()
				.toString(), 1, ran.count());
		assertEquals(1, ran.result()
				.items()
				.size());
		assertEquals(2, ran.result()
				.totalItems());
	}

	/** Past the last page: the empty slice, the count alone, then the last page. */
	@Test
	public void fetchPage_pastTheLast_isThreeStatements() {
		var ran = Statements.of(() -> repo().fetchPage(new PurchaseCriteria(), 5, 1));
		assertEquals(ran.sql()
				.toString(), 3, ran.count());
		assertEquals(1, ran.result()
				.page());
	}

	@Override
	protected PurchaseRepository repo() {
		return env.purchaseRepo();
	}

	@Override
	protected PurchaseItemRepository purchaseItemRepo() {
		return env.purchaseItemRepo();
	}

}
