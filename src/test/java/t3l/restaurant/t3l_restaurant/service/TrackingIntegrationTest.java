package t3l.restaurant.t3l_restaurant.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import t3l.restaurant.t3l_restaurant.dto.TrackingInput;
import t3l.restaurant.t3l_restaurant.entity.*;
import t3l.restaurant.t3l_restaurant.repository.*;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:tracking;MODE=MySQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.username=sa", "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.data.mongodb.uri=mongodb://127.0.0.1:27099/tracking?serverSelectionTimeoutMS=200",
    "app.tracking.enabled=true", "app.chat.api-key=", "app.chat.vector-uri="
})
@AutoConfigureMockMvc
class TrackingIntegrationTest {
  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired JdbcTemplate jdbc;
  @Autowired UserAccountRepository accounts;
  @Autowired DishRepository dishes;
  @Autowired ReservationRepository reservations;
  @Autowired TrackingService tracking;
  @Autowired TrackingReportService reports;
  @Autowired TrackingRepository observations;

  @BeforeEach
  void clearAnalytics() {
    jdbc.update("DELETE FROM tracking_events");
    jdbc.update("DELETE FROM tracking_sessions");
  }

  @Test
  void collectsOnlyAfterConsentDeduplicatesAndLinksTheBuyer() throws Exception {
    String uniqueBuyer = "analytics-buyer-" + UUID.randomUUID();
    var buyer = accounts.save(UserAccount.customer("Analytics QA", null, null, uniqueBuyer, "unused"));
    var dish = new Dish();
    dish.update("Gà nướng", "Test menu", BigDecimal.valueOf(120000), null, null, null, "Món chính", true);
    dish = dishes.save(dish);

    var view = event("PAGE_VIEW", "menu", null, null, null);
    var search = event("SEARCH", "menu", null, "Gà", null);
    var privateSearch = event("SEARCH", "menu", null, "0901234567", null);
    var spoof = event("BOOKING_SUBMITTED", "booking", null, null, null);
    var click = event("DISH_CLICK", "menu", dish.getId(), null, null);
    var dishView = event("DISH_VIEW", "menu", dish.getId(), null, null);
    var active = event("ACTIVE", "menu", null, null, 6);
    var payload = batch(view, search, privateSearch, spoof, click, dishView, active);

    mvc.perform(post("/tracking/events").with(csrf()).contentType("application/json").content(payload))
        .andExpect(status().isForbidden());
    mvc.perform(post("/tracking/preferences").contentType("application/json").content("{\"allowed\":true}"))
        .andExpect(status().isForbidden());
    Cookie consent = allow();
    for (int retry = 0; retry < 2; retry++) {
      mvc.perform(post("/tracking/events").cookie(consent).with(csrf()).contentType("application/json").content(payload))
          .andExpect(status().isNoContent());
    }
    assertThat(jdbc.queryForList("SELECT event_type FROM tracking_events", String.class))
        .containsExactlyInAnyOrder("PAGE_VIEW","SEARCH","DISH_CLICK","DISH_VIEW","ACTIVE");
    assertThat(jdbc.queryForObject("SELECT term FROM tracking_events WHERE event_type='SEARCH'", String.class)).isEqualTo("ga");

    mvc.perform(post("/tracking/events").cookie(consent).with(csrf()).with(user(uniqueBuyer).roles("BUYER"))
        .contentType("application/json").content(batch(event("PAGE_VIEW","account",null,null,null))))
        .andExpect(status().isNoContent());
    assertThat(jdbc.queryForObject("SELECT user_id FROM tracking_sessions", Long.class)).isEqualTo(buyer.getId());
    var report = reports.report(reports.filter("today",null,null,"","day"));
    assertThat(report.summary().views()).isEqualTo(2);
    assertThat(report.summary().visitors()).isEqualTo(1);
    assertThat(report.summary().sessions()).isEqualTo(1);
    assertThat(report.summary().activeAverage()).isEqualTo(6);
    assertThat(report.dishes()).containsExactly(new TrackingReportService.Metric("Gà nướng", 1, 1));
    assertThat(reports.summary(reports.filter("today",null,null,"GUEST","day")).views()).isEqualTo(1);

    mvc.perform(get("/tracking/preferences").with(user("local-sms:0900000000").roles("BUYER")))
        .andExpect(jsonPath("$.choice").value("disabled"));
    mvc.perform(post("/tracking/events").cookie(consent).with(csrf()).with(user("employee").roles("STAFF"))
        .contentType("application/json").content(payload)).andExpect(status().isForbidden());
    String revoked = mvc.perform(post("/tracking/preferences").cookie(consent).with(csrf())
        .contentType("application/json").content("{\"allowed\":false}")).andExpect(status().isNoContent())
        .andReturn().getResponse().getHeader(HttpHeaders.SET_COOKIE);
    assertThat(revoked).contains("t3l_analytics=off");
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tracking_sessions WHERE ended_at IS NOT NULL", Long.class)).isEqualTo(1);
    mvc.perform(post("/tracking/events").cookie(new Cookie("t3l_analytics","off")).with(csrf())
        .contentType("application/json").content(payload)).andExpect(status().isForbidden());
    mvc.perform(post("/tracking/events").cookie(consent).with(csrf())
        .contentType("application/json").content(batch(event("PAGE_VIEW","home",null,null,null))))
        .andExpect(status().isForbidden());
  }

