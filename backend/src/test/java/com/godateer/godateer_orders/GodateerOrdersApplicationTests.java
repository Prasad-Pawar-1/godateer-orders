package com.godateer.godateer_orders;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import com.godateer.godateer_orders.customer.AdminInvitationSender;
import com.godateer.godateer_orders.customer.CustomerRegistrationService;
import com.godateer.godateer_orders.customer.PasswordChangeSender;
import com.godateer.godateer_orders.customer.PasswordResetSender;
import com.godateer.godateer_orders.customer.SuperAdminProvisioningService;
import com.godateer.godateer_orders.customer.VerificationEmailSender;
import jakarta.servlet.Filter;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import tools.jackson.databind.json.JsonMapper;

import static com.godateer.godateer_orders.customer.CustomerRegistrationService.Outcome.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@EnabledIfEnvironmentVariable(named = "REGISTRATION_TEST_DB_URL",
		matches = "jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/godateer_registration_test_[a-f0-9]{32}")
class GodateerOrdersApplicationTests {
	private static final String PASSWORD = "test password with spaces ";
	private static final String ISSUER = "registration-integration-test";
	private static final String AUDIENCE = "registration-test-api";
	private static final String REFRESH_COOKIE = "godateer_refresh";
	@Autowired
	private CustomerRegistrationService registration;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private CapturingSender sender;

	@Autowired
	private CapturingInvitations invitations;

	@Autowired
	private CapturingResets resets;

	@Autowired
	private RecordingOrderMail orderMail;

	@Autowired
	private CapturingPasswordChanges passwordChanges;

	@Autowired
	private TransactionTemplate transactions;

	@Autowired
	@Qualifier("springSecurityFilterChain")
	private Filter security;

	@Autowired
	private JwtEncoder jwtEncoder;

	@Autowired
	private JwtDecoder jwtDecoder;

	@Value("${app.auth.cookies.secure}")
	private boolean secureCookies;

	private MockMvc mvc;
	private String testOwner;

	@AfterEach
	void removeTestOwner() {
		if (testOwner != null) {
			jdbc.sql("DELETE FROM customer_accounts WHERE normalized_email = :email AND role = 'SUPER_ADMIN'")
					.param("email", testOwner).update();
		}
	}

	@Autowired
	private SuperAdminProvisioningService provisioning;

	@Test
	@org.springframework.transaction.annotation.Transactional
	void catalogueIsPublicAndListsOnlyActiveProductsInIdentityOrder() throws Exception {
		mvc.perform(get("/api/products")).andExpect(status().isOk()).andExpect(content().json("[]"));
		jdbc.sql("""
				INSERT INTO public.products (sku, slug, name, description, pack_weight_grams, price_paise, active, stock_quantity)
				VALUES ('FIRST-200', 'first-pack', 'First pack', 'First description', 200, 7500, TRUE, 6),
				       ('HIDDEN-100', 'hidden-pack', 'Hidden pack', 'Hidden description', 100, 10, FALSE, 1),
				       ('SECOND-400', 'second-pack', 'Second pack', 'Second description', 400, 1, TRUE, 0),
				       ('LOW-200', 'low-pack', 'Low pack', 'Low description', 200, 7500, TRUE, 5)
				""").update();

		mvc.perform(get("/api/products"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(3))
				.andExpect(jsonPath("$[0].id").isNumber())
				.andExpect(jsonPath("$[0].sku").value("FIRST-200"))
				.andExpect(jsonPath("$[0].slug").value("first-pack"))
				.andExpect(jsonPath("$[0].name").value("First pack"))
				.andExpect(jsonPath("$[0].description").value("First description"))
				.andExpect(jsonPath("$[0].packWeightGrams").value(200))
				.andExpect(jsonPath("$[0].pricePaise").value(7500))
				.andExpect(jsonPath("$[0].inStock").value(true))
				.andExpect(jsonPath("$[0].lowStockPackets").doesNotExist())
				.andExpect(jsonPath("$[0].stockQuantity").doesNotHaveJsonPath())
				.andExpect(jsonPath("$[1].slug").value("second-pack"))
				.andExpect(jsonPath("$[1].pricePaise").value(1))
				.andExpect(jsonPath("$[1].inStock").value(false))
				.andExpect(jsonPath("$[1].lowStockPackets").doesNotExist())
				.andExpect(jsonPath("$[2].lowStockPackets").value(5));
	}

	private static final String MANAGED_PRODUCTS = "/api/admin/products";
	private static final String PACK = """
			{"sku":"INVENTORY-500","name":"Test packet","description":"Cook before serving",
			"packWeightGrams":500,"price":89.50}
			""";

	@Test
	void inventoryProductPermissionsValidationAndPublicAvailability() throws Exception {
		var owner = signInAsOwner();
		String email = newEmail();
		long customerId = verifiedAccount(email);
		String customerToken = accessToken(login(email, PASSWORD).andExpect(status().isOk()).andReturn());
		mvc.perform(get(MANAGED_PRODUCTS)).andExpect(status().isUnauthorized());
		bearerGet(MANAGED_PRODUCTS, customerToken).andExpect(status().isForbidden());
		staffPost(MANAGED_PRODUCTS, "Bearer " + customerToken, PACK).andExpect(status().isForbidden());
		for (String invalid : List.of(PACK.replace("89.50", "0"), PACK.replace("89.50", "1.001"),
				PACK.replace(":500", ":1.5"))) {
			staffPost(MANAGED_PRODUCTS, owner.authorization(), invalid).andExpect(status().isBadRequest());
		}
		jdbc.sql("UPDATE customer_accounts SET role = 'ADMIN' WHERE id = :id").param("id", customerId).update();
		String admin = accessToken(login(email, PASSWORD).andExpect(status().isOk()).andReturn());
		long id = createdProduct("Bearer " + admin);
		try {
			bearerGet(MANAGED_PRODUCTS + "?query=inventory&status=INACTIVE&sort=price&size=1", owner.token())
					.andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(id))
					.andExpect(jsonPath("$.total").value(1));
			bearerGet(MANAGED_PRODUCTS + "?sort=unsupported", owner.token()).andExpect(status().isBadRequest());
			mvc.perform(withCsrf(put(MANAGED_PRODUCTS + "/" + id)).header("Authorization", owner.authorization())
					.contentType(MediaType.APPLICATION_JSON).content("""
							{"name":"Test packet","description":"Serve warm","packWeightGrams":500,"price":90.25,"active":true}
							""")).andExpect(status().isOk());
			mvc.perform(get("/api/products")).andExpect(status().isOk()).andExpect(jsonPath("$[0].pricePaise").value(9025))
					.andExpect(jsonPath("$[0].inStock").value(false));
			stock(id, "Bearer " + admin, """
					{"type":"ADD","quantity":5,"reason":"New delivery","actorId":-1}
					""").andExpect(status().isCreated()).andExpect(jsonPath("$.actorId").value(customerId));
			mvc.perform(get("/api/products")).andExpect(status().isOk()).andExpect(jsonPath("$[0].inStock").value(true));
			staffPost(MANAGED_PRODUCTS, owner.authorization(), PACK.replace("INVENTORY-500", "inventory-500"))
					.andExpect(status().isConflict());
		} finally {
			deleteTestProduct(id);
		}
	}

