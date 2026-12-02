package t3l.restaurant.t3l_restaurant.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import t3l.restaurant.t3l_restaurant.dto.ReservationCancellationForm;
import t3l.restaurant.t3l_restaurant.dto.ReservationForm;
import t3l.restaurant.t3l_restaurant.dto.ReservationUpdateForm;
import t3l.restaurant.t3l_restaurant.dto.VoucherForm;
import t3l.restaurant.t3l_restaurant.entity.PaymentIntent;
import t3l.restaurant.t3l_restaurant.entity.UserAccount;
import t3l.restaurant.t3l_restaurant.entity.DiningOrder;
import t3l.restaurant.t3l_restaurant.entity.Reservation;
import t3l.restaurant.t3l_restaurant.entity.ReservationEmail;
import t3l.restaurant.t3l_restaurant.entity.TableKind;
import t3l.restaurant.t3l_restaurant.repository.EmployeeActivityRepository;
import t3l.restaurant.t3l_restaurant.repository.ReservationRepository;
import t3l.restaurant.t3l_restaurant.repository.UserAccountRepository;
import t3l.restaurant.t3l_restaurant.repository.PaymentIntentRepository;
import t3l.restaurant.t3l_restaurant.repository.RestaurantTableRepository;
import t3l.restaurant.t3l_restaurant.repository.SepayTransferRepository;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.doReturn;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:staff_operations;MODE=MySQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.username=sa", "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.jpa.open-in-view=false", "spring.sql.init.mode=never", "app.google.client-id=", "app.google.client-secret=",
    "spring.mail.username=", "spring.mail.password=",
    "spring.data.mongodb.uri=mongodb://127.0.0.1:27099/t3lStaffTest?serverSelectionTimeoutMS=200",
    "app.jwt.secret=Y3VzdG9tZXItYWNjb3VudHMtdGVzdC1rZXktdGhpcy1pcy1mb3ItdGVzdHMtb25seQ==",
    "app.staff.username=staff", "app.admin.username=admin"
})
@AutoConfigureMockMvc
class StaffOperationsIntegrationTest {
  private static final String STAFF = "staff";
  private static final LocalDate TODAY = LocalDate.of(2032, 2, 13);
  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired TestClock clock;
  @Autowired ReservationRepository reservations;
  @Autowired ReservationService bookings;
  @Autowired ReservationManagementService changes;
  @Autowired UserAccountRepository accounts;
  @Autowired PreorderService preorders;
  @Autowired VoucherService vouchers;
  @Autowired PaymentIntentRepository paymentIntents;
  @Autowired RestaurantTableRepository restaurantTables;
  @Autowired SepayTransferRepository sepayTransfers;
  @Autowired PaymentVerificationService sepayVerification;
  @Autowired PaymentIntentService checkout;
  @SpyBean SepayProperties sepay;
  @Autowired EmployeeActivityRepository employeeActivities;
  private Long tableOne;
  private Long tableTwo;
  private Long smallTable;
  private Long dishId;

  @TestConfiguration
  static class FixedSchedule {
    @Bean TestClock staffTestClock() { return new TestClock(); }
    @Bean @Primary ReservationSchedule testSchedule(TestClock clock) {
      return new ReservationSchedule(LocalTime.of(10, 0), LocalTime.of(22, 0), 120, 30, clock);
    }
  }

  static class TestClock extends Clock {
    private final ZoneId zone = ZoneId.of("Asia/Ho_Chi_Minh");
    private volatile Instant instant;
    void at(LocalDateTime time) { instant = time.atZone(zone).toInstant(); }
    @Override public ZoneId getZone() { return zone; }
    @Override public Clock withZone(ZoneId zone) { return Clock.fixed(instant, zone); }
    @Override public Instant instant() { return instant; }
  }

  @BeforeEach
  void prepare() {
    clock.at(TODAY.atTime(11, 0));
    for (String table : List.of("employee_activity", "sepay_transfers", "payment_intents", "voucher_usages", "vouchers", "dining_payments", "dining_order_items", "dining_orders",
        "reservation_events", "reservation_emails", "reservation_change_requests", "reservations",
        "cash_sales", "staff_shifts", "restaurant_tables", "dishes", "payment_reference_claims")) {
      jdbc.update("delete from " + table);
    }
    jdbc.update("insert into restaurant_tables(code,table_type,capacity,active) values "
        + "('S01','Sảnh chính',4,true),('S02','Sảnh chính',4,true),('V01','Phòng riêng',2,true)");
    jdbc.update("insert into dishes(name,description,price,category_name,available) values "
        + "('Bít tết','Bít tết nướng',250000,'Món chính',true)");
    tableOne = id("select id from restaurant_tables where code='S01'");
    tableTwo = id("select id from restaurant_tables where code='S02'");
    smallTable = id("select id from restaurant_tables where code='V01'");
    dishId = id("select id from dishes");
    accounts.findByUsername("staff-two").orElseGet(() -> accounts.save(new UserAccount("staff-two", "unused", "STAFF")));
  }

  @Test
  void rejectsMalformedBookingInputsBeforeCreatingAReservation() throws Exception {
    for (String guests : List.of("", "0", "hai", "2.5", "2e0", "0x2", "1 2", "999999999999")) {
      mvc.perform(post("/reservations").with(csrf()).param("date", TODAY.toString()).param("time", "18:00")
          .param("guests", guests).param("guestName", "Nguyễn 1@").param("guestPhone", "0901234567a")
          .param("guestEmail", "khach@gmail").param("consentAccepted", "true"))
          .andExpect(status().isOk())
          .andExpect(model().attributeHasFieldErrors("form", "guests", "guestName", "guestPhone", "guestEmail"));
    }
    mvc.perform(post("/reservations/quote").with(csrf()).param("date", TODAY.toString())
        .param("time", "18:00").param("guests", "0x2"))
        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.field").value("guests"))
        .andExpect(jsonPath("$.message").value("Số khách phải là số nguyên hợp lệ."));
    staff(get("/staff/tables").param("guests", "0x2")).andExpect(status().isBadRequest());
    assertEquals(0, reservations.count());
  }

  @Test
  void validatesDeskContactAndRejectsDuplicateEmail() throws Exception {
    String phone = "0979132277";
    staff(post("/staff/reservations/customer").param("phone", phone).param("fullName", "Nguyễn @An")
        .param("email", "nguyen@gmail.com"))
        .andExpect(model().attribute("customerError", "Họ tên chỉ được gồm chữ cái và khoảng trắng."));
    staff(post("/staff/reservations/customer").param("phone", phone).param("fullName", "Nguyễn Ánh An")
        .param("email", "nguyen@gmail"))
        .andExpect(model().attribute("customerError", "Email không đúng định dạng, ví dụ ten@gmail.com."));
    assertTrue(accounts.findByUsername("desk:" + phone).isEmpty());
    staff(post("/staff/reservations/customer").param("phone", phone).param("fullName", "Nguyễn Ánh An")
        .param("email", "validation+desk@gmail.com"))
        .andExpect(model().attributeExists("bookingCustomer"));
    staff(post("/staff/reservations/customer").param("phone", "0979132278").param("fullName", "Trần Văn An")
        .param("email", "VALIDATION+DESK@gmail.com"))
        .andExpect(model().attribute("customerError", containsString("Email này đã được dùng")));
    assertTrue(accounts.findByUsername("desk:0979132278").isEmpty());
  }

  @Test
  void creditsAnInTimeSepayTransferDuringReconciliationAndKeepsTheTableReserved() throws Exception {
    var cutoff = TODAY.atTime(11, 5);
    var intent = sepayDeposit(cutoff);
    clock.at(cutoff.plusSeconds(15));

    bookings.releaseExpiredDeposit(intent.getReservationId());
    var reservation = reservations.findOneById(intent.getReservationId()).orElseThrow();
    assertEquals(Reservation.PENDING, reservation.getStatus());
    var deposit = checkout.customerDeposit(reservation);
    assertEquals("RECONCILING", deposit.status().status());
    assertFalse(deposit.status().payable());
    staff(get("/staff/reservations/list-status").param("ids", reservation.getId().toString()))
        .andExpect(jsonPath("$['" + reservation.getId() + "'].depositStatus").value("RECONCILING"));
    assertThrows(BookingException.class, () -> bookings.checkAvailability(sameTableSlot()));

    sepayVerification.process(intent.getId(), bankTransfer("timely", intent, 500000, cutoff.minusSeconds(1)), false);
    assertEquals("RECEIVED", paymentIntents.findById(intent.getId()).orElseThrow().getStatus());
    assertEquals("PAID", reservations.findOneById(intent.getReservationId()).orElseThrow().getDepositStatus());
  }

  @Test
  void keepsTheHistoryOfAnIncorrectTransferWhenTheCorrectAmountArrives() throws Exception {
    var cutoff = TODAY.atTime(11, 5);
    var intent = sepayDeposit(cutoff);
    var wrong = bankTransfer("wrong-amount", intent, 490000, cutoff.minusMinutes(1));
    var correct = bankTransfer("correct-amount", intent, 500000, cutoff.minusSeconds(2));
    clock.at(cutoff);
    sepayVerification.process(intent.getId(), wrong, false);
    assertEquals("REVIEW_REQUIRED", paymentIntents.findById(intent.getId()).orElseThrow().getStatus());
    assertTrue(paymentIntents.findPollableAfter(cutoff.minusDays(1), 0L,
        PaymentIntent.AMOUNT_MISMATCH, PageRequest.of(0, 10)).stream().anyMatch(i -> i.getId().equals(intent.getId())));

    sepayVerification.process(intent.getId(), correct, false);
    sepayVerification.process(intent.getId(), wrong, false);
    sepayVerification.process(intent.getId(), correct, false);
    assertEquals("correct-amount", paymentIntents.findById(intent.getId()).orElseThrow().getProviderTransactionId());
    var reservation = reservations.findOneById(intent.getReservationId()).orElseThrow();
    assertEquals(BigDecimal.valueOf(500000), reservation.getDepositPaid());
    assertEquals(2, sepayTransfers.count());
    var review = sepayVerification.reviews(intent.getReservationId(), PaymentIntent.DEPOSIT).getFirst();
    assertEquals(BigDecimal.valueOf(490000), review.getAmount());
    staff(get("/staff/reservations/" + intent.getReservationId())).andExpect(status().isOk())
        .andExpect(content().string(containsString("bank-wrong-amount")));
  }

  @Test
  void leavesAReleasedReservationClosedAndLetsStaffRecordTheReconciliation() throws Exception {
    var cutoff = TODAY.atTime(11, 5);
    var intent = sepayDeposit(cutoff);
    clock.at(cutoff.plusSeconds(60));
    bookings.releaseExpiredDeposit(intent.getReservationId());
    assertDoesNotThrow(() -> bookings.checkAvailability(sameTableSlot()));
    sepayVerification.process(intent.getId(), bankTransfer("released", intent, 500000, cutoff.minusSeconds(1)), false);

    var review = sepayVerification.reviews(intent.getReservationId(), PaymentIntent.DEPOSIT).getFirst();
    var reservation = reservations.findOneById(intent.getReservationId()).orElseThrow();
    assertEquals(Reservation.CANCELLED, reservation.getStatus());
    assertEquals(0, reservation.getDepositPaid().signum());
    assertEquals("REVIEW_REQUIRED", checkout.customerDeposit(reservation).status().status());
    String path = "/staff/reservations/" + reservation.getId() + "/sepay-review";
    staff(post(path).param("type", "DEPOSIT").param("transferId", review.getId().toString())
        .param("note", "Đã đối chiếu sao kê và hoàn khoản chuyển.")).andExpect(flash().attributeExists("notice"));
    var resolved = sepayTransfers.findById(review.getId()).orElseThrow();
    assertNotNull(resolved.getResolvedAt());
    assertEquals(STAFF, resolved.getResolvedBy());
    assertEquals(0, reservations.findOneById(reservation.getId()).orElseThrow().getDepositPaid().signum());
  }

  @Test
  void reconcilesAnExpiredInvoiceQrBeforeReissuingAndCollectsTheReplacementOnce() throws Exception {
    enableSepay();
    staff(post("/staff/shift/open").param("openingCash", "0")).andExpect(flash().attributeExists("notice"));
    var reservationId = walkIn("Khách kiểm thử hóa đơn", tableOne);
    String order = "/staff/orders/" + reservationId;
    staff(post(order + "/open")).andExpect(flash().attributeExists("notice"));
    staff(post(order + "/items").param("dishId", dishId.toString()).param("quantity", "1"))
        .andExpect(flash().attributeExists("notice"));
    staff(post(order + "/finalize")).andExpect(flash().attributeExists("notice"));
    var original = checkout.invoiceCheckout(reservationId).intent();
    staff(get(order)).andExpect(content().string(not(containsString("id=\"pos-menu-title\""))))
        .andExpect(content().string(not(containsString("Đến mục thu tiền"))));
    staff(get(order + "/receipt")).andExpect(header().string("Cache-Control", "no-store"))
        .andExpect(content().string(containsString("HÓA ĐƠN TÍNH TIỀN")))
        .andExpect(content().string(containsString(original.getPaymentCode())))
        .andExpect(content().string(containsString("amount=250000")));
    staff(get(order + "/receipt").param("print", "true")).andExpect(status().isOk());
    assertEquals(1L, id("select count(*) from payment_intents"));
    sepayVerification.process(original.getId(),
        bankTransfer("invoice-short", original, 240000, original.getCreatedAt()), false);

    clock.at(original.getExpiresAt().plusSeconds(60));
    staff(post(order + "/payment-intent")).andExpect(flash().attributeExists("notice"));
    assertEquals(original.getId(), checkout.invoiceCheckout(reservationId).intent().getId());
    var review = sepayVerification.reviews(reservationId, PaymentIntent.INVOICE).getFirst();
    staff(get(order)).andExpect(status().isOk()).andExpect(content().string(containsString("bank-invoice-short")));
    staff(post("/staff/reservations/" + reservationId + "/sepay-review").param("type", "INVOICE")
        .param("transferId", review.getId().toString()).param("note", "Đã hoàn giao dịch chưa đủ tiền."))
        .andExpect(flash().attributeExists("notice"));
    staff(get(order + "/payment-status")).andExpect(jsonPath("$.status").value("EXPIRED"));
    staff(post(order + "/payment-intent")).andExpect(flash().attributeExists("notice"));
    var replacement = checkout.invoiceCheckout(reservationId).intent();
    assertNotEquals(original.getId(), replacement.getId());
    assertEquals("CLOSED", paymentIntents.findById(original.getId()).orElseThrow().getStatus());

    sepayVerification.process(original.getId(),
        bankTransfer("old-invoice-qr", original, 250000, original.getExpiresAt().minusSeconds(1)), false);
    sepayVerification.process(replacement.getId(),
        bankTransfer("invoice-paid", replacement, 250000, replacement.getCreatedAt()), false);
    staff(get(order + "/payment-status")).andExpect(jsonPath("$.status").value("PAID"));
    staff(get(order + "/receipt")).andExpect(content().string(containsString("ĐÃ THANH TOÁN")))
        .andExpect(content().string(not(containsString("data-receipt-qr"))));
    staff(post(order + "/pay").param("method", "TRANSFER").param("paymentCode", replacement.getPaymentCode()))
        .andExpect(flash().attributeExists("error"));
    assertEquals(1L, id("select count(*) from dining_payments"));
    assertEquals(250000L, id("select amount from dining_payments"));
  }

  @Test
  void appliesVerifiedInvoiceToTheServiceShiftAndSendsDuplicatesToReview() throws Exception {
    enableSepay();
    staff(post("/staff/shift/open").param("openingCash", "0")).andExpect(flash().attributeExists("notice"));
    var reservationId = walkIn("Khách kiểm thử hóa đơn", tableOne);
    String order = "/staff/orders/" + reservationId;
    staff(post(order + "/open")).andExpect(flash().attributeExists("notice"));
    staff(post(order + "/items").param("dishId", dishId.toString()).param("quantity", "1"))
        .andExpect(flash().attributeExists("notice"));
    staff(post(order + "/finalize")).andExpect(flash().attributeExists("notice"));
    var intent = checkout.invoiceCheckout(reservationId).intent();
    sepayVerification.process(intent.getId(),
        bankTransfer("already-transferred", intent, intent.getAmount().longValueExact(), intent.getCreatedAt()), false);

    staff(get(order + "/payment-status")).andExpect(jsonPath("$.status").value("PAID"));
    staff(get(order)).andExpect(content().string(containsString("Thanh toán thành công")));
    payCash(order).andExpect(flash().attributeExists("error"));
    assertEquals(1L, id("select count(*) from dining_payments"));
    assertEquals(id("select service_shift_id from reservations"), id("select shift_id from dining_payments"));
    assertEquals("TRANSFER", jdbc.queryForObject("select payment_method from dining_payments", String.class));
    assertEquals("COMPLETED", reservations.findOneById(reservationId).orElseThrow().getStatus());
    assertEquals(1L, id("select count(*) from employee_activity where actor='SePay' and target_type='DINING_ORDER'"));
    var settled = paymentIntents.findSettledPollableAfter(intent.getCreatedAt().minusHours(24), 0L, PageRequest.of(0, 2));
    assertEquals(List.of(intent.getId()), settled.stream().map(PaymentIntent::getId).toList());
    sepayVerification.process(intent.getId(),
        bankTransfer("paid-again", intent, intent.getAmount().longValueExact(), intent.getCreatedAt().plusSeconds(1)), false);
    assertEquals(PaymentIntent.APPLIED, paymentIntents.findById(intent.getId()).orElseThrow().getStatus());
    assertEquals(1, sepayVerification.reviews(reservationId, PaymentIntent.INVOICE).size());
    assertEquals(1L, id("select count(*) from dining_payments"));
  }

