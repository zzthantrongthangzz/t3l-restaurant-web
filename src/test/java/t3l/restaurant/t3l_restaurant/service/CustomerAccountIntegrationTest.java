package t3l.restaurant.t3l_restaurant.service;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.util.UriComponentsBuilder;
import t3l.restaurant.t3l_restaurant.dto.BookingOrderSummary;
import t3l.restaurant.t3l_restaurant.entity.Reservation;
import t3l.restaurant.t3l_restaurant.dto.ReservationForm;
import t3l.restaurant.t3l_restaurant.entity.UserAccount;
import t3l.restaurant.t3l_restaurant.repository.CustomerProfileRepository;
import t3l.restaurant.t3l_restaurant.repository.ReservationRepository;
import t3l.restaurant.t3l_restaurant.repository.UserAccountRepository;
import t3l.restaurant.t3l_restaurant.security.GoogleOAuthFlow;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:customerAccounts;MODE=MySQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.username=sa", "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.sql.init.mode=never", "app.google.client-id=local-test-client", "app.google.client-secret=local-test-secret",
    "spring.mail.username=t3l-qa@example.test", "spring.mail.password=test-only",
    "app.reservation-mail.worker-enabled=false",
    "app.jwt.secret=Y3VzdG9tZXItYWNjb3VudHMtdGVzdC1rZXktdGhpcy1pcy1mb3ItdGVzdHMtb25seQ=="
})
@AutoConfigureMockMvc
class CustomerAccountIntegrationTest {
  private static final String PASSWORD = "Only for local test 123!";
  @Autowired MockMvc mvc;
  @Autowired UserAccountRepository accounts;
  @Autowired ReservationRepository bookings;
  @Autowired CustomerAccountService customerAccounts;
  @Autowired CustomerProfileRepository profiles;
  @Autowired GoogleCustomerService google;
  @Autowired GoogleOAuthFlow oauth;
  @Autowired DatabaseUserDetailsService users;
  @Autowired PasswordEncoder passwords;
  @Autowired JdbcTemplate jdbc;
  @Autowired ObjectMapper objectMapper;
  @Autowired ReservationSchedule schedule;
  @MockBean JavaMailSender mail;
  @MockBean(name = "applicationTaskExecutor") AsyncTaskExecutor executor;

  @BeforeEach
  void runOtpDeliveryLocally() {
    jdbc.update("delete from sms_otp_limits");
    doAnswer(call -> {
      call.getArgument(0, Runnable.class).run();
      return null;
    }).when(executor).execute(any(Runnable.class));
  }

  @Test
  void rendersCustomerPagesAndProtectsProfileAndAddressActions() throws Exception {
    var customer = account();
    var other = account();
    var viewer = user(customer.getUsername()).roles("BUYER");
    var intruder = user(other.getUsername()).roles("BUYER");
    mvc.perform(get("/account")).andExpect(status().is3xxRedirection());
    mvc.perform(get("/account").with(user("employee").roles("STAFF"))).andExpect(status().isForbidden());
    for (String path : List.of("/account", "/account/reservations", "/account/vouchers",
        "/account/addresses", "/account/addresses/new", "/account/invoices", "/account/invoices?tab=company")) {
      mvc.perform(get(path).with(viewer)).andExpect(status().isOk())
          .andExpect(content().string(containsString("Menu tài khoản của bạn")))
          .andExpect(content().string(not(containsString("href=\"/account/orders\""))));
    }
    mvc.perform(get("/account/orders").with(viewer)).andExpect(redirectedUrl("/account/reservations"));
    mvc.perform(get("/account/orders")).andExpect(redirectedUrlPattern("**/login"));
    mvc.perform(get("/account/orders").with(user("employee").roles("STAFF"))).andExpect(status().isForbidden());
    mvc.perform(post("/account").with(viewer)).andExpect(status().isForbidden());
    mvc.perform(post("/account").with(viewer).with(csrf()).param("givenName", "Linh")
        .param("familyName", "Nguyễn").param("phone", "")
        .param("dietaryPreferences", "Ăn chay").param("bookingNotifications", "true"))
        .andExpect(redirectedUrl("/account"));
    assertEquals("Nguyễn Linh", accounts.findById(customer.getId()).orElseThrow().getFullName());
    assertTrue(profiles.findById(customer.getId()).orElseThrow().isBookingNotifications());
    assertFalse(profiles.findById(customer.getId()).orElseThrow().isMarketingOptIn());
    mvc.perform(post("/account").with(viewer).with(csrf()).param("givenName", "Linh")
        .param("email", other.getEmail())).andExpect(redirectedUrl("/account"));
    assertEquals(customer.getEmail(), accounts.findById(customer.getId()).orElseThrow().getEmail());

    for (String address : List.of("12 Test Street", "22 Test Street")) {
      mvc.perform(post("/account/addresses/new").with(viewer).with(csrf()).param("recipientName", "Linh")
          .param("phone", "0901234567").param("streetAddress", address))
          .andExpect(redirectedUrl("/account/addresses"));
    }
    var addresses = customerAccounts.addresses(customer.getId());
    Long first = addresses.getFirst().getId();
    Long second = addresses.getLast().getId();
    mvc.perform(get("/account/addresses/{id}", second).with(viewer)).andExpect(status().isOk());
    mvc.perform(get("/account/addresses/{id}", second).with(intruder)).andExpect(status().isNotFound());
    mvc.perform(post("/account/addresses/{id}/delete", second).with(intruder).with(csrf()))
        .andExpect(status().isNotFound());
    mvc.perform(post("/account/addresses/{id}/default", second).with(viewer).with(csrf()))
        .andExpect(redirectedUrl("/account/addresses"));
    assertEquals(second, customerAccounts.addresses(customer.getId()).getFirst().getId());
    mvc.perform(post("/account/addresses/{id}/delete", second).with(viewer).with(csrf()))
        .andExpect(redirectedUrl("/account/addresses"));
    assertEquals(first, customerAccounts.addresses(customer.getId()).getFirst().getId());
    assertTrue(customerAccounts.addresses(customer.getId()).getFirst().isDefaultAddress());

    mvc.perform(post("/account/invoices/company").with(viewer).with(csrf()).param("companyName", "T3L test buyer")
        .param("taxCode", "1234567890").param("companyAddress", "12 Test Street")
        .param("invoiceEmail", customer.getEmail())).andExpect(redirectedUrl("/account/invoices?tab=company"));
    mvc.perform(get("/account/invoices").with(viewer)).andExpect(content().string(containsString("Chưa có hóa đơn đã thanh toán")));
  }

