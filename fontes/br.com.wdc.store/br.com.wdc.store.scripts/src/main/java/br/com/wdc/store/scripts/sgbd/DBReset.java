package br.com.wdc.store.scripts.sgbd;

import static br.com.wdc.store.persistence.impl.scheme.Sequences.SQ_PRODUCT;
import static br.com.wdc.store.persistence.impl.scheme.Sequences.SQ_PURCHASE;
import static br.com.wdc.store.persistence.impl.scheme.Sequences.SQ_PURCHASEITEM;
import static br.com.wdc.store.persistence.impl.scheme.Sequences.SQ_USER;
import static br.com.wdc.store.persistence.impl.scheme.tables.EnAuthNonce.EN_AUTH_NONCE;
import static br.com.wdc.store.persistence.impl.scheme.tables.EnLoginFailure.EN_LOGIN_FAILURE;
import static br.com.wdc.store.persistence.impl.scheme.tables.EnPersistentLogin.EN_PERSISTENT_LOGIN;
import static br.com.wdc.store.persistence.impl.scheme.tables.EnProduct.EN_PRODUCT;
import static br.com.wdc.store.persistence.impl.scheme.tables.EnPurchase.EN_PURCHASE;
import static br.com.wdc.store.persistence.impl.scheme.tables.EnPurchaseitem.EN_PURCHASEITEM;
import static br.com.wdc.store.persistence.impl.scheme.tables.EnUser.EN_USER;
import static br.com.wdc.store.persistence.impl.scheme.tables.EnUserSession.EN_USER_SESSION;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.sql.Connection;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.jooq.SQLDialect;
import org.jooq.Table;

import br.com.wdc.framework.api.security.PasswordVerifiers;
import br.com.wdc.store.domain.product.Product;
import br.com.wdc.store.domain.purchase.Purchase;
import br.com.wdc.store.domain.purchaseitem.PurchaseItem;
import br.com.wdc.store.domain.user.User;
import br.com.wdc.store.persistence.impl.StoreRepositoryBootstrap;
import br.com.wdc.store.persistence.impl.StoreRepositoryBootstrap.SeedRepositories;
import br.com.wdc.store.persistence.impl.repository.ProductRepositoryImpl;

@SuppressWarnings("java:S3008")
public class DBReset {

	public static Long ADMIN_ID;
	public static Long JOHN_DOE_ID;
	public static Long JANE_ROE_ID;

	public static Long COFFEE_MAKER_ID;
	public static Long WILSON_BALL_ID;
	public static Long THREAD_SEAL_TAPE_ID;
	public static Long FLASH_DRIVE_2GB_ID;

	public static Long ADMIN_FIRST_PURCHASE_ID;
	public static Long ADMIN_FIRST_PURCHASE_ITEM0_ID;

	public static Long ADMIN_SECOND_PURCHASE_ID;
	public static Long ADMIN_SECOND_PURCHASE_ITEM0_ID;
	public static Long ADMIN_SECOND_PURCHASE_ITEM1_ID;

	/**
	 * The tables a reset empties, in the order they go: what refers to a row goes before the row. What signing in
	 * leaves behind goes too: failed sign-ins kept would make a user just made anew wait, and a challenge handed out
	 * before the reset would still be answerable after it.
	 */
	public static final List<Table<?>> CLEARED_TABLES = List.of(EN_PURCHASEITEM, EN_PURCHASE, EN_PRODUCT,
			EN_USER_SESSION, EN_PERSISTENT_LOGIN, EN_USER, EN_LOGIN_FAILURE, EN_AUTH_NONCE);

	/**
	 * The tables a reset leaves as they are. The migration log says what was done to the schema, not to the data:
	 * emptied, every migration would run again on tables already in their last form.
	 */
	public static final List<String> KEPT_TABLES = List.of("EN_MIGRATION_LOG");

	private DBReset() {
		super();
	}