  @Test
  void reportsValidatedBookingOutcomesAndIgnoresPendingAndDemoForAbandonment() throws Exception {
    Cookie consent = allow();
    var request = new MockHttpServletRequest();
    request.setCookies(consent);
    request.setSession(new MockHttpSession());
    tracking.batch(request,null,new TrackingInput.Batch(List.of(event("PAGE_VIEW","booking",null,null,null))));
    tracking.booking(request,null,true,null);
    var valid = booking();
    tracking.booking(request,null,true,valid);
    tracking.depositOpened(request,null,valid.getId());

    tracking.booking(request,null,true,null);
    tracking.booking(request,null,true,booking());
    tracking.booking(request,null,true,null);
    var demo = booking();
    tracking.booking(request,null,true,demo);

    tracking.booking(request,null,false,null);
    jdbc.update("""
        UPDATE tracking_events SET occurred_at=?
        WHERE event_type='BOOKING_START' AND flow_key NOT IN
          (SELECT flow_key FROM tracking_events WHERE event_type='BOOKING_SUBMITTED')
        """, TrackingService.now().minusMinutes(40));
    jdbc.update("UPDATE reservations SET deposit_demo=TRUE,status='CONFIRMED',deposit_paid=100 WHERE id=?",demo.getId());

    var today = TrackingService.now().toLocalDate();
    var filter = reports.filter("custom",today.minusDays(1),today,"","day");
    assertThat(jdbc.queryForList("SELECT event_type FROM tracking_events", String.class))
        .contains("BOOKING_START", "BOOKING_SUBMITTED", "DEPOSIT_START");
    var initial = reports.report(filter);
    assertThat(initial.summary().abandoned()).isEqualTo(1);
    assertThat(initial.summary().abandonment()).isEqualTo(33.3);
    assertThat(initial.summary().conversion()).isZero();
    jdbc.update("UPDATE reservations SET status='CONFIRMED',deposit_paid=100 WHERE id=?",valid.getId());
    var confirmed = reports.report(filter);
    assertThat(confirmed.summary().conversion()).isEqualTo(100);
    assertThat(confirmed.branches().getFirst().steps()).extracting(TrackingReportService.Step::count)
        .containsExactly(2L,1L,1L,1L);

    mvc.perform(get("/admin/analytics")).andExpect(status().is3xxRedirection());
    mvc.perform(get("/admin/analytics.csv").with(user("employee").roles("STAFF"))).andExpect(status().isForbidden());
    mvc.perform(get("/admin/analytics").with(user("admin").roles("ADMIN")))
        .andExpect(status().isOk()).andExpect(content().string(containsString("Phân tích hành vi")));
    mvc.perform(get("/admin/analytics").header("X-T3L-Fragment","main").with(user("admin").roles("ADMIN")))
        .andExpect(status().isOk()).andExpect(header().string("X-T3L-Fragment","main"));
    mvc.perform(get("/admin/analytics.csv").with(user("admin").roles("ADMIN")))
        .andExpect(status().isOk()).andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,containsString("t3l-analytics")));
  }

  @Test
  void rotatesIdleSessionsLimitsBatchesAndDropsExpiredData() throws Exception {
    Cookie consent = allow();
    for (int i = 0; i < 12; i++) {
      mvc.perform(post("/tracking/events").with(csrf()).cookie(consent).contentType("application/json")
          .content(batch(event("PAGE_VIEW","menu",null,null,null)))).andExpect(status().isNoContent());
    }
    mvc.perform(post("/tracking/events").with(csrf()).cookie(consent).contentType("application/json")
        .content(batch(event("PAGE_VIEW","menu",null,null,null)))).andExpect(status().isTooManyRequests());
    jdbc.update("UPDATE tracking_sessions SET last_activity_at=?", TrackingService.now().minusDays(91));
    mvc.perform(post("/tracking/events").with(csrf()).cookie(consent).contentType("application/json")
        .content(batch(event("PAGE_VIEW","menu",null,null,null)))).andExpect(status().isNoContent());
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tracking_sessions",Long.class)).isEqualTo(2);
    tracking.clean();
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tracking_sessions",Long.class)).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tracking_events",Long.class)).isEqualTo(1);
  }

  @Test
  void distinguishesViewsSessionsVisitorsAndOrderedConversionsAndExcludesSeededTraffic() throws Exception {
    var day = TrackingService.now().toLocalDate().minusDays(2);
    var at = day.atTime(10, 0);
    var buyer = accounts.save(UserAccount.customer("Customer", null, null, UUID.randomUUID().toString(), "unused"));
    observations.start("desktop", "browser-one", buyer.getId(), "DESKTOP", at);
    observations.start("mobile", "browser-two", buyer.getId(), "MOBILE", at);
    observations.start("tablet", "browser-three", null, "TABLET", at);
    observations.start("no-view", "browser-four", null, null, at);
    observations.start("prior", "browser-one", null, null, at.minusDays(1));
    observations.start("synthetic", "browser-five", null, "DESKTOP", at);
    observe("prior", "GUEST", at.minusDays(1), "PAGE_VIEW", "home", null, null);
    observe("prior", "GUEST", at.minusDays(1), "PAGE_VIEW", "menu", null, null);
    observe("desktop", "BUYER", at, "PAGE_VIEW", "home", null, null);
    observe("desktop", "BUYER", at.plusMinutes(1), "PAGE_VIEW", "menu", null, null);
    observe("desktop", "BUYER", at.plusMinutes(2), "PAGE_VIEW", "menu", null, null);
    observe("desktop", "BUYER", at.plusMinutes(3), "BOOKING_START", "booking", "flow-one", null);
    observe("desktop", "BUYER", at.plusMinutes(5), "BOOKING_SUBMITTED", "booking", "flow-one", confirmedBooking());
    long second = confirmedBooking();
    observe("desktop", "BUYER", at.plusMinutes(6), "BOOKING_START", "booking", "flow-two", null);
    observe("desktop", "BUYER", at.plusMinutes(7), "BOOKING_SUBMITTED", "booking", "flow-two", second);
    observe("desktop", "BUYER", at.plusMinutes(8), "BOOKING_SUBMITTED", "booking", "flow-two", second);
    observe("mobile", "BUYER", at, "PAGE_VIEW", "home", null, null);
    observe("mobile", "BUYER", at.plusMinutes(1), "BOOKING_START", "booking", "direct", null);
    observe("mobile", "BUYER", at.plusMinutes(2), "BOOKING_SUBMITTED", "booking", "direct", confirmedBooking());
    observe("tablet", "GUEST", at, "BOOKING_START", "booking", "before-menu", null);
    observe("tablet", "GUEST", at.plusMinutes(1), "PAGE_VIEW", "menu", null, null);
    observe("no-view", "GUEST", at, "ACTIVE", "home", null, null);
    observations.save("synthetic", "GUEST", at,
        new TrackingRepository.Event("hanh-trinh:9:1","PAGE_VIEW","menu",null,null,null,null,null,null,null));
    observe("synthetic", "ADMIN", at, "PAGE_VIEW", "home", null, null);
    observe("synthetic", "STAFF", at, "PAGE_VIEW", "home", null, null);

    var report = reports.report(reports.filter("custom", day, day, "", "day"));
    assertThat(report.summary().views()).isEqualTo(5);
    assertThat(report.summary().sessions()).isEqualTo(3);
    assertThat(report.summary().visitors()).isEqualTo(2);
    assertThat(report.summary().menuViews()).isEqualTo(3);
    assertThat(report.summary().bookingStarts()).isEqualTo(3);
    assertThat(report.summary().bookings()).isEqualTo(3);
    assertThat(report.summary().conversion()).isEqualTo(66.7);
    assertThat(report.funnel()).extracting(TrackingReportService.Step::count).containsExactly(3L, 2L, 1L, 1L);
    assertThat(report.devices()).extracting(TrackingReportService.Metric::label)
        .containsExactlyInAnyOrder("Máy tính", "Máy tính bảng", "Điện thoại");
    assertThat(report.hours().getFirst()).isEqualTo(new TrackingReportService.Metric("10:00", 5));
    assertThat(report.series().get(10).count()).isEqualTo(5);
    assertThat(report.comparison().summary().views()).isEqualTo(2);
    assertThat(report.cards().getFirst().change()).isEqualTo(150);
    assertThat(reports.summary(reports.filter("custom", day.minusDays(1), day, "", "day")).visitors()).isEqualTo(2);
    mvc.perform(get("/admin/analytics").param("period","custom").param("from",day.toString()).param("to",day.toString())
        .with(user("admin").roles("ADMIN"))).andExpect(status().isOk())
        .andExpect(content().string(containsString("data-analytics-trend")))
        .andExpect(content().string(containsString("Máy tính bảng")));
  }

  @Test
  void tracksBookingEntryOnceOnlyForConsentingCustomers() throws Exception {
    var session = new MockHttpSession();
    var open = batch(event("PAGE_VIEW","booking",null,null,null));
    mvc.perform(post("/tracking/events").session(session).with(csrf()).contentType("application/json").content(open))
        .andExpect(status().isForbidden());
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tracking_sessions", Long.class)).isZero();
    Cookie consent = allow();
    String tablet = "Mozilla/5.0 (Linux; Android 14; Tablet) AppleWebKit/537.36 Chrome/123.0 Safari/537.36";
    for (int retry = 0; retry < 2; retry++) {
      mvc.perform(post("/tracking/events").session(session).with(csrf()).cookie(consent)
          .header("User-Agent", tablet).contentType("application/json").content(open))
          .andExpect(status().isNoContent());
    }
    var qa = accounts.save(UserAccount.customer("QA", "browser@qa.invalid", null, UUID.randomUUID().toString(), "unused"));
    mvc.perform(post("/tracking/events").with(user(qa.getUsername()).roles("BUYER")).cookie(consent).with(csrf())
        .contentType("application/json").content(batch(event("PAGE_VIEW","home",null,null,null))))
        .andExpect(status().isNoContent());
    assertThat(jdbc.queryForList("SELECT event_type FROM tracking_events", String.class))
        .containsExactlyInAnyOrder("PAGE_VIEW", "BOOKING_START");
    assertThat(jdbc.queryForObject("SELECT device_type FROM tracking_sessions", String.class)).isEqualTo("TABLET");
  }

  @Test
  void validatesPresetsAndShowsLocalisedEmptyAndInvalidFiltersOnlyToAdmin() throws Exception {
    var today = TrackingService.now().toLocalDate();
    assertThat(reports.filter("today", null, null, "", "day").from()).isEqualTo(today);
    assertThat(reports.filter("7", null, null, "", "day").from()).isEqualTo(today.minusDays(6));
    assertThat(reports.filter("30", null, null, "", "day").from()).isEqualTo(today.minusDays(29));
    var admin = user("admin").roles("ADMIN");
    mvc.perform(get("/admin/analytics").with(admin)).andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
        .andExpect(content().string(containsString("Chưa có lượt truy cập trong khoảng đã chọn.")));
    mvc.perform(get("/admin/analytics").with(admin).param("period","custom").param("from","incorrect")
        .param("to",today.toString())).andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("Chọn khoảng ngày hợp lệ trong 90 ngày gần nhất.")));
    mvc.perform(get("/admin/analytics").with(admin).param("period","custom").param("from",today.toString())
        .param("to",today.minusDays(1).toString())).andExpect(status().isBadRequest());
    mvc.perform(get("/admin/analytics").with(user("employee").roles("STAFF"))).andExpect(status().isForbidden());
    mvc.perform(get("/admin/analytics.csv").with(user("buyer").roles("BUYER"))).andExpect(status().isForbidden());
  }

  private void observe(String session, String actor, LocalDateTime when, String type, String page, String flow, Long reservation) {
    observations.save(session, actor, when,
        new TrackingRepository.Event(UUID.randomUUID().toString(),type,page,null,null,null,null,flow,reservation,false));
  }

  private long confirmedBooking() {
    var reservation = booking();
    jdbc.update("UPDATE reservations SET status='CONFIRMED' WHERE id=?", reservation.getId());
    return reservation.getId();
  }

  private Reservation booking() {
    var booking = new Reservation("QA-" + UUID.randomUUID().toString().substring(0,12),"Analytics QA","0900000000",
        null,null,TrackingService.now().toLocalDate().plusDays(1),LocalTime.NOON,2,null,true);
    booking.priceDeposit(BigDecimal.valueOf(100), TrackingService.now().plusHours(1));
    return reservations.save(booking);
  }

  private Cookie allow() throws Exception {
    String header = mvc.perform(post("/tracking/preferences").with(csrf()).contentType("application/json")
        .content("{\"allowed\":true}")).andExpect(status().isNoContent())
        .andReturn().getResponse().getHeader(HttpHeaders.SET_COOKIE);
    assertThat(header).contains("HttpOnly", "SameSite=Lax");
    return new Cookie("t3l_analytics",header.substring(header.indexOf('=')+1,header.indexOf(';')));
  }

  private String batch(TrackingInput.Event... events) throws Exception {
    return json.writeValueAsString(new TrackingInput.Batch(List.of(events)));
  }

  private TrackingInput.Event event(String type, String page, Long dish, String term, Integer seconds) {
    return new TrackingInput.Event(UUID.randomUUID(),type,page,dish,term,null,seconds);
  }
}