  @Test
  void showsPaidDiningInvoicesOnlyToTheirOwner() throws Exception {
    var owner = account();
    var other = account();
    var booking = legacyBooking();
    jdbc.update("update reservations set customer_id=?, status='COMPLETED' where id=?", owner.getId(), booking.getId());
    jdbc.update("insert into dining_orders(reservation_id,status,opened_by,opened_at,total_amount) "
        + "values (?,'PAID','staff',current_timestamp,90000)", booking.getId());
    var orderId = jdbc.queryForObject("select id from dining_orders where reservation_id=?", Long.class, booking.getId());
    jdbc.update("insert into dining_order_items(order_id,dish_id,dish_name,unit_price,quantity,cancelled) "
        + "values (?,1,'Món kiểm tra hóa đơn',45000,2,false)", orderId);

    var viewer = user(owner.getUsername()).roles("BUYER");
    var intruder = user(other.getUsername()).roles("BUYER");
    mvc.perform(get("/account/invoices").with(viewer)).andExpect(status().isOk())
        .andExpect(content().string(containsString("2 × Món kiểm tra hóa đơn")))
        .andExpect(content().string(containsString("90.000 đ")));
    var history = mvc.perform(get("/account/reservations").param("tab", "past").param("booking", booking.getCode()).with(viewer))
        .andExpect(content().string(containsString(booking.getCode())))
        .andExpect(content().string(containsString("Món kiểm tra hóa đơn")))
        .andExpect(model().attribute("openBookingCode", booking.getCode()))
        .andReturn();
    assertAmounts(historySummary(history, booking), "PAID", 90000, 90000, 0);

    var staff = accounts.save(new UserAccount("history-employee", passwords.encode(PASSWORD), "STAFF"));
    jdbc.update("insert into staff_shifts(employee_id,opened_at,opening_cash,status) values (?,current_timestamp,0,'OPEN')", staff.getId());
    var shift = jdbc.queryForObject("select id from staff_shifts where employee_id=?", Long.class, staff.getId());
    jdbc.update("update reservations set deposit_amount=30000,deposit_paid=30000,deposit_status='APPLIED' where id=?", booking.getId());
    jdbc.update("insert into dining_payments(order_id,shift_id,amount,deposit_applied,payment_method,received_by,paid_at) "
        + "values (?,?,60000,30000,'CASH','history-employee',current_timestamp)", orderId, shift);
    history = mvc.perform(get("/account/reservations").param("tab", "past").with(viewer))
        .andExpect(content().string(containsString("30.000 đ"))).andReturn();
    assertAmounts(historySummary(history, booking), "PAID", 90000, 90000, 0);
    for (String path : List.of("/account/invoices", "/account/reservations?tab=past")) {
      mvc.perform(get(path).with(intruder)).andExpect(status().isOk())
          .andExpect(content().string(not(containsString(booking.getCode()))));
    }
  }