  @Test
  void repricesAnActiveInvoiceQrAndIgnoresPaymentAgainstTheReplacedCode() throws Exception {
    enableSepay();
    vouchers.save(null, voucher("POS-LESS100", "FIXED", "100000"));
    staff(post("/staff/shift/open").param("openingCash", "0")).andExpect(flash().attributeExists("notice"));
    long reservationId = walkIn("Khách đổi voucher", tableOne);
    String order = "/staff/orders/" + reservationId;
    staff(post(order + "/items").param("dishId", dishId.toString()).param("quantity", "2").param("openIfNeeded", "true"))
        .andExpect(flash().attributeExists("notice"));
    long itemId = id("select id from dining_order_items");
    staff(post(order + "/items/" + itemId + "/note").param("note", "  Không hành  "))
        .andExpect(flash().attributeExists("notice"));
    staff(get(order)).andExpect(content().string(containsString("Ghi chú: Không hành")));
    staff(get(order + "/receipt")).andExpect(status().isConflict());
    staff(post(order + "/finalize")).andExpect(flash().attributeExists("notice"));
    var original = checkout.invoiceCheckout(reservationId).intent();
    staff(post(order + "/voucher").param("code", "POS-LESS100").param("operation", "apply"))
        .andExpect(flash().attributeExists("notice"));
    var current = checkout.invoiceCheckout(reservationId).intent();
    assertNotEquals(original.getId(), current.getId());
    assertEquals(PaymentIntent.CLOSED, paymentIntents.findById(original.getId()).orElseThrow().getStatus());
    assertEquals(new BigDecimal("400000"), current.getAmount());
    staff(get(order + "/receipt")).andExpect(content().string(containsString("400.000 đ")))
        .andExpect(content().string(containsString("amount=400000")))
        .andExpect(content().string(not(containsString(original.getPaymentCode()))));
    sepayVerification.process(original.getId(), bankTransfer("before-reprint", original, 500000, original.getCreatedAt()), false);
    assertEquals(0L, id("select count(*) from dining_payments"));
    assertEquals(1, sepayVerification.reviews(reservationId, PaymentIntent.INVOICE).size());
    sepayVerification.process(current.getId(), bankTransfer("after-reprint", current, 400000, current.getCreatedAt()), false);
    assertEquals(400000L, id("select amount from dining_payments"));
    assertEquals(1L, id("select count(*) from voucher_usages where status='USED'"));
  }

  @Test
  void validatesCashAndReconcilesTransfersThatArriveAfterCashWithoutCreditingThem() throws Exception {
    enableSepay();
    staff(post("/staff/shift/open").param("openingCash", "0")).andExpect(flash().attributeExists("notice"));
    long reservationId = walkIn("Khách trả tiền mặt", tableOne);
    String order = "/staff/orders/" + reservationId;
    staff(post(order + "/items").param("dishId", dishId.toString()).param("quantity", "1").param("openIfNeeded", "true"))
        .andExpect(flash().attributeExists("notice"));
    staff(post(order + "/finalize")).andExpect(flash().attributeExists("notice"));
    var intent = checkout.invoiceCheckout(reservationId).intent();
    staff(post(order + "/payment-demo")).andExpect(status().isNotFound());
    staff(post(order + "/pay").param("method", "TRANSFER").param("paymentCode", intent.getPaymentCode()))
        .andExpect(flash().attributeExists("error"));
    for (String invalid : List.of("249999", "250000.5", "10000000000000000")) {
      staff(post(order + "/pay").param("method", "CASH").param("received", "true").param("tendered", invalid))
          .andExpect(flash().attributeExists("error"));
    }
    staff(post(order + "/pay").param("method", "CASH").param("tendered", "300000"))
        .andExpect(flash().attributeExists("error"));
    staff(post(order + "/pay").param("method", "CASH").param("received", "true").param("tendered", "300000")
        .param("expectedBalance", "200000")).andExpect(flash().attributeExists("error"));
    staff(post(order + "/pay").param("method", "CASH").param("received", "true").param("tendered", "300000"))
        .andExpect(flash().attributeExists("notice"));
    assertEquals(PaymentIntent.CLOSED, paymentIntents.findById(intent.getId()).orElseThrow().getStatus());
    assertEquals(1L, id("select count(*) from employee_activity where details like '%Tiền thối 50000%'"));
    var late = bankTransfer("after-cash", intent, 250000, intent.getCreatedAt());
    sepayVerification.process(intent.getId(), late, false);
    sepayVerification.process(intent.getId(), late, false);
    assertEquals(1, sepayVerification.reviews(reservationId, PaymentIntent.INVOICE).size());
    assertEquals(1L, id("select count(*) from dining_payments"));
    assertEquals("CASH", jdbc.queryForObject("select payment_method from dining_payments", String.class));
  }

  @Test
  void incompleteSepayConfigurationKeepsNewDepositsManualAndProtectsAnIssuedQr() throws Exception {
    var intent = sepayDeposit(TODAY.atTime(13, 0));
    doReturn(false).when(sepay).paymentReady();
    assertFalse(checkout.usesQr());
    var issued = reservations.findOneById(intent.getReservationId()).orElseThrow();
    assertTrue(checkout.customerDeposit(issued).qrRequired());
    assertFalse(checkout.customerDeposit(issued).status().payable());

    var manual = pendingFixture("T3L-AUDIT-MANUAL", TODAY.plusDays(1), null);
    manual.priceDeposit(BigDecimal.valueOf(500000), TODAY.plusDays(1).atTime(13, 0));
    manual.waitForStaffBeforeDeposit();
    manual = reservations.saveAndFlush(manual);
    step(manual.getId(), Reservation.CONFIRMED).andExpect(flash().attributeExists("notice"));
    var confirmed = reservations.findOneById(manual.getId()).orElseThrow();
    assertFalse(checkout.customerDeposit(confirmed).qrRequired());
    assertTrue(checkout.customerDeposit(confirmed).status().payable());
  }

  @Test
  void notificationCountsUseTheSameActivePendingScopesAsTheirLists() throws Exception {
    reservations.saveAndFlush(pendingFixture("T3L-AUDIT-FUTURE", TODAY.plusDays(1), null));
    reservations.saveAndFlush(pendingFixture("T3L-AUDIT-LATER", TODAY.plusDays(1), TODAY.plusDays(1).atTime(12, 0)));
    reservations.saveAndFlush(pendingFixture("T3L-AUDIT-READY", TODAY, null));
    reservations.saveAndFlush(pendingFixture("T3L-AUDIT-DEPOSIT", TODAY, TODAY.atTime(12, 0)));
    reservations.saveAndFlush(pendingFixture("T3L-AUDIT-EXPIRED", TODAY, TODAY.atTime(10, 0)));
    reservations.saveAndFlush(pendingFixture("T3L-AUDIT-OLD", TODAY.minusDays(1), null));
    staff(get("/staff/notifications/pending-bookings")).andExpect(jsonPath("$.count").value(4))
        .andExpect(jsonPath("$.confirmation").value(2)).andExpect(jsonPath("$.deposit").value(2));
    staff(get("/staff/reservations").param("scope", "pending-confirmation"))
        .andExpect(content().string(containsString("T3L-AUDIT-READY")))
        .andExpect(content().string(not(containsString("T3L-AUDIT-DEPOSIT"))))
        .andExpect(result -> assertEquals(List.of("T3L-AUDIT-READY", "T3L-AUDIT-FUTURE"), listedCodes(result.getModelAndView().getModel())));
    staff(get("/staff/reservations").param("scope", "pending-deposit"))
        .andExpect(content().string(containsString("T3L-AUDIT-DEPOSIT")))
        .andExpect(content().string(not(containsString("T3L-AUDIT-EXPIRED"))))
        .andExpect(result -> assertEquals(List.of("T3L-AUDIT-DEPOSIT", "T3L-AUDIT-LATER"), listedCodes(result.getModelAndView().getModel())));
  }

  private Reservation pendingFixture(String code, LocalDate date, LocalDateTime depositDue) {
    var table = restaurantTables.findById(tableTwo).orElseThrow();
    var booking = new Reservation(code, "Khách kiểm thử", "0900000000", null, table,
        date, LocalTime.of(14, 0), 2, null, true);
    if (depositDue != null) booking.priceDeposit(BigDecimal.valueOf(500000), depositDue);
    return booking;
  }

  private PaymentIntent sepayDeposit(LocalDateTime cutoff) {
    enableSepay();
    var table = restaurantTables.findById(tableOne).orElseThrow();
    var form = sameTableSlot();
    var reservation = new Reservation("T3L-REVIEW-FIXTURE", "Khách kiểm thử", "0900000000", null,
        table, form.getDate(), form.getTime(), form.getGuests(), null, true);
    var amount = BigDecimal.valueOf(500000);
    reservation.priceDeposit(amount, cutoff);
    reservation = reservations.saveAndFlush(reservation);
    return paymentIntents.saveAndFlush(new PaymentIntent("T3LQAREVIEW1", PaymentIntent.DEPOSIT, reservation.getId(),
        null, amount, cutoff.minusMinutes(5), cutoff));
  }

  private void enableSepay() {
    doReturn(true).when(sepay).enabled();
    doReturn(true).when(sepay).paymentReady();
    doReturn("012345").when(sepay).bankAccount();
    doReturn("MB").when(sepay).bankName();
    doReturn("T3L PAYMENT TEST").when(sepay).accountHolder();
  }

  private ReservationForm sameTableSlot() {
    var form = new ReservationForm();
    form.setTableId(tableOne);
    form.setDate(TODAY);
    form.setTime(LocalTime.of(14, 0));
    form.setGuests(2);
    return form;
  }

  private PaymentVerificationService.Incoming bankTransfer(String id, PaymentIntent intent, long amount, LocalDateTime at) {
    return new PaymentVerificationService.Incoming(id, "bank-" + id, "012345", "in",
        BigDecimal.valueOf(amount), BigDecimal.ZERO, intent.getPaymentCode(), at);
  }

  @Test
  void servesOnlyTheTableBoardForAnAuthorizedFragmentRequest() throws Exception {
    var board = get("/staff/tables").header("X-T3L-Fragment", "main");
    mvc.perform(board).andExpect(status().is3xxRedirection())
        .andExpect(header().doesNotExist("X-T3L-Fragment"));
    staff(get("/staff/tables")).andExpect(status().isOk())
        .andExpect(content().string(containsString("data-nav-shell=\"staff\"")));
    staff(board).andExpect(status().isOk())
        .andExpect(header().string("X-T3L-Fragment", "main"))
        .andExpect(header().string("Vary", containsString("X-T3L-Fragment")))
        .andExpect(content().string(containsString("data-table-board")))
        .andExpect(content().string(not(containsString("data-nav-shell"))));
  }