	/**
	 * Empties the tables and writes the demo data over {@code connection}, and no other: the rows go through the
	 * repositories' rules, the emptying and the sequences in SQL. The connection is the caller's, neither committed
	 * nor closed here.
	 */
	public static void run(Connection connection, SQLDialect dialect) {
		StoreRepositoryBootstrap.overConnection(connection, dialect, repositories -> {
			seed(repositories);
			return null;
		});
	}

	private static void seed(SeedRepositories repositories) {
		var dsl = repositories.dsl();

		/*
		 * Clean all
		 */

		for (var table : CLEARED_TABLES) {
			dsl.deleteFrom(table).execute();
		}
		ProductRepositoryImpl.clearImageCache();

		long id;

		/*
		 * Users
		 */

		id = 1;
		addUser(repositories, DBReset.ADMIN_ID = id++, "admin", "admin", "John Smith", "ADMIN");
		addUser(repositories, DBReset.JOHN_DOE_ID = id++, "jdoe", "jdoe", "John Doe", "CUSTOMER");
		addUser(repositories, DBReset.JANE_ROE_ID = id++, "jroe", "jroe", "Jane Roe", "CUSTOMER");
		dsl.alterSequence(SQ_USER).restartWith(id).execute();

		/*
		 * Products
		 */

		id = 1;
		addProduct(repositories, DBReset.COFFEE_MAKER_ID = id++, "Italian Design Coffee Maker", 199.99, "<ul>" + "<li>Makes up to 30 cups (50 ml each) or 24 cups (62 ml each)</li>" + "<li>Drip-stop system</li>"
				+ "<li>Includes a removable permanent filter and a measuring spoon</li>" + "<li>Works with paper filters</li>"
				+ "<li>Water reservoir with level markings</li>" + "<li>Illuminated on/off switch</li>" + "<li>Easy to clean</li>"
				+ "<li>Parts are dishwasher-safe (except the motor base)</li>"
				+ "<li>Power: 1000 W - equivalent to 1 kWh (kilowatt-hour).</li>" + "</ul>",
				"images/coffee-maker.png");

		addProduct(repositories, DBReset.WILSON_BALL_ID = id++, "Wilson Ball", 45.30, "<ul>" + "<li>Wilson ball, official size and weight.</li>"
				+ "<li>Warranty: covers manufacturing defects.</li>" + "<li>Origin: imported.</li>" + "</ul>", "images/wilson-ball.png");

		addProduct(repositories, DBReset.THREAD_SEAL_TAPE_ID = id++, "Thread Seal Tape", 2.67, "<ul>" + "<li>Brand: Tigre.</li>" + "<li>Size: 18 mm x 10 m.</li>"
				+ "<li>Material: Teflon.</li>" + "<li>Use: sealing threaded joints.</li>" + "</ul>", "images/thread-seal-tape.png");

		addProduct(repositories, DBReset.FLASH_DRIVE_2GB_ID = id++, "2GB Flash Drive", 16.0, "Ideal for carrying data files, audio, video, "
				+ "photos and much more. The best value for storing and transferring information. Portable, "
				+ "easy to use and super light, it keeps your data safe, has an activity LED and "
				+ "is drop-resistant. A flash drive with 2 GB of storage: convenience " + "and quality for your files!",
				"images/flash-drive-2gb.png");

		dsl.alterSequence(SQ_PRODUCT).restartWith(id).execute();

		/*
		 * Purchases
		 */

		id = 1;

		DBReset.ADMIN_FIRST_PURCHASE_ID = id++;
		DBReset.ADMIN_FIRST_PURCHASE_ITEM0_ID = 1L;
		addPurchase(repositories, DBReset.ADMIN_FIRST_PURCHASE_ID, DBReset.ADMIN_ID, OffsetDateTime.of(2010, 1, 1, 14, 30, 0, 0, ZoneOffset.UTC),
				newItem(DBReset.ADMIN_FIRST_PURCHASE_ITEM0_ID, DBReset.COFFEE_MAKER_ID, 1, 200.0));

		DBReset.ADMIN_SECOND_PURCHASE_ID = id++;
		DBReset.ADMIN_SECOND_PURCHASE_ITEM0_ID = 2L;
		DBReset.ADMIN_SECOND_PURCHASE_ITEM1_ID = 3L;
		addPurchase(repositories, DBReset.ADMIN_SECOND_PURCHASE_ID, DBReset.ADMIN_ID, OffsetDateTime.of(2011, 4, 3, 9, 15, 0, 0, ZoneOffset.UTC),
				newItem(DBReset.ADMIN_SECOND_PURCHASE_ITEM0_ID, DBReset.WILSON_BALL_ID, 1, 45.30),
				newItem(DBReset.ADMIN_SECOND_PURCHASE_ITEM1_ID, DBReset.THREAD_SEAL_TAPE_ID, 1, 2.67));

		dsl.alterSequence(SQ_PURCHASE).restartWith(id).execute();
		dsl.alterSequence(SQ_PURCHASEITEM).restartWith(4L).execute();
	}