  @Test
  void combinesUpcomingAndCancelledMealStatesWithExistingOrderActions() throws Exception {
    var buyer = account();
    var viewer = user(buyer.getUsername()).roles("BUYER");
    var intruder = user(account().getUsername()).roles("BUYER");
    var editable = historyBooking(buyer, "CONFIRMED");
    var empty = historyBooking(buyer, "CONFIRMED");
    var serving = historyBooking(buyer, "SEATED");
    var cancelled = historyBooking(buyer, "CANCELLED");
    jdbc.update("insert into restaurant_tables(code,table_type,capacity,active) values ('BUYER-HISTORY','Bàn nhỏ',4,true)");
    var table = jdbc.queryForObject("select id from restaurant_tables where code='BUYER-HISTORY'", Long.class);
    jdbc.update("update reservations set table_id=?,deposit_amount=70000,deposit_paid=70000,deposit_status='PAID' where id=?",
        table, editable.getId());
    jdbc.update("update reservations set table_id=? where id=?", table, empty.getId());
    mvc.perform(post("/reservations/lookup/{code}/cancel", empty.getCode()).with(viewer).with(csrf()))
        .andExpect(flash().attributeExists("lookupNotice"));
    historyOrder(editable, "DRAFT", "Món đặt trước của khách", 120000, true, false);
    jdbc.update("update dining_orders set voucher_code='HISTORY',voucher_discount=20000 where reservation_id=?", editable.getId());
    historyOrder(serving, "DRAFT", "Món đang phục vụ", 150000, false, false);
    historyOrder(cancelled, "VOID", "Món đã hủy của khách", 50000, true, true);

    var future = mvc.perform(get("/account/reservations").with(viewer)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Đã đặt món trước")))
        .andExpect(content().string(containsString("Đang phục vụ")))
        .andExpect(content().string(containsString("Chưa đặt món")))
        .andExpect(content().string(containsString("Voucher HISTORY")))
        .andExpect(content().string(containsString("30.000 đ")))
        .andExpect(content().string(containsString("/account/reservations/" + editable.getCode() + "/preorder?fromHistory=true")))
        .andExpect(content().string(containsString("/menu?booking=" + empty.getCode() + "&amp;fromHistory=true")))
        .andReturn();
    assertAmounts(historySummary(future, editable), "PREORDERED", 120000, 0, 30000);
    assertAmounts(historySummary(future, empty), "NO_ITEMS", 0, 0, 0);
    assertAmounts(historySummary(future, serving), "DRAFT", 150000, 0, 150000);
    var past = mvc.perform(get("/account/reservations").param("tab", "past").with(viewer)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Đã hủy đơn")))
        .andExpect(content().string(containsString("Món đã hủy của khách")))
        .andReturn();
    assertAmounts(historySummary(past, cancelled), "VOID", 0, 0, 0);
    mvc.perform(get("/account/reservations").param("booking", editable.getCode()).with(intruder))
        .andExpect(content().string(not(containsString("Món đặt trước của khách"))));

    String editor = "/account/reservations/" + editable.getCode() + "/preorder";
    mvc.perform(get(editor).with(viewer).param("fromHistory", "true")).andExpect(status().isOk())
        .andExpect(content().string(containsString("/account/reservations?booking=" + editable.getCode() + "#booking-" + editable.getCode())));
    mvc.perform(get(editor).with(intruder).param("fromHistory", "true")).andExpect(status().isNotFound());
    String target = "/account/reservations?booking=" + empty.getCode() + "#booking-" + empty.getCode();
    mvc.perform(get("/menu").with(viewer).param("booking", empty.getCode()).param("fromHistory", "true"))
        .andExpect(status().isOk()).andExpect(model().attribute("bookingReturn", target));
    jdbc.update("insert into dishes(name,description,price,category_name,available) values ('Món chọn từ lịch sử','',65000,'Món chính',true)");
    var dish = jdbc.queryForObject("select id from dishes where name='Món chọn từ lịch sử'", Long.class);
    mvc.perform(post("/reservations/{code}/preorder", empty.getCode()).with(viewer).with(csrf()).param("fromHistory", "true")
        .param("items[0].dishId", dish.toString()).param("items[0].quantity", "1"))
        .andExpect(redirectedUrl(target)).andExpect(flash().attributeExists("accountNotice"));
    mvc.perform(get("/account/reservations").with(viewer).param("booking", empty.getCode()))
        .andExpect(content().string(containsString("Món chọn từ lịch sử")))
        .andExpect(content().string(containsString(empty.getCode() + "#booking-payment")));
  }

  private Reservation historyBooking(UserAccount buyer, String status) {
    var booking = legacyBooking();
    jdbc.update("update reservations set customer_id=?,status=? where id=?", buyer.getId(), status, booking.getId());
    return booking;
  }

  private void historyOrder(Reservation booking, String status, String name, long price, boolean preordered, boolean cancelled) {
    jdbc.update("insert into dining_orders(reservation_id,status,opened_by,opened_at) values (?,?,'CUSTOMER',current_timestamp)",
        booking.getId(), status);
    jdbc.update("insert into dining_order_items(order_id,dish_id,dish_name,unit_price,quantity,preordered,cancelled) "
        + "select id,1,?,?,1,?,? from dining_orders where reservation_id=?", name, price, preordered, cancelled, booking.getId());
  }

  private BookingOrderSummary historySummary(MvcResult result, Reservation booking) {
    return (BookingOrderSummary) ((Map<?, ?>) result.getModelAndView().getModel().get("bookingOrders")).get(booking.getId());
  }

  private void assertAmounts(BookingOrderSummary summary, String status, long total, long paid, long balance) {
    assertEquals(status, summary.status());
    assertEquals(total, summary.mealTotal().longValueExact());
    assertEquals(paid, summary.paid().longValueExact());
    assertEquals(balance, summary.balance().longValueExact());
  }

  @Test
  void onlyOwnerCanReadAndUpdateLinkedBookingAndVerifiedGuestCanClaimLegacyBooking() throws Exception {
    var owner = account();
    var other = account();
    var signedIn = user(owner.getUsername()).roles("BUYER");
    var intruder = user(other.getUsername()).roles("BUYER");
    jdbc.update("insert into restaurant_tables(code, table_type, capacity, active) values (?, ?, ?, ?)",
        "CUSTOMER-QA-TABLE", "Bàn nhỏ", 4, true);
    var bookingSession = new MockHttpSession();
    String draft = bookingDraft(bookingSession, owner);
    mvc.perform(post("/reservations").session(bookingSession).with(signedIn).with(csrf()).param("draft", draft)
        .param("guestName", "Khách T3L")
        .param("guestPhone", "0901234567").param("date", schedule.today().plusDays(1).toString()).param("time", "18:00")
        .param("guests", "2").param("consentAccepted", "true"))
        .andExpect(status().is3xxRedirection());
    var booking = bookings.findByCustomerIdOrderByReservationDateAscReservationTimeAscIdAsc(owner.getId()).getFirst();
    mvc.perform(post("/reservations").session(bookingSession).with(signedIn).with(csrf()).param("draft", draft)
        .param("date", schedule.today().plusDays(1).toString()).param("time", "18:00").param("guests", "2").param("consentAccepted", "true"))
        .andExpect(redirectedUrl("/reservations/new")).andExpect(flash().attributeExists("bookingNotice"));
    assertEquals(1, bookings.findByCustomerIdOrderByReservationDateAscReservationTimeAscIdAsc(owner.getId()).size());
    mvc.perform(get("/account/reservations").with(signedIn)).andExpect(content().string(containsString(booking.getCode())));
    mvc.perform(get("/account/reservations").with(intruder)).andExpect(content().string(not(containsString(booking.getCode()))));
    mvc.perform(get("/reservations/lookup").with(signedIn).param("code", booking.getCode()))
        .andExpect(model().attributeExists("reservation"));
    mvc.perform(get("/reservations/lookup").with(intruder).param("code", booking.getCode()))
        .andExpect(model().attributeDoesNotExist("reservation"));
    mvc.perform(post("/reservations/lookup").with(signedIn).with(csrf()).param("code", booking.getCode()).param("phone", booking.getGuestPhone()))
        .andExpect(redirectedUrl("/reservations/lookup?code=" + booking.getCode()));
    mvc.perform(post("/reservations/lookup").with(intruder).with(csrf()).param("code", booking.getCode()).param("phone", booking.getGuestPhone()))
        .andExpect(model().attributeExists("lookupError"));
    mvc.perform(get("/reservations/confirmation").with(intruder).param("code", booking.getCode()))
        .andExpect(status().isNotFound());
    mvc.perform(post("/reservations/lookup/{code}/cancel", booking.getCode()).with(intruder).with(csrf())
        .param("reason", "Không thể đến")).andExpect(redirectedUrl("/reservations/lookup"));
    mvc.perform(post("/reservations/lookup/{code}/cancel", booking.getCode()).with(signedIn).with(csrf())
        .param("reason", "Không thể đến")).andExpect(status().is3xxRedirection())
        .andExpect(flash().attributeExists("lookupNotice"));

    var legacy = legacyBooking();
    historyOrder(legacy, "DRAFT", "Món của lượt đặt chưa liên kết", 65000, true, false);
    mvc.perform(get("/account/reservations").with(signedIn))
        .andExpect(content().string(not(containsString("Món của lượt đặt chưa liên kết"))));
    var verified = new MockHttpSession();
    mvc.perform(post("/reservations/lookup").with(signedIn).with(csrf()).session(verified)
        .param("code", legacy.getCode()).param("phone", legacy.getGuestPhone()))
        .andExpect(redirectedUrl("/reservations/lookup?code=" + legacy.getCode()));
    mvc.perform(post("/reservations/lookup/{code}/claim", legacy.getCode()).with(signedIn).with(csrf())
        .session(verified)).andExpect(redirectedUrl("/account/reservations"));
    assertEquals(owner.getId(), bookings.findByCode(legacy.getCode()).orElseThrow().getCustomerId());
    mvc.perform(get("/account/reservations").with(signedIn))
        .andExpect(content().string(containsString("Món của lượt đặt chưa liên kết")));
  }

  @Test
  void googleSubjectSignsInWhileMatchingEmailRequiresExplicitLink() throws Exception {
    var customer = account();
    var identity = googleUser("subject-" + customer.getUsername(), customer.getEmail(), true);
    mvc.perform(get("/login")).andExpect(content().string(containsString("Đăng nhập bằng Google")));
    mvc.perform(get("/oauth2/authorization/google")).andExpect(header().string("Location",
        org.hamcrest.Matchers.startsWith("https://accounts.google.com/")));
    assertEquals("google_unverified", assertThrows(OAuth2AuthenticationException.class,
        () -> google.signIn(googleUser("unverified", customer.getEmail(), false))).getError().getErrorCode());
    assertEquals("email_in_use", assertThrows(OAuth2AuthenticationException.class,
        () -> google.signIn(identity)).getError().getErrorCode());
    assertNull(customerAccounts.profile(customer).getGoogleSubject());
    customer.verifyPhone("0901234567");
    accounts.saveAndFlush(customer);

    var context = SecurityContextHolder.createEmptyContext();
    var principal = users.loadUserByUsername(customer.getUsername());
    context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));
    var session = new MockHttpSession();
    session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, context);