  @Test
  void dashboardSeparatesLateBookingsFromBacklogAndActualArrivals() throws Exception {
    staff(get("/staff/dashboard")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Không có công việc cần xử lý")))
        .andExpect(content().string(not(containsString("Lượt đặt sắp đến"))))
        .andExpect(content().string(not(containsString("Tình trạng bàn hiện tại"))))
        .andExpect(content().string(containsString("Bạn chưa mở ca")));

    dashboardBooking("T3L-OVERDUE-TODAY", TODAY, "10:00", Reservation.CONFIRMED);
    dashboardBooking("T3L-OLD-OPEN", TODAY.minusDays(2), "10:00", Reservation.PENDING);
    dashboardBooking("T3L-OLD-CLOSED", TODAY.minusDays(2), "10:00", Reservation.NO_SHOW);
    dashboardBooking("T3L-CANCELLED", TODAY, "10:00", Reservation.CANCELLED);
    dashboardBooking("T3L-COMPLETE", TODAY.minusDays(1), "10:00", Reservation.COMPLETED);
    var arrived = dashboardBooking("T3L-ACTUAL-ARRIVAL", TODAY, "10:30", Reservation.CONFIRMED);
    arrived.checkIn(TODAY.atTime(10, 45));
    reservations.save(arrived);

    var response = staff(get("/staff/dashboard")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Khách đã đến muộn, check-in lúc 10:45")))
        .andExpect(content().string(containsString("Lượt đặt tồn đọng từ ngày trước")))
        .andExpect(content().string(not(containsString("T3L-OLD-OPEN")))).andReturn();
    var dashboard = (StaffWorkspaceService.Dashboard) response.getModelAndView().getModel().get("dashboard");
    assertEquals(1, dashboard.late());
    assertEquals(1, dashboard.backlog());
    assertEquals(2, dashboard.guestsArrived());

    staff(get("/staff/reservations").param("scope", "late"))
        .andExpect(content().string(containsString("T3L-OVERDUE-TODAY")))
        .andExpect(content().string(not(containsString("T3L-ACTUAL-ARRIVAL"))))
        .andExpect(content().string(not(containsString("T3L-OLD-OPEN"))));
    staff(get("/staff/reservations").param("scope", "backlog"))
        .andExpect(content().string(containsString("T3L-OLD-OPEN")))
        .andExpect(content().string(not(containsString("T3L-OLD-CLOSED"))))
        .andExpect(content().string(not(containsString("T3L-COMPLETE"))));
    staff(get("/staff/reservations").param("scope", "arrived"))
        .andExpect(content().string(containsString("T3L-ACTUAL-ARRIVAL")));
  }

  @Test
  void dashboardReceiveReturnsToDashboardAndReusesShiftAndDepositChecks() throws Exception {
    long early = createPhone("Khách đến sớm thử Dashboard", "16:00", tableOne, 2);
    long late = createPhone("Khách đến muộn thử Dashboard", "11:30", tableTwo, 2);
    long unpaid = createPhone("Khách thiếu cọc thử Dashboard", "12:30", smallTable, 2);
    var deposit = reservations.findOneById(unpaid).orElseThrow();
    deposit.priceDeposit(new BigDecimal("350000"), TODAY.atTime(18, 0));
    reservations.save(deposit);
    clock.at(TODAY.atTime(12, 0));
    staff(get("/staff/dashboard")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Cần mở ca làm trước khi nhận khách.")));
    staff(post("/staff/reservations/{id}/status", early).param("status", "RECEIVE").param("from", "dashboard"))
        .andExpect(redirectedUrl("/staff/dashboard")).andExpect(flash().attributeExists("error"));
    assertEquals(Reservation.CONFIRMED, reservations.findOneById(early).orElseThrow().getStatus());

    staff(post("/staff/shift/open").param("openingCash", "0")).andExpect(flash().attributeExists("notice"));
    staff(get("/staff/dashboard")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Chưa xác minh đủ tiền cọc.")));
    staff(post("/staff/reservations/{id}/status", unpaid).param("status", "RECEIVE").param("from", "dashboard"))
        .andExpect(redirectedUrl("/staff/dashboard")).andExpect(flash().attributeExists("error"));
    for (long booking : List.of(early, late)) {
      staff(post("/staff/reservations/{id}/status", booking).param("status", "RECEIVE").param("from", "dashboard"))
          .andExpect(redirectedUrl("/staff/dashboard")).andExpect(flash().attributeExists("notice"));
      assertEquals(Reservation.SEATED, reservations.findOneById(booking).orElseThrow().getStatus());
    }
    var response = staff(get("/staff/dashboard")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Đang mở ca")))
        .andExpect(content().string(containsString("Doanh thu trong ca"))).andReturn();
    var dashboard = (StaffWorkspaceService.Dashboard) response.getModelAndView().getModel().get("dashboard");
    assertEquals(2, dashboard.serving());
    assertEquals(0, dashboard.late());
  }

  @Test
  void dashboardWarnsWhenTheOpenShiftCrossesItsOpeningDate() throws Exception {
    staff(post("/staff/shift/open").param("openingCash", "0")).andExpect(flash().attributeExists("notice"));
    staff(get("/staff/dashboard")).andExpect(status().isOk())
        .andExpect(content().string(not(containsString("Ca vẫn đang mở qua ngày."))));

    clock.at(TODAY.plusDays(6).atTime(10, 0));
    staff(get("/staff/dashboard")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Ca vẫn đang mở qua ngày.")))
        .andExpect(content().string(containsString("Xem chi tiết ca làm việc")));
    assertEquals(1L, id("select count(*) from staff_shifts where status='OPEN'"));
  }

  @Test
  void boardConfirmationKeepsIsoDateTimeAndGuestFilters() throws Exception {
    long booking = publicBooking("Khách chờ duyệt", "14:00");
    staff(post("/staff/reservations/" + booking + "/status").param("status", "CONFIRMED")
        .param("from", "table").param("returnDate", TODAY.toString()).param("returnTime", "14:00")
        .param("returnGuests", "3"))
        .andExpect(redirectedUrl("/staff/tables?date=" + TODAY + "&time=14%3A00&guests=3"))
        .andExpect(flash().attributeExists("notice"));
    assertEquals("CONFIRMED", reservations.findOneById(booking).orElseThrow().getStatus());
  }

  @Test
  void missingStatusReturnsToBoardWithAnErrorAndLeavesTheBookingIntact() throws Exception {
    long booking = publicBooking("Khách kiểm thử thao tác thiếu", "14:00");
    staff(post("/staff/reservations/{id}/status", booking).param("from", "table")
        .param("returnDate", TODAY.toString()).param("returnTime", "").param("returnGuests", "12"))
        .andExpect(redirectedUrl("/staff/tables?date=" + TODAY + "&guests=12"))
        .andExpect(flash().attribute("error", containsString("Chưa chọn thao tác")));
    assertEquals(Reservation.PENDING, reservations.findOneById(booking).orElseThrow().getStatus());
    assertNull(preorders.order(booking));
  }

  @Test
  void receivingAnExpiredDepositReturnsAnExplanationAndReleasesTheTable() throws Exception {
    long id = createPhone("Khách kiểm thử cọc quá hạn", "14:00", tableOne, 2);
    var booking = reservations.findOneById(id).orElseThrow();
    booking.priceDeposit(new BigDecimal("300000"), TODAY.atTime(11, 30));
    reservations.save(booking);
    clock.at(TODAY.atTime(12, 0));
    staff(post("/staff/reservations/{id}/status", id).param("from", "table").param("status", "RECEIVE"))
        .andExpect(redirectedUrl("/staff/tables"))
        .andExpect(flash().attribute("error", containsString("hết hạn thanh toán cọc")));
    assertEquals(Reservation.CANCELLED, reservations.findOneById(id).orElseThrow().getStatus());
    assertNull(preorders.order(id));
    assertBoardState("14:00", "FREE");
  }

  @ParameterizedTest
  @CsvSource({"SMALL,4,4,false,dashboard", "SMALL,4,4,true,detail", "MEDIUM,8,6,false,list", "MEDIUM,8,6,true,table",
      "LARGE,15,12,false,table", "LARGE,15,12,true,dashboard", "VIP,8,8,false,detail", "VIP,8,8,true,list"})
  void receivesConfirmedGuestsAndOpensTheSamePosTicket(TableKind kind, int capacity, int guests,
      boolean withPreorder, String source) throws Exception {
    String tableCode = "QA-RECEIVE-" + kind.name();
    jdbc.update("update restaurant_tables set active=false");
    jdbc.update("insert into restaurant_tables(code,table_type,table_kind,capacity,active) values (?,?,?,?,true)",
        tableCode, kind.getLabel(), kind.name(), capacity);
    var form = new ReservationForm();
    form.setDate(TODAY);
    form.setTime(LocalTime.of(14, 0));
    form.setGuests(guests);
    form.setPreferredKind(kind);
    form.setGuestName("Khách kiểm thử tiếp nhận");
    form.setGuestPhone("0901234567");
    form.setConsentAccepted(true);
    if (withPreorder) form.setPreorderQuantities(Map.of(dishId, 1));
    var booking = bookings.create(form, withPreorder ? preorderBuyer() : null);
    long bookingId = booking.getId();
    String bookingPath = "/staff/reservations/" + bookingId;
    String posPath = "/staff/orders/" + bookingId;
    String boardPath = "/staff/tables?date=" + TODAY + "&guests=" + guests;
    String returnPath = switch (source) {
      case "table" -> boardPath;
      case "list" -> "/staff/reservations?date=" + TODAY;
      case "detail" -> bookingPath;
      default -> "/staff/dashboard";
    };
    var previousOrder = preorders.order(bookingId);
    assertEquals(withPreorder, previousOrder != null);
    staff(post(bookingPath + "/status").param("status", "CONFIRMED").param("from", "detail"))
        .andExpect(redirectedUrl(bookingPath)).andExpect(flash().attributeExists("notice"));
    String due = reservations.findOneById(bookingId).orElseThrow().getDepositRemaining().toPlainString();
    if (!"0".equals(due)) {
      staff(post(bookingPath + "/deposit/record").param("amount", due).param("reference", "QA-RECEIVE-DEPOSIT"))
          .andExpect(flash().attributeExists("notice"));
    }
    staff(post("/staff/shift/open").param("openingCash", "0")).andExpect(flash().attributeExists("notice"));
    clock.at(TODAY.atTime(14, 0));
    staff(get(returnPath)).andExpect(status().isOk())
        .andExpect(content().string(containsString("name=\"status\" value=\"RECEIVE\"")));
    staff(post(bookingPath + "/status").queryParam("from", source).queryParam("returnDate", TODAY.toString())
        .queryParam("returnTime", "").queryParam("returnGuests", Integer.toString(guests)).param("status", "RECEIVE"))
        .andExpect(redirectedUrl(returnPath)).andExpect(flash().attribute("notice", containsString("Đã nhận khách")));
    staff(get(returnPath)).andExpect(status().isOk());
    var seated = reservations.findOneById(bookingId).orElseThrow();
    assertEquals(Reservation.SEATED, seated.getStatus());
    assertEquals(TODAY.atTime(14, 0), seated.getCheckedInAt());
    assertEquals(seated.getCheckedInAt(), seated.getSeatedAt());
    assertEquals(tableCode, seated.getTable().getCode());
    assertNotNull(seated.getServiceShift());

    var dashboard = staff(get("/staff/dashboard")).andExpect(status().isOk()).andReturn();
    assertEquals(1, ((StaffWorkspaceService.Dashboard) dashboard.getModelAndView().getModel().get("dashboard")).serving());
    String row = "$['" + bookingId + "']";
    staff(get("/staff/reservations/list-status").param("ids", Long.toString(bookingId)))
        .andExpect(jsonPath(row + ".status").value("SEATED"))
        .andExpect(jsonPath(row + ".receive.visible").value(false));
    staff(get(bookingPath)).andExpect(content().string(containsString("href=\"" + posPath + "\"")))
        .andExpect(content().string(not(containsString("data-reservation-receive"))));
    String board = staff(get(boardPath)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    int start = board.indexOf("data-label=\"" + tableCode + "\"");
    assertTrue(start >= 0);
    String card = board.substring(board.lastIndexOf("<article", start), board.indexOf("</article>", start));
    assertTrue(card.contains("data-state=\"OCCUPIED\""));
    assertTrue(card.contains("href=\"" + posPath + "\""));
    assertFalse(card.contains("data-table-action=\"receive\""));
    assertFalse(card.contains("data-table-action=\"reserve\""));
    assertFalse(card.contains("data-table-action=\"walk-in\""));
    staff(get("/staff/orders")).andExpect(content().string(containsString("href=\"" + posPath + "\"")));
    staff(get(posPath)).andExpect(status().isOk()).andExpect(content().string(containsString("id=\"pos-menu-title\"")));
    staff(post(posPath + "/items").param("dishId", dishId.toString()).param("quantity", "1")
        .param("openIfNeeded", Boolean.toString(!withPreorder))).andExpect(flash().attributeExists("notice"));
    var order = preorders.order(bookingId);
    if (withPreorder) assertEquals(previousOrder.getId(), order.getId());
    assertEquals(DiningOrder.DRAFT, order.getStatus());
    assertEquals(withPreorder ? 2 : 1, order.getItemCount());
    assertEquals(1L, id("select count(*) from dining_orders where reservation_id=" + bookingId));
  }

  @Test
  void keepsUpcomingSearchAndStatusAcrossReservationPages() throws Exception {
    for (int day = 1; day <= 21; day++) {
      var booking = new Reservation("T3L-PAGE-" + day, "Khách phân trang", "0901234567", null, null,
          TODAY.plusDays(day), LocalTime.of(12, 0), 3, null, true);
      booking.updateStatus(Reservation.CONFIRMED);
      reservations.save(booking);
    }
    staff(get("/staff/reservations").param("scope", "upcoming").param("status", "CONFIRMED").param("q", "PAGE"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Trang 1 / 2")))
        .andExpect(content().string(containsString("q=PAGE&amp;scope=upcoming&amp;page=1")))
        .andExpect(content().string(not(containsString("T3L-PAGE-21"))));
    staff(get("/staff/reservations").param("scope", "upcoming").param("status", "CONFIRMED").param("q", "PAGE").param("page", "1"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Trang 2 / 2")))
        .andExpect(content().string(containsString("T3L-PAGE-21")));
  }

  @Test
  void staffListDefaultsToTodayAndSortsTableNumbersBeforePagination() throws Exception {
    jdbc.update("update restaurant_tables set code = 'Bàn 2' where id = ?", tableOne);
    jdbc.update("update restaurant_tables set code = 'Bàn 10' where id = ?", tableTwo);
    jdbc.update("update restaurant_tables set code = '01VIP', table_type = 'Phòng VIP', capacity = 8 where id = ?", smallTable);
    var two = restaurantTables.findById(tableOne).orElseThrow();
    var ten = restaurantTables.findById(tableTwo).orElseThrow();
    var vip = restaurantTables.findById(smallTable).orElseThrow();
    var sameTime = LocalTime.of(14, 0);
    reservations.saveAll(List.of(
        new Reservation("T3L-ORDER-VIP", "Khách VIP", "0900000000", null, vip, TODAY, sameTime, 2, null, true),
        new Reservation("T3L-ORDER-NO-TABLE", "Khách chưa có bàn", "0900000000", null, null, TODAY, sameTime, 2, null, true),
        new Reservation("T3L-ORDER-TEN", "Khách bàn 10", "0900000000", null, ten, TODAY, sameTime, 2, null, true),
        new Reservation("T3L-ORDER-TWO", "Khách bàn 2", "0900000000", null, two, TODAY, sameTime, 2, null, true),
        new Reservation("T3L-ORDER-EARLY", "Khách bàn 10 đến sớm", "0900000000", null, ten, TODAY, LocalTime.NOON, 2, null, true)));
    for (int day = 1; day <= 20; day++) {
      reservations.save(new Reservation("T3L-ORDER-DAY-" + day, "Khách đặt trước", "0900000000", null, null,
          TODAY.plusDays(day), sameTime, 2, null, true));
    }

    String path = "/staff/reservations";
    staff(get(path)).andExpect(status().isOk()).andExpect(model().attribute("date", TODAY))
        .andExpect(model().attribute("quick", "today"))
        .andExpect(result -> assertEquals(List.of("T3L-ORDER-EARLY", "T3L-ORDER-TWO", "T3L-ORDER-TEN",
            "T3L-ORDER-VIP", "T3L-ORDER-NO-TABLE"), listedCodes(result.getModelAndView().getModel())));
    staff(get(path).param("date", "")).andExpect(status().isOk()).andExpect(model().attribute("quick", "all"));
    staff(get(path).param("scope", "all").param("sort", "table").param("q", "ORDER"))
        .andExpect(status().isOk()).andExpect(model().attribute("reservationSort", "table"))
        .andExpect(content().string(containsString("q=ORDER&amp;scope=all&amp;page=1&amp;sort=table")))
        .andExpect(result -> assertEquals(List.of("T3L-ORDER-TWO", "T3L-ORDER-EARLY", "T3L-ORDER-TEN",
            "T3L-ORDER-VIP", "T3L-ORDER-NO-TABLE"), listedCodes(result.getModelAndView().getModel()).subList(0, 5)));
    staff(get(path).param("scope", "all").param("sort", "table").param("q", "ORDER").param("page", "1"))
        .andExpect(status().isOk())
        .andExpect(result -> assertEquals(List.of("T3L-ORDER-DAY-16", "T3L-ORDER-DAY-17", "T3L-ORDER-DAY-18",
            "T3L-ORDER-DAY-19", "T3L-ORDER-DAY-20"), listedCodes(result.getModelAndView().getModel())));
  }

  private static List<String> listedCodes(Map<String, Object> model) {
    return ((Page<?>) model.get("results")).getContent().stream().map(Reservation.class::cast)
        .map(Reservation::getCode).toList();
  }

  @Test
  void receiveAllowsEarlyArrivalTodayWithWarningButRejectsAnotherDate() throws Exception {
    long booking = createPhone("Khách đến trước giờ", "16:00", tableOne, 3);
    staff(post("/staff/shift/open").param("openingCash", "0")).andExpect(flash().attributeExists("notice"));
    clock.at(TODAY.minusDays(1).atTime(18, 0));
    String row = "$['" + booking + "']";
    staff(get("/staff/reservations").param("scope", "upcoming").param("q", "Khách đến trước giờ"))
        .andExpect(status().isOk()).andExpect(content().string(containsString("Chỉ nhận bàn trong ngày đặt.")))
        .andExpect(content().string(containsString("data-reservation-row=\"" + booking + "\"")));
    staff(get("/staff/reservations/list-status").param("ids", Long.toString(booking)))
        .andExpect(jsonPath(row + ".receive.visible").value(true))
        .andExpect(jsonPath(row + ".receive.enabled").value(false))
        .andExpect(jsonPath(row + ".receive.reason").value("Chỉ nhận bàn trong ngày đặt."));
    step(booking, "RECEIVE").andExpect(flash().attributeExists("error"));
    assertEquals("CONFIRMED", reservations.findOneById(booking).orElseThrow().getStatus());

    clock.at(TODAY.atTime(9, 0));
    staff(get("/staff/reservations/" + booking + "/payment-status"))
        .andExpect(jsonPath("$.receiveEnabled").value(true))
        .andExpect(jsonPath("$.receiveReason").value(containsString("16:00")));
    step(booking, "RECEIVE").andExpect(flash().attributeExists("notice"));
    assertEquals("SEATED", reservations.findOneById(booking).orElseThrow().getStatus());
  }

  @Test
  void walkInOpensTheActorsShiftAndContinuesAtTheSelectedTable() throws Exception {
    staff(post("/staff/shift/open").param("openingCash", "0")).andExpect(flash().attributeExists("notice"));
    var admin = user("admin").roles("ADMIN");
    var table = tableOne.toString();
    mvc.perform(get("/admin/tables").with(admin))
        .andExpect(content().string(containsString("data-table-action=\"walk-in\"")));
    mvc.perform(get("/admin/reservations/new").with(admin).param("tableId", table)
        .param("guests", "3").param("walkIn", "true").param("popup", "true"))
        .andExpect(content().string(containsString("Mở ca và tiếp tục")));
    staff(get("/staff/reservations/new").param("tableId", table).param("walkIn", "true").param("popup", "true"))
        .andExpect(content().string(containsString("Tra cứu khách hàng")));
    mvc.perform(post("/admin/shift/open").with(admin).with(csrf()).param("walkInTable", table)
        .param("guests", "3").param("popup", "true").param("openingCash", "-1"))
        .andExpect(model().attributeExists("shiftError"));
    for (int attempt = 0; attempt < 2; attempt++) {
      mvc.perform(post("/admin/shift/open").with(admin).with(csrf()).param("walkInTable", table)
          .param("guests", "3").param("popup", "true").param("openingCash", "100000"))
          .andExpect(model().attribute("selectedTable", tableOne))
          .andExpect(model().attribute("bookingForm", org.hamcrest.Matchers.hasProperty("guests", org.hamcrest.Matchers.is(3))))
          .andExpect(content().string(containsString("Tra cứu khách hàng")));
    }
    assertEquals(2L, id("select count(*) from staff_shifts"));
    assertEquals(0L, id("select count(*) from reservations"));
    mvc.perform(post("/admin/reservations").with(admin).with(csrf()).param("tableId", table)
        .param("walkIn", "true").param("popup", "true").param("guests", "3").param("customerId", customerId("Khách tại bàn")))
        .andExpect(redirectedUrl("/admin/tables"));
    assertEquals(1L, id("select count(*) from reservations where table_id=" + tableOne + " and status='SEATED'"));
  }

  @Test
  void showsMorningServiceAndEveningReservationOnTheSameTableAndBlocksOverruns() throws Exception {
    clock.at(TODAY.atTime(7, 0));
    long evening = createPhone("Khách hẹn buổi tối", "18:00", tableOne, 3);
    staff(get("/staff/tables")).andExpect(staffTable("FREE", null, evening))
        .andExpect(content().string(containsString("Cần trả bàn trước lịch 18:00")));
    staff(post("/staff/shift/open").param("openingCash", "0")).andExpect(flash().attributeExists("notice"));
    long morning = walkIn("Khách ăn buổi sáng", tableOne);
    staff(get("/staff/tables")).andExpect(staffTable("OCCUPIED", morning, evening))
        .andExpect(content().string(containsString("Lịch tiếp theo 18:00")))
        .andExpect(content().string(containsString("Dự kiến trả bàn 09:00")));
    mvc.perform(get("/admin/tables").with(user("admin").roles("ADMIN")))
        .andExpect(status().isOk()).andExpect(staffTable("OCCUPIED", morning, evening))
        .andExpect(content().string(containsString("class=\"table-board-card-line is-serving-end\"")))
        .andExpect(content().string(containsString("Lịch tiếp theo 18:00")))
        .andExpect(content().string(containsString(">Mở ca làm việc<")))
        .andExpect(content().string(containsString("Tạm ngưng bàn")));
    var admin = user("admin").roles("ADMIN");
    mvc.perform(post("/admin/shift/open").with(admin).with(csrf()).param("openingCash", "0"))
        .andExpect(flash().attributeExists("notice"));
    mvc.perform(get("/admin/tables").with(admin))
        .andExpect(content().string(containsString("Nhận khách đến ngay")))
        .andExpect(content().string(containsString("/admin/tables/" + tableTwo + "/availability")));
    staff(get("/staff/tables").param("time", "17:00")).andExpect(staffTable("RESERVED", evening, null))
        .andExpect(content().string(not(containsString("data-table-action=\"checkout\""))));
    mvc.perform(get("/admin/tables").param("time", "17:00").with(user("admin").roles("ADMIN")))
        .andExpect(staffTable("RESERVED", evening, null))
        .andExpect(content().string(not(containsString("data-table-action=\"checkout\""))));
    clock.at(TODAY.atTime(18, 0));
    staff(get("/staff/tables")).andExpect(content().string(containsString("Bàn sắp đến giờ hẹn tiếp theo")));
    step(evening, "RECEIVE").andExpect(flash().attributeExists("error"));
    assertEquals("CONFIRMED", reservations.findOneById(evening).orElseThrow().getStatus());
    step(morning, "COMPLETED").andExpect(flash().attributeExists("notice"));
    staff(get("/staff/tables")).andExpect(staffTable("ARRIVING", evening, null));
    step(evening, "RECEIVE").andExpect(flash().attributeExists("notice"));
  }

  private org.springframework.test.web.servlet.ResultMatcher staffTable(String state, Long current, Long next) {
    return result -> {
      var rows = (List<?>) result.getModelAndView().getModel().get("board");
      var table = rows.stream().map(StaffWorkspaceService.TableView.class::cast)
          .filter(row -> row.table().getId().equals(tableOne)).findFirst().orElseThrow();
      assertEquals(state, table.state().name());
      assertEquals(current, table.current() == null ? null : table.current().getId());
      assertEquals(next, table.nextBooking() == null ? null : table.nextBooking().getId());
    };
  }

  @Test
  void waitingBookingsRemainVisibleWhenATableIsFreeAndAdminCanConfirmThem() throws Exception {
    var form = new ReservationForm();
    form.setGuestName("Khách chờ xác nhận");
    form.setGuestPhone("0901234567");
    form.setDate(TODAY);
    form.setTime(LocalTime.of(18, 0));
    form.setGuests(3);
    form.setTableId(tableOne);
    form.setConsentAccepted(true);
    var booking = bookings.create(form);
    var administrator = user("admin").roles("ADMIN");
    mvc.perform(get("/admin/tables").with(administrator))
        .andExpect(status().isOk()).andExpect(model().attribute("boardCounts", org.hamcrest.Matchers.hasEntry("WAITING", 1L)))
        .andExpect(content().string(containsString("Có lịch chờ")))
        .andExpect(content().string(containsString("Chờ xác nhận")))
        .andExpect(content().string(containsString("Xác nhận lịch tiếp theo")));
    mvc.perform(get("/admin/tables").with(administrator).param("time", "12:00"))
        .andExpect(model().attribute("boardCounts", org.hamcrest.Matchers.hasEntry("WAITING", 0L)));
    mvc.perform(post("/admin/reservations/" + booking.getId() + "/status").with(administrator).with(csrf())
        .param("status", "CONFIRMED").param("from", "table").param("returnDate", TODAY.toString()))
        .andExpect(flash().attributeExists("notice"));
    assertEquals("CONFIRMED", reservations.findOneById(booking.getId()).orElseThrow().getStatus());
  }

  @Test
  void acceptsEveningOnlineRequestWhileMorningTableIsServing() throws Exception {
    clock.at(TODAY.atTime(9, 0));
    staff(post("/staff/shift/open").param("openingCash", "0")).andExpect(flash().attributeExists("notice"));
    long morning = walkIn("Khách đến trực tiếp", tableOne);
    var request = new ReservationForm();
    request.setTableId(tableOne);
    request.setDate(TODAY);
    request.setTime(LocalTime.of(10, 30));
    request.setGuests(3);
    request.setGuestName("Khách đặt trực tuyến");
    request.setGuestPhone("0901234567");
    request.setConsentAccepted(true);
    assertThrows(BookingException.class, () -> bookings.create(request));
    request.setTime(LocalTime.of(19, 0));
    var evening = bookings.create(request);
    assertEquals("PENDING_CONFIRMATION", evening.getStatus());
    assertEquals("SEATED", reservations.findOneById(morning).orElseThrow().getStatus());
    staff(get("/staff/tables")).andExpect(content().string(containsString("Lịch tiếp theo 19:00")));
    mvc.perform(get("/reservations/new").param("date", TODAY.toString()).param("time", "19:00"))
        .andExpect(view().name("web/reservation-form"))
        .andExpect(model().attributeDoesNotExist("tables", "selectedTable"))
        .andExpect(content().string(not(containsString("Khách đặt trực tuyến"))));
  }

  @Test
  void staffBookingLooksUpCreatesAndUsesTheSavedCustomerProfile() throws Exception {
    String phone = "0999999541";
    staff(post("/staff/reservations/customer/lookup").param("phone", phone)
        .param("tableId", tableOne.toString()).param("popup", "true"))
        .andExpect(status().isOk()).andExpect(content().string(containsString("Lưu hồ sơ và tiếp tục")));
    staff(post("/staff/reservations/customer").param("phone", phone).param("fullName", "Lê Minh Tú")
        .param("email", "minh.tu@example.test").param("tableId", tableOne.toString()).param("popup", "true"))
        .andExpect(status().isOk()).andExpect(content().string(containsString("Lê Minh Tú")));
    var customer = accounts.findByUsername("desk:" + phone).orElseThrow();
    assertEquals(1L, id("select count(*) from employee_activity where operation='Tạo hồ sơ khách' and actor='staff'"
        + " and actor_id is not null and target_id=" + customer.getId()));
    staff(post("/staff/reservations/customer/lookup").param("phone", "+84 999 999 541")
        .param("tableId", tableOne.toString()).param("popup", "true"))
        .andExpect(status().isOk()).andExpect(content().string(containsString("minh.tu@example.test")))
        .andExpect(content().string(not(containsString("Lưu hồ sơ và tiếp tục"))));

    clock.at(TODAY.atTime(8, 0));
    staff(post("/staff/shift/open").param("openingCash", "0")).andExpect(flash().attributeExists("notice"));
    staff(post("/staff/reservations").param("customerId", customer.getId().toString()).param("walkIn", "true")
        .param("guestName", "Tên sửa từ trình duyệt").param("tableId", tableOne.toString()).param("guests", "2")
        .param("popup", "true").param("returnDate", TODAY.toString()))
        .andExpect(redirectedUrl("/staff/tables?date=" + TODAY));
    var result = reservations.findOneById(id("select id from reservations")).orElseThrow();
    assertEquals("Lê Minh Tú", result.getGuestName());
    assertEquals(customer.getId(), result.getCustomer().getId());
    assertEquals("SEATED", result.getStatus());
  }

  @Test
  void websiteAssignsTablesAndOnlyStaffAndAdminSeeTheBoard() throws Exception {
    var guest = new MockHttpSession();
    String draft = (String) mvc.perform(get("/reservations/new").session(guest)
        .param("date", TODAY.toString()).param("time", "14:00").param("guests", "3").param("tableId", tableOne.toString()))
        .andExpect(view().name("web/reservation-form"))
        .andExpect(content().string(not(containsString("S01"))))
        .andReturn().getModelAndView().getModel().get("bookingDraft");
    mvc.perform(post("/reservations").session(guest).with(csrf()).param("draft", draft)
        .param("guestName", "Khách kiểm thử sơ đồ").param("guestPhone", "0901234567").param("date", TODAY.toString())
        .param("time", "14:00").param("guests", "3").param("tableId", smallTable.toString()).param("consentAccepted", "true"))
        .andExpect(redirectedUrlPattern("/reservations/confirmation?code=*"));
    assertEquals(tableOne.longValue(), id("select table_id from reservations"));
    mvc.perform(post("/reservations").with(csrf()).param("guestName", "Khách thứ hai").param("guestPhone", "0901234568")
        .param("date", TODAY.toString()).param("time", "14:00").param("guests", "3").param("consentAccepted", "true"))
        .andExpect(redirectedUrlPattern("/reservations/confirmation?code=*"));
    mvc.perform(post("/reservations").with(csrf()).param("guestName", "Khách chưa có chỗ").param("guestPhone", "0901234569")
        .param("date", TODAY.toString()).param("time", "14:00").param("guests", "3").param("consentAccepted", "true"))
        .andExpect(view().name("web/reservation-form"))
        .andExpect(content().string(containsString("Không có bàn thường còn trống trong khung giờ này")))
        .andExpect(content().string(containsString("0901234569")));
    mvc.perform(post("/reservations").session(guest).with(csrf()).param("draft", draft)
        .param("guestName", "Khách kiểm thử sơ đồ").param("guestPhone", "0901234567").param("date", TODAY.toString())
        .param("time", "16:00").param("guests", "3").param("tableId", tableOne.toString()).param("consentAccepted", "true"))
        .andExpect(redirectedUrl("/reservations/new")).andExpect(flash().attributeExists("bookingNotice"));

    assertBoardState("15:30", "PENDING");
    assertBoardState("16:00", "FREE");
    var id = id("select id from reservations where table_id=" + tableOne);
    step(id, "CONFIRMED").andExpect(flash().attributeExists("notice"));
    assertBoardState("15:30", "RESERVED");
    step(id, "CANCELLED").andExpect(flash().attributeExists("notice"));
    assertBoardState("15:30", "FREE");
  }

  private void assertBoardState(String time, String state) throws Exception {
    var customer = accounts.findByUsername("booking-board-buyer").orElseGet(() -> accounts.save(
        UserAccount.customer("Booking QA", null, "0911111111", "booking-board-buyer", "unused")));
    for (boolean signedIn : List.of(false, true)) {
      var request = get("/reservations/new").param("date", TODAY.toString()).param("time", time).param("guests", "3");
      if (signedIn) request.with(user(customer.getUsername()).roles("BUYER"));
      mvc.perform(request).andExpect(status().isOk()).andExpect(view().name("web/reservation-form"))
          .andExpect(content().string(not(containsString("Khách kiểm thử sơ đồ"))))
          .andExpect(content().string(not(containsString("table-plan-grid"))))
          .andExpect(content().string(not(containsString("otpCode"))))
          .andExpect(model().attributeDoesNotExist("tables", "selectedTable"));
    }
    for (String role : List.of("staff", "admin")) {
      mvc.perform(get("/" + role + "/tables").with(user(role).roles(role.toUpperCase(java.util.Locale.ROOT)))
          .param("date", TODAY.toString()).param("time", time).param("guests", "3"))
          .andExpect(status().isOk()).andExpect(result -> {
            var board = (List<?>) result.getModelAndView().getModel().get("board");
            var cards = board.stream().map(StaffWorkspaceService.TableView.class::cast).toList();
            assertEquals(state,
                cards.stream().filter(card -> card.table().getId().equals(tableOne)).findFirst().orElseThrow().state().name());
          });
    }
  }

  @Test
  void seatedTableStaysBlockedDuringAnOverrunUntilServiceEnds() throws Exception {
    staff(post("/staff/shift/open").param("openingCash", "0")).andExpect(flash().attributeExists("notice"));
    long booking = walkIn("Khách ở lại lâu", tableOne);
    assertEquals(Reservation.SEATED, reservations.findOneById(booking).orElseThrow().getStatus());
    clock.at(TODAY.atTime(13, 5));
    assertBoardState("13:30", "RESERVED");
    assertBoardState("14:00", "FREE");
    step(booking, "COMPLETED").andExpect(flash().attributeExists("notice"));
    assertBoardState("13:30", "FREE");
  }

  @Test
  void approvingBuyerRescheduleStartsDepositCollectionAndKeepsPreorder() throws Exception {
    jdbc.update("update restaurant_tables set table_type='Phòng VIP', capacity=8 where id=?", tableOne);
    var customer = accounts.findByUsername("deposit-buyer").orElseGet(() -> accounts.save(
        UserAccount.customer("Khách VIP QA", "vip@example.test", "0922222222", "deposit-buyer", "unused")));
    var form = new ReservationForm();
    form.setDate(TODAY);
    form.setTime(LocalTime.of(14, 0));
    form.setGuests(3);
    form.setPreferredKind(TableKind.VIP);
    form.setGuestName(customer.getFullName());
    form.setGuestPhone(customer.getPhone());
    form.setGuestEmail(customer.getEmail());
    form.setPreorderDishIds(List.of(dishId));
    form.setConsentAccepted(true);
    var booking = bookings.create(form, customer);
    assertEquals(new BigDecimal("500000"), booking.getDepositAmount());
    var change = new ReservationUpdateForm();
    change.setDate(TODAY);
    change.setTime(LocalTime.of(15, 0));
    change.setGuests(3);
    var requested = changes.requestChange(booking.getCode(), change, customer.getId());
    staff(post("/staff/reservations/requests/" + requested.getId() + "/review").param("decision", "APPROVE"))
        .andExpect(flash().attributeExists("notice"));
    var moved = reservations.findOneById(booking.getId()).orElseThrow();
    assertEquals(Reservation.CONFIRMED, moved.getStatus());
    assertEquals("WAITING_PAYMENT", moved.getDepositStatus());
    assertEquals(new BigDecimal("500000"), moved.getDepositAmount());
    assertEquals(ReservationEmail.AWAITING_DEPOSIT, jdbc.queryForObject(
        "select booking_status from reservation_emails where reservation_id=? and kind='RESCHEDULED'",
        String.class, booking.getId()));
    assertEquals(1L, id("select count(*) from dining_order_items"));
    step(booking.getId(), "CHECKED_IN").andExpect(flash().attributeExists("error"));
    mvc.perform(post("/reservations/" + booking.getCode() + "/deposit-reference")
        .with(user(customer.getUsername()).roles("BUYER")).with(csrf()).param("reference", "QA-TRANSFER"))
        .andExpect(flash().attributeExists("notice"));
    verifyDeposit(booking.getId(), "QA-TRANSFER", "500000", true)
        .andExpect(flash().attributeExists("notice"));
    clock.at(TODAY.atTime(14, 40));
    step(booking.getId(), "CHECKED_IN").andExpect(flash().attributeExists("notice"));
  }

  @Test
  void customerHistoryClosesOverdueDepositBeforeShowingAnyPaymentAction() throws Exception {
    var buyer = preorderBuyer();
    var booking = preorderBooking(buyer, "14:00", 2);
    var owner = user(buyer.getUsername()).roles("BUYER");
    String detail = "/reservations/lookup?code=" + booking.getCode();

    mvc.perform(get("/account/reservations").with(owner))
        .andExpect(status().isOk()).andExpect(content().string(not(containsString("#booking-payment"))));
    step(booking.getId(), "CONFIRMED").andExpect(flash().attributeExists("notice"));
    mvc.perform(get("/account/reservations").with(owner))
        .andExpect(status().isOk()).andExpect(content().string(containsString("#booking-payment")));
    mvc.perform(get(detail).with(owner)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Gửi mã giao dịch")))
        .andExpect(content().string(containsString("250.000 đ")));

    var deadline = reservations.findOneById(booking.getId()).orElseThrow().getDepositDueAt();
    clock.at(deadline.plusSeconds(1));
    String list = "/staff/reservations";
    String row = "$['" + booking.getId() + "']";
    staff(get(list).param("scope", "upcoming").param("q", booking.getCode()))
        .andExpect(status().isOk()).andExpect(content().string(containsString("Không có lượt đặt phù hợp.")));
    staff(get(list).param("scope", "attention").param("q", booking.getCode()))
        .andExpect(status().isOk()).andExpect(content().string(containsString("Đã hết hạn thanh toán cọc")));
    staff(get(list + "/list-status").param("ids", booking.getId().toString()))
        .andExpect(jsonPath(row + ".status").value(Reservation.CONFIRMED))
        .andExpect(jsonPath(row + ".depositStatus").value("EXPIRED"))
        .andExpect(jsonPath(row + ".receive.enabled").value(false));
    mvc.perform(get("/account/reservations?tab=past").with(owner)).andExpect(status().isOk())
        .andExpect(content().string(containsString(booking.getCode())))
        .andExpect(content().string(containsString("Đã hết hạn thanh toán cọc")))
        .andExpect(content().string(not(containsString("#booking-payment"))));
    var expired = reservations.findOneById(booking.getId()).orElseThrow();
    assertEquals(Reservation.CANCELLED, expired.getStatus());
    assertEquals("EXPIRED", expired.getDepositStatus());
    staff(get(list + "/list-status").param("ids", booking.getId().toString()))
        .andExpect(jsonPath(row + ".status").value(Reservation.CANCELLED))
        .andExpect(jsonPath(row + ".statusLabel").value("Đã hủy"))
        .andExpect(jsonPath(row + ".depositLabel").value("Đã hết hạn thanh toán cọc"))
        .andExpect(jsonPath(row + ".confirm.visible").value(false))
        .andExpect(jsonPath(row + ".receive.visible").value(false));
    assertEquals("VOID", preorders.order(booking.getId()).getStatus());
    assertBoardState("14:00", "FREE");
    mvc.perform(get(detail).with(owner)).andExpect(status().isOk())
        .andExpect(content().string(not(containsString("Gửi mã giao dịch"))));
    mvc.perform(get("/reservations/" + booking.getCode() + "/payment-status").with(owner))
        .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("EXPIRED"))
        .andExpect(jsonPath("$.payable").value(false));
    mvc.perform(get("/account/reservations/" + booking.getCode() + "/preorder").with(owner))
        .andExpect(redirectedUrl(detail));
  }

  @Test
  void guestCannotBypassVipDepositAndLateTransferReleasesTableThenQueuesRefund() throws Exception {
    jdbc.update("update restaurant_tables set table_type='Phòng VIP', capacity=8 where id=?", tableOne);
    jdbc.update("update restaurant_tables set active=false where id=?", tableTwo);
    var session = new MockHttpSession();
    String receipt = mvc.perform(post("/reservations").session(session).with(csrf())
        .param("guestName", "Khách thử cọc").param("guestPhone", "0911111111")
        .param("preferredKind", "VIP").param("date", TODAY.toString()).param("time", "14:00")
        .param("guests", "3").param("consentAccepted", "true").param("depositAmount", "0"))
        .andExpect(redirectedUrlPattern("/reservations/confirmation?code=*")).andReturn().getResponse().getRedirectedUrl();
    long booking = id("select id from reservations");
    var saved = reservations.findOneById(booking).orElseThrow();
    assertEquals(new BigDecimal("500000"), saved.getDepositAmount());
    step(booking, "CONFIRMED").andExpect(flash().attributeExists("notice"));
    mvc.perform(get(receipt).session(session)).andExpect(status().isOk())
        .andExpect(content().string(containsString("500.000 đ"))).andExpect(content().string(containsString("Gửi mã giao dịch")));
    var transfer = "/reservations/" + saved.getCode() + "/deposit-reference";
    mvc.perform(post(transfer).with(csrf()).param("reference", "QA-LATE-CREDIT")).andExpect(status().isNotFound());
    mvc.perform(post(transfer).session(session).with(csrf()).param("reference", " qa-late-credit "))
        .andExpect(flash().attributeExists("notice"));
    verifyDeposit(booking, "QA-LATE-CREDIT", "1", true).andExpect(flash().attributeExists("error"));
    clock.at(TODAY.atTime(13, 0));
    assertBoardState("14:00", "FREE");
    bookings.releaseExpiredDeposit(booking);
    saved = reservations.findOneById(booking).orElseThrow();
    assertEquals(Reservation.CANCELLED, saved.getStatus());
    assertEquals("CLOSED_TRANSFER_PENDING", saved.getDepositStatus());
    verifyDeposit(booking, "QA-LATE-CREDIT", "500000", true).andExpect(flash().attributeExists("notice"));
    assertEquals(new BigDecimal("500000"), reservations.findOneById(booking).orElseThrow().getRefundRemaining());
    staff(post("/staff/reservations/" + booking + "/deposit/refund"))
        .andExpect(flash().attributeExists("notice"));
    assertEquals("REFUNDED", reservations.findOneById(booking).orElseThrow().getDepositStatus());
    assertBoardState("14:00", "FREE");
  }

  @Test
  void confirmedDepositIsAppliedOnceAndOnlyBalanceEntersTheCashShift() throws Exception {
    jdbc.update("update restaurant_tables set table_type='Phòng VIP', capacity=8 where id=?", tableOne);
    long booking = depositGuest(tableOne, "14:00", "QA-CASH-SPLIT");
    clock.at(TODAY.atTime(13, 45));
    staff(post("/staff/shift/open").param("openingCash", "0")).andExpect(flash().attributeExists("notice"));
    step(booking, "CHECKED_IN").andExpect(flash().attributeExists("notice"));
    step(booking, "SEATED").andExpect(flash().attributeExists("notice"));
    String order = "/staff/orders/" + booking;
    staff(post(order + "/open")).andExpect(flash().attributeExists("notice"));
    staff(post(order + "/items").param("dishId", dishId.toString()).param("quantity", "3"))
        .andExpect(flash().attributeExists("notice"));
    staff(post(order + "/finalize")).andExpect(flash().attributeExists("notice"));
    staff(get(order)).andExpect(status().isOk()).andExpect(content().string(containsString("250.000 đ")));
    staff(post(order + "/pay").param("method", "TRANSFER").param("received", "true").param("reference", "qa-cash-split"))
        .andExpect(flash().attributeExists("error"));
    payCash(order).andExpect(flash().attributeExists("notice"));
    payCash(order).andExpect(flash().attributeExists("notice"));
    assertEquals(1L, id("select count(*) from dining_payments"));
    assertEquals(250000L, id("select amount from dining_payments"));
    assertEquals(500000L, id("select deposit_applied from dining_payments"));
    staff(get(order)).andExpect(content().string(not(containsString("id=\"pos-refund-title\""))));
    staff(post(order + "/cash-refund")).andExpect(flash().attributeExists("error"));
    mvc.perform(get("/admin/revenue").with(user("admin").roles("ADMIN")).param("from", TODAY.toString()).param("to", TODAY.toString()))
        .andExpect(status().isOk()).andExpect(content().string(containsString("750.000 đ")));
    staff(post("/staff/shift/close").param("countedCash", "250000")).andExpect(flash().attributeExists("notice"));
    assertEquals(250000L, id("select cash_sales from staff_shifts"));
  }

  @Test
  void invoiceEqualToDepositCollectsNothingAndHasNoRefund() throws Exception {
    jdbc.update("update restaurant_tables set table_type='Phòng VIP', capacity=8 where id=?", tableOne);
    long booking = depositGuest(tableOne, "14:00", "QA-EQUAL-DEPOSIT");
    clock.at(TODAY.atTime(13, 45));
    staff(post("/staff/shift/open").param("openingCash", "1000000")).andExpect(flash().attributeExists("notice"));
    step(booking, "RECEIVE").andExpect(flash().attributeExists("notice"));
    String order = "/staff/orders/" + booking;
    staff(post(order + "/items").param("dishId", dishId.toString()).param("quantity", "2").param("openIfNeeded", "true"))
        .andExpect(flash().attributeExists("notice"));
    staff(post(order + "/finalize")).andExpect(flash().attributeExists("notice"));
    staff(post(order + "/pay").param("method", "DEPOSIT").param("received", "true")).andExpect(flash().attributeExists("notice"));
    staff(get(order)).andExpect(content().string(not(containsString("id=\"pos-refund-title\""))));
    staff(post(order + "/cash-refund")).andExpect(flash().attributeExists("error"));
    assertEquals(0L, id("select amount from dining_payments"));
    assertEquals(500000L, id("select deposit_applied from dining_payments"));
    assertEquals("APPLIED", reservations.findOneById(booking).orElseThrow().getDepositStatus());
    staff(get("/staff/shift")).andExpect(content().string(containsString("data-expected-cash=\"1000000\"")));
  }

  @Test
  void depositCanCoverEntireBillAndExcessIsRefunded() throws Exception {
    jdbc.update("update restaurant_tables set table_type='Phòng VIP', capacity=8 where id=?", tableOne);
    long booking = depositGuest(tableOne, "14:00", "QA-EXCESS-CREDIT");
    enableSepay();
    clock.at(TODAY.atTime(13, 45));
    staff(post("/staff/shift/open").param("openingCash", "0")).andExpect(flash().attributeExists("notice"));
    step(booking, "CHECKED_IN").andExpect(flash().attributeExists("notice"));
    step(booking, "SEATED").andExpect(flash().attributeExists("notice"));
    String order = "/staff/orders/" + booking;
    staff(post(order + "/open")).andExpect(flash().attributeExists("notice"));
    staff(post(order + "/items").param("dishId", dishId.toString()).param("quantity", "1")).andExpect(flash().attributeExists("notice"));
    staff(post(order + "/finalize")).andExpect(flash().attributeExists("notice"));
    assertNull(checkout.invoiceCheckout(booking));
    staff(get(order + "/payment-status")).andExpect(jsonPath("$.status").value("NO_BALANCE"));
    staff(get(order + "/receipt")).andExpect(content().string(not(containsString("data-receipt-qr"))));
    payCash(order).andExpect(flash().attributeExists("error"));
    staff(post(order + "/pay").param("method", "DEPOSIT").param("received", "true")).andExpect(flash().attributeExists("notice"));
    assertEquals(0L, id("select amount from dining_payments"));
    assertEquals(250000L, id("select deposit_applied from dining_payments"));
    assertEquals(new BigDecimal("250000"), reservations.findOneById(booking).orElseThrow().getRefundRemaining());
    String detail = "/staff/reservations/" + booking;
    String refund = order + "/cash-refund";
    var pendingBooking = reservations.findOneById(booking).orElseThrow();
    var buyer = accounts.findById(pendingBooking.getCustomerId()).orElseThrow();
    var buyerIdentity = user(buyer.getUsername()).roles("BUYER");
    mvc.perform(get("/account/reservations").param("tab", "past").with(buyerIdentity))
        .andExpect(content().string(containsString("Cọc dư chờ hoàn")));
    staff(get(detail)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Chờ hoàn 250.000 đ")))
        .andExpect(content().string(containsString("Hoàn cọc dư tại POS")))
        .andExpect(content().string(not(containsString(detail + "/deposit/refund"))));
    staff(get(order)).andExpect(content().string(containsString("Xác nhận đã trả tiền mặt cho khách")));
    staff(post(detail + "/deposit/refund")).andExpect(flash().attributeExists("error"));
    long paymentShift = id("select shift_id from dining_payments");
    staff(post("/staff/shift/close").param("countedCash", "0")).andExpect(flash().attributeExists("notice"));
    staff(post(refund)).andExpect(redirectedUrl(order)).andExpect(flash().attributeExists("error"));
    clock.at(TODAY.atTime(14, 15));
    staff(post("/staff/shift/open").param("openingCash", "1000000")).andExpect(flash().attributeExists("notice"));
    var start = new CountDownLatch(1);
    try (var executor = Executors.newFixedThreadPool(2)) {
      java.util.concurrent.Callable<Boolean> attempt = () -> {
        start.await();
        return staff(post(refund)).andExpect(redirectedUrl(order)).andReturn().getFlashMap().containsKey("notice");
      };
      var first = executor.submit(attempt);
      var second = executor.submit(attempt);
      start.countDown();
      assertNotEquals(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS));
    }
    var refunded = reservations.findOneById(booking).orElseThrow();
    assertEquals("REFUNDED", refunded.getDepositStatus());
    assertEquals(new BigDecimal("250000"), refunded.getDepositRefunded());
    assertEquals(250000L, id("select cash_refund_amount from dining_payments"));
    assertNotEquals(paymentShift, id("select cash_refund_shift_id from dining_payments"));
    assertEquals(STAFF, jdbc.queryForObject("select cash_refunded_by from dining_payments", String.class));
    assertEquals(TODAY.atTime(14, 15), jdbc.queryForObject("select cash_refunded_at from dining_payments", LocalDateTime.class));
    staff(get(order)).andExpect(content().string(containsString("Đã hoàn bằng tiền mặt 250.000 đ")))
        .andExpect(content().string(not(containsString("Xác nhận đã trả tiền mặt cho khách"))));
    staff(get(order + "/receipt")).andExpect(content().string(containsString("Đã hoàn cọc dư bằng tiền mặt: 250.000 đ")));
    mvc.perform(get("/account/reservations").param("tab", "past").with(buyerIdentity))
        .andExpect(content().string(containsString("Cọc dư đã hoàn")));
    mvc.perform(get("/account/invoices").with(buyerIdentity))
        .andExpect(content().string(containsString("Cọc dư đã hoàn bằng tiền mặt")));
    staff(get("/staff/shift")).andExpect(content().string(containsString("data-expected-cash=\"750000\"")))
        .andExpect(content().string(containsString("Lịch sử hoàn cọc dư")));
    var admin = user("admin").roles("ADMIN");
    mvc.perform(get("/admin/shifts").with(admin).param("from", TODAY.toString()).param("to", TODAY.toString()))
        .andExpect(content().string(containsString("750.000 đ")));
    mvc.perform(get("/admin/revenue").with(admin).param("from", TODAY.toString()).param("to", TODAY.toString()))
        .andExpect(content().string(containsString("250.000 đ")));
    staff(post("/staff/shift/close").param("countedCash", "750000")).andExpect(flash().attributeExists("notice"));
    assertEquals(0L, id("select cash_difference from staff_shifts where id=(select cash_refund_shift_id from dining_payments)"));
    assertEquals(1, jdbc.queryForObject(
        "select count(*) from reservation_emails where reservation_id=? and kind='DEPOSIT_REFUNDED'", Integer.class, booking));
  }

  @Test
  void customerCancellationRetainsOnlyTheConfiguredShare() throws Exception {
    jdbc.update("update restaurant_tables set table_type='Phòng VIP', capacity=8 where id=?", tableOne);
    long booking = depositGuest(tableOne, "14:00", "QA-CANCEL-CREDIT");
    var cancel = new ReservationCancellationForm();
    cancel.setReason("Đổi kế hoạch");
    var reservation = reservations.findOneById(booking).orElseThrow();
    var requested = changes.requestCancellation(reservation.getCode(), cancel, reservation.getCustomer().getId());
    staff(post("/staff/reservations/requests/" + requested.getId() + "/review").param("decision", "APPROVE"))
        .andExpect(flash().attributeExists("notice"));
    var saved = reservations.findOneById(booking).orElseThrow();
    assertEquals("REFUND_PENDING", saved.getDepositStatus());
    assertEquals(new BigDecimal("250000"), saved.getRefundRemaining());
    assertEquals(new BigDecimal("250000"), saved.getDepositRetained());
    staff(post("/staff/orders/" + booking + "/cash-refund")).andExpect(flash().attributeExists("error"));
    staff(post("/staff/reservations/" + booking + "/deposit/refund")).andExpect(flash().attributeExists("notice"));
    assertEquals(new BigDecimal("250000"), reservations.findOneById(booking).orElseThrow().getDepositRefunded());
    assertEquals(0L, id("select count(*) from dining_payments"));
  }

  @Test
  void reschedulingToVipUsesExistingCreditAndNoShowClosesDepositOnlyOnce() throws Exception {
    jdbc.update("update restaurant_tables set table_type='Bàn lớn' where id=?", tableOne);
    jdbc.update("update restaurant_tables set table_type='Phòng VIP', capacity=8 where id=?", tableTwo);
    long booking = createPhone("Khách đổi bàn QA", "14:00", tableOne, 3);
    Long ownerId = reservations.findOneById(booking).orElseThrow().getCustomer().getId();
    bookings.submitDepositReference(booking, ownerId, "QA-INITIAL-CREDIT");
    verifyDeposit(booking, "QA-INITIAL-CREDIT", "300000", true).andExpect(flash().attributeExists("notice"));
    staff(post("/staff/reservations/" + booking + "/table").param("tableId", tableTwo.toString()))
        .andExpect(flash().attributeExists("error"));
    staff(post("/staff/reservations/" + booking + "/reschedule").param("tableId", tableTwo.toString())
        .param("date", TODAY.toString()).param("time", "14:00").param("guests", "3"))
        .andExpect(flash().attributeExists("notice"));
    var moved = reservations.findOneById(booking).orElseThrow();
    assertEquals(new BigDecimal("200000"), moved.getDepositRemaining());
    assertThrows(BookingException.class, () -> bookings.submitDepositReference(booking, ownerId, "qa-initial-credit"));
    bookings.submitDepositReference(booking, ownerId, "QA-TOPUP-CREDIT");
    verifyDeposit(booking, "QA-INITIAL-CREDIT", "200000", true).andExpect(flash().attributeExists("error"));
    verifyDeposit(booking, "QA-TOPUP-CREDIT", "200000", true).andExpect(flash().attributeExists("notice"));
    clock.at(TODAY.atTime(14, 20));
    step(booking, "NO_SHOW").andExpect(flash().attributeExists("notice"));
    step(booking, "NO_SHOW").andExpect(flash().attributeExists("notice"));
    var closed = reservations.findOneById(booking).orElseThrow();
    assertEquals("FORFEITED", closed.getDepositStatus());
    assertEquals(new BigDecimal("500000"), closed.getDepositRetained());
    assertEquals(BigDecimal.ZERO, closed.getRefundRemaining());
  }

  @Test
  void buyerRequestsMorePortionsOldPricesAndCreditAreKeptAndServingReusesTheOrder() throws Exception {
    var buyer = preorderBuyer();
    var other = accounts.findByUsername("other-preorder-buyer").orElseGet(() -> accounts.save(
        UserAccount.customer("Khách khác", null, "0923456789", "other-preorder-buyer", "unused")));
    var booking = preorderBooking(buyer, "14:00", 2);
    long id = booking.getId();
    String code = booking.getCode();
    String page = "/account/reservations/" + code + "/preorder";
    long orderId = preorders.order(id).getId();
    assertEquals(new BigDecimal("350000"), booking.getDepositAmount());
    step(id, "CONFIRMED").andExpect(flash().attributeExists("notice"));
    bookings.submitDepositReference(id, buyer.getId(), "QA-PREORDER-BASE");
    verifyDeposit(id, "QA-PREORDER-BASE", "350000", true).andExpect(flash().attributeExists("notice"));

    mvc.perform(post("/admin/dishes/" + dishId).with(user("admin").roles("ADMIN")).with(csrf())
        .param("name", "Bít tết").param("description", "Bít tết nướng").param("price", "300000")
        .param("categoryName", "Món chính").param("available", "true").param("published", "true"))
        .andExpect(redirectedUrl("/menu"));
    assertEquals(new BigDecimal("500000"), preorders.order(id).getPreorderTotal());
    assertEquals(new BigDecimal("350000"), reservations.findOneById(id).orElseThrow().getDepositAmount());
    mvc.perform(get(page).with(user(buyer.getUsername()).roles("BUYER")))
        .andExpect(status().isOk()).andExpect(content().string(containsString("Để sốt riêng")));
    mvc.perform(get(page).with(user(other.getUsername()).roles("BUYER"))).andExpect(status().isNotFound());
    mvc.perform(post(page).with(user(buyer.getUsername()).roles("BUYER")).with(csrf())
        .param("preorderQuantities[" + dishId + "]", "3").param("preorderNote", "Không hành")
        .param("preorderExpectedTotal", "800000")).andExpect(redirectedUrl("/reservations/lookup?code=" + code));
    long requestId = id("select id from reservation_change_requests");
    staff(get("/staff/reservations").param("scope", "attention").param("q", code)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Giỏ món đề nghị")))
        .andExpect(content().string(containsString("href=\"#review-" + requestId + "\"")));
    staff(post("/staff/reservations/requests/" + requestId + "/review").param("decision", "APPROVE"))
        .andExpect(flash().attributeExists("notice"));

    var adjusted = reservations.findOneById(id).orElseThrow();
    assertEquals(new BigDecimal("560000"), adjusted.getDepositAmount());
    assertEquals(new BigDecimal("210000"), adjusted.getDepositRemaining());
    var order = preorders.order(id);
    assertEquals(orderId, order.getId());
    assertEquals(new BigDecimal("800000"), order.getPreorderTotal());
    assertEquals(List.of(new BigDecimal("250000"), new BigDecimal("300000")),
        order.getPreorderItems().stream().map(item -> item.getUnitPrice()).toList());
    assertEquals("Không hành", order.getPreorderNote());
    bookings.submitDepositReference(id, buyer.getId(), "QA-PREORDER-EXTRA");
    verifyDeposit(id, "QA-PREORDER-EXTRA", "210000", true).andExpect(flash().attributeExists("notice"));

    clock.at(TODAY.atTime(13, 45));
    staff(post("/staff/shift/open").param("openingCash", "0")).andExpect(flash().attributeExists("notice"));
    step(id, "CHECKED_IN").andExpect(flash().attributeExists("notice"));
    step(id, "SEATED").andExpect(flash().attributeExists("notice"));
    String orderPath = "/staff/orders/" + id;
    staff(post(orderPath + "/open")).andExpect(flash().attributeExists("notice"));
    var oldItem = order.getPreorderItems().getFirst();
    var currentItem = order.getPreorderItems().getLast();
    staff(post(orderPath + "/items/" + oldItem.getId()).param("delta", "1"))
        .andExpect(flash().attribute("error", containsString("Món đã đổi giá")));
    staff(post(orderPath + "/items/" + currentItem.getId()).param("delta", "1"))
        .andExpect(flash().attributeExists("notice"));
    assertEquals(new BigDecimal("800000"), preorders.order(id).getPreorderTotal());
    jdbc.update("update dishes set price=360000 where id=?", dishId);
    staff(post(orderPath + "/items").param("dishId", dishId.toString()).param("quantity", "1").param("expectedUnitPrice", "300000"))
        .andExpect(flash().attribute("error", containsString("Giá món đã thay đổi")));
    staff(post(orderPath + "/items").param("dishId", dishId.toString()).param("quantity", "1").param("expectedUnitPrice", "360000"))
        .andExpect(flash().attributeExists("notice"));
    staff(post(orderPath + "/finalize")).andExpect(flash().attributeExists("notice"));
    jdbc.update("update dishes set price=420000 where id=?", dishId);
    payCash(orderPath).andExpect(flash().attributeExists("notice"));
    assertEquals(1L, id("select count(*) from dining_orders"));
    assertEquals(1460000L, id("select total_amount from dining_orders"));
    assertEquals(560000L, id("select deposit_applied from dining_payments"));
    assertEquals(900000L, id("select amount from dining_payments"));
    staff(get(orderPath + "/receipt")).andExpect(status().isOk())
        .andExpect(content().string(containsString("250.000")))
        .andExpect(content().string(containsString("360.000")))
        .andExpect(content().string(not(containsString("420.000"))));
  }

  @Test
  void rejectsInvalidCartAndStalePriceAndDoesNotApplyAnUnavailableProposedDish() throws Exception {
    var buyer = preorderBuyer();
    var form = preorderForm("14:00", 21);
    assertThrows(BookingException.class, () -> bookings.create(form, buyer));
    form.setPreorderQuantities(Map.of(dishId, 2));
    form.setPreorderExpectedTotal(new BigDecimal("1"));
    assertThrows(BookingException.class, () -> bookings.create(form, buyer));
    jdbc.update("insert into dishes(name,description,price,category_name,available) values ('Món thứ hai','',150000,'Món chính',true)");
    long secondDish = id("select id from dishes where name='Món thứ hai'");
    form.setPreorderQuantities(Map.of(dishId, 1, secondDish, 1));
    form.setPreorderExpectedTotal(new BigDecimal("400000"));
    form.setPreorderExpectedAmounts(Map.of(dishId, new BigDecimal("200000"), secondDish, new BigDecimal("200000")));
    assertThrows(BookingException.class, () -> bookings.create(form, buyer));
    mvc.perform(post("/reservations/quote").with(csrf()).with(user(buyer.getUsername()).roles("BUYER"))
        .param("date", TODAY.toString()).param("time", "14:00").param("guests", "3")
        .param("preorderQuantities[" + dishId + "]", "1").param("preorderQuantities[" + secondDish + "]", "1")
        .param("preorderExpectedAmounts[" + dishId + "]", "200000").param("preorderExpectedAmounts[" + secondDish + "]", "200000"))
        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.field").value("preorderQuantities"));
    form.setPreorderQuantities(Map.of(dishId, 2));
    form.setPreorderExpectedAmounts(Map.of());
    form.setPreorderExpectedTotal(null);
    var booking = bookings.create(form, buyer);
    form.setPreorderQuantities(Map.of(dishId, 3));
    var request = changes.requestPreorder(booking.getCode(), buyer.getId(), form);
    jdbc.update("update dishes set price=300000 where id=?", dishId);
    staff(post("/staff/reservations/requests/" + request.getId() + "/review").param("decision", "APPROVE"))
        .andExpect(flash().attributeExists("error"));
    assertEquals(new BigDecimal("500000"), preorders.order(booking.getId()).getPreorderTotal());
    assertEquals(new BigDecimal("350000"), reservations.findOneById(booking.getId()).orElseThrow().getDepositAmount());
    jdbc.update("update dishes set available=false where id=?", dishId);
    mvc.perform(get("/admin/reservations/" + booking.getId()).with(user("admin").roles("ADMIN")))
        .andExpect(status().isOk()).andExpect(content().string(containsString("Hết hoặc ngừng bán")));
    staff(post("/staff/reservations/" + booking.getId() + "/preorder/unavailable"))
        .andExpect(flash().attributeExists("notice"));
    assertEquals(BigDecimal.ZERO, preorders.order(booking.getId()).getPreorderTotal());
    assertEquals(BigDecimal.ZERO, reservations.findOneById(booking.getId()).orElseThrow().getDepositAmount());
    staff(post("/staff/reservations/requests/" + request.getId() + "/review").param("decision", "APPROVE"))
        .andExpect(flash().attributeExists("error"));
  }

  private UserAccount preorderBuyer() {
    return accounts.findByUsername("preorder-buyer").orElseGet(() -> accounts.save(
        UserAccount.customer("Khách đặt món QA", "preorder@example.test", "0912345678", "preorder-buyer", "unused")));
  }

  @Test
  void cancellingOrMissingReservationClosesPreorderWithoutBillingIt() throws Exception {
    var buyer = preorderBuyer();
    var cancelled = preorderBooking(buyer, "12:00", 2);
    step(cancelled.getId(), "CANCELLED").andExpect(flash().attributeExists("notice"));
    var missed = preorderBooking(buyer, "14:00", 2);
    step(missed.getId(), "CONFIRMED").andExpect(flash().attributeExists("notice"));
    bookings.submitDepositReference(missed.getId(), buyer.getId(), "QA-PREORDER-NOSHOW");
    verifyDeposit(missed.getId(), "QA-PREORDER-NOSHOW", "350000", true)
        .andExpect(flash().attributeExists("notice"));
    clock.at(TODAY.atTime(14, 30));
    step(missed.getId(), "NO_SHOW").andExpect(flash().attributeExists("notice"));
    assertEquals("VOID", preorders.order(cancelled.getId()).getStatus());
    assertEquals("VOID", preorders.order(missed.getId()).getStatus());
    assertEquals(new BigDecimal("500000"), preorders.order(missed.getId()).getPreorderTotal());
    assertEquals(new BigDecimal("350000"), reservations.findOneById(missed.getId()).orElseThrow().getDepositRetained());
    assertEquals(0L, id("select count(*) from dining_payments"));
  }

  private Reservation preorderBooking(UserAccount buyer, String time, int quantity) {
    return bookings.create(preorderForm(time, quantity), buyer);
  }

  private VoucherForm voucher(String code, String type, String amount) {
    VoucherForm form = new VoucherForm();
    form.setCode(code);
    form.setTitle("Voucher kiểm thử");
    form.setDiscountType(type);
    form.setDiscountValue(new BigDecimal(amount));
    form.setStartsAt(TODAY.atStartOfDay());
    form.setEndsAt(TODAY.plusDays(1).atStartOfDay());
    return form;
  }

  @Test
  void appliesCanonicalPercentagePricePreservesSnapshotAndReleasesCancelledBooking() {
    var buyer = preorderBuyer();
    var offer = voucher("CAP20", "PERCENT", "20");
    offer.setMaximumDiscount(new BigDecimal("60000"));
    offer.setMinimumTotal(new BigDecimal("400000"));
    offer.setCustomerLimit(1);
    vouchers.save(null, offer);
    var tooSmall = preorderForm("12:00", 1);
    tooSmall.setVoucherCode("CAP20");
    assertThrows(BookingException.class, () -> bookings.create(tooSmall, buyer));
    var form = preorderForm("12:00", 2);
    form.setVoucherCode("cap20");
    var booking = bookings.create(form, buyer);
    assertEquals(new BigDecimal("308000"), booking.getDepositAmount());
    assertEquals(new BigDecimal("60000"), preorders.order(booking.getId()).getVoucherDiscount());
    var repeated = preorderForm("14:00", 2);
    repeated.setVoucherCode("CAP20");
    assertTrue(assertThrows(BookingException.class, () -> bookings.create(repeated, buyer)).getMessage().contains("Khách"));
    long offerId = id("select id from vouchers");
    offer.setDiscountValue(new BigDecimal("95"));
    offer.setEndsAt(TODAY.atTime(11, 1));
    vouchers.save(offerId, offer);
    vouchers.setEnabled(offerId, false);
    clock.at(TODAY.atTime(11, 5));
    var order = preorders.order(booking.getId());
    assertEquals(new BigDecimal("60000"), vouchers.preview("CAP20", new BigDecimal("500000"), buyer.getId(), booking, order));
    assertTrue(assertThrows(BookingException.class, () -> bookings.create(repeated, buyer)).getMessage().contains("vô hiệu"));
    vouchers.setEnabled(offerId, true);
    assertTrue(assertThrows(BookingException.class, () -> bookings.create(repeated, buyer)).getMessage().contains("hết hạn"));
    assertDoesNotThrow(() -> step(booking.getId(), "CANCELLED").andExpect(flash().attributeExists("notice")));
    assertEquals(1L, id("select count(*) from voucher_usages where status='RELEASED' and active_order_id is null"));
  }

  @Test
  void serializesLastVoucherSlotAcrossBuyers() throws Exception {
    var first = preorderBuyer();
    var second = accounts.findByUsername("voucher-buyer-two").orElseGet(() -> accounts.save(
        UserAccount.customer("Khách khác", "voucher-two@example.test", "0988888888", "voucher-buyer-two", "unused")));
    var offer = voucher("LAST", "FIXED", "50000");
    offer.setTotalLimit(1);
    vouchers.save(null, offer);
    var a = preorderForm("12:00", 2);
    var b = preorderForm("12:00", 2);
    b.setTableId(tableTwo);
    a.setVoucherCode("LAST");
    b.setVoucherCode("LAST");
    var start = new CountDownLatch(1);
    try (var executor = Executors.newFixedThreadPool(2)) {
      var results = List.of(executor.submit(() -> attemptVoucher(start, a, first)),
          executor.submit(() -> attemptVoucher(start, b, second)));
      start.countDown();
      assertEquals(1, results.stream().mapToInt(result -> {
        try { return result.get(10, TimeUnit.SECONDS); }
        catch (Exception error) { throw new AssertionError(error); }
      }).sum());
    }
    assertEquals(1L, id("select count(*) from voucher_usages where status='HELD'"));
  }

  private int attemptVoucher(CountDownLatch start, ReservationForm form, UserAccount buyer) throws InterruptedException {
    start.await();
    try {
      bookings.create(form, buyer);
      return 1;
    } catch (BookingException error) {
      assertTrue(error.getMessage().contains("hết lượt"), error.getMessage());
      return 0;
    }
  }

  @Test
  void posOpensAnOrderWithTheFirstDishAndUsesCurrentQuantitiesForEachAdjustment() throws Exception {
    staff(post("/staff/shift/open").param("openingCash", "0")).andExpect(flash().attributeExists("notice"));
    long booking = walkIn("Khách POS", tableOne);
    String order = "/staff/orders/" + booking;
    staff(get("/staff/orders")).andExpect(content().string(containsString("Quản lý đơn món")));
    staff(get(order)).andExpect(content().string(containsString("Chưa có món trong đơn")));
    staff(post(order + "/items").param("openIfNeeded", "true").param("dishId", "-1").param("quantity", "1"))
        .andExpect(flash().attributeExists("error"));
    assertEquals(0L, id("select count(*) from dining_orders"));

    staff(post(order + "/items").param("openIfNeeded", "true").param("dishId", dishId.toString()).param("quantity", "1"))
        .andExpect(flash().attributeExists("notice"));
    String line = order + "/items/" + id("select id from dining_order_items");
    for (String delta : List.of("1", "1", "-1")) {
      staff(post(line).param("delta", delta)).andExpect(flash().attributeExists("notice"));
    }
    staff(post(line).param("delta", "2")).andExpect(flash().attributeExists("error"));
    assertEquals(2L, id("select quantity from dining_order_items"));
    staff(get("/staff/orders")).andExpect(content().string(containsString("2 phần món")))
        .andExpect(content().string(containsString("500.000 đ")));

    staff(post(line).param("cancel", "true")).andExpect(flash().attributeExists("notice"));
    staff(get(order)).andExpect(content().string(containsString("Đã hủy món")))
        .andExpect(content().string(containsString("0 phần món")));
    staff(post(order + "/finalize")).andExpect(flash().attributeExists("error"));
  }

  @Test
  void protectsPendingInvoiceAndSettlesDiscountedBillFromDepositWithRefund() throws Exception {
    vouchers.save(null, voucher("LESS100", "FIXED", "100000"));
    jdbc.update("update restaurant_tables set table_type='Phòng VIP', capacity=8 where id=?", tableOne);
    long booking = depositGuest(tableOne, "14:00", "QA-VOUCHER-CREDIT");
    clock.at(TODAY.atTime(13, 45));
    staff(post("/staff/shift/open").param("openingCash", "0")).andExpect(flash().attributeExists("notice"));
    step(booking, "CHECKED_IN").andExpect(flash().attributeExists("notice"));
    step(booking, "SEATED").andExpect(flash().attributeExists("notice"));
    String order = "/staff/orders/" + booking;
    staff(post(order + "/open")).andExpect(flash().attributeExists("notice"));
    staff(post(order + "/items").param("dishId", dishId.toString()).param("quantity", "1")).andExpect(flash().attributeExists("notice"));
    staff(post(order + "/voucher").param("code", "LESS100").param("operation", "apply").param("discount", "250000"))
        .andExpect(flash().attributeExists("notice"));
    assertEquals(100000L, id("select voucher_discount from dining_orders"));
    staff(get(order)).andExpect(content().string(containsString("−150.000 đ")))
        .andExpect(content().string(containsString("500.000 đ")))
        .andExpect(content().string(containsString("−100.000 đ")));
    staff(post(order + "/voucher").param("code", "LESS100").param("operation", "apply")).andExpect(flash().attributeExists("error"));
    staff(post(order + "/finalize")).andExpect(flash().attributeExists("notice"));
    long orderId = id("select id from dining_orders");
    var qr = paymentIntents.save(new PaymentIntent("QAVOUCHER1", PaymentIntent.INVOICE, booking, orderId,
        new BigDecimal("150000"), TODAY.atTime(13, 45), TODAY.atTime(14, 0)));
    staff(post(order + "/voucher").param("operation", "remove")).andExpect(flash().attributeExists("error"));
    assertEquals(150000L, id("select amount from payment_intents"));
    clock.at(TODAY.atTime(14, 1));
    staff(post(order + "/pay").param("method", "DEPOSIT").param("received", "true")).andExpect(flash().attributeExists("error"));
    qr.close();
    paymentIntents.saveAndFlush(qr);
    staff(post(order + "/pay").param("method", "DEPOSIT").param("received", "true")).andExpect(flash().attributeExists("notice"));
    assertEquals(150000L, id("select deposit_applied from dining_payments"));
    assertEquals(1L, id("select count(*) from voucher_usages where status='USED' and demo=false"));
    assertEquals(new BigDecimal("350000"), reservations.findOneById(booking).orElseThrow().getRefundRemaining());
    staff(post(order + "/cash-refund"))
        .andExpect(flash().attributeExists("notice"));
  }

  @Test
  void releasesVoucherForUnavailableDishOnlyAfterTheDepositQrExpires() throws Exception {
    var buyer = preorderBuyer();
    var offer = voucher("LOWER", "FIXED", "50000");
    offer.setMinimumTotal(new BigDecimal("400000"));
    vouchers.save(null, offer);
    var form = preorderForm("13:00", 2);
    form.setVoucherCode("LOWER");
    var booking = bookings.create(form, buyer);
    assertEquals(new BigDecimal("315000"), booking.getDepositAmount());
    paymentIntents.save(new PaymentIntent("QAVOUCHER2", PaymentIntent.DEPOSIT, booking.getId(), null,
        booking.getDepositAmount(), TODAY.atTime(11, 0), TODAY.atTime(11, 15)));
    jdbc.update("update dishes set available=false where id=?", dishId);
    String action = "/staff/reservations/" + booking.getId() + "/preorder/unavailable";
    staff(post(action)).andExpect(flash().attributeExists("error"));
    assertEquals(1L, id("select count(*) from voucher_usages where status='HELD'"));
    assertEquals(315000L, id("select amount from payment_intents"));
    clock.at(TODAY.atTime(11, 16));
    staff(post(action)).andExpect(flash().attributeExists("notice"));
    assertEquals(1L, id("select count(*) from voucher_usages where status='RELEASED'"));
    assertEquals(BigDecimal.ZERO, reservations.findOneById(booking.getId()).orElseThrow().getDepositAmount());
    assertEquals(1L, id("select count(*) from reservation_events where description like 'Voucher đã được gỡ%'"));
  }

  @Test
  void limitsAdminVoucherAndBuyerQuoteToTheirRoles() throws Exception {
    mvc.perform(get("/admin/vouchers").with(user("staff").roles("STAFF"))).andExpect(status().isForbidden());
    mvc.perform(get("/admin/vouchers/new").with(user("admin").roles("ADMIN"))).andExpect(status().isOk());
    mvc.perform(post("/account/vouchers/quote").with(user("staff").roles("STAFF")).with(csrf()))
        .andExpect(status().isForbidden());
    var buyer = preorderBuyer();
    vouchers.save(null, voucher("SAFEQUOTE", "FIXED", "50000"));
    mvc.perform(post("/admin/vouchers/" + vouchers.list("SAFEQUOTE", "").getFirst().voucher().getId() + "/status")
        .with(user("admin").roles("ADMIN")).with(csrf()).param("enabled", "false"))
        .andExpect(status().is3xxRedirection());
    assertEquals(1L, id("select count(*) from employee_activity where operation='Tắt voucher' and actor='admin' and target_label='SAFEQUOTE'"));
    mvc.perform(post("/admin/vouchers/" + vouchers.list("SAFEQUOTE", "").getFirst().voucher().getId() + "/status")
        .with(user("admin").roles("ADMIN")).with(csrf()).param("enabled", "true"))
        .andExpect(status().is3xxRedirection());
    mvc.perform(post("/account/vouchers/quote").with(user(buyer.getUsername()).roles("BUYER")).with(csrf())
        .param("tableId", tableOne.toString()).param("preorderQuantities[" + dishId + "]", "2")
        .param("voucherCode", "SAFEQUOTE").param("discount", "500000"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.discount").value("50000"))
        .andExpect(jsonPath("$.deposit").value("315000")).andExpect(jsonPath("$.balance").value("135000"));
    mvc.perform(post("/reservations/quote").with(user(buyer.getUsername()).roles("BUYER")).with(csrf())
        .param("date", TODAY.toString()).param("time", "14:00").param("guests", "3")
        .param("preorderQuantities[" + dishId + "]", "2").param("voucherCode", "SAFEQUOTE"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.discount").value("50000"))
        .andExpect(jsonPath("$.deposit").value("315000")).andExpect(jsonPath("$.balance").value("135000"));
  }

  private ReservationForm preorderForm(String time, int quantity) {
    var form = new ReservationForm();
    form.setGuestName("Khách đặt món QA");
    form.setGuestPhone("0912345678");
    form.setDate(TODAY);
    form.setTime(LocalTime.parse(time));
    form.setTableId(tableOne);
    form.setGuests(3);
    form.setConsentAccepted(true);
    form.setPreorderQuantities(Map.of(dishId, quantity));
    form.setPreorderNote("Để sốt riêng");
    return form;
  }

  private long depositGuest(Long table, String time, String reference) throws Exception {
    long booking = createPhone("Khách trả cọc QA", time, table, 3);
    bookings.submitDepositReference(booking, reservations.findOneById(booking).orElseThrow().getCustomer().getId(), reference);
    verifyDeposit(booking, reference, "500000", true).andExpect(flash().attributeExists("notice"));
    return booking;
  }

  private ResultActions verifyDeposit(long booking, String reference, String amount, boolean received) throws Exception {
    return staff(post("/staff/reservations/" + booking + "/deposit").param("received", Boolean.toString(received))
        .param("amount", amount).param("reference", reference));
  }

  @Test
  void booksChecksInSeatsMovesOrdersCollectsOnceAndReconcilesWithExistingSales() throws Exception {
    staff(post("/staff/shift/open").param("openingCash", "200000")).andExpect(flash().attributeExists("notice"));
    long booking = createPhone("Nguyễn Thu Linh", "11:30", tableOne, 3);
    String detail = "/staff/reservations/" + booking;
    String order = "/staff/orders/" + booking;
    staff(get("/staff/reservations").param("date", TODAY.toString()).param("name", "Thu Linh")
        .param("phone", "090 123 4567").param("status", "CONFIRMED"))
        .andExpect(status().isOk()).andExpect(content().string(containsString("Nguyễn Thu Linh")));
    staff(get(detail)).andExpect(status().isOk()).andExpect(content().string(containsString("Lịch sử xử lý")));
    step(booking, "RECEIVE").andExpect(flash().attributeExists("notice"));
    var seated = reservations.findOneById(booking).orElseThrow();
    assertEquals("SEATED", seated.getStatus());
    assertEquals(seated.getCheckedInAt(), seated.getSeatedAt());
    clock.at(TODAY.atTime(11, 4, 30));
    staff(get(detail)).andExpect(content().string(containsString("data-service-seconds=\"270\"")));
    staff(get("/staff/tables")).andExpect(status().isOk()).andExpect(content().string(containsString("Đang phục vụ")));
    staff(get("/staff/orders")).andExpect(status().isOk()).andExpect(content().string(containsString("S01")));

    staff(post(order + "/open")).andExpect(flash().attributeExists("notice"));
    staff(post(order + "/open")).andExpect(flash().attributeExists("notice"));
    staff(post(order + "/finalize")).andExpect(flash().attributeExists("error"));
    staff(post(order + "/items").param("dishId", dishId.toString()).param("quantity", "1"))
        .andExpect(flash().attributeExists("notice"));
    var item = id("select min(id) from dining_order_items");
    staff(post(order + "/items/" + item).param("quantity", "2")).andExpect(flash().attributeExists("notice"));
    staff(post(order + "/items").param("dishId", dishId.toString()).param("quantity", "1"))
        .andExpect(flash().attributeExists("notice"));
    staff(post(order + "/items/" + id("select max(id) from dining_order_items")).param("cancel", "true"))
        .andExpect(flash().attributeExists("notice"));
    jdbc.update("update dishes set price=300000 where id=?", dishId);
    staff(post(detail + "/table").param("tableId", smallTable.toString())).andExpect(flash().attributeExists("error"));
    jdbc.update("insert into restaurant_tables(code,table_type,capacity,active) values ('M01','Bàn vừa',8,true)");
    var otherKind = id("select id from restaurant_tables where code='M01'");
    staff(get(detail).param("move", "true")).andExpect(content().string(containsString("id=\"move-table\"")));
    staff(post(detail + "/table").param("tableId", otherKind.toString())).andExpect(flash().attributeExists("error"));
    staff(post(detail + "/table").param("tableId", tableTwo.toString())).andExpect(flash().attributeExists("notice"));
    assertEquals(tableTwo, reservations.findOneById(booking).orElseThrow().getTable().getId());
    staff(get(order)).andExpect(status().isOk()).andExpect(content().string(containsString("500.000 đ")));
    staff(post(order + "/finalize")).andExpect(flash().attributeExists("notice"));
    staff(post(order + "/items/" + item).param("quantity", "3")).andExpect(flash().attributeExists("error"));
    staff(get(order)).andExpect(status().isOk()).andExpect(content().string(containsString("Xác nhận thu tiền")));
    step(booking, "COMPLETED").andExpect(flash().attributeExists("error"));
    staff(post(order + "/pay").param("method", "CASH")).andExpect(flash().attributeExists("error"));
    assertEquals(0L, id("select count(*) from dining_payments"));

    var go = new CountDownLatch(1);
    try (var executor = Executors.newFixedThreadPool(2)) {
      var first = executor.submit(() -> { go.await(); payCash(order).andExpect(flash().attributeExists("notice")); return true; });
      var second = executor.submit(() -> { go.await(); payCash(order).andExpect(flash().attributeExists("notice")); return true; });
      go.countDown();
      assertTrue(first.get(20, TimeUnit.SECONDS));
      assertTrue(second.get(20, TimeUnit.SECONDS));
    }
    assertEquals(1L, id("select count(*) from dining_payments"));
    staff(get(order)).andExpect(status().isOk()).andExpect(content().string(containsString("Thanh toán thành công")));
    assertEquals("COMPLETED", reservations.findOneById(booking).orElseThrow().getStatus());
    step(booking, "COMPLETED").andExpect(flash().attributeExists("notice"));

    staff(post("/staff/shift/sales").param("dishId", dishId.toString()).param("quantity", "1")
        .param("paymentMethod", "TRANSFER").param("received", "true")).andExpect(flash().attributeExists("notice"));
    clock.at(TODAY.plusDays(2).atTime(13, 15));
    staff(get("/staff/shift")).andExpect(status().isOk())
        .andExpect(content().string(containsString("800.000 đ")))
        .andExpect(content().string(containsString("2 ngày 2 giờ 15 phút")))
        .andExpect(content().string(not(containsString("id=\"shift-retail\""))))
        .andExpect(content().string(containsString("action=\"/staff/shift/close\"")))
        .andExpect(content().string(containsString("data-expected-cash=\"700000\"")));
    assertEquals("OPEN", jdbc.queryForObject("select status from staff_shifts", String.class));
    staff(post("/staff/shift/close").param("countedCash", "695000")).andExpect(flash().attributeExists("notice"));
    var shift = id("select id from staff_shifts");
    staff(get("/staff/shift").param("id", shift.toString()).param("status", "CLOSED")).andExpect(status().isOk())
        .andExpect(content().string(containsString("695.000 đ")))
        .andExpect(content().string(not(containsString("id=\"shift-reconcile-title\""))))
        .andExpect(content().string(containsString("Thiếu 5.000 đ")));
    assertEquals(new BigDecimal("-5000"), jdbc.queryForObject("select cash_difference from staff_shifts", BigDecimal.class));
    assertEquals(new BigDecimal("500000"), jdbc.queryForObject("select cash_sales from staff_shifts", BigDecimal.class));
    assertEquals(new BigDecimal("300000"), jdbc.queryForObject("select other_sales from staff_shifts", BigDecimal.class));
    assertEquals(3L, id("select sum(guest_count) from reservations where service_shift_id=" + shift));

    String code = seated.getCode().toLowerCase(java.util.Locale.ROOT);
    staff(get("/staff/activity").param("code", code).param("operation", "Đổi số lượng món")
        .param("from", TODAY.toString()).param("to", TODAY.toString()))
        .andExpect(status().isOk()).andExpect(content().string(containsString("1 thao tác")))
        .andExpect(content().string(containsString("href=\"" + order + "\"")))
        .andExpect(content().string(not(containsString("Đã kết ca và lưu"))));
    staff(get("/staff/activity").param("operation", "Kết ca").param("from", TODAY.plusDays(2).toString()))
        .andExpect(status().isOk()).andExpect(content().string(containsString("1 thao tác")))
        .andExpect(content().string(containsString("href=\"/staff/shift?id=" + shift + "\"")));
    mvc.perform(get("/staff/activity").with(user("staff-two").roles("STAFF")).param("code", code))
        .andExpect(status().isOk()).andExpect(content().string(containsString("0 thao tác")));
    var firstPage = employeeActivities.findHistory(STAFF, code, "", TODAY.atStartOfDay(),
        TODAY.plusDays(1).atStartOfDay(), PageRequest.of(0, 2));
    assertTrue(firstPage.hasNext());
    var nextPage = employeeActivities.findHistory(STAFF, code, "", TODAY.atStartOfDay(),
        TODAY.plusDays(1).atStartOfDay(), firstPage.nextPageable());
    assertEquals(firstPage.getTotalElements(), nextPage.getTotalElements());
    assertTrue(firstPage.getContent().getLast().getActivity().getId() > nextPage.getContent().getFirst().getActivity().getId());
  }

  @Test
  void protectsTableCapacityAndOverlapsAndProcessesExistingChangeAndEmailQueue() throws Exception {
    staff(phone("Khách ba người", "14:00", smallTable, 3)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Bàn không đủ chỗ")));
    long first = createPhone("Hà An", "14:00", tableOne, 3);
    staff(phone("Trùng lịch", "15:30", tableOne, 3)).andExpect(status().isOk())
        .andExpect(content().string(containsString("lịch trùng")));
    createPhone("Lượt tiếp theo", "16:00", tableOne, 3);
    staff(post("/staff/tables/" + tableOne + "/availability").param("active", "false"))
        .andExpect(flash().attributeExists("error"));
    staff(post("/staff/tables/" + smallTable + "/availability").param("active", "false"))
        .andExpect(flash().attributeExists("notice"));
    staff(get("/staff/tables")).andExpect(status().isOk())
        .andExpect(content().string(containsString("data-state=\"INACTIVE\"")))
        .andExpect(content().string(containsString("data-state=\"FREE\"")))
        .andExpect(content().string(containsString("Mở lại bàn")));
    staff(post("/staff/tables/" + smallTable + "/availability").param("active", "true"))
        .andExpect(flash().attributeExists("notice"));

    var changed = new ReservationUpdateForm();
    changed.setDate(TODAY.plusDays(1));
    changed.setTime(LocalTime.of(17, 0));
    changed.setGuests(3);
    var original = reservations.findOneById(first).orElseThrow();
    Long ownerId = original.getCustomer().getId();
    var request = changes.requestChange(original.getCode(), changed, ownerId);
    staff(get("/staff/reservations")).andExpect(status().isOk()).andExpect(content().string(containsString("Duyệt yêu cầu")));
    staff(post("/staff/reservations/requests/" + request.getId() + "/review").param("decision", "APPROVE"))
        .andExpect(flash().attributeExists("notice"));
    assertEquals(TODAY.plusDays(1), reservations.findOneById(first).orElseThrow().getReservationDate());
    staff(post("/staff/reservations/" + first + "/reschedule").param("date", TODAY.plusDays(1).toString())
        .param("time", "18:00").param("guests", "4").param("tableId", tableTwo.toString()))
        .andExpect(flash().attributeExists("notice"));
    staff(get("/staff/reservations/" + first)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Đổi lịch:"))).andExpect(content().string(containsString("Đã duyệt")));
    var cancel = new ReservationCancellationForm();
    cancel.setReason("Dời kế hoạch.");
    var cancelRequest = changes.requestCancellation(original.getCode(), cancel, ownerId);
    staff(post("/staff/reservations/requests/" + cancelRequest.getId() + "/review").param("decision", "REJECT"))
        .andExpect(flash().attributeExists("error"));
    staff(post("/staff/reservations/requests/" + cancelRequest.getId() + "/review").param("decision", "REJECT")
        .param("reviewNote", "Đã trao đổi với khách.")).andExpect(flash().attributeExists("notice"));
    var another = changes.requestCancellation(original.getCode(), cancel, ownerId);
    staff(post("/staff/reservations/requests/" + another.getId() + "/review").param("decision", "APPROVE"))
        .andExpect(flash().attributeExists("notice"));
    assertEquals("CANCELLED", reservations.findOneById(first).orElseThrow().getStatus());
    assertEquals(List.of("CONFIRMED", "RESCHEDULED", "RESCHEDULED", "CANCELLATION_DECLINED", "CANCELLATION_APPROVED"),
        jdbc.queryForList("select kind from reservation_emails where reservation_id=? order by id", String.class, first));
  }

  @Test
  void staffAddsMenuItemsToTheInvoiceForBothWaitingAndWalkInBookings() throws Exception {
    staff(post("/staff/shift/open").param("openingCash", "0")).andExpect(flash().attributeExists("notice"));
    long reserved = createPhone("Khách đặt bàn chờ", "18:00", tableOne, 2);
    long arrived = walkIn("Khách đến ngay", tableTwo);
    for (long id : List.of(reserved, arrived)) {
      String code = reservations.findOneById(id).orElseThrow().getCode();
      String details = "/staff/reservations/" + id;
      String preorder = "/reservations/" + code + "/preorder";
      if (id == reserved) {
        staff(get(details)).andExpect(content().string(containsString("/menu?booking=" + code)));
        staff(get("/menu").param("booking", code)).andExpect(content().string(containsString(preorder)));
      } else {
        for (String role : List.of("staff", "admin")) {
          var actor = user(role).roles(role.toUpperCase(java.util.Locale.ROOT));
          String pos = "/" + role + "/orders/" + id;
          mvc.perform(get("/" + role + "/reservations/" + id).with(actor)).andExpect(content().string(containsString(pos)));
          mvc.perform(get("/menu").param("booking", code).with(actor)).andExpect(redirectedUrl(pos));
          mvc.perform(get(pos).with(actor)).andExpect(view().name("staff/pos/order"))
              .andExpect(content().string(containsString(pos + "/items")));
        }
      }
      staff(post(preorder).param("items[0].dishId", dishId.toString()).param("items[0].quantity", "2")
          .param("items[0].note", "Ít cay")).andExpect(redirectedUrl(details));
      staff(get("/staff/orders/" + id)).andExpect(status().isOk())
          .andExpect(content().string(containsString("Ghi chú: Ít cay")));
      staff(get(details)).andExpect(content().string(containsString("2 × Bít tết")));
    }

    var waiting = reservations.findOneById(reserved).orElseThrow();
    assertEquals(new BigDecimal("350000"), waiting.getDepositRemaining());
    assertEquals(BigDecimal.ZERO.setScale(0), reservations.findOneById(arrived).orElseThrow().getDepositRemaining());
    String deposit = "/staff/reservations/" + reserved + "/deposit/record";
    staff(post(deposit).param("amount", "350000").param("reference", "QA-STAFF-DEPOSIT"))
        .andExpect(flash().attributeExists("notice"));
    for (long id : List.of(reserved, arrived)) {
      String code = reservations.findOneById(id).orElseThrow().getCode();
      if (id == reserved) staff(get("/menu").param("booking", code)).andExpect(content().string(containsString("data-add")));
      staff(post("/reservations/" + code + "/preorder").param("items[0].dishId", dishId.toString())
          .param("items[0].quantity", "1").param("items[0].note", "Không hành"))
          .andExpect(redirectedUrl("/staff/reservations/" + id));
      assertEquals(new BigDecimal("750000"), preorders.order(id).getCurrentTotal());
    }
    waiting = reservations.findOneById(reserved).orElseThrow();
    assertEquals(new BigDecimal("350000"), waiting.getDepositPaid());
    assertEquals(new BigDecimal("175000"), waiting.getDepositRemaining());
    staff(get("/staff/reservations/" + reserved + "/payment-status"))
        .andExpect(jsonPath("$.receiveEnabled").value(false))
        .andExpect(jsonPath("$.receiveReason").value(containsString("tiền cọc")));
    staff(post(deposit).param("amount", "175000").param("reference", "QA-STAFF-TOPUP"))
        .andExpect(flash().attributeExists("notice"));
    assertEquals(0, reservations.findOneById(reserved).orElseThrow().getDepositRemaining().signum());
    assertEquals(0, reservations.findOneById(arrived).orElseThrow().getDepositRemaining().signum());
    assertEquals(2L, id("select count(distinct reservation_id) from dining_orders where status='DRAFT'"));
    assertEquals(4L, id("select count(*) from dining_order_items"));
  }

  @Test
  void handlesNoShowAndWalkInsAndRequiresRealTransferConfirmation() throws Exception {
    var missed = publicBooking("Khách đặt trực tuyến", "11:30");
    step(missed, "CONFIRMED").andExpect(flash().attributeExists("notice"));
    step(missed, "NO_SHOW").andExpect(flash().attributeExists("error"));
    clock.at(TODAY.atTime(11, 45));
    step(missed, "NO_SHOW").andExpect(flash().attributeExists("notice"));
    staff(get("/staff/reservations/" + missed)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Khách không đến")));
    assertEquals(List.of("RECEIVED", "CONFIRMED", "NO_SHOW"),
        jdbc.queryForList("select kind from reservation_emails where reservation_id=? order by id", String.class, missed));
    var rejected = publicBooking("Khách chờ xác nhận", "16:30");
    staff(get("/staff/tables")).andExpect(content().string(containsString("Đợi xác nhận")))
        .andExpect(content().string(containsString("table-board-confirm")))
        .andExpect(content().string(not(containsString("Sửa thông tin bàn"))));
    mvc.perform(get("/admin/tables").with(user("admin").roles("ADMIN")))
        .andExpect(status().isOk()).andExpect(content().string(containsString("Danh mục bàn")))
        .andExpect(content().string(containsString("data-board-state=\"WAITING\"")))
        .andExpect(content().string(not(containsString("Sửa thông tin bàn"))));
    step(rejected, "CANCELLED").andExpect(flash().attributeExists("notice"));
    assertEquals(List.of("RECEIVED", "REJECTED"),
        jdbc.queryForList("select kind from reservation_emails where reservation_id=? order by id", String.class, rejected));

    staff(get("/staff/reservations/new").param("walkIn", "true")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Tra cứu khách hàng")));
    staff(post("/staff/reservations").param("walkIn", "true").param("customerId", customerId("Khách tại chỗ"))
        .param("tableId", tableOne.toString()).param("guests", "3")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Hãy mở ca làm việc")));
    assertEquals(0L, id("select count(*) from reservations where guest_name='Khách tại chỗ'"));
    staff(post("/staff/shift/open").param("openingCash", "0")).andExpect(flash().attributeExists("notice"));
    long first = walkIn("Khách tại chỗ", tableOne);
    assertEquals("SEATED", reservations.findOneById(first).orElseThrow().getStatus());
    staff(post("/staff/reservations").param("walkIn", "true").param("customerId", customerId("Khách mới"))
        .param("guests", "3").param("tableId", tableOne.toString())).andExpect(status().isOk())
        .andExpect(content().string(containsString("Bàn đang phục vụ")));
    long second = walkIn("Khách thanh toán sau", tableTwo);
    assertEquals("SEATED", reservations.findOneById(second).orElseThrow().getStatus());
    staff(post("/staff/reservations/" + second + "/table").param("tableId", tableOne.toString()))
        .andExpect(flash().attributeExists("error"));
    for (long booking : List.of(first, second)) {
      String order = "/staff/orders/" + booking;
      staff(post(order + "/open")).andExpect(flash().attributeExists("notice"));
      staff(post(order + "/items").param("dishId", dishId.toString()).param("quantity", "1"))
          .andExpect(flash().attributeExists("notice"));
      staff(post(order + "/finalize")).andExpect(flash().attributeExists("notice"));
    }
    String pay = "/staff/orders/" + first + "/pay";
    staff(post(pay).param("method", "TRANSFER").param("received", "true")).andExpect(flash().attributeExists("error"));
    staff(post(pay).param("method", "TRANSFER").param("received", "true").param("reference", " bank-009 "))
        .andExpect(flash().attributeExists("error"));
    var admin = user("admin").roles("ADMIN");
    mvc.perform(post("/admin/shift/open").with(admin).with(csrf()).param("openingCash", "0"))
        .andExpect(flash().attributeExists("notice"));
    mvc.perform(get("/admin/orders/" + first).with(admin))
        .andExpect(view().name("staff/pos/order"))
        .andExpect(content().string(containsString("Mã giao dịch chuyển khoản")));
    mvc.perform(get("/admin/orders/" + first + "/receipt").with(admin))
        .andExpect(status().isOk()).andExpect(view().name("staff/pos/receipt"));
    mvc.perform(post("/admin/orders/" + first + "/pay").with(admin).with(csrf())
        .param("method", "TRANSFER").param("received", "true").param("reference", " bank-009 "))
        .andExpect(flash().attributeExists("notice"));
    mvc.perform(post("/admin/orders/" + second + "/pay").with(admin).with(csrf())
        .param("method", "TRANSFER").param("received", "true").param("reference", "BANK-009"))
        .andExpect(flash().attributeExists("error"));
    assertEquals(1L, id("select count(*) from dining_payments"));
    assertEquals("BANK-009", jdbc.queryForObject("select transfer_reference from dining_payments", String.class));
  }

  @Test
  void adminCannotRecordRetailSalesOnEitherShiftRoute() throws Exception {
    var admin = user("admin").roles("ADMIN");
    mvc.perform(post("/admin/shift/open").with(admin).with(csrf()).param("openingCash", "100000"))
        .andExpect(flash().attributeExists("notice"));
    mvc.perform(get("/admin/shift").with(admin))
        .andExpect(status().isOk()).andExpect(content().string(not(containsString("/shift/sales"))))
        .andExpect(content().string(containsString("/admin/shift/close")));
    for (String path : List.of("/admin/shift/sales", "/staff/shift/sales")) {
      mvc.perform(post(path).with(admin).with(csrf()).param("dishId", dishId.toString())
          .param("quantity", "1").param("paymentMethod", "CASH").param("received", "true"))
          .andExpect(status().isForbidden());
    }
    assertEquals(0L, id("select count(*) from cash_sales"));
  }

  @Test
  void limitsShiftReportsAndInternalMutationsToAuthorizedRolesAndOwners() throws Exception {
    for (String path : List.of("/staff/dashboard", "/staff/reservations", "/staff/tables", "/staff/orders", "/staff/shift")) {
      mvc.perform(get(path)).andExpect(redirectedUrlPattern("**/staff/login"));
      mvc.perform(get(path).with(user("buyer").roles("BUYER"))).andExpect(status().isForbidden());
      staff(get(path)).andExpect(status().isOk());
    }
    staff(get("/staff/orders/" + Long.MAX_VALUE + "/payment-status")).andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("WAITING"))
        .andExpect(jsonPath("$.confirmEnabled").value(false));
    staff(get("/admin/dishes")).andExpect(status().isForbidden());
    mvc.perform(post("/staff/shift/open").with(user("buyer").roles("BUYER")).with(csrf()).param("openingCash", "0"))
        .andExpect(status().isForbidden());
    mvc.perform(post("/staff/shift/open").with(user(STAFF).roles("STAFF")).param("openingCash", "0"))
        .andExpect(status().isForbidden());
    mvc.perform(post("/staff/shift/open").with(user("staff-two").roles("STAFF")).with(csrf()).param("openingCash", "1234567"))
        .andExpect(flash().attributeExists("notice"));
    var other = id("select id from staff_shifts");
    staff(get("/staff/shift").param("id", other.toString())).andExpect(status().isNotFound());
    staff(get("/staff/shift")).andExpect(content().string(not(containsString("staff-two"))));
    mvc.perform(get("/staff/shift").param("id", other.toString()).with(user("admin").roles("ADMIN")))
        .andExpect(status().isOk()).andExpect(content().string(containsString("1.234.567 đ")));
  }

  private ResultActions staff(MockHttpServletRequestBuilder request) throws Exception {
    return mvc.perform(request.with(user(STAFF).roles("STAFF")).with(csrf()));
  }

  private ResultActions step(long booking, String status) throws Exception {
    return staff(post("/staff/reservations/" + booking + "/status").param("status", status).param("from", "detail"))
        .andExpect(redirectedUrl("/staff/reservations/" + booking));
  }

  private ResultActions payCash(String order) throws Exception {
    return staff(post(order + "/pay").param("method", "CASH").param("received", "true").param("tendered", "1000000"));
  }

  private MockHttpServletRequestBuilder phone(String guest, String time, Long tableId, int guests) {
    return post("/staff/reservations").param("customerId", customerId(guest))
        .param("date", TODAY.toString()).param("time", time)
        .param("guests", Integer.toString(guests)).param("tableId", tableId.toString());
  }

  private long createPhone(String guest, String time, Long tableId, int guests) throws Exception {
    return bookingId(staff(phone(guest, time, tableId, guests)));
  }

  private long walkIn(String guest, Long tableId) throws Exception {
    return bookingId(staff(post("/staff/reservations").param("walkIn", "true").param("customerId", customerId(guest))
        .param("tableId", tableId.toString()).param("guests", "3")));
  }

  private String customerId(String guest) {
    String username = "qa-desk-" + java.util.UUID.randomUUID();
    return accounts.save(UserAccount.customer(guest, username + "@example.test", "0901234567", username, "unused"))
        .getId().toString();
  }

  private long bookingId(ResultActions result) throws Exception {
    String location = result.andExpect(redirectedUrlPattern("/staff/reservations/*")).andReturn().getResponse().getRedirectedUrl();
    return Long.parseLong(location.substring(location.lastIndexOf('/') + 1));
  }

  private long publicBooking(String guest, String time) {
    var form = new ReservationForm();
    form.setGuestName(guest);
    form.setGuestPhone("0901234567");
    form.setGuestEmail("guest@example.test");
    form.setDate(TODAY);
    form.setTime(LocalTime.parse(time));
    form.setGuests(3);
    form.setConsentAccepted(true);
    return bookings.create(form).getId();
  }

  private Long id(String sql) { return jdbc.queryForObject(sql, Long.class); }

  private Reservation dashboardBooking(String code, LocalDate date, String time, String status) {
    var booking = new Reservation(code, code, "0901234567", null, null, date, LocalTime.parse(time), 2, null, true);
    booking.updateStatus(status);
    return reservations.save(booking);
  }
}