	private static void addUser(SeedRepositories repositories, long id, String userName, String password, String name,
			String roles) {
		var userRepo = repositories.users();

		var user = new User()
				.withId(id)
				.withUserName(userName)
				.withName(name)
				.withRoles(roles);
		if (StringUtils.isNotBlank(password)) {
			user.withPassword(PasswordVerifiers.fromPassword(password));
		}
		check(userRepo.insert(user), "the seed's user " + userName + " did not go in");
	}

	private static void addProduct(SeedRepositories repositories, long id, String name, double price,
			String description, String imageResource) {
		var productRepo = repositories.products();

		var product = new Product()
				.withId(id)
				.withName(name)
				.withPrice(price)
				.withDescription(description);

		if (imageResource != null) {
			InputStream imageStream = DBReset.class.getResourceAsStream("/META-INF/" + imageResource);
			if (imageStream != null) {
				try (imageStream) {
					product.withImage(IOUtils.toByteArray(imageStream));
				} catch (IOException caught) {
					throw ExceptionUtils.asRuntimeException(caught);
				}
			}
		}

		check(productRepo.insert(product), "the seed's product " + name + " did not go in");
	}

	private static PurchaseItem newItem(long id, long productId, int amount, double price) {
		var item = new PurchaseItem()
				.withId(id)
				.withProduct(new Product()
						.withId(productId));
		item.withAmount(amount)
				.withPrice(price);
		return item;
	}

	private static void addPurchase(SeedRepositories repositories, long id, long userId, OffsetDateTime buyDate,
			PurchaseItem... items) {
		var purchaseRepo = repositories.purchases();

		var purchase = new Purchase()
				.withId(id)
				.withUser(new User()
						.withId(userId));
		purchase.withBuyDate(buyDate)
				.withItems(List.of(items));
		var paid = new double[items.length];
		for (int i = 0; i < items.length; i++) {
			paid[i] = items[i].price();
		}
		check(purchaseRepo.insert(purchase), "the seed's purchase " + id + " did not go in");

		// The seed's purchases are history, paid at prices the catalog no longer has. The repository records the
		// product's current price, as for any new item; the price paid back then is written here, as data.
		var dsl = repositories.dsl();
		for (int i = 0; i < items.length; i++) {
			check(dsl.update(EN_PURCHASEITEM)
					.set(EN_PURCHASEITEM.PRICE, BigDecimal.valueOf(paid[i]))
					.where(EN_PURCHASEITEM.ID.eq(items[i].id()))
					.execute() == 1, "the price paid for the seed's item " + items[i].id() + " did not go in");
		}
	}

	/** A seed that does not go in whole stops: a database half seeded would answer as if it were whole. */
	private static void check(boolean wentIn, String what) {
		if (!wentIn) {
			throw new IllegalStateException(what);
		}
	}

}