	@Test
	void inventoryConcurrentReductionsCannotOversellAndLedgerFailureRollsBack() throws Exception {
		var owner = signInAsOwner();
		long id = createdProduct(owner.authorization());
		try {
			stock(id, owner.authorization(), """
					{"type":"ADD","quantity":10,"reason":"Initial count"}
					""").andExpect(status().isCreated());
			var start = new CountDownLatch(1);
			try (var workers = Executors.newFixedThreadPool(2)) {
				java.util.concurrent.Callable<Integer> reduce = () -> {
					if (!start.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Stock race did not start");
					return stock(id, owner.authorization(), """
							{"type":"REDUCE","quantity":7,"reason":"Damaged packets"}
							""").andReturn().getResponse().getStatus();
				};
				var first = workers.submit(reduce);
				var second = workers.submit(reduce);
				start.countDown();
				assertThat(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)))
						.containsExactlyInAnyOrder(201, 409);
			}
			stock(id, owner.authorization(), """
					{"type":"ADJUST","quantity":1,"expectedQuantity":10,"reason":"Stale count"}
					""").andExpect(status().isConflict());
			stock(id, owner.authorization(), """
					{"type":"ADD","quantity":0.5,"reason":"Invalid count"}
					""").andExpect(status().isBadRequest());
			jdbc.sql("ALTER TABLE public.stock_movements ADD CONSTRAINT test_reject_movement CHECK (reason <> 'Rollback probe')").update();
			try {
				stock(id, owner.authorization(), """
						{"type":"ADD","quantity":2,"reason":"Rollback probe"}
						""").andExpect(status().isInternalServerError())
						.andExpect(jsonPath("$.detail").value("An unexpected error occurred."));
			} finally {
				jdbc.sql("ALTER TABLE public.stock_movements DROP CONSTRAINT test_reject_movement").update();
			}
			assertThat(jdbc.sql("SELECT stock_quantity FROM public.products WHERE id = :id")
					.param("id", id).query(Integer.class).single()).isEqualTo(3);
			bearerGet(MANAGED_PRODUCTS + "/" + id + "/movements?size=1", owner.token())
					.andExpect(status().isOk()).andExpect(jsonPath("$.total").value(2))
					.andExpect(jsonPath("$.items[0].previousQuantity").value(10))
					.andExpect(jsonPath("$.items[0].resultingQuantity").value(3));
		} finally {
			deleteTestProduct(id);
		}
	}

	@Test
	void inventoryProductPackWeightCannotChangeAfterCreation() throws Exception {
		var owner = signInAsOwner();
		long id = createdProduct(owner.authorization());
		try {
			stock(id, owner.authorization(), """
					{"type":"ADD","quantity":12,"reason":"Opening stock"}
					""").andExpect(status().isCreated());
			var product = jdbc.sql("SELECT * FROM public.products WHERE id = :id").param("id", id);
			var movements = jdbc.sql("SELECT * FROM public.stock_movements WHERE product_id = :id ORDER BY id").param("id", id);
			var original = product.query().singleRow();
			var originalMovements = movements.query().listOfRows();
			String changes = """
					{"name":"Renamed packet","description":"New directions","price":93.25,"active":true%s}
					""";
			String path = MANAGED_PRODUCTS + "/" + id;
			mvc.perform(withCsrf(put(path)).header("Authorization", owner.authorization())
					.contentType(MediaType.APPLICATION_JSON).content(changes.formatted(",\"packWeightGrams\":200")))
					.andExpect(status().isConflict()).andExpect(jsonPath("$.detail", containsString("Pack weight cannot change")));
			assertThat(product.query().singleRow()).isEqualTo(original);
			assertThat(movements.query().listOfRows()).isEqualTo(originalMovements);

			for (String weight : List.of("", ",\"packWeightGrams\":500")) {
				mvc.perform(withCsrf(put(path)).header("Authorization", owner.authorization())
						.contentType(MediaType.APPLICATION_JSON).content(changes.formatted(weight)))
						.andExpect(status().isOk()).andExpect(jsonPath("$.packWeightGrams").value(500))
						.andExpect(jsonPath("$.name").value("Renamed packet"))
						.andExpect(jsonPath("$.description").value("New directions"))
						.andExpect(jsonPath("$.pricePaise").value(9325))
						.andExpect(jsonPath("$.active").value(true))
						.andExpect(jsonPath("$.stockQuantity").value(12));
			}
			assertThat(movements.query().listOfRows()).isEqualTo(originalMovements);
		} finally {
			deleteTestProduct(id);
		}
	}

	private void deleteTestProduct(long id) {
		jdbc.sql("DELETE FROM public.stock_movements WHERE product_id = :id").param("id", id).update();
		jdbc.sql("DELETE FROM public.products WHERE id = :id").param("id", id).update();
	}

	private long createdProduct(String authorization) throws Exception {
		var response = staffPost(MANAGED_PRODUCTS, authorization, PACK).andExpect(status().isCreated())
				.andExpect(jsonPath("$.stockQuantity").value(0)).andExpect(jsonPath("$.active").value(false)).andReturn();
		return new JsonMapper().readTree(response.getResponse().getContentAsString()).get("id").asLong();
	}

	private ResultActions stock(long id, String authorization, String body) throws Exception {
		return staffPost(MANAGED_PRODUCTS + "/" + id + "/adjustments", authorization, body);
	}

	@Test
	@org.springframework.transaction.annotation.Transactional
	void localCatalogueFixtureUpdatesAnExistingPackWithoutCreatingDuplicates() throws Exception {
		long originalId = jdbc.sql("""
				INSERT INTO public.products (sku, slug, name, description, pack_weight_grams, price_paise, active)
				VALUES ('GOD-OYS-FRESH-200', 'oyster-mushrooms-200g', 'Old fixture', 'Old description', 225, 7500, TRUE)
				RETURNING id
				""").query(Long.class).single();
		String fixture = Files.readString(Path.of("fixtures", "local-catalogue.sql"));
		jdbc.sql(fixture).update();
		jdbc.sql(fixture).update();

		mvc.perform(get("/api/products"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(3))
				.andExpect(jsonPath("$[0].id").value(originalId))
				.andExpect(jsonPath("$[0].sku").value("GOD-OYS-FRESH-200"))
				.andExpect(jsonPath("$[0].packWeightGrams").value(225))
				.andExpect(jsonPath("$[0].pricePaise").value(5900))
				.andExpect(jsonPath("$[1].sku").value("GOD-OYS-DRIED-050"))
				.andExpect(jsonPath("$[1].packWeightGrams").value(50))
				.andExpect(jsonPath("$[1].pricePaise").value(13900))
				.andExpect(jsonPath("$[2].sku").value("GOD-OYS-POWDER-050"))
				.andExpect(jsonPath("$[2].packWeightGrams").value(50))
				.andExpect(jsonPath("$[2].pricePaise").value(14900));
	}

	@BeforeEach
	void setUp(WebApplicationContext context) {
		mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(security).build();
	}

	@Test
	void liquibaseExecutesBothSchemaChangesOnTheFreshDatabase() {
		assertThat(jdbc.sql("""
				SELECT id || ':' || exectype FROM public.databasechangelog
				WHERE id IN ('create-customer-accounts', 'create-email-verification-tokens')
				ORDER BY orderexecuted
				""").query(String.class).list()).containsExactly(
						"create-customer-accounts:EXECUTED", "create-email-verification-tokens:EXECUTED");
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class MailConfiguration {
		@Bean
		RecordingOrderMail orderMail(JdbcClient jdbc) { return new RecordingOrderMail(jdbc); }

		@Bean
		CapturingPasswordChanges passwordChangeSender(JdbcClient jdbc) {
			return new CapturingPasswordChanges(jdbc);
		}

		@Bean
		CapturingResets passwordResetSender(JdbcClient jdbc) {
			return new CapturingResets(jdbc);
		}

		@Bean
		CapturingInvitations adminInvitationSender(JdbcClient jdbc) {
			return new CapturingInvitations(jdbc);
		}

		@Bean
		CapturingSender verificationEmailSender(JdbcClient jdbc) {
			return new CapturingSender(jdbc);
		}

		@Bean
		AuthorizationFixture authorizationFixture() {
			return new AuthorizationFixture();
		}
	}

	static class RecordingOrderMail extends org.springframework.mail.javamail.JavaMailSenderImpl {
		private final JdbcClient jdbc;
		private final BlockingQueue<String> committed = new LinkedBlockingQueue<>();
		private final BlockingQueue<String> staffCommitted = new LinkedBlockingQueue<>();

		RecordingOrderMail(JdbcClient jdbc) { this.jdbc = jdbc; }

		@Override
		public void testConnection() {
			// Actuator checks this in-memory sender too. It has no SMTP transport.
		}

		@Override
		public void send(org.springframework.mail.SimpleMailMessage... messages) {
			if ("true".equals(System.getenv("ORDER_TEST_USE_LOCAL_MAILPIT"))) {
				var mailpit = new org.springframework.mail.javamail.JavaMailSenderImpl();
				mailpit.setHost("127.0.0.1");
				mailpit.setPort(1025);
				mailpit.getJavaMailProperties().put("mail.smtp.timeout", "3000");
				mailpit.getJavaMailProperties().put("mail.smtp.connectiontimeout", "3000");
				mailpit.send(messages);
			}
			for (var message : messages) {
				boolean staffNotice = message.getSubject().startsWith("New COD order · ");
				String number = message.getSubject().substring((staffNotice ? "New COD order · " : "Godateer Orders · ").length());
				String status = jdbc.sql("SELECT status FROM public.orders WHERE order_number = :number")
						.param("number", number).query(String.class).single();
				if (staffNotice) {
					assertThat(message.getTo()).hasSize(1);
					assertThat(message.getBcc()).isNull();
					staffCommitted.add(status + " " + message.getText());
					continue;
				}
				committed.add(status);
				if ("DELIVERED".equals(status)) throw new IllegalStateException("Simulated order SMTP failure");
			}
		}
	}

	static class CapturingPasswordChanges implements PasswordChangeSender {
		private final JdbcClient jdbc;
		private final ConcurrentHashMap<String, BlockingQueue<Notice>> deliveries = new ConcurrentHashMap<>();
		private final java.util.Set<String> failing = ConcurrentHashMap.newKeySet();

		CapturingPasswordChanges(JdbcClient jdbc) { this.jdbc = jdbc; }

		@Override
		public void send(String recipient, Instant changedAt) {
			long version = jdbc.sql("SELECT auth_version FROM public.customer_accounts WHERE email = :email")
					.param("email", recipient).query(Long.class).single();
			deliveries.computeIfAbsent(recipient, ignored -> new LinkedBlockingQueue<>()).add(new Notice(changedAt, version));
			if (failing.contains(recipient)) throw new IllegalStateException("Simulated SMTP failure");
		}

		Notice await(String email, long milliseconds) throws InterruptedException {
			return deliveries.computeIfAbsent(email, ignored -> new LinkedBlockingQueue<>()).poll(milliseconds, TimeUnit.MILLISECONDS);
		}

		record Notice(Instant changedAt, long version) {}
	}

	static class CapturingResets implements PasswordResetSender {
		private final JdbcClient jdbc;
		private final ConcurrentHashMap<String, BlockingQueue<URI>> links = new ConcurrentHashMap<>();

		CapturingResets(JdbcClient jdbc) { this.jdbc = jdbc; }

		@Override
		public void send(String recipient, URI link) {
			var committed = jdbc.sql("""
					SELECT EXISTS (SELECT 1 FROM public.customer_password_resets r
					JOIN public.customer_accounts a ON a.id = r.customer_id WHERE a.email = :email)
					""").param("email", recipient).query(Boolean.class).single();
			if (committed) links.computeIfAbsent(recipient, ignored -> new LinkedBlockingQueue<>()).add(link);
		}

		String awaitToken(String email) throws Exception {
			URI link = links.computeIfAbsent(email, ignored -> new LinkedBlockingQueue<>()).poll(10, TimeUnit.SECONDS);
			assertThat(link).as("password reset delivered after commit").isNotNull();
			assertThat(link.getPath()).isEqualTo("/reset-password");
			return link.getFragment();
		}
	}

	@Test
	void passwordChangeNotifiesAfterCommitAndDeliveryFailureDoesNotUndoRevocation() throws Exception {
		String email = newEmail();
		verifiedAccount(email);
		var original = login(email, PASSWORD).andExpect(status().isOk()).andReturn();
		String bearer = "Bearer " + accessToken(original);
		var json = new JsonMapper();
		String nextPassword = "replacement password with trailing space ";
		String correct = json.writeValueAsString(java.util.Map.of("currentPassword", PASSWORD, "newPassword", nextPassword));
		String wrong = json.writeValueAsString(java.util.Map.of("currentPassword", "wrong password", "newPassword", nextPassword));

		staffPost("/api/customer/password", bearer, wrong).andExpect(status().isBadRequest());
		assertThat(passwordChanges.await(email, 250)).isNull();

		transactions.executeWithoutResult(tx -> {
			try {
				staffPost("/api/customer/password", bearer, correct).andExpect(status().isNoContent());
				tx.setRollbackOnly();
			} catch (Exception failure) {
				throw new IllegalStateException(failure);
			}
		});
		assertThat(passwordChanges.await(email, 250)).isNull();
		bearerGet("/api/auth/me", accessToken(original)).andExpect(status().isOk());

		passwordChanges.failing.add(email);
		Instant before = Instant.now();
		staffPost("/api/customer/password", bearer, correct).andExpect(status().isNoContent());
		var notice = passwordChanges.await(email, 5000);
		assertThat(notice).isNotNull();
		assertThat(notice.version()).isEqualTo(1L);
		assertThat(notice.changedAt()).isBetween(before, Instant.now());
		bearerGet("/api/auth/me", accessToken(original)).andExpect(status().isUnauthorized());
		refresh(assertRefreshCookie(original)).andExpect(status().isUnauthorized());
		login(email, nextPassword).andExpect(status().isOk());
	}

	@Test
	void customerManagementScopesStaffStatusChangesAndRevokesAccess() throws Exception {
		var owner = signInAsOwner();
		String email = newEmail();
		long id = verifiedAccount(email);
		var signedIn = login(email, PASSWORD).andExpect(status().isOk()).andReturn();
		String token = accessToken(signedIn);
		String path = "/api/admin/customers";
		bearerGet(path, token).andExpect(status().isForbidden());
		bearerGet("/api/customer/profile", owner.token()).andExpect(status().isForbidden());
		bearerGet(path + "?query=" + email + "&verification=VERIFIED", owner.token())
				.andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(id))
				.andExpect(jsonPath("$.items[0].registeredAt").isNotEmpty());
		mvc.perform(withCsrf(patch(path + "/" + owner.id() + "/status")).header("Authorization", owner.authorization())
				.contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":false}")).andExpect(status().isNotFound());
		try {
			mvc.perform(withCsrf(patch(path + "/" + id + "/status")).header("Authorization", owner.authorization())
					.contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":false}")).andExpect(status().isNoContent());
			bearerGet("/api/auth/me", token).andExpect(status().isUnauthorized());
			refresh(assertRefreshCookie(signedIn)).andExpect(status().isUnauthorized());
			assertThat(jdbc.sql("SELECT actor_id FROM public.customer_status_changes WHERE customer_id = :id")
					.param("id", id).query(Long.class).single()).isEqualTo(owner.id());
		} finally {
			jdbc.sql("DELETE FROM public.customer_status_changes WHERE customer_id = :id").param("id", id).update();
		}
	}

	@Test
	void customerOwnershipAndConcurrentAddressUpdatesKeepOneDefault() throws Exception {
		String first = newEmail();
		long ownerId = verifiedAccount(first);
		String other = newEmail();
		long otherId = verifiedAccount(other);
		var login = login(first, PASSWORD).andExpect(status().isOk()).andReturn();
		String bearer = "Bearer " + accessToken(login);
		String otherToken = accessToken(login(other, PASSWORD).andExpect(status().isOk()).andReturn());
		mvc.perform(withCsrf(put("/api/customer/profile")).header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"Updated Customer\",\"contactNumber\":\"9876543210\",\"accountId\":" + otherId + "}"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Updated Customer"));
		bearerGet("/api/customer/profile", otherToken).andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Customer"));
		String address = """
				{"label":"Home","recipientName":"Recipient","contactNumber":"9876543210","line1":"House 12",
				"locality":"Nashik","district":"Nashik","state":"Maharashtra","pinCode":"422001"}
				""";
		String path = "/api/customer/addresses";
		try (var workers = Executors.newFixedThreadPool(2)) {
			var start = new CountDownLatch(1);
			java.util.concurrent.Callable<Long> create = () -> {
				if (!start.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Address race did not start");
				var response = staffPost(path, bearer, address).andExpect(status().isCreated()).andReturn();
				return new JsonMapper().readTree(response.getResponse().getContentAsString()).get("id").asLong();
			};
			var a = workers.submit(create);
			var b = workers.submit(create);
			start.countDown();
			long aId = a.get(15, TimeUnit.SECONDS);
			long bId = b.get(15, TimeUnit.SECONDS);
			assertThat(jdbc.sql("SELECT count(*) FROM public.customer_addresses WHERE customer_id = :owner AND is_default")
					.param("owner", ownerId).query(Long.class).single()).isEqualTo(1);
			bearerGet(path, otherToken).andExpect(status().isOk()).andExpect(content().json("[]"));
			mvc.perform(withCsrf(put(path + "/" + aId)).header("Authorization", "Bearer " + otherToken)
					.contentType(MediaType.APPLICATION_JSON).content(address)).andExpect(status().isNotFound());
			mvc.perform(withCsrf(put(path + "/" + aId + "/default")).header("Authorization", "Bearer " + otherToken))
					.andExpect(status().isNotFound());
			mvc.perform(withCsrf(delete(path + "/" + aId)).header("Authorization", "Bearer " + otherToken))
					.andExpect(status().isNotFound());
			mvc.perform(withCsrf(put(path + "/" + aId + "/default")).header("Authorization", bearer)).andExpect(status().isNoContent());
			mvc.perform(withCsrf(delete(path + "/" + aId)).header("Authorization", bearer)).andExpect(status().isNoContent());
			bearerGet(path, accessToken(login)).andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(bId))
					.andExpect(jsonPath("$[0].isDefault").value(true));
		}
	}

	@Test
	void customerPasswordsChangeAndResetRevokeSessionsAndRejectReusedOrExpiredLinks() throws Exception {
		String email = newEmail();
		long id = verifiedAccount(email);
		var original = login(email, PASSWORD).andExpect(status().isOk()).andReturn();
		String replacement = "a changed password with spaces ";
		String changedBody = new JsonMapper().writeValueAsString(java.util.Map.of("currentPassword", PASSWORD, "newPassword", replacement));
		staffPost("/api/customer/password", "Bearer " + accessToken(original), changedBody).andExpect(status().isNoContent());
		bearerGet("/api/auth/me", accessToken(original)).andExpect(status().isUnauthorized());
		refresh(assertRefreshCookie(original)).andExpect(status().isUnauthorized());
		var changed = login(email, replacement).andExpect(status().isOk()).andReturn();

		mvc.perform(post("/api/auth/forgot-password").contentType(MediaType.APPLICATION_JSON)
				.content(new JsonMapper().writeValueAsString(java.util.Map.of("email", email))))
				.andExpect(status().isForbidden());
		var accepted = requestPasswordReset(email);
		assertThat(accepted).isEqualTo(requestPasswordReset(newEmail()));
		String expired = resets.awaitToken(email);
		jdbc.sql("""
				UPDATE public.customer_password_resets SET issued_at = clock_timestamp() - interval '40 minutes',
				    expires_at = clock_timestamp() - interval '10 minutes' WHERE customer_id = :id
				""").param("id", id).update();
		String newPassword = "the recovered secret password ";
		submitPasswordReset(expired, newPassword).andExpect(status().isBadRequest());
		requestPasswordReset(email);
		String token = resets.awaitToken(email);
		submitPasswordReset(expired, newPassword).andExpect(status().isBadRequest());
		var start = new CountDownLatch(1);
		try (var workers = Executors.newFixedThreadPool(2)) {
			java.util.concurrent.Callable<Integer> reset = () -> {
				if (!start.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Reset race did not start");
				return submitPasswordReset(token, newPassword).andReturn().getResponse().getStatus();
			};
			var first = workers.submit(reset);
			var second = workers.submit(reset);
			start.countDown();
			assertThat(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)))
					.containsExactlyInAnyOrder(204, 400);
		}
		submitPasswordReset(token, newPassword).andExpect(status().isBadRequest());
		bearerGet("/api/auth/me", accessToken(changed)).andExpect(status().isUnauthorized());
		refresh(assertRefreshCookie(changed)).andExpect(status().isUnauthorized());
		login(email, replacement).andExpect(status().isUnauthorized());
		login(email, newPassword).andExpect(status().isOk());
	}

	private String requestPasswordReset(String email) throws Exception {
		return mvc.perform(withCsrf(post("/api/auth/forgot-password")).contentType(MediaType.APPLICATION_JSON)
				.content(new JsonMapper().writeValueAsString(java.util.Map.of("email", email))))
				.andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
	}

	private ResultActions submitPasswordReset(String token, String password) throws Exception {
		return mvc.perform(withCsrf(post("/api/auth/reset-password")).contentType(MediaType.APPLICATION_JSON)
				.content(new JsonMapper().writeValueAsString(java.util.Map.of("token", token, "newPassword", password))));
	}

	static class CapturingInvitations implements AdminInvitationSender {
		private final JdbcClient jdbc;
		private final ConcurrentHashMap<String, BlockingQueue<URI>> links = new ConcurrentHashMap<>();

		CapturingInvitations(JdbcClient jdbc) {
			this.jdbc = jdbc;
		}

		@Override
		public void send(String recipient, URI link) {
			Boolean committed = jdbc.sql("""
					SELECT EXISTS(SELECT 1 FROM admin_invitations i JOIN customer_accounts a ON a.id = i.account_id
						WHERE a.email = :email AND a.role = 'ADMIN' AND NOT a.enabled)
					""").param("email", recipient).query(Boolean.class).single();
			if (committed) links.computeIfAbsent(recipient, ignored -> new LinkedBlockingQueue<>()).add(link);
		}

		String awaitToken(String email) throws Exception {
			URI link = links.computeIfAbsent(email, ignored -> new LinkedBlockingQueue<>()).poll(10, TimeUnit.SECONDS);
			assertThat(link).as("invitation delivered after commit").isNotNull();
			assertThat(link.getPath()).isEqualTo("/accept-invitation");
			return link.getFragment();
		}
	}

	@TestComponent
	@RestController
	static class AuthorizationFixture {
		@GetMapping({"/api/customer/test-authorization", "/api/admin/test-authorization",
				"/api/admin/accounts/test-authorization"})
		String authorization() {
			return "allowed";
		}
	}

	static class CapturingSender implements VerificationEmailSender {
		private final ConcurrentHashMap<String, BlockingQueue<URI>> links = new ConcurrentHashMap<>();
		private final JdbcClient jdbc;

		CapturingSender(JdbcClient jdbc) {
			this.jdbc = jdbc;
		}

		@Override
		public void send(String recipient, URI link) {
			byte[] hash;
			try {
				hash = MessageDigest.getInstance("SHA-256")
						.digest(link.getFragment().getBytes(StandardCharsets.US_ASCII));
			} catch (java.security.NoSuchAlgorithmException impossible) {
				throw new IllegalStateException(impossible);
			}
			jdbc.sql("""
					SELECT token.account_id FROM email_verification_tokens token
					JOIN customer_accounts account ON account.id = token.account_id
					WHERE account.email = :email AND token.token_hash = :hash
					""").param("email", recipient).param("hash", hash).query(Long.class).single();
			links.computeIfAbsent(recipient, ignored -> new LinkedBlockingQueue<>()).add(link);
		}

		URI awaitLink(String email) throws Exception {
			URI link = links.computeIfAbsent(email, ignored -> new LinkedBlockingQueue<>()).poll(10, TimeUnit.SECONDS);
			assertThat(link).as("a verification email for a committed token").isNotNull();
			return link;
		}

		boolean hasLink(String email) {
			return links.containsKey(email);
		}
	}

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry properties) {
		properties.add("app.auth.mail-from", () -> "orders@example.test");
		if (!"true".equals(System.getenv("ORDER_TEST_USE_LOCAL_MAILPIT"))) {
			properties.add("app.orders.staff-recipients", () -> "staff-orders@example.test");
		}
		byte[] signingKey = new byte[32];
		new SecureRandom().nextBytes(signingKey);
		String encodedKey = Base64.getEncoder().encodeToString(signingKey);
		properties.add("app.auth.jwt.signing-key", () -> encodedKey);
		properties.add("app.auth.jwt.issuer", () -> ISSUER);
		properties.add("app.auth.jwt.audience", () -> AUDIENCE);
		for (String prefix : new String[] {"spring.datasource.", "spring.liquibase."}) {
			properties.add(prefix + "url", () -> System.getenv("REGISTRATION_TEST_DB_URL"));
			properties.add(prefix + (prefix.equals("spring.liquibase.") ? "user" : "username"),
					() -> System.getenv("REGISTRATION_TEST_DB_USER"));
			properties.add(prefix + "password", () -> System.getenv().getOrDefault("REGISTRATION_TEST_DB_PASSWORD", ""));
		}
	}

	@Test
	void verifiedLoginUsesTheExactPasswordAndTokenIdentifiesTheCustomer() throws Exception {
		String email = newEmail();
		long id = verifiedAccount(email);

		var response = login(" " + email.toUpperCase(Locale.ROOT) + " ", PASSWORD)
				.andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
				.andReturn();
		assertRefreshCookie(response);
		String token = new JsonMapper().readTree(response.getResponse().getContentAsString())
				.get("accessToken").asText();
		var jwt = jwtDecoder.decode(token);
		assertThat(jwt.getSubject()).isEqualTo(Long.toString(id));
		assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt())).isEqualTo(Duration.ofMinutes(15));
		assertThat(jwt.getClaimAsString("iss")).isEqualTo(ISSUER);
		assertThat(jwt.getAudience()).containsExactly(AUDIENCE);
		mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
				.andExpect(status().isOk())
				.andExpect(content().json("""
						{"id":%d,"name":"Customer","email":"%s","role":"CUSTOMER"}
						""".formatted(id, email), org.springframework.test.json.JsonCompareMode.STRICT))
				.andExpect(header().doesNotExist("Set-Cookie"));
	}

	@Test
	void customerAndAdminAuthorizationUsesCurrentRoleAndRejectsStaleCredentials() throws Exception {
		String email = newEmail();
		long id = verifiedAccount(email);
		MvcResult customer = login(email, PASSWORD).andExpect(status().isOk()).andReturn();
		String customerToken = accessToken(customer);
		Cookie customerRefresh = assertRefreshCookie(customer);
		String legacy = signedToken(id, ISSUER, AUDIENCE, Instant.now(), Instant.now().plusSeconds(900));
		bearerGet("/api/auth/me", legacy).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("CUSTOMER"));
		bearerGet("/api/customer/test-authorization", customerToken).andExpect(status().isOk());
		bearerGet("/api/admin/test-authorization", customerToken).andExpect(status().isForbidden());
		mvc.perform(get("/api/admin/test-authorization")).andExpect(status().isUnauthorized());

		jdbc.sql("UPDATE customer_accounts SET role = 'ADMIN' WHERE id = :id").param("id", id).update();
		bearerGet("/api/auth/me", customerToken).andExpect(status().isUnauthorized());
		bearerGet("/api/admin/test-authorization", legacy).andExpect(status().isUnauthorized());
		refresh(customerRefresh).andExpect(status().isUnauthorized());

		MvcResult admin = login(email, PASSWORD).andExpect(status().isOk()).andReturn();
		String adminToken = accessToken(admin);
		bearerGet("/api/auth/me", adminToken).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("ADMIN"));
		bearerGet("/api/admin/test-authorization", adminToken).andExpect(status().isOk());
		bearerGet("/api/admin/accounts/test-authorization", adminToken).andExpect(status().isForbidden());
		bearerGet("/api/customer/test-authorization", adminToken).andExpect(status().isForbidden());
		var refreshed = refresh(assertRefreshCookie(admin)).andExpect(status().isOk()).andReturn();
		bearerGet("/api/auth/me", accessToken(refreshed)).andExpect(status().isOk())
				.andExpect(jsonPath("$.role").value("ADMIN"));
	}

	@Test
	void disabledAccountCannotLogInUseItsOldJwtOrRefreshAfterReenablement() throws Exception {
		String email = newEmail();
		long id = verifiedAccount(email);
		MvcResult loggedIn = login(email, PASSWORD).andExpect(status().isOk()).andReturn();
		jdbc.sql("UPDATE customer_accounts SET enabled = FALSE WHERE id = :id").param("id", id).update();

		login(email, PASSWORD).andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.detail").value("Authentication failed."));
		bearerGet("/api/auth/me", accessToken(loggedIn)).andExpect(status().isUnauthorized());
		refresh(assertRefreshCookie(loggedIn)).andExpect(status().isUnauthorized());

		jdbc.sql("UPDATE customer_accounts SET enabled = TRUE WHERE id = :id").param("id", id).update();
		bearerGet("/api/auth/me", accessToken(loggedIn)).andExpect(status().isUnauthorized());
		refresh(assertRefreshCookie(loggedIn)).andExpect(status().isUnauthorized());
		login(email, PASSWORD).andExpect(status().isOk());
	}

	@Test
	void disabledCustomerCannotVerifyUntilReenabled() throws Exception {
		String email = newEmail();
		register(email);
		String token = sender.awaitLink(email).getFragment();
		jdbc.sql("UPDATE customer_accounts SET enabled = FALSE WHERE normalized_email = :email")
				.param("email", email).update();
		assertThat(verify(token, PASSWORD)).isEqualTo(400);
		assertThat(isVerified(email)).isFalse();

		jdbc.sql("UPDATE customer_accounts SET enabled = TRUE WHERE normalized_email = :email")
				.param("email", email).update();
		assertThat(verify(token, PASSWORD)).isEqualTo(204);
	}

	@Test
	void registrationIgnoresInjectedPrivilegeFields() throws Exception {
		String email = newEmail();
		mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content("""
				{"name":"Customer","email":"%s","password":"%s","role":"SUPER_ADMIN","enabled":false}
				""".formatted(email, PASSWORD))).andExpect(status().isAccepted());
		assertThat(jdbc.sql("SELECT role, enabled FROM customer_accounts WHERE email = :email")
				.param("email", email).query().singleRow())
				.containsEntry("role", "CUSTOMER").containsEntry("enabled", true);
	}

	@Test
	void provisioningRejectsExistingEmailAndCreatesExactlyOneSuperAdminUnderContention() throws Exception {
		String existing = newEmail();
		verifiedAccount(existing);
		assertThat(provisioning.provision("Owner", existing.toUpperCase(Locale.ROOT), PASSWORD))
				.isEqualTo(SuperAdminProvisioningService.Outcome.ALREADY_EXISTS);
		assertThat(provisioning.provision("Owner", newEmail(), "too short"))
				.isEqualTo(SuperAdminProvisioningService.Outcome.INVALID_PASSWORD);
		assertThat(provisioning.provision(" ", newEmail(), PASSWORD))
				.isEqualTo(SuperAdminProvisioningService.Outcome.INVALID_NAME);
		assertThat(provisioning.provision("Owner", "invalid-email", PASSWORD))
				.isEqualTo(SuperAdminProvisioningService.Outcome.INVALID_EMAIL);

		String first = newEmail();
		String second = newEmail();
		var start = new CountDownLatch(1);
		try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
			var firstAttempt = executor.submit(() -> { start.await(); return provisioning.provision("Owner", first, PASSWORD); });
			var secondAttempt = executor.submit(() -> { start.await(); return provisioning.provision("Owner", second, PASSWORD); });
			start.countDown();
			assertThat(List.of(firstAttempt.get(20, TimeUnit.SECONDS), secondAttempt.get(20, TimeUnit.SECONDS)))
					.containsExactlyInAnyOrder(SuperAdminProvisioningService.Outcome.CREATED,
							SuperAdminProvisioningService.Outcome.ALREADY_EXISTS);
		}
		String owner = jdbc.sql("SELECT email FROM customer_accounts WHERE role = 'SUPER_ADMIN'")
				.query(String.class).single();
		testOwner = owner;
		assertThat(owner).isIn(first, second);
		assertThat(provisioning.provision("Another owner", newEmail(), PASSWORD))
				.isEqualTo(SuperAdminProvisioningService.Outcome.ALREADY_EXISTS);

		MvcResult signedIn = login(owner, PASSWORD).andExpect(status().isOk()).andReturn();
		String token = accessToken(signedIn);
		bearerGet("/api/auth/me", token).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("SUPER_ADMIN"));
		bearerGet("/api/admin/test-authorization", token).andExpect(status().isOk());
		bearerGet("/api/admin/accounts/test-authorization", token).andExpect(status().isOk());
		bearerGet("/api/customer/test-authorization", token).andExpect(status().isForbidden());
		MvcResult refreshed = refresh(assertRefreshCookie(signedIn)).andExpect(status().isOk()).andReturn();
		bearerGet("/api/auth/me", accessToken(refreshed)).andExpect(status().isOk())
				.andExpect(jsonPath("$.role").value("SUPER_ADMIN"));
		Cookie rotated = assertRefreshCookie(refreshed);
		mvc.perform(withCsrf(post("/api/auth/logout")).cookie(rotated)).andExpect(status().isNoContent());
		refresh(rotated).andExpect(status().isUnauthorized());
	}

	private record Owner(long id, String token) {
		String authorization() { return "Bearer " + token; }
	}

	private Owner signInAsOwner() throws Exception {
		testOwner = newEmail();
		assertThat(provisioning.provision("Test owner", testOwner, PASSWORD))
				.isEqualTo(SuperAdminProvisioningService.Outcome.CREATED);
		long id = jdbc.sql("SELECT id FROM customer_accounts WHERE email = :email")
				.param("email", testOwner).query(Long.class).single();
		return new Owner(id, accessToken(login(testOwner, PASSWORD).andExpect(status().isOk()).andReturn()));
	}

	private long inviteAdmin(Owner owner, String email) throws Exception {
		var created = staffPost("/api/admin/accounts", owner.authorization(), """
				{"name":"New staff","email":"%s"}
				""".formatted(email)).andExpect(status().isCreated()).andReturn();
		return new JsonMapper().readTree(created.getResponse().getContentAsString()).get("id").asLong();
	}

	@Test
	void administratorManagementRejectsUnauthorizedActorsAndOwnerTargets() throws Exception {
		var owner = signInAsOwner();
		String path = "/api/admin/accounts";
		mvc.perform(get(path)).andExpect(status().isUnauthorized());
		mvc.perform(withCsrf(post(path)).contentType(MediaType.APPLICATION_JSON).content("{}"))
				.andExpect(status().isUnauthorized());
		setAdministratorEnabled(owner, owner.id(), false).andExpect(status().isNotFound());

		String email = newEmail();
		inviteAdmin(owner, email);
		acceptAdmin(invitations.awaitToken(email)).andExpect(status().isNoContent());
		String adminToken = accessToken(login(email, PASSWORD).andExpect(status().isOk()).andReturn());
		bearerGet(path, adminToken).andExpect(status().isForbidden());
		staffPost(path, "Bearer " + adminToken, "{}").andExpect(status().isForbidden());
	}

	@Test
	void administratorInvitationsRejectDuplicatesAndEnforceExpiryCooldownAndReuse() throws Exception {
		var owner = signInAsOwner();
		String path = "/api/admin/accounts";
		String email = newEmail();
		long id = inviteAdmin(owner, email);
		String expired = invitations.awaitToken(email);
		staffPost(path, owner.authorization(), """
				{"name":"Duplicate","email":"%s"}
				""".formatted(email.toUpperCase(Locale.ROOT))).andExpect(status().isConflict());
		mvc.perform(get(path).header("Authorization", owner.authorization()).param("query", email).param("status", "PENDING")
				.param("size", "1").param("sort", "email").param("direction", "desc"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
				.andExpect(jsonPath("$.items[0].id").value(id)).andExpect(jsonPath("$.items[0].status").value("PENDING"));
		mvc.perform(get(path).header("Authorization", owner.authorization()).param("query", email).param("page", "1")
				.param("size", "1")).andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
		mvc.perform(get(path).header("Authorization", owner.authorization()).param("sort", "password_hash"))
				.andExpect(status().isBadRequest());
		login(email, PASSWORD).andExpect(status().isUnauthorized());
		staffPost(path + "/" + id + "/resend", owner.authorization(), "{}").andExpect(status().isTooManyRequests());
		jdbc.sql("""
				UPDATE admin_invitations SET issued_at = clock_timestamp() - INTERVAL '25 hours',
					expires_at = clock_timestamp() - INTERVAL '1 hour' WHERE account_id = :id
				""").param("id", id).update();
		acceptAdmin(expired).andExpect(status().isBadRequest());
		staffPost(path + "/" + id + "/resend", owner.authorization(), "{}").andExpect(status().isNoContent());
		String replacement = invitations.awaitToken(email);
		mvc.perform(post("/api/auth/accept-admin-invitation").contentType(MediaType.APPLICATION_JSON)
				.header("Authorization", owner.authorization()).content("{}")).andExpect(status().isForbidden());
		acceptAdmin(replacement).andExpect(status().isNoContent());
		acceptAdmin(replacement).andExpect(status().isBadRequest());
	}

	@Test
	void concurrentInvitationAcceptanceActivatesExactlyOneAccountAndConsumesTheToken() throws Exception {
		var owner = signInAsOwner();
		String email = newEmail();
		long id = inviteAdmin(owner, email);
		String token = invitations.awaitToken(email);
		var ready = new CountDownLatch(2);
		var start = new CountDownLatch(1);
		java.util.concurrent.Callable<Integer> accept = () -> {
			ready.countDown();
			if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Acceptance did not start");
			return acceptAdmin(token).andReturn().getResponse().getStatus();
		};
		try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
			var first = executor.submit(accept);
			var second = executor.submit(accept);
			assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
			start.countDown();
			assertThat(List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS)))
					.containsExactlyInAnyOrder(204, 400);
		}
		assertThat(jdbc.sql("""
				SELECT role, enabled, email_verified_at IS NOT NULL AS verified
				FROM customer_accounts WHERE id = :id
				""").param("id", id).query().singleRow())
				.containsEntry("role", "ADMIN").containsEntry("enabled", true).containsEntry("verified", true);
		assertThat(jdbc.sql("SELECT count(*) FROM admin_invitations WHERE account_id = :id")
				.param("id", id).query(Long.class).single()).isZero();
		login(email, PASSWORD).andExpect(status().isOk());
	}

	@Test
	void disablingAnAdministratorRevokesTheirSessionAndReenablingAllowsFreshLogin() throws Exception {
		var owner = signInAsOwner();
		String email = newEmail();
		long id = inviteAdmin(owner, email);
		acceptAdmin(invitations.awaitToken(email)).andExpect(status().isNoContent());
		var loggedIn = login(email, PASSWORD).andExpect(status().isOk()).andReturn();
		var adminToken = accessToken(loggedIn);
		setAdministratorEnabled(owner, id, false).andExpect(status().isNoContent());
		bearerGet("/api/auth/me", adminToken).andExpect(status().isUnauthorized());
		refresh(assertRefreshCookie(loggedIn)).andExpect(status().isUnauthorized());
		login(email, PASSWORD).andExpect(status().isUnauthorized());
		setAdministratorEnabled(owner, id, true).andExpect(status().isNoContent());
		login(email, PASSWORD).andExpect(status().isOk());
	}

	private ResultActions setAdministratorEnabled(Owner owner, long id, boolean enabled) throws Exception {
		return mvc.perform(withCsrf(patch("/api/admin/accounts/" + id + "/status"))
				.header("Authorization", owner.authorization()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"enabled\":" + enabled + "}"));
	}


	@Test
	void shoppingCartKeepsOwnershipAndRevalidatesPriceInventoryAndDelivery() throws Exception {
		var owner = signInAsOwner();
		long product = createdProduct(owner.authorization());
		String path = "/api/customer/cart";
		String email = newEmail();
		long customer = verifiedAccount(email);
		String token = accessToken(login(email, PASSWORD).andExpect(status().isOk()).andReturn());
		String bearer = "Bearer " + token;
		String item = path + "/items/" + product;
		try {
			jdbc.sql("UPDATE public.products SET active = true, stock_quantity = 10 WHERE id = :id").param("id", product).update();
			bearerGet(path, owner.token()).andExpect(status().isForbidden());
			mvc.perform(get(path)).andExpect(status().isUnauthorized());
			bearerGet("/api/admin/serviceable-pins", token).andExpect(status().isForbidden());
			staffPost(item, bearer, "{\"quantity\":1.5}").andExpect(status().isBadRequest());
			staffPost(item, bearer, "{\"quantity\":11}").andExpect(status().isConflict())
					.andExpect(jsonPath("$.code").value("AVAILABILITY_CHANGED"));
			var start = new CountDownLatch(1);
			try (var workers = Executors.newFixedThreadPool(2)) {
				java.util.concurrent.Callable<Void> add = () -> {
					if (!start.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("cart race did not start");
					staffPost(item, bearer, "{\"quantity\":2}").andExpect(status().isOk());
					return null;
				};
				var a = workers.submit(add);
				var b = workers.submit(add);
				start.countDown();
				a.get(15, TimeUnit.SECONDS);
				b.get(15, TimeUnit.SECONDS);
			}
			bearerGet(path, token).andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
					.andExpect(jsonPath("$.count").value(4)).andExpect(jsonPath("$.totalPaise").value(35800))
					.andExpect(jsonPath("$.items[0].stockQuantity").value(10));
			jdbc.sql("UPDATE public.products SET price_paise = 9000 WHERE id = :id").param("id", product).update();
			bearerGet(path, token).andExpect(jsonPath("$.items[0].priceChanged").value(true)).andExpect(jsonPath("$.valid").value(false));
			mvc.perform(withCsrf(put(item)).header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
					.content("{\"quantity\":4,\"expectedPricePaise\":8950}")).andExpect(status().isConflict());
			mvc.perform(withCsrf(put(item)).header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
					.content("{\"quantity\":4,\"expectedPricePaise\":9000}")).andExpect(status().isOk())
					.andExpect(jsonPath("$.totalPaise").value(36000));
			String other = newEmail();
			verifiedAccount(other);
			String otherToken = accessToken(login(other, PASSWORD).andExpect(status().isOk()).andReturn());
			bearerGet(path, otherToken).andExpect(jsonPath("$.count").value(0));
			String address = """
					{"label":"Home","recipientName":"Recipient","contactNumber":"9876543210","line1":"House 1",
					"locality":"Nashik","district":"Nashik","state":"Maharashtra","pinCode":"422009"}
					""";
			var created = staffPost("/api/customer/addresses", bearer, address).andExpect(status().isCreated()).andReturn();
			long addressId = new JsonMapper().readTree(created.getResponse().getContentAsString()).get("id").asLong();
			String checkout = "/api/customer/checkout?addressId=" + addressId;
			bearerGet(checkout, otherToken).andExpect(status().isNotFound());
			bearerGet(checkout, token).andExpect(jsonPath("$.ready").value(false));
			staffPost("/api/admin/serviceable-pins", owner.authorization(), "{\"pinCode\":\"422009\"}").andExpect(status().isCreated());
			bearerGet("/api/customer/checkout", token).andExpect(jsonPath("$.ready").value(true))
					.andExpect(jsonPath("$.selectedAddressId").value(addressId)).andExpect(jsonPath("$.totalPaise").value(36000))
					.andExpect(jsonPath("$.deliveryPaise").value(0));
			bearerGet(checkout, token).andExpect(jsonPath("$.ready").value(true));
			jdbc.sql("UPDATE public.products SET stock_quantity = 1 WHERE id = :id").param("id", product).update();
			bearerGet(checkout, token).andExpect(jsonPath("$.ready").value(false))
					.andExpect(jsonPath("$.cart.items[0].active").value(true));
			jdbc.sql("UPDATE public.products SET active = false WHERE id = :id").param("id", product).update();
			bearerGet(checkout, token).andExpect(jsonPath("$.ready").value(false))
					.andExpect(jsonPath("$.cart.items[0].active").value(false))
					.andExpect(jsonPath("$.cart.items[0].quantity").value(4));
		} finally {
			jdbc.sql("DELETE FROM public.customer_cart_items WHERE customer_id = :id").param("id", customer).update();
			jdbc.sql("DELETE FROM public.serviceable_pins WHERE pin_code = '422009'").update();
			deleteTestProduct(product);
		}
	}

	@Test
	void orderPlacementIsAtomicAndIdempotentAndCancellationRestoresOnce() throws Exception {
		var staff = signInAsOwner();
		long product = createdProduct(staff.authorization());
		jdbc.sql("UPDATE public.products SET active = true, stock_quantity = 1 WHERE id = :id").param("id", product).update();
		staffPost("/api/admin/serviceable-pins", staff.authorization(), "{\"pinCode\":\"422009\"}").andExpect(status().isCreated());
		var one = orderBuyer(product);
		var two = orderBuyer(product);
		try {
			bearerGet("/api/admin/orders", one.token()).andExpect(status().isForbidden());
			bearerGet("/api/customer/orders", staff.token()).andExpect(status().isForbidden());
			jdbc.sql("ALTER TABLE public.order_items ADD CONSTRAINT test_order_rollback CHECK (quantity <> 1)").update();
			try {
				placeOrder(one, one.revision()).andExpect(status().isInternalServerError());
				bearerGet("/api/customer/cart", one.token()).andExpect(jsonPath("$.count").value(1));
				assertThat(orderStock(product)).isEqualTo(1);
			} finally {
				jdbc.sql("ALTER TABLE public.order_items DROP CONSTRAINT test_order_rollback").update();
			}
			var start = new CountDownLatch(1);
			MvcResult first;
			MvcResult second;
			try (var workers = Executors.newFixedThreadPool(2)) {
				var a = workers.submit(() -> { start.await(); return placeOrder(one, one.revision()).andReturn(); });
				var b = workers.submit(() -> { start.await(); return placeOrder(two, two.revision()).andReturn(); });
				start.countDown();
				first = a.get(15, TimeUnit.SECONDS);
				second = b.get(15, TimeUnit.SECONDS);
			}
			assertThat(List.of(first.getResponse().getStatus(), second.getResponse().getStatus())).containsExactlyInAnyOrder(200, 409);
			var winner = first.getResponse().getStatus() == 200 ? one : two;
			var loser = winner == one ? two : one;
			String original = (winner == one ? first : second).getResponse().getContentAsString();
			long id = new JsonMapper().readTree(original).get("summary").get("id").asLong();
			assertThat(orderStock(product)).isZero();
			assertThat(orderMail.committed.poll(5, TimeUnit.SECONDS)).isEqualTo("PLACED");
			bearerGet("/api/customer/cart", winner.token()).andExpect(jsonPath("$.count").value(0));
			bearerGet("/api/customer/cart", loser.token()).andExpect(jsonPath("$.count").value(1));
			placeOrder(winner, winner.revision()).andExpect(status().isOk()).andExpect(jsonPath("$.summary.id").value(id));
			assertThat(orderMail.committed.poll(250, TimeUnit.MILLISECONDS)).isNull();
			placeOrder(winner, "0".repeat(64)).andExpect(status().isConflict());
			bearerGet("/api/customer/orders/" + id, loser.token()).andExpect(status().isNotFound());
			jdbc.sql("UPDATE public.products SET name = 'Changed', price_paise = 9900 WHERE id = :id").param("id", product).update();
			jdbc.sql("UPDATE public.customer_addresses SET line1 = 'Changed' WHERE id = :id").param("id", winner.address()).update();
			bearerGet("/api/customer/orders/" + id, winner.token()).andExpect(jsonPath("$.summary.totalPaise").value(8950))
					.andExpect(jsonPath("$.address.line1").value("House 1")).andExpect(jsonPath("$.items[0].name").value("Test packet"));
			String statusUrl = "/api/admin/orders/" + id + "/status";
			mvc.perform(withCsrf(patch(statusUrl)).header("Authorization", staff.authorization()).contentType(MediaType.APPLICATION_JSON)
					.content("{\"expectedStatus\":\"PLACED\",\"status\":\"DELIVERED\",\"cashCollected\":true}"))
					.andExpect(status().isConflict());
			String cancel = "/api/customer/orders/" + id + "/cancel";
			for (int expected : List.of(200, 409)) {
				mvc.perform(withCsrf(patch(cancel)).header("Authorization", "Bearer " + winner.token())
						.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Plans changed\"}"))
						.andExpect(status().is(expected));
			}
			assertThat(orderStock(product)).isEqualTo(1);
			assertThat(jdbc.sql("SELECT count(*) FROM public.stock_movements WHERE product_id = :id")
					.param("id", product).query(Long.class).single()).isEqualTo(2L);
			assertThat(orderMail.committed.poll(5, TimeUnit.SECONDS)).isEqualTo("CANCELLED");
			bearerGet("/api/customer/checkout", loser.token()).andExpect(jsonPath("$.ready").value(false));
			mvc.perform(withCsrf(put("/api/customer/cart/items/" + product)).header("Authorization", "Bearer " + loser.token())
					.contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":1,\"expectedPricePaise\":9900}"))
					.andExpect(status().isOk());
			var reviewed = bearerGet("/api/customer/checkout", loser.token()).andExpect(jsonPath("$.ready").value(true)).andReturn();
			String newRevision = new JsonMapper().readTree(reviewed.getResponse().getContentAsString()).get("revision").asString();
			var placed = placeOrder(loser, newRevision).andExpect(status().isOk()).andReturn();
			long deliveryId = new JsonMapper().readTree(placed.getResponse().getContentAsString()).get("summary").get("id").asLong();
			assertThat(orderMail.committed.poll(5, TimeUnit.SECONDS)).isEqualTo("PLACED");
			var states = List.of("PLACED", "CONFIRMED", "PREPARING", "OUT_FOR_DELIVERY", "DELIVERED");
			for (int step = 1; step < states.size(); step++) {
				String body = new JsonMapper().writeValueAsString(java.util.Map.of("expectedStatus", states.get(step - 1),
						"status", states.get(step), "cashCollected", true));
				mvc.perform(withCsrf(patch("/api/admin/orders/" + deliveryId + "/status")).header("Authorization", staff.authorization())
						.contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
			}
			assertThat(orderMail.committed.poll(5, TimeUnit.SECONDS)).isEqualTo("DELIVERED");
			bearerGet("/api/customer/orders/" + deliveryId, loser.token())
					.andExpect(jsonPath("$.summary.paymentStatus").value("COLLECTED"))
					.andExpect(jsonPath("$.history.length()").value(5));
			assertThat(orderStock(product)).isZero();
		} finally {
			jdbc.sql("DELETE FROM public.order_status_history WHERE order_id IN (SELECT order_id FROM public.order_items WHERE product_id = :id)")
					.param("id", product).update();
			var ids = jdbc.sql("DELETE FROM public.order_items WHERE product_id = :id RETURNING order_id")
					.param("id", product).query(Long.class).list();
			for (long id : ids) jdbc.sql("DELETE FROM public.orders WHERE id = :id").param("id", id).update();
			jdbc.sql("DELETE FROM public.customer_cart_items WHERE product_id = :id").param("id", product).update();
			jdbc.sql("DELETE FROM public.serviceable_pins WHERE pin_code = '422009'").update();
			deleteTestProduct(product);
		}
	}

	@Test
	void administratorDashboardCountsRevenueAndRepeatCustomersFromDeliveredOrdersOnly() throws Exception {
		String email = newEmail();
		long admin = verifiedAccount(email);
		jdbc.sql("UPDATE public.customer_accounts SET role = 'ADMIN' WHERE id = :id").param("id", admin).update();
		String token = accessToken(login(email, PASSWORD).andExpect(status().isOk()).andReturn());
		var json = new JsonMapper();
		String dashboard = "/api/admin/dashboard";
		var baseline = json.readTree(bearerGet(dashboard, token).andExpect(status().isOk()).andReturn()
				.getResponse().getContentAsString()).get("metrics");
		long customer = verifiedAccount(newEmail());
		try {
			for (String state : List.of("PLACED", "CONFIRMED", "PREPARING", "OUT_FOR_DELIVERY",
					"DELIVERED", "DELIVERED", "CANCELLED", "DELIVERY_FAILED")) {
				jdbc.sql("""
						INSERT INTO public.orders (order_number, customer_id, request_key, checkout_revision,
						    address_id, address_snapshot, customer_name, customer_email, status, payment_status, subtotal_paise, total_paise)
						VALUES (concat('GO-', nextval('public.order_numbers')), :customer, :key, 'fixture', 1, '{}',
						    'Test customer', 'customer@example.test', :state, :payment, 9000, 9000)
						""").param("customer", customer).param("key", UUID.randomUUID()).param("state", state)
						.param("payment", state.equals("DELIVERED") ? "COLLECTED" : "PENDING").update();
			}
			bearerGet(dashboard, token).andExpect(status().isOk())
					.andExpect(jsonPath("$.metrics.registeredCustomers").value(baseline.get("registeredCustomers").asLong() + 1))
					.andExpect(jsonPath("$.metrics.totalOrders").value(baseline.get("totalOrders").asLong() + 8))
					.andExpect(jsonPath("$.metrics.awaitingConfirmation").value(baseline.get("awaitingConfirmation").asLong() + 1))
					.andExpect(jsonPath("$.metrics.activeOrders").value(baseline.get("activeOrders").asLong() + 3))
					.andExpect(jsonPath("$.metrics.deliveredOrders").value(baseline.get("deliveredOrders").asLong() + 2))
					.andExpect(jsonPath("$.metrics.cancelledOrders").value(baseline.get("cancelledOrders").asLong() + 1))
					.andExpect(jsonPath("$.metrics.failedOrders").value(baseline.get("failedOrders").asLong() + 1))
					.andExpect(jsonPath("$.metrics.revenuePaise").value(baseline.get("revenuePaise").asLong() + 18000))
					.andExpect(jsonPath("$.metrics.repeatCustomers").value(baseline.get("repeatCustomers").asLong() + 1))
					.andExpect(jsonPath("$.metrics.completedCustomers").value(baseline.get("completedCustomers").asLong() + 1))
					.andExpect(jsonPath("$.recentOrders.length()").value(5));
		} finally {
			jdbc.sql("DELETE FROM public.orders WHERE customer_id = :id").param("id", customer).update();
		}
	}

	@Test
	void failedDeliveryRestocksOnlySellablePacketsOnceAndUpdatesStaffDashboard() throws Exception {
		var staff = signInAsOwner();
		var json = new JsonMapper();
		var dashboard = "/api/admin/dashboard";
		mvc.perform(get(dashboard)).andExpect(status().isUnauthorized());
		var baseline = json.readTree(bearerGet(dashboard, staff.token()).andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString()).get("metrics");
		long product = createdProduct(staff.authorization());
		jdbc.sql("UPDATE public.products SET active = true, stock_quantity = 5 WHERE id = :id").param("id", product).update();
		String sku = jdbc.sql("SELECT sku FROM public.products WHERE id = :id").param("id", product).query(String.class).single();
		staffPost("/api/admin/serviceable-pins", staff.authorization(), "{\"pinCode\":\"422009\"}").andExpect(status().isCreated());
		var buyer = orderBuyer(product);
		bearerGet(dashboard, buyer.token()).andExpect(status().isForbidden());
		staffPost("/api/customer/cart/items/" + product, "Bearer " + buyer.token(), "{\"quantity\":1}").andExpect(status().isOk());
		String revision = json.readTree(bearerGet("/api/customer/checkout", buyer.token()).andReturn()
				.getResponse().getContentAsString()).get("revision").asString();
		orderMail.staffCommitted.clear();
		long id = json.readTree(placeOrder(buyer, revision).andExpect(status().isOk()).andReturn()
				.getResponse().getContentAsString()).get("summary").get("id").asLong();
		String endpoint = "/api/admin/orders/" + id + "/status";
		try {
			assertThat(orderMail.committed.poll(5, TimeUnit.SECONDS)).isEqualTo("PLACED");
			assertThat(orderMail.staffCommitted.poll(5, TimeUnit.SECONDS)).contains("PLACED", sku + ": 2 packet(s)", "INR 179.00");
			placeOrder(buyer, revision).andExpect(jsonPath("$.summary.id").value(id));
			assertThat(orderMail.staffCommitted.poll(250, TimeUnit.MILLISECONDS)).isNull();
			String failed = "{\"expectedStatus\":\"OUT_FOR_DELIVERY\",\"status\":\"DELIVERY_FAILED\",\"reason\":\"Undeliverable address\","
					+ "\"returns\":[{\"sku\":\"" + sku + "\",\"sellable\":1,\"unsellable\":1}]}";
			orderStatus(endpoint, staff.authorization(), failed).andExpect(status().isConflict());
			var steps = List.of("PLACED", "CONFIRMED", "PREPARING", "OUT_FOR_DELIVERY");
			for (int i = 1; i < steps.size(); i++) {
				orderStatus(endpoint, staff.authorization(), "{\"expectedStatus\":\"%s\",\"status\":\"%s\"}"
						.formatted(steps.get(i - 1), steps.get(i))).andExpect(status().isOk());
			}
			orderStatus(endpoint, "Bearer " + buyer.token(), failed).andExpect(status().isForbidden());
			orderStatus(endpoint, staff.authorization(), failed.replace("\"unsellable\":1", "\"unsellable\":0"))
					.andExpect(status().isBadRequest());
			orderStatus(endpoint, staff.authorization(), failed.replace("\"sellable\":1", "\"sellable\":1.5"))
					.andExpect(status().isBadRequest());
			assertThat(orderStock(product)).isEqualTo(3);
			var start = new CountDownLatch(1);
			try (var workers = Executors.newFixedThreadPool(2)) {
				var first = workers.submit(() -> { start.await(); return orderStatus(endpoint, staff.authorization(), failed).andReturn().getResponse().getStatus(); });
				var second = workers.submit(() -> { start.await(); return orderStatus(endpoint, staff.authorization(), failed).andReturn().getResponse().getStatus(); });
				start.countDown();
				assertThat(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)))
						.containsExactlyInAnyOrder(200, 409);
			}
			assertThat(orderStock(product)).isEqualTo(4);
			assertThat(orderMail.committed.poll(5, TimeUnit.SECONDS)).isEqualTo("DELIVERY_FAILED");
			assertThat(orderMail.committed.poll(250, TimeUnit.MILLISECONDS)).isNull();
			bearerGet("/api/admin/orders/" + id, staff.token()).andExpect(jsonPath("$.returns[0].sellable").value(1))
					.andExpect(jsonPath("$.history[4].actorId").isNumber())
					.andExpect(jsonPath("$.history[4].reason").value("Undeliverable address"));
			bearerGet("/api/customer/orders/" + id, buyer.token()).andExpect(jsonPath("$.summary.paymentStatus").value("PENDING"))
					.andExpect(jsonPath("$.returns.length()").value(0));
			bearerGet(dashboard, staff.token()).andExpect(jsonPath("$.metrics.failedOrders").value(baseline.get("failedOrders").asLong() + 1))
					.andExpect(jsonPath("$.metrics.totalOrders").value(baseline.get("totalOrders").asLong() + 1))
					.andExpect(jsonPath("$.metrics.revenuePaise").value(baseline.get("revenuePaise").asLong()))
					.andExpect(jsonPath("$.metrics.lowStockSkus").value(baseline.get("lowStockSkus").asLong() + 1))
					.andExpect(jsonPath("$.recentOrders[0].id").value(id));
		} finally {
			for (String table : List.of("failed_delivery_items", "order_status_history", "order_items")) {
				jdbc.sql("DELETE FROM public." + table + " WHERE order_id = :id").param("id", id).update();
			}
			jdbc.sql("DELETE FROM public.orders WHERE id = :id").param("id", id).update();
			jdbc.sql("DELETE FROM public.serviceable_pins WHERE pin_code = '422009'").update();
			deleteTestProduct(product);
		}
	}

	private ResultActions orderStatus(String endpoint, String authorization, String body) throws Exception {
		return mvc.perform(withCsrf(patch(endpoint)).header("Authorization", authorization)
				.contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private record Buyer(String token, long address, String key, String revision) {}

	private Buyer orderBuyer(long product) throws Exception {
		String email = newEmail();
		verifiedAccount(email);
		var token = accessToken(login(email, PASSWORD).andExpect(status().isOk()).andReturn());
		staffPost("/api/customer/cart/items/" + product, "Bearer " + token, "{\"quantity\":1}").andExpect(status().isOk());
		var created = staffPost("/api/customer/addresses", "Bearer " + token, """
				{"label":"Home","recipientName":"Recipient","contactNumber":"9876543210","line1":"House 1",
				"locality":"Nashik","district":"Nashik","state":"Maharashtra","pinCode":"422009"}
				""").andExpect(status().isCreated()).andReturn();
		var json = new JsonMapper();
		long address = json.readTree(created.getResponse().getContentAsString()).get("id").asLong();
		var preview = bearerGet("/api/customer/checkout", token).andExpect(jsonPath("$.ready").value(true)).andReturn();
		return new Buyer(token, address, UUID.randomUUID().toString(),
				json.readTree(preview.getResponse().getContentAsString()).get("revision").asString());
	}

	private ResultActions placeOrder(Buyer buyer, String revision) throws Exception {
		return mvc.perform(withCsrf(post("/api/customer/orders")).header("Authorization", "Bearer " + buyer.token())
				.header("Idempotency-Key", buyer.key()).contentType(MediaType.APPLICATION_JSON)
				.content(new JsonMapper().writeValueAsString(java.util.Map.of("addressId", buyer.address(), "revision", revision))));
	}

	private int orderStock(long product) {
		return jdbc.sql("SELECT stock_quantity FROM public.products WHERE id = :id").param("id", product).query(Integer.class).single();
	}

	private ResultActions staffPost(String path, String authorization, String body) throws Exception {
		return mvc.perform(withCsrf(post(path)).header("Authorization", authorization)
				.contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private ResultActions acceptAdmin(String token) throws Exception {
		return mvc.perform(withCsrf(post("/api/auth/accept-admin-invitation")).contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"token":"%s","password":"%s"}
						""".formatted(token, PASSWORD)));
	}

	private ResultActions bearerGet(String url, String token) throws Exception {
		return mvc.perform(get(url).header("Authorization", "Bearer " + token));
	}

	@Test
	void changingBrowserIdentityRevokesThePreviousCookieAndRejectsABoundCrossAccountRefresh() throws Exception {
		String first = newEmail();
		String second = newEmail();
		long firstId = verifiedAccount(first);
		long secondId = verifiedAccount(second);
		var firstLogin = login(first, PASSWORD).andExpect(status().isOk()).andReturn();
		var firstCookie = assertRefreshCookie(firstLogin);
		login(second, "wrong password", firstCookie).andExpect(status().isUnauthorized());
		var rotatedFirst = assertRefreshCookie(refresh(firstCookie).andExpect(status().isOk()).andReturn());
		var secondLogin = login(second, PASSWORD, rotatedFirst).andExpect(status().isOk())
				.andExpect(jsonPath("$.accountId").value(Long.toString(secondId))).andReturn();
		var secondCookie = assertRefreshCookie(secondLogin);

		refresh(rotatedFirst).andExpect(status().isUnauthorized());
		bearerGet("/api/auth/me", accessToken(firstLogin)).andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(firstId));
		for (String operation : List.of("refresh", "logout")) {
			mvc.perform(withCsrf(post("/api/auth/" + operation)).cookie(secondCookie)
					.header("X-Expected-Account", Long.toString(firstId)))
					.andExpect(status().isConflict()).andExpect(header().doesNotExist("Set-Cookie"));
		}
		mvc.perform(withCsrf(post("/api/auth/refresh")).cookie(secondCookie)
				.header("X-Expected-Account", Long.toString(secondId)))
				.andExpect(status().isOk()).andExpect(jsonPath("$.accountId").value(Long.toString(secondId)));
	}

	@Test
	void loginDenialsAreIndistinguishable() throws Exception {
		String verified = newEmail();
		verifiedAccount(verified);
		String unverified = newEmail();
		register(unverified);

		String wrongPassword = login(verified, PASSWORD.strip()).andExpect(status().isUnauthorized())
				.andReturn().getResponse().getContentAsString();
		String unknownEmail = login(newEmail(), PASSWORD).andExpect(status().isUnauthorized())
				.andReturn().getResponse().getContentAsString();
		String unverifiedEmail = login(unverified, PASSWORD).andExpect(status().isUnauthorized())
				.andReturn().getResponse().getContentAsString();
		assertThat(wrongPassword).isEqualTo(unknownEmail).isEqualTo(unverifiedEmail)
				.contains("Authentication failed.").doesNotContain(PASSWORD, "accessToken");
	}

	@Test
	void malformedLoginReturnsBadRequest() throws Exception {
		login("invalid-email", PASSWORD).andExpect(status().isBadRequest());
		mvc.perform(withCsrf(post("/api/auth/login")).contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"email":"valid@example.test","password":123456789012345}
						""")).andExpect(status().isBadRequest());
	}

	@Test
	void meRejectsMissingTamperedExpiredAndIncorrectClaims() throws Exception {
		long id = verifiedAccount(newEmail());
		Instant now = Instant.now();
		String signed = signedToken(id, ISSUER, AUDIENCE, now, now.plusSeconds(900));
		int signature = signed.lastIndexOf('.') + 1;
		String tampered = signed.substring(0, signature) + (signed.charAt(signature) == 'A' ? 'B' : 'A')
				+ signed.substring(signature + 1);

		mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
		for (String token : List.of(tampered, signedToken(id, ISSUER, AUDIENCE, now.minusSeconds(900), now.minusSeconds(1)),
				signedToken(id, "wrong-issuer", AUDIENCE, now, now.plusSeconds(900)),
				signedToken(id, ISSUER, "wrong-audience", now, now.plusSeconds(900)))) {
			mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
					.andExpect(status().isUnauthorized());
		}
		mvc.perform(get("/actuator/health")).andExpect(status().isOk());
	}

	@Test
	void refreshRotatesTheTokenAndPreservesTheAbsoluteExpiry() throws Exception {
		String email = newEmail();
		long accountId = verifiedAccount(email);
		var loggedIn = login(email, PASSWORD).andExpect(status().isOk()).andReturn();
		Cookie first = assertRefreshCookie(loggedIn);
		OffsetDateTime originalExpiry = sessionExpiry(accountId);
		assertThat(Duration.between(Instant.now(), originalExpiry.toInstant()))
				.isBetween(Duration.ofDays(6), Duration.ofDays(7));

		var rotated = refresh(first).andExpect(status().isOk()).andReturn();
		Cookie replacement = assertRefreshCookie(rotated);
		assertThat(replacement.getValue()).isNotEqualTo(first.getValue());
		assertThat(accessToken(rotated)).isNotEqualTo(accessToken(loggedIn));
		assertThat(rotated.getResponse().getContentAsString()).doesNotContain(replacement.getValue());
		var jwt = jwtDecoder.decode(accessToken(rotated));
		assertThat(jwt.getSubject()).isEqualTo(Long.toString(accountId));
		assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt())).isEqualTo(Duration.ofMinutes(15));
		assertThat(sessionExpiry(accountId)).isEqualTo(originalExpiry);
		assertThat(jdbc.sql("""
				SELECT token.token_hash FROM customer_refresh_tokens token
				JOIN customer_refresh_sessions session USING (family_id)
				WHERE session.account_id = :accountId AND token.rotated_at IS NULL
				""").param("accountId", accountId).query(byte[].class).single())
				.isEqualTo(MessageDigest.getInstance("SHA-256")
						.digest(replacement.getValue().getBytes(StandardCharsets.US_ASCII)));
	}

	@Test
	void replayCommitsFamilyRevocationAndLeavesOtherSessionsUsable() throws Exception {
		String email = newEmail();
		verifiedAccount(email);
		Cookie first = loginCookie(email);
		Cookie otherFamily = loginCookie(email);
		Cookie replacement = assertRefreshCookie(refresh(first).andExpect(status().isOk()).andReturn());

		refresh(first).andExpect(status().isUnauthorized());
		refresh(replacement).andExpect(status().isUnauthorized());
		refresh(otherFamily).andExpect(status().isOk());
	}

	@Test
	void concurrentRefreshRotatesOnlyOnceAndRevokesTheReplayedFamily() throws Exception {
		String email = newEmail();
		verifiedAccount(email);
		Cookie token = loginCookie(email);
		var start = new CountDownLatch(1);
		try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
			var first = executor.submit(() -> {
				start.await();
				return refresh(token).andReturn();
			});
			var second = executor.submit(() -> {
				start.await();
				return refresh(token).andReturn();
			});
			start.countDown();
			var results = List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS));
			assertThat(results).extracting(result -> result.getResponse().getStatus())
					.containsExactlyInAnyOrder(200, 401);
			var success = results.stream().filter(result -> result.getResponse().getStatus() == 200).findFirst()
					.orElseThrow();
			refresh(assertRefreshCookie(success)).andExpect(status().isUnauthorized());
		}
	}

	@Test
	void missingAndExpiredRefreshTokensAreRejected() throws Exception {
		mvc.perform(withCsrf(post("/api/auth/refresh"))).andExpect(status().isUnauthorized());
		String email = newEmail();
		long accountId = verifiedAccount(email);
		Cookie token = loginCookie(email);
		jdbc.sql("""
				UPDATE customer_refresh_sessions SET expires_at = clock_timestamp()
				WHERE account_id = :accountId
				""").param("accountId", accountId).update();
		refresh(token).andExpect(status().isUnauthorized());
	}

	@Test
	void logoutIsIdempotentRevokesTheFamilyAndExpiresTheCookie() throws Exception {
		String email = newEmail();
		verifiedAccount(email);
		Cookie token = loginCookie(email);
		for (int attempt = 0; attempt < 2; attempt++) {
			var result = mvc.perform(withCsrf(post("/api/auth/logout")).cookie(token))
					.andExpect(status().isNoContent()).andReturn();
			Cookie expired = assertRefreshCookie(result);
			assertThat(expired.getValue()).isEmpty();
			assertThat(expired.getMaxAge()).isZero();
		}
		mvc.perform(withCsrf(post("/api/auth/logout"))).andExpect(status().isNoContent());
		refresh(token).andExpect(status().isUnauthorized());
	}

	@Test
	void cookieBasedPostsRequireMatchingCsrfCookieAndHeader() throws Exception {
		String email = newEmail();
		verifiedAccount(email);
		Cookie token = loginCookie(email);
		Cookie csrf = csrfCookie();
		mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"customer@example.test\",\"password\":\"example\"}"))
				.andExpect(status().isForbidden());
		mvc.perform(post("/api/auth/login").cookie(csrf).header("X-XSRF-TOKEN", "wrong-token"))
				.andExpect(status().isForbidden());
		mvc.perform(post("/api/auth/refresh").cookie(token, csrf)).andExpect(status().isForbidden());
		mvc.perform(post("/api/auth/logout").cookie(token).header("X-XSRF-TOKEN", csrf.getValue()))
				.andExpect(status().isForbidden());
		refresh(token).andExpect(status().isOk());
	}

	private OffsetDateTime sessionExpiry(long accountId) {
		return jdbc.sql("SELECT expires_at FROM customer_refresh_sessions WHERE account_id = :accountId")
				.param("accountId", accountId).query(OffsetDateTime.class).single();
	}

	private Cookie csrfCookie() throws Exception {
		var result = mvc.perform(get("/api/auth/csrf")).andExpect(status().isNoContent()).andReturn();
		var csrf = result.getResponse().getCookie("XSRF-TOKEN");
		assertThat(csrf).isNotNull();
		assertThat(csrf.isHttpOnly()).isFalse();
		assertThat(csrf.getPath()).isEqualTo("/");
		assertThat(csrf.getSecure()).isEqualTo(secureCookies);
		return csrf;
	}

	private MockHttpServletRequestBuilder withCsrf(MockHttpServletRequestBuilder request) throws Exception {
		Cookie csrf = csrfCookie();
		return request.cookie(csrf).header("X-XSRF-TOKEN", csrf.getValue());
	}

	private Cookie loginCookie(String email) throws Exception {
		return assertRefreshCookie(login(email, PASSWORD).andExpect(status().isOk()).andReturn());
	}

	private Cookie assertRefreshCookie(MvcResult result) {
		var response = result.getResponse();
		var cookie = response.getCookie(REFRESH_COOKIE);
		assertThat(cookie).isNotNull();
		assertThat(cookie.getPath()).isEqualTo("/api/auth");
		assertThat(cookie.isHttpOnly()).isTrue();
		assertThat(cookie.getSecure()).isEqualTo(secureCookies);
		assertThat(cookie.getAttribute("SameSite")).isEqualTo("Lax");
		assertThat(response.getCookie("JSESSIONID")).isNull();
		return cookie;
	}

	private String accessToken(MvcResult result) throws Exception {
		return new JsonMapper().readTree(result.getResponse().getContentAsString()).get("accessToken").asText();
	}

	private ResultActions refresh(Cookie token) throws Exception {
		return mvc.perform(withCsrf(post("/api/auth/refresh")).cookie(token));
	}

	private ResultActions login(String email, String password, Cookie... previous) throws Exception {
		var request = withCsrf(post("/api/auth/login"));
		if (previous.length > 0) request.cookie(previous);
		return mvc.perform(request.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"email":"%s","password":"%s"}
						""".formatted(email, password)));
	}

	private long verifiedAccount(String email) throws Exception {
		register(email);
		assertThat(verify(sender.awaitLink(email).getFragment(), PASSWORD)).isEqualTo(204);
		return jdbc.sql("SELECT id FROM customer_accounts WHERE email = :email")
				.param("email", email).query(Long.class).single();
	}

	private String signedToken(long id, String issuer, String audience, Instant issued, Instant expiry) {
		var claims = JwtClaimsSet.builder().subject(Long.toString(id)).issuer(issuer)
				.audience(List.of(audience)).issuedAt(issued).expiresAt(expiry).build();
		return jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
				.getTokenValue();
	}

	@Test
	void concurrentRequestsProduceOneUnverifiedCustomerAndOneDuplicate() throws Exception {
		String email = UUID.randomUUID() + "+shop@example.com";
		String password = "test password with spaces ";
		var start = new CountDownLatch(1);
		try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
			var lowerCase = executor.submit(() -> {
				start.await();
				return registration.register("Customer", email, password);
			});
			var upperCase = executor.submit(() -> {
				start.await();
				return registration.register("Customer", email.toUpperCase(Locale.ROOT), password);
			});
			start.countDown();
			assertThat(List.of(lowerCase.get(15, TimeUnit.SECONDS), upperCase.get(15, TimeUnit.SECONDS)))
					.containsExactlyInAnyOrder(REGISTERED, DUPLICATE_EMAIL);
		}

		var account = jdbc.sql("""
				SELECT role, email_verified_at FROM customer_accounts WHERE normalized_email = :email
				""").param("email", email).query().singleRow();
		assertThat(account).containsEntry("role", "CUSTOMER").containsEntry("email_verified_at", null);
		assertThrows(DuplicateKeyException.class, () -> jdbc.sql("""
				INSERT INTO customer_accounts (name, email, normalized_email, password_hash, role)
				VALUES ('Test', :email, :email, 'test-only', 'CUSTOMER')
				""").param("email", email).update());
	}

	@Test
	void registrationReturnsTheSameResponseForNewAndDuplicateAccounts() throws Exception {
		String email = newEmail();
		MvcResult registered = register(email);
		URI link = sender.awaitLink(email);
		MvcResult duplicate = register(email.toUpperCase(Locale.ROOT));

		assertThat(registered.getResponse().getContentAsString())
				.isEqualTo(duplicate.getResponse().getContentAsString())
				.doesNotContain(email, PASSWORD, link.getFragment(), "REGISTERED", "DUPLICATE_EMAIL");
		assertThat(registered.getResponse().getContentType()).isEqualTo(duplicate.getResponse().getContentType());
		assertThat(link.getPath()).isEqualTo("/verify-email.html");
		byte[] storedHash = jdbc.sql("""
				SELECT token.token_hash FROM email_verification_tokens token
				JOIN customer_accounts account ON account.id = token.account_id
				WHERE account.email = :email
				""").param("email", email).query(byte[].class).single();
		assertThat(storedHash).isEqualTo(MessageDigest.getInstance("SHA-256")
				.digest(link.getFragment().getBytes(StandardCharsets.US_ASCII)));
		assertThat(isVerified(email)).isFalse();
	}

	@Test
	void invalidRegistrationReturnsProblemDetailsWithoutEchoingTheRequest() throws Exception {
		mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"name":"", "email":"invalid", "password":"must-not-echo"}
						"""))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(content().string(not(containsString("must-not-echo"))));
	}

	@Test
	void rollingBackRegistrationDiscardsTheAccountTokenAndEmail() {
		String email = newEmail();
		transactions.executeWithoutResult(transaction -> {
			assertThat(registration.register("Customer", email, PASSWORD)).isEqualTo(REGISTERED);
			assertThat(jdbc.sql("""
					SELECT token.account_id FROM email_verification_tokens token
					JOIN customer_accounts account ON account.id = token.account_id
					WHERE account.email = :email
					""").param("email", email).query(Long.class).optional()).isPresent();
			transaction.setRollbackOnly();
		});

		assertThat(jdbc.sql("SELECT id FROM customer_accounts WHERE email = :email")
				.param("email", email).query(Long.class).optional()).isEmpty();
		assertThat(sender.hasLink(email)).isFalse();
	}

	@Test
	void pagePreviewAndWrongPasswordLeaveTokenUsableThenVerificationConsumesIt() throws Exception {
		String email = newEmail();
		register(email);
		URI link = sender.awaitLink(email);
		mvc.perform(get(link.getPath())).andExpect(status().isOk());
		mvc.perform(get("/api/auth/verify-email")).andExpect(status().isMethodNotAllowed());
		assertThat(verify(link.getFragment(), "different signup password")).isEqualTo(400);
		assertThat(isVerified(email)).isFalse();

		assertThat(verify(link.getFragment(), PASSWORD)).isEqualTo(204);
		assertThat(isVerified(email)).isTrue();
		assertThat(verify(link.getFragment(), PASSWORD)).isEqualTo(400);
	}

	@Test
	void expiredTokenDoesNotActivateTheAccount() throws Exception {
		String email = newEmail();
		register(email);
		String token = sender.awaitLink(email).getFragment();
		jdbc.sql("""
				UPDATE email_verification_tokens SET expires_at = statement_timestamp()
				WHERE account_id = (SELECT id FROM customer_accounts WHERE email = :email)
				""").param("email", email).update();

		assertThat(verify(token, PASSWORD)).isEqualTo(400);
		assertThat(isVerified(email)).isFalse();
	}

	@Test
	void concurrentVerificationConsumesTheTokenOnce() throws Exception {
		String email = newEmail();
		register(email);
		String token = sender.awaitLink(email).getFragment();
		var start = new CountDownLatch(1);
		try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
			var first = executor.submit(() -> {
				start.await();
				return verify(token, PASSWORD);
			});
			var second = executor.submit(() -> {
				start.await();
				return verify(token, PASSWORD);
			});
			start.countDown();
			assertThat(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)))
					.containsExactlyInAnyOrder(204, 400);
		}
		assertThat(isVerified(email)).isTrue();
	}

	@Test
	void resendUsesTheSameAcceptedResponseAndValidatesEmailSyntax() throws Exception {
		String unverified = newEmail();
		register(unverified);
		sender.awaitLink(unverified);
		String verified = newEmail();
		verifiedAccount(verified);

		String accepted = resend(unverified).andExpect(status().isAccepted())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andReturn().getResponse().getContentAsString();
		for (String address : List.of(verified, newEmail())) {
			resend(address).andExpect(status().isAccepted()).andExpect(content().string(accepted));
		}
		assertThat(accepted).contains("If email verification can proceed")
				.doesNotContain(unverified, verified);
		resend("invalid").andExpect(status().isBadRequest());
		resendRequest("{\"email\":1234}").andExpect(status().isBadRequest());
		assertThat(verificationLinkCount(verified)).isZero();
	}

	@Test
	void concurrentResendsKeepTheOriginalLinkUsableAndIssueOnlyOneNewLink() throws Exception {
		String email = newEmail();
		register(email);
		URI original = sender.awaitLink(email);
		// Move the original beyond the five-minute cooldown without expiring it.
		setRemainingVerificationMinutes(email, 24);
		try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
			var start = new CountDownLatch(1);
			var first = executor.submit(() -> {
				start.await();
				return resend(email).andReturn().getResponse().getStatus();
			});
			var second = executor.submit(() -> {
				start.await();
				return resend(" " + email.toUpperCase(Locale.ROOT) + " ").andReturn().getResponse().getStatus();
			});
			start.countDown();
			assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(202);
			assertThat(second.get(10, TimeUnit.SECONDS)).isEqualTo(202);
		}
		URI replacement = sender.awaitLink(email);
		assertThat(replacement).isNotEqualTo(original);
		assertThat(verificationLinkCount(email)).isEqualTo(2);
		resend(email).andExpect(status().isAccepted());
		assertThat(verify(original.getFragment(), PASSWORD)).isEqualTo(204);
		assertThat(verify(replacement.getFragment(), PASSWORD)).isEqualTo(400);
		assertThat(verificationLinkCount(email)).isZero();
	}

	@Test
	void resendRecoversAnExpiredLinkWithoutChangingTheSignupPassword() throws Exception {
		String email = newEmail();
		register(email);
		URI expired = sender.awaitLink(email);
		setRemainingVerificationMinutes(email, -1);

		resend(email).andExpect(status().isAccepted());
		URI replacement = sender.awaitLink(email);
		assertThat(verificationLinkCount(email)).isEqualTo(1);
		assertThat(verify(expired.getFragment(), PASSWORD)).isEqualTo(400);
		assertThat(verify(replacement.getFragment(), "different signup password")).isEqualTo(400);
		assertThat(verify(replacement.getFragment(), PASSWORD)).isEqualTo(204);
		assertThat(verify(replacement.getFragment(), PASSWORD)).isEqualTo(400);
	}

	private ResultActions resend(String email) throws Exception {
		return resendRequest(new JsonMapper().writeValueAsString(java.util.Map.of("email", email)));
	}

	private ResultActions resendRequest(String body) throws Exception {
		return mvc.perform(post("/api/auth/resend-verification").contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private int verificationLinkCount(String email) {
		return jdbc.sql("""
				SELECT count(*) FROM email_verification_tokens token
				JOIN customer_accounts account ON account.id = token.account_id
				WHERE account.email = :email
				""").param("email", email).query(Integer.class).single();
	}

	private void setRemainingVerificationMinutes(String email, int minutes) {
		jdbc.sql("""
				UPDATE email_verification_tokens SET expires_at = clock_timestamp() + make_interval(mins => :minutes)
				WHERE account_id = (SELECT id FROM customer_accounts WHERE email = :email)
				""").param("email", email).param("minutes", minutes).update();
	}

	private MvcResult register(String email) throws Exception {
		return mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"name":"Customer","email":"%s","password":"%s"}
						""".formatted(email, PASSWORD)))
				.andExpect(status().isAccepted())
				.andExpect(jsonPath("$.message").isString())
				.andReturn();
	}

	private int verify(String token, String password) throws Exception {
		return mvc.perform(post("/api/auth/verify-email").contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"token":"%s","password":"%s"}
						""".formatted(token, password)))
				.andExpect(header().doesNotExist("Set-Cookie"))
				.andReturn().getResponse().getStatus();
	}

	private boolean isVerified(String email) {
		return jdbc.sql("SELECT email_verified_at IS NOT NULL FROM customer_accounts WHERE email = :email")
				.param("email", email).query(Boolean.class).single();
	}

	private static String newEmail() {
		return UUID.randomUUID() + "@example.com";
	}
}