    mvc.perform(post("/account/google/link").session(session)).andExpect(status().isForbidden());
    String authorization = mvc.perform(post("/account/google/link").session(session).with(csrf()))
        .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
    var uri = UriComponentsBuilder.fromUriString(authorization).build();
    assertEquals("accounts.google.com", uri.getHost());
    assertNotNull(uri.getQueryParams().getFirst("code_challenge"));
    var request = new MockHttpServletRequest();
    request.setSession(session);
    request.setParameter("state", URLDecoder.decode(uri.getQueryParams().getFirst("state"), StandardCharsets.UTF_8));
    var response = new MockHttpServletResponse();
    try {
      oauth.onSuccess(request, response, new OAuth2AuthenticationToken(identity, identity.getAuthorities(), "google"));
      assertEquals("/account?google=linked", response.getRedirectedUrl());
    } finally {
      SecurityContextHolder.clearContext();
    }
    assertEquals(customer.getUsername(), google.signIn(identity));
    assertEquals(identity.getSubject(), profiles.findById(customer.getId()).orElseThrow().getGoogleSubject());
    assertEquals(customer.getUsername(), google.signIn(googleUser(identity.getSubject(), "updated." + customer.getEmail(), true)));
    assertEquals("updated." + customer.getEmail(), profiles.findById(customer.getId()).orElseThrow().getGoogleEmail());
    assertTrue(passwords.matches(PASSWORD, accounts.findById(customer.getId()).orElseThrow().getPassword()));
  }

  @Test
  void googleSignInReturnsToThePageAndQueryWhereLoginStarted() throws Exception {
    String target = "/reservations/new?date=2098-09-05";
    mvc.perform(get(target)).andExpect(model().attribute("loginReturnTo", target))
        .andExpect(content().string(containsString("href=\"/login?returnTo=")));
    mvc.perform(get("/login").param("returnTo", target)).andExpect(model().attribute("googleReturnTo", target))
        .andExpect(content().string(containsString("href=\"/oauth2/authorization/google?returnTo=")));
    var session = new MockHttpSession();
    String state = startGoogleSignIn(session, target);
    assertEquals(target, completeGoogleSignIn(session, state, "/menu"));
  }

  @Test
  void googleSignInFallsBackToHomeWithoutAnAllowedPage() throws Exception {
    for (String target : List.of("", "https://example.invalid", "///menu", "/login")) {
      var session = new MockHttpSession();
      String state = startGoogleSignIn(session, target);
      assertEquals("/", completeGoogleSignIn(session, state, null));
    }
  }

  @Test
  void cancellingGoogleSignInRetainsThePageForARetry() throws Exception {
    String target = "/reservations/new?date=2098-09-05";
    var session = new MockHttpSession();
    String state = startGoogleSignIn(session, target);
    String location = mvc.perform(get("/login/oauth2/code/google").session(session)
        .param("error", "access_denied").param("state", state))
        .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
    var parameters = UriComponentsBuilder.fromUriString(location).build().getQueryParams();
    assertEquals("failed", parameters.getFirst("google"));
    assertEquals(target, URLDecoder.decode(parameters.getFirst("returnTo"), StandardCharsets.UTF_8));
  }

  private String startGoogleSignIn(MockHttpSession session, String target) throws Exception {
    String location = mvc.perform(get("/oauth2/authorization/google").param("returnTo", target).session(session))
        .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
    var authorization = UriComponentsBuilder.fromUriString(location).build();
    assertFalse(authorization.getQueryParams().containsKey("returnTo"));
    return URLDecoder.decode(authorization.getQueryParams().getFirst("state"), StandardCharsets.UTF_8);
  }

  private String completeGoogleSignIn(MockHttpSession session, String state, String callbackTarget) throws Exception {
    return completeGoogleSignIn(session, state, callbackTarget,
        googleUser("return-test-user", "return-test-user@example.test", true));
  }

  private String completeGoogleSignIn(MockHttpSession session, String state, String callbackTarget,
      DefaultOidcUser identity) throws Exception {
    var request = new MockHttpServletRequest();
    request.setSession(session);
    request.setParameter("state", state);
    if (callbackTarget != null) request.setParameter("returnTo", callbackTarget);
    var response = new MockHttpServletResponse();
    assertNotNull(oauth.requests().removeAuthorizationRequest(request, response));
    try {
      oauth.onSuccess(request, response, new OAuth2AuthenticationToken(identity, identity.getAuthorities(), "google"));
      return response.getRedirectedUrl();
    } finally {
      SecurityContextHolder.clearContext();
    }
  }

  @Test
  void firstGoogleSignInCreatesOneCustomerWithoutPhone() throws Exception {
    var identity = googleUser("new-google-user", "new-google-user@example.test", true);
    String username = google.signIn(identity);
    assertEquals(username, google.signIn(identity));
    var account = accounts.findByUsername(username).orElseThrow();
    assertEquals("BUYER", account.getRole());
    assertEquals("Google Guest", account.getFullName());
    assertNull(account.getPhone());
    assertEquals("https://lh3.googleusercontent.com/mock-avatar", customerAccounts.profile(account).getAvatarUrl());
    mvc.perform(get("/account").with(user(username).roles("BUYER"))).andExpect(status().isOk())
        .andExpect(content().string(containsString("Đã liên kết")));
  }

  @Test
  void customerPhoneAndEmployeeUsernameUseSeparateLoginPaths() throws Exception {
    var buyer = accounts.save(UserAccount.customer("Khách đăng nhập", "buyer-login@example.test", "0947000111",
        "login-test-buyer", passwords.encode(PASSWORD)));
    var employee = accounts.save(new UserAccount("0947000222", passwords.encode(PASSWORD), "STAFF"));
    var admin = accounts.save(new UserAccount("0947000333", passwords.encode(PASSWORD), "ADMIN"));
    mvc.perform(get("/login")).andExpect(status().isOk())
        .andExpect(content().string(containsString("action=\"/login/password\"")))
        .andExpect(content().string(containsString("name=\"password\"")))
        .andExpect(content().string(containsString("/login/forgot-password")))
        .andExpect(content().string(containsString("/oauth2/authorization/google")))
        .andExpect(content().string(not(containsString("/staff/login"))))
        .andExpect(content().string(not(containsString("/login/sms/"))));
    for (String path : List.of("/", "/menu", "/register", "/login/forgot-password")) {
      mvc.perform(get(path)).andExpect(status().isOk()).andExpect(content().string(not(containsString("/staff/login"))));
    }
    mvc.perform(get("/register")).andExpect(content().string(containsString("id=\"register-email\"")));
    mvc.perform(post("/login/sms/send").with(user(buyer.getUsername()).roles("BUYER")).with(csrf()))
        .andExpect(status().isNotFound());
    mvc.perform(post("/login/sms/verify").with(user(buyer.getUsername()).roles("BUYER")).with(csrf()))
        .andExpect(status().isNotFound());
    for (String path : List.of("/staff", "/staff/dashboard", "/admin", "/admin/dashboard")) {
      mvc.perform(get(path)).andExpect(redirectedUrlPattern("**/staff/login"));
    }
    mvc.perform(get("/account")).andExpect(redirectedUrlPattern("**/login"));
    mvc.perform(get("/staff/login")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Đăng nhập hệ thống quản lý")))
        .andExpect(content().string(containsString("action=\"/staff/login\"")))
        .andExpect(content().string(containsString("name=\"password\"")))
        .andExpect(content().string(not(containsString("href=\"/login\""))))
        .andExpect(content().string(not(containsString("/register"))))
        .andExpect(content().string(not(containsString("Google"))));
    mvc.perform(post("/staff/login").param("username", employee.getUsername()).param("password", PASSWORD))
        .andExpect(status().isForbidden());
    mvc.perform(post("/staff/login").with(csrf()).param("username", buyer.getUsername()).param("password", PASSWORD))
        .andExpect(redirectedUrl("/staff/login?error"));
    mvc.perform(get("/staff/login").param("error", "")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Tên đăng nhập hoặc mật khẩu không đúng.")));
    mvc.perform(post("/api/auth/login").contentType("application/json")
        .content(objectMapper.writeValueAsString(Map.of("username", buyer.getUsername(), "password", PASSWORD))))
        .andExpect(status().isUnauthorized());
    mvc.perform(post("/login").with(csrf()).param("username", employee.getUsername()).param("password", PASSWORD))
        .andExpect(status().isMethodNotAllowed());
    for (var internal : List.of(employee, admin)) {
      mvc.perform(post("/login/password").with(csrf()).param("phone", internal.getUsername()).param("password", PASSWORD))
          .andExpect(status().isOk()).andExpect(model().attributeExists("passwordError"));
    }
    var buyerSession = new MockHttpSession();
    signIn(buyerSession, buyer.getPhone());
    mvc.perform(get("/account").session(buyerSession)).andExpect(status().isOk());
    for (String path : List.of("/staff/dashboard", "/admin/dashboard")) {
      mvc.perform(get(path).session(buyerSession)).andExpect(status().isForbidden());
    }
    var staffSession = new MockHttpSession();
    mvc.perform(post("/staff/login").session(staffSession).with(csrf())
        .param("username", employee.getUsername()).param("password", PASSWORD))
        .andExpect(redirectedUrl("/staff/dashboard"));
    mvc.perform(get("/staff/dashboard").session(staffSession)).andExpect(status().isOk());
    mvc.perform(get("/admin/dashboard").session(staffSession)).andExpect(status().isForbidden());
    mvc.perform(get("/account").session(staffSession)).andExpect(status().isForbidden());
    var adminSession = new MockHttpSession();
    mvc.perform(post("/staff/login").session(adminSession).with(csrf())
        .param("username", admin.getUsername()).param("password", PASSWORD))
        .andExpect(redirectedUrl("/admin/dashboard"));
    mvc.perform(get("/admin/dashboard").session(adminSession)).andExpect(status().isOk());
    mvc.perform(get("/account").session(adminSession)).andExpect(status().isForbidden());
    mvc.perform(post("/api/auth/login").contentType("application/json")
        .content(objectMapper.writeValueAsString(Map.of("username", employee.getUsername(), "password", PASSWORD))))
        .andExpect(status().isOk()).andExpect(jsonPath("$.accessToken").isString());
  }

  @Test
  void createsAccountOnlyAfterEmailVerificationAndKeepsPhoneLogin() throws Exception {
    String phone = "0971234567";
    String email = "register@example.test";
    var session = new MockHttpSession();
    register(session, phone, "REGISTER@EXAMPLE.TEST", null).andExpect(redirectedUrl("/register"));
    assertTrue(accounts.findByEmailIgnoreCase(email).isEmpty());
    assertTrue(accounts.findByUsername("phone:" + phone).isEmpty());
    mvc.perform(get("/register").session(session)).andExpect(content().string(containsString("r***@e***.test")))
        .andExpect(content().string(not(containsString(email))));
    String code = sentCode(email);
    mvc.perform(post("/register/verify").session(new MockHttpSession()).with(csrf()).param("code", code))
        .andExpect(flash().attributeExists("registrationError"));
    mvc.perform(post("/register/verify").session(session).with(csrf()).param("code", code))
        .andExpect(redirectedUrl("/"));
    var saved = accounts.findByEmailIgnoreCase(email).orElseThrow();
    assertEquals("Nguyễn An", saved.getFullName());
    assertEquals(email, saved.getEmail());
    assertEquals(phone, saved.getPhone());
    assertNull(saved.getVerifiedPhone());
    assertNotNull(saved.getEmailVerifiedAt());
    assertTrue(passwords.matches(PASSWORD, saved.getPassword()));
    mvc.perform(get("/account").session(session)).andExpect(status().isOk());
    mvc.perform(post("/register/verify").session(session).with(csrf()).param("code", code))
        .andExpect(redirectedUrl("/account"));
    signIn(new MockHttpSession(), phone);

    mvc.perform(post("/account/google/link").session(session).with(csrf())).andExpect(header().string("Location",
        org.hamcrest.Matchers.startsWith("https://accounts.google.com/")));
    assertThrows(OAuth2AuthenticationException.class,
        () -> google.link(saved.getId(), googleUser("different-mailbox", "different@example.test", true)));
    var identity = googleUser("registered-mailbox", email, true);
    assertEquals(saved.getUsername(), google.link(saved.getId(), identity));
    assertEquals(saved.getUsername(), google.signIn(identity));
  }

  @Test
  void registrationResumesTheGuestTableDraft() throws Exception {
    jdbc.update("insert into restaurant_tables(code, table_type, capacity, active) values (?, ?, ?, ?)",
        "REGISTER-QA-TABLE", "Bàn nhỏ", 4, true);
    Long tableId = jdbc.queryForObject("select id from restaurant_tables where code='REGISTER-QA-TABLE'", Long.class);
    var session = new MockHttpSession();
    String draft = (String) mvc.perform(get("/reservations/new").session(session)
        .param("date", schedule.today().plusDays(1).toString()).param("time", "18:00").param("guests", "3").param("tableId", tableId.toString()))
        .andExpect(status().isOk()).andReturn().getModelAndView().getModel().get("bookingDraft");
    String target = "/reservations/new?draft=" + draft;
    mvc.perform(get("/register").session(session).param("returnTo", target))
        .andExpect(model().attribute("registrationReturnTo", target));
    register(session, "0966543210", "booking-register@example.test", target).andExpect(redirectedUrl("/register"));
    mvc.perform(post("/register/verify").session(session).with(csrf())
        .param("code", sentCode("booking-register@example.test")))
        .andExpect(redirectedUrl(target));
    var resumed = (ReservationForm) mvc.perform(get(target).session(session))
        .andExpect(view().name("web/reservation-form"))
        .andReturn().getModelAndView().getModel().get("form");
    assertNull(resumed.getTableId());
    assertEquals(LocalTime.of(18, 0), resumed.getTime());
    assertEquals("Nguyễn An", resumed.getGuestName());
    assertEquals("booking-register@example.test", resumed.getGuestEmail());
  }

  @Test
  void passwordLoginReturnsToBookingDraftAndCanCreateReservation() throws Exception {
    jdbc.update("insert into restaurant_tables(code, table_type, capacity, active) values (?, ?, ?, ?)",
        "PASSWORD-QA-TABLE", "Bàn nhỏ", 4, true);
    Long tableId = jdbc.queryForObject("select id from restaurant_tables where code='PASSWORD-QA-TABLE'", Long.class);
    String phone = "0912345678";
    String username = "password-booking-" + UUID.randomUUID();
    var customer = UserAccount.customer("Khách mật khẩu", null, phone, username, passwords.encode(PASSWORD));
    customer.verifyPhone(phone);
    accounts.saveAndFlush(customer);

    var session = new MockHttpSession();
    String date = schedule.today().plusDays(2).toString();
    String draft = (String) mvc.perform(get("/reservations/new").session(session)
        .param("date", date).param("time", "18:00").param("guests", "2").param("tableId", tableId.toString()))
        .andExpect(status().isOk()).andReturn().getModelAndView().getModel().get("bookingDraft");
    String target = "/reservations/new?draft=" + draft;

    mvc.perform(post("/login/password").session(session).with(csrf()).param("phone", phone)
        .param("password", PASSWORD).param("returnTo", target)).andExpect(redirectedUrl(target));

    var form = (ReservationForm) mvc.perform(get(target).session(session)).andExpect(status().isOk())
        .andExpect(model().attribute("bookingCustomer", true))
        .andExpect(model().attribute("bookingProfileMissing", false))
        .andReturn().getModelAndView().getModel().get("form");
    assertEquals("Khách mật khẩu", form.getGuestName());
    assertEquals(phone, form.getGuestPhone());

    mvc.perform(post("/reservations").session(session).with(csrf()).param("draft", draft)
        .param("tableId", tableId.toString()).param("date", date).param("time", "18:00")
        .param("guests", "2").param("consentAccepted", "true"))
        .andExpect(redirectedUrlPattern("/reservations/confirmation?code=*"));
    assertEquals(1, bookings.findByCustomerIdOrderByReservationDateAscReservationTimeAscIdAsc(customer.getId()).size());
  }

  @Test
  void registrationRejectsInvalidOrDuplicateContactWithoutSendingMail() throws Exception {
    var other = account();
    var session = new MockHttpSession();
    register(session, "12345678", "not-an-email", null)
        .andExpect(model().attributeHasFieldErrors("registrationForm", "email", "phone"));
    register(session, "0981234567", "", null)
        .andExpect(model().attributeHasFieldErrors("registrationForm", "email"));
    register(session, "+84 901 234 567", "unique@example.test", null)
        .andExpect(model().attributeHasFieldErrors("registrationForm", "phone"));
    register(session, "0981234567", other.getEmail().toUpperCase(java.util.Locale.ROOT), null)
        .andExpect(model().attributeHasFieldErrors("registrationForm", "email"));
    verifyNoInteractions(mail);
  }

  @Test
  void registrationLimitsResendAndFailedCodes() throws Exception {
    String email = "attempts-register@example.test";
    var session = new MockHttpSession();
    register(session, "0921234567", email, null).andExpect(redirectedUrl("/register"));
    String code = sentCode(email);
    mvc.perform(post("/register/resend").session(session).with(csrf())).andExpect(flash().attributeExists("registrationError"));
    String wrong = "000000".equals(code) ? "111111" : "000000";
    for (int i = 0; i < 5; i++) {
      mvc.perform(post("/register/verify").session(session).with(csrf()).param("code", wrong))
          .andExpect(flash().attributeExists("registrationError"));
    }
    mvc.perform(post("/register/verify").session(session).with(csrf()).param("code", code))
        .andExpect(flash().attribute("registrationError", "Bạn đã nhập sai quá nhiều lần. Vui lòng yêu cầu mã mới."));
    assertTrue(accounts.findByEmailIgnoreCase(email).isEmpty());
  }

  @Test
  void legacyCustomerVerifiesThenChangesRecoveryEmailWithTheCurrentPassword() throws Exception {
    String phone = "0911234567";
    var legacy = accounts.save(UserAccount.customer("Khách cũ", null, "+84 911 234 567",
        "legacy:" + UUID.randomUUID(), passwords.encode(PASSWORD)));
    var booking = legacyBooking();
    booking.assignCustomer(legacy);
    bookings.saveAndFlush(booking);
    var session = new MockHttpSession();
    var otherSession = new MockHttpSession();
    signIn(session, phone);
    signIn(otherSession, phone);

    mvc.perform(post("/account/email/request").session(session).with(csrf()).param("email", "unused@example.test")
        .param("password", "wrong-password")).andExpect(flash().attribute("emailError", "Mật khẩu hiện tại không đúng."));
    verifyNoInteractions(mail);
    String first = "legacy-verified@example.test";
    requestProfileEmail(session, first, PASSWORD);
    assertNull(accounts.findById(legacy.getId()).orElseThrow().getEmail());
    mvc.perform(get("/account").session(session)).andExpect(content().string(containsString("l***@e***.test")));
    verifyProfileEmail(session, sentCode(first)).andExpect(flash().attributeExists("emailNotice"));
    assertNotNull(accounts.findById(legacy.getId()).orElseThrow().getEmailVerifiedAt());
    mvc.perform(get("/account").session(otherSession)).andExpect(status().is3xxRedirection());
    mvc.perform(get("/account").session(session)).andExpect(content().string(containsString(first)));

    clearInvocations(mail);
    String replacement = "legacy-replacement@example.test";
    requestProfileEmail(session, replacement, PASSWORD);
    assertEquals(first, accounts.findById(legacy.getId()).orElseThrow().getEmail());
    String code = sentCode(replacement);
    verifyProfileEmail(session, code).andExpect(flash().attributeExists("emailNotice"));
    verifyProfileEmail(session, code).andExpect(flash().attributeExists("emailError"));
    var saved = accounts.findById(legacy.getId()).orElseThrow();
    assertEquals(replacement, saved.getEmail());
    assertNotNull(saved.getEmailVerifiedAt());
    assertEquals(legacy.getId(), bookings.findByCode(booking.getCode()).orElseThrow().getCustomerId());
  }

  @Test
  void googleOnlyCustomerReauthenticatesAtTheLinkedEmailBeforeChangingEmail() throws Exception {
    String old = "google-email-change@example.test";
    String replacement = "google-email-new@example.test";
    var identity = googleUser("google-email-change", old, true);
    String username = google.signIn(identity);
    var viewer = user(username).roles("BUYER");
    var session = new MockHttpSession();
    mvc.perform(post("/account/email/request").session(session).with(viewer).with(csrf()).param("email", replacement))
        .andExpect(redirectedUrl("/account#account-email")).andExpect(flash().attributeCount(0));
    String oldCode = sentCode(old);
    String wrong = "000000".equals(oldCode) ? "111111" : "000000";
    mvc.perform(post("/account/email/verify").session(session).with(viewer).with(csrf()).param("code", wrong))
        .andExpect(flash().attribute("emailError", "Mã xác minh chưa đúng. Bạn còn 4 lần thử."));
    verifyNoMoreInteractions(mail);
    mvc.perform(post("/account/email/verify").session(session).with(viewer).with(csrf()).param("code", oldCode))
        .andExpect(flash().attributeCount(0));
    assertEquals(old, accounts.findByUsername(username).orElseThrow().getEmail());

    var deliveries = ArgumentCaptor.forClass(SimpleMailMessage.class);
    verify(mail, times(2)).send(deliveries.capture());
    var latest = deliveries.getValue();
    assertArrayEquals(new String[]{replacement}, latest.getTo());
    mvc.perform(post("/account/email/verify").session(session).with(viewer).with(csrf()).param("code", mailCode(latest)))
        .andExpect(flash().attributeExists("emailNotice"));
    assertEquals(replacement, accounts.findByUsername(username).orElseThrow().getEmail());
    assertEquals(username, google.signIn(identity));
  }

  @Test
  void legacyGoogleRecoveryRequiresTheOldPasswordAndKeepsTheSameAccount() throws Exception {
    var legacy = account();
    var identity = googleUser("legacy-" + legacy.getUsername(), legacy.getEmail(), true);
    var session = new MockHttpSession();
    String state = startGoogleSignIn(session, "/menu");
    var request = new MockHttpServletRequest();
    request.setSession(session);
    request.setParameter("state", state);
    var response = new MockHttpServletResponse();
    assertNotNull(oauth.requests().removeAuthorizationRequest(request, response));
    try {
      oauth.onSuccess(request, response, new OAuth2AuthenticationToken(identity, identity.getAuthorities(), "google"));
      assertEquals("/login/recover", response.getRedirectedUrl());
    } finally {
      SecurityContextHolder.clearContext();
    }
    assertTrue(session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY) == null);
    mvc.perform(post("/login/recover").session(session).with(csrf())
        .param("username", legacy.getUsername()).param("password", "wrong"))
        .andExpect(model().attributeExists("recoveryError"));
    mvc.perform(post("/login/recover").session(session).with(csrf())
        .param("username", legacy.getUsername()).param("password", PASSWORD))
        .andExpect(redirectedUrl("/menu"));
    assertEquals(legacy.getId(), profiles.findAccountIdByGoogleSubject(identity.getSubject()).orElseThrow());
  }

  @Test
  void googleBookingKeepsSelectionAndCanCreateBookingWithPhone() throws Exception {
    jdbc.update("insert into restaurant_tables(code, table_type, capacity, active) values (?, ?, ?, ?)",
        "GOOGLE-QA-TABLE", "Bàn nhỏ", 4, true);
    jdbc.update("insert into restaurant_tables(code, table_type, capacity, active) values (?, ?, ?, ?)",
        "GOOGLE-QA-VIP", "Phòng VIP", 8, true);
    var session = new MockHttpSession();
    String date = schedule.lastBookingDate().toString();
    Long tableId = jdbc.queryForObject("select id from restaurant_tables where code='GOOGLE-QA-TABLE'", Long.class);
    jdbc.update("insert into dishes(name,description,price,category_name,available) values (?,?,?,'Món chính',true)",
        "Món giỏ Google QA", "", 100000);
    Long dishId = jdbc.queryForObject("select id from dishes where name='Món giỏ Google QA'", Long.class);
    String quantityField = "preorderQuantities[" + dishId + "]";
    String guestDraft = (String) mvc.perform(get("/reservations/new").session(session)
        .param("date", date).param("time", "18:30").param("guests", "3").param("tableId", tableId.toString()))
        .andExpect(view().name("web/reservation-form"))
        .andReturn().getModelAndView().getModel().get("bookingDraft");
    String start = mvc.perform(post("/reservations").session(session).with(csrf()).param("date", date)
        .param("draft", guestDraft).param("tableId", tableId.toString())
        .param("time", "18:30").param("guests", "3").param("_preferredKind", "on").param("preferredKind", "VIP").param("note", "Ghi chú của lịch Google")
        .param(quantityField, "3").param("preorderNote", "Để sốt riêng")
        .param("consentAccepted", "true").param("loginOnly", "true")).andReturn().getResponse().getRedirectedUrl();
    assertNotNull(start);
    String target = URLDecoder.decode(UriComponentsBuilder.fromUriString(start).build()
        .getQueryParams().getFirst("returnTo"), StandardCharsets.UTF_8);
    String draft = UriComponentsBuilder.fromUriString(target).build().getQueryParams().getFirst("draft");
    assertEquals(guestDraft, draft);
    var identity = googleUser("google-booking-qa", "google-booking-qa@example.test", true);
    String state = startGoogleSignIn(session, target);
    assertEquals(target, completeGoogleSignIn(session, state, null, identity));

    var resumed = (ReservationForm) mvc.perform(get(target).session(session)).andExpect(status().isOk())
        .andExpect(content().string(not(containsString("HOÀN THIỆN HỒ SƠ CỦA BẠN"))))
        .andExpect(model().attribute("bookingProfileMissing", true)).andReturn().getModelAndView().getModel().get("form");
    assertEquals(LocalDate.parse(date), resumed.getDate());
    assertEquals(LocalTime.of(18, 30), resumed.getTime());
    assertEquals(3, resumed.getGuests());
    assertEquals("VIP", resumed.getPreferredKind().name());
    assertEquals("Google Guest", resumed.getGuestName());
    assertNull(resumed.getGuestPhone());
    assertEquals("Ghi chú của lịch Google", resumed.getNote());
    assertNull(resumed.getTableId());
    assertTrue(resumed.isConsentAccepted());
    assertEquals(identity.getEmail(), resumed.getGuestEmail());
    assertEquals(Map.of(dishId, 3), resumed.getPreorderQuantities());
    assertEquals("Để sốt riêng", resumed.getPreorderNote());
    mvc.perform(post("/reservations/quote").session(session).with(csrf()).param("draft", draft)
        .param("date", date).param("time", "18:30").param("guests", "3").param(quantityField, "3"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.deposit").value("500000"));
    mvc.perform(post("/reservations/quote").session(session).with(csrf()).param("draft", draft)
        .param("date", date).param("time", "18:30").param("guests", "3").param("preferredKind", "").param(quantityField, "3"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.deposit").value("210000"));
    var unchecked = mvc.perform(post("/reservations").session(session).with(csrf()).param("draft", draft)
        .param("_preferredKind", "on").param("choose", "true")
        .param("date", date).param("time", "18:30").param("guests", "3").param(quantityField, "3"))
        .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
    var uncheckedDraft = (ReservationForm) mvc.perform(get(unchecked).session(session)).andExpect(status().isOk())
        .andReturn().getModelAndView().getModel().get("form");
    assertNull(uncheckedDraft.getPreferredKind());
    mvc.perform(post("/reservations").session(session).with(csrf()).param("draft", draft)
        .param("_preferredKind", "on").param("preferredKind", "VIP")
        .param("tableId", tableId.toString())
        .param(quantityField, "3").param("preorderNote", "Để sốt riêng").param("preorderExpectedTotal", "300000")
        .param("expectedDeposit", "500000")
        .param("date", date).param("time", "18:30").param("guests", "3")
        .param("guestName", resumed.getGuestName()).param("guestPhone", "0901234568")
        .param("guestEmail", identity.getEmail()).param("consentAccepted", "true"))
        .andExpect(redirectedUrlPattern("/reservations/confirmation?code=*"));
    Long owner = profiles.findAccountIdByGoogleSubject(identity.getSubject()).orElseThrow();
    var saved = bookings.findByCustomerIdOrderByReservationDateAscReservationTimeAscIdAsc(owner).getFirst();
    assertEquals(identity.getEmail(), saved.getGuestEmail());
    assertEquals(new java.math.BigDecimal("500000"), saved.getDepositAmount());
    assertEquals("VIP", saved.getRequestedTableKind());
    var allocated = bookings.findOneById(saved.getId()).orElseThrow().getTable();
    assertNotNull(allocated);
    assertEquals("GOOGLE-QA-VIP", allocated.getCode());
    assertTrue(allocated.getCapacity() >= saved.getGuestCount());
    mvc.perform(get("/account/reservations").session(session)).andExpect(content().string(containsString(saved.getCode())))
        .andExpect(content().string(containsString("Phòng VIP")));
  }

  @Test
  void googleSignInRepairsMissingContactWithoutOverwritingCustomerEdits() {
    var identity = googleUser("missing-google-contact", "missing-google-contact@example.test", true);
    String username = google.signIn(identity);
    var account = accounts.findByUsername(username).orElseThrow();
    account.updateCustomerContact(null, null, null);
    accounts.saveAndFlush(account);
    assertEquals(username, google.signIn(identity));
    account = accounts.findByUsername(username).orElseThrow();
    assertEquals("Google Guest", account.getFullName());
    assertEquals(identity.getEmail(), account.getEmail());

    account.updateCustomerContact("Tên khách đã sửa", "updated-contact@example.test", "0901234569");
    accounts.saveAndFlush(account);
    assertEquals(username, google.signIn(identity));
    account = accounts.findByUsername(username).orElseThrow();
    assertEquals("Tên khách đã sửa", account.getFullName());
    assertEquals("updated-contact@example.test", account.getEmail());
    assertEquals("0901234569", account.getPhone());
  }

  private ResultActions register(MockHttpSession session, String phone, String email,
      String target) throws Exception {
    var request = post("/register").session(session).with(csrf()).param("fullName", "Nguyễn An")
        .param("phone", phone).param("email", email).param("password", PASSWORD).param("confirmPassword", PASSWORD);
    if (target != null) request.param("returnTo", target);
    return mvc.perform(request);
  }

  private void signIn(MockHttpSession session, String phone) throws Exception {
    mvc.perform(post("/login/password").session(session).with(csrf()).param("phone", phone).param("password", PASSWORD))
        .andExpect(redirectedUrl("/"));
  }

  private void requestProfileEmail(MockHttpSession session, String email, String password) throws Exception {
    mvc.perform(post("/account/email/request").session(session).with(csrf()).param("email", email)
        .param("password", password)).andExpect(redirectedUrl("/account#account-email")).andExpect(flash().attributeCount(0));
  }

  private ResultActions verifyProfileEmail(MockHttpSession session, String code) throws Exception {
    return mvc.perform(post("/account/email/verify").session(session).with(csrf()).param("code", code));
  }

  private String sentCode(String email) {
    var delivery = ArgumentCaptor.forClass(SimpleMailMessage.class);
    verify(mail).send(delivery.capture());
    assertArrayEquals(new String[]{email}, delivery.getValue().getTo());
    return mailCode(delivery.getValue());
  }

  private static String mailCode(SimpleMailMessage message) {
    return Pattern.compile("[0-9]{6}").matcher(message.getText()).results().findFirst().orElseThrow().group();
  }

  private UserAccount account() {
    String username = "qa_" + UUID.randomUUID().toString().substring(0, 16);
    return accounts.save(UserAccount.customer("Khách T3L", username + "@example.test", "0901234567",
        username, passwords.encode(PASSWORD)));
  }

  private String bookingDraft(MockHttpSession session, UserAccount owner) throws Exception {
    String draft = (String) mvc.perform(get("/reservations/new").session(session)
        .with(user(owner.getUsername()).roles("BUYER"))).andExpect(status().isOk())
        .andReturn().getModelAndView().getModel().get("bookingDraft");
    assertNotNull(draft);
    return draft;
  }

  private Reservation legacyBooking() {
    String code = "T3L-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase(java.util.Locale.ROOT);
    var reservation = new Reservation(code, "Khách T3L", "0901234567", null, null,
        LocalDate.of(2098, 9, 5), LocalTime.of(18, 0), 2, null, true);
    return bookings.save(reservation);
  }

  private DefaultOidcUser googleUser(String subject, String email, boolean verified) {
    Instant now = Instant.now();
    return new DefaultOidcUser(List.of(), new OidcIdToken("mock-google-id-token", now, now.plusSeconds(60),
        Map.of("sub", subject, "email", email, "email_verified", verified, "name", "Google Guest",
            "given_name", "Guest", "family_name", "Google",
            "picture", "https://lh3.googleusercontent.com/mock-avatar")));
  }
}
