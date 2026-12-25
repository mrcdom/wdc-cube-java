package br.com.wdc.framework.commons.storage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import org.junit.Test;

/** What an application keeps on the client when no other storage is given: a map in memory. */
public class InMemoryClientStorageTest {

	private final InMemoryClientStorage storage = new InMemoryClientStorage();

	@Test
	public void aValue_comesBackAsKept_andNullRemovesIt() {
		storage.set("name", "Ana");
		assertEquals("Ana", storage.get("name"));

		storage.set("name", null);
		assertNull(storage.get("name"));

		storage.set("name", "Bia");
		storage.remove("name");
		assertNull(storage.get("name"));
	}

	@Test
	public void anEmptyValue_isAValue() {
		storage.set("name", "");
		assertEquals("", storage.get("name"));
	}

	@Test
	public void itIsItsOwnSecureView() {
		assertSame(storage, storage.secure());
		storage.secure().set("k", "v");
		assertEquals("v", storage.get("k"));
	}
}
