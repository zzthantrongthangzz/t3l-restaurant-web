package t3l.restaurant.t3l_restaurant.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import t3l.restaurant.t3l_restaurant.dto.ReservationForm;
import t3l.restaurant.t3l_restaurant.entity.UserAccount;
import t3l.restaurant.t3l_restaurant.repository.UserAccountRepository;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:admin_workspace;MODE=MySQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.username=sa", "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.jpa.open-in-view=false", "spring.sql.init.mode=never", "app.google.client-id=", "app.google.client-secret=",
    "spring.mail.username=", "spring.mail.password=", "app.reservation-mail.worker-enabled=false",
    "spring.data.mongodb.uri=mongodb://127.0.0.1:27099/t3lAdminTest?serverSelectionTimeoutMS=200",
    "app.jwt.secret=Y3VzdG9tZXItYWNjb3VudHMtdGVzdC1rZXktdGhpcy1pcy1mb3ItdGVzdHMtb25seQ==",
    "app.admin.username=admin", "app.admin.password=AdminOnlyForTest2026!", "app.staff.username=staff"
})
@AutoConfigureMockMvc
class AdminWorkspaceIntegrationTest {
  private static final String PASSWORD = "Local-Pass-QA-123";
  private static final String MENU_LINK = "(?s).*<a\\b[^>]*href=\"/menu\"[^>]*>(?:(?!</a>).)*"
      + "<span\\b[^>]*>Thực đơn</span>\\s*</a>.*";
  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired ReservationService bookings;
  @Autowired ReservationSchedule schedule;
  @Autowired UserAccountRepository accounts;
  @Autowired ObjectMapper json;
  private long table;
  private long dish;

  @BeforeEach
  void fixtures() {
    for (String tableName : List.of("voucher_usages", "dining_payments", "dining_order_items", "dining_orders", "reservation_events",
        "reservation_emails", "reservation_change_requests", "reservations", "cash_sales", "staff_shifts",
        "restaurant_tables", "dishes", "restaurant_sections", "restaurant_settings", "admin_activity")) {
      jdbc.update("delete from " + tableName);
    }
    jdbc.update("delete from app_users where username in ('qa-staff','qa-admin')");
    jdbc.update("insert into restaurant_sections(kind,name,active) values ('MENU','Món chính',true),('AREA','Sảnh chính',true)");
    jdbc.update("insert into restaurant_tables(code,table_type,capacity,active) values ('A01','Sảnh chính',4,true)");
    table = id("select id from restaurant_tables");
    jdbc.update("insert into dishes(name,description,price,category_name,available,published) values ('Bít tết QA','Mô tả',200000,'Món chính',true,true)");
    dish = id("select id from dishes");
  }

  @Test
  void documentsPublicBearerAndSessionContractsWithoutChangingAccess() throws Exception {
    mvc.perform(get("/swagger-ui.html")).andExpect(redirectedUrl("/swagger-ui/index.html"));
    mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
        .andExpect(jsonPath("$.components.securitySchemes.bearerJwt.scheme").value("bearer"))
        .andExpect(jsonPath("$.paths['/api/auth/login'].post.responses['400']").exists())
        .andExpect(jsonPath("$.paths['/api/auth/login'].post.responses['401']").exists())
        .andExpect(jsonPath("$.paths['/api/staff/reservations'].get.security[0].bearerJwt").isArray())
        .andExpect(jsonPath("$.paths['/admin/notifications/pending-bookings'].get.responses['403']").exists())
        .andExpect(jsonPath("$.paths['/reservations/{code}/payment-status'].get.responses['404']").exists())
        .andExpect(jsonPath("$.paths['/chat/booking-draft'].post.responses['409']").exists())
        .andExpect(jsonPath("$.paths['/admin/revenue.csv'].get.responses['200'].content['text/csv']").exists())
        .andExpect(jsonPath("$.paths['/admin/analytics.csv'].get.responses['200'].content['text/csv']").exists())
        .andExpect(jsonPath("$.paths['/admin/accounts']").doesNotExist());
    mvc.perform(get("/api/staff/reservations")).andExpect(status().isUnauthorized());
  }

  @Test
  void returnsNotFoundForAbsentAccountTableAndDish() throws Exception {
    for (String url : List.of("/admin/accounts/99999999", "/admin/inventory/99999999/edit", "/admin/dishes/99999999/edit")) {
      admin(get(url)).andExpect(status().isNotFound());
    }
  }

  @Test
  void guardsAllAdminRoutesAndRendersWorkspaceWithCorrectLoginLanding() throws Exception {
    mvc.perform(post("/staff/login").with(csrf()).param("username", "admin").param("password", "AdminOnlyForTest2026!"))
        .andExpect(redirectedUrl("/admin/dashboard"));
    for (String path : List.of("/admin", "/admin/dashboard", "/admin/accounts", "/admin/accounts/new",
        "/admin/inventory", "/admin/inventory/new", "/admin/dishes/new", "/admin/categories",
        "/admin/reservations", "/admin/reservations/new", "/admin/tables", "/admin/orders",
        "/admin/shift", "/admin/shifts", "/admin/revenue", "/admin/invoices", "/admin/contacts", "/admin/activity", "/admin/settings")) {
      mvc.perform(get(path).with(user("staff").roles("STAFF"))).andExpect(status().isForbidden());
      mvc.perform(get(path).with(user("buyer").roles("BUYER"))).andExpect(status().isForbidden());
      admin(get(path)).andExpect(status().isOk()).andExpect(content().string(containsString("Điều hướng quản trị")));
    }
    for (String path : List.of("/admin/accounts","/admin/inventory", "/admin/categories","/admin/settings","/admin/reservations/1/status")) {
      mvc.perform(post(path).with(user("staff").roles("STAFF")).with(csrf())).andExpect(status().isForbidden());
    }
    mvc.perform(post("/admin/accounts").with(user("admin").roles("ADMIN"))).andExpect(status().isForbidden());
    mvc.perform(get("/staff/reservations").with(user("staff").roles("STAFF")))
        .andExpect(status().isOk()).andExpect(content().string(containsString("Điều hướng nhân viên")));
    admin(get("/admin/dashboard").param("period", "week")).andExpect(status().isOk());
    admin(get("/admin/dashboard").param("period", "month")).andExpect(status().isOk());
    admin(get("/admin/dishes")).andExpect(redirectedUrl("/menu"));
  }

  @Test
  void editsDishesFromTheSharedMenuWithAdminPermissions() throws Exception {
    String editPath = "/admin/dishes/" + dish + "/edit";
    String historyPath = "/admin/dishes/" + dish + "/price-history";
    mvc.perform(get("/js/menu.js")).andExpect(status().isOk())
        .andExpect(content().string(containsString("filterCards")));
    mvc.perform(get("/js/theme.js")).andExpect(status().isOk())
        .andExpect(content().string(containsString("t3l-theme")));
    mvc.perform(get("/menu")).andExpect(status().isOk())
        .andExpect(content().string(not(containsString(editPath))));
    mvc.perform(get("/menu").with(user("staff").roles("STAFF"))).andExpect(status().isOk())
        .andExpect(content().string(not(containsString(editPath))));
    mvc.perform(get(editPath).with(user("staff").roles("STAFF"))).andExpect(status().isForbidden());
    mvc.perform(get(historyPath).with(user("staff").roles("STAFF"))).andExpect(status().isForbidden());
    mvc.perform(get(historyPath).with(user("buyer").roles("BUYER"))).andExpect(status().isForbidden());
    admin(get("/admin/dashboard")).andExpect(content().string(matchesPattern(MENU_LINK)));
    admin(get("/menu")).andExpect(content().string(containsString(editPath)))
        .andExpect(content().string(containsString("<small>Quản trị viên</small>")));
    admin(get(editPath)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Tải ảnh lên Cloudinary")))
        .andExpect(content().string(containsString(historyPath)));
    admin(get(historyPath)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Chưa có lần thay đổi giá nào được ghi nhận.")));

    admin(post("/admin/dishes/" + dish).param("name", "Bít tết đã cập nhật").param("description", "Món thử")
        .param("price", "250000").param("categoryName", "Món chính").param("available", "true").param("_published", "on"))
        .andExpect(redirectedUrl("/menu"));
    admin(get("/menu")).andExpect(content().string(containsString("Bít tết đã cập nhật")))
        .andExpect(content().string(containsString("Đang ẩn")));
    mvc.perform(get("/menu")).andExpect(content().string(not(containsString("Bít tết đã cập nhật"))));

    admin(post("/admin/dishes/" + dish).param("name", "Bít tết đổi tên").param("description", "Mô tả khác")
        .param("price", "250000").param("categoryName", "Món chính")).andExpect(redirectedUrl("/menu"));
    admin(post("/admin/dishes/" + dish).param("name", "Bít tết đổi tên").param("description", "Mô tả khác")
        .param("price", "150000").param("categoryName", "Danh mục không tồn tại"))
        .andExpect(model().attributeHasErrors("form"));
    admin(post("/admin/dishes/" + dish).param("name", "Bít tết đổi tên").param("description", "Mô tả khác")
        .param("price", "230000").param("categoryName", "Món chính")).andExpect(redirectedUrl("/menu"));

    admin(get(historyPath)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Bít tết đổi tên")))
        .andExpect(content().string(containsString(">admin</td>")))
        .andExpect(content().string(matchesPattern("(?s).*250\\.000 ₫ → 230\\.000 ₫.*200\\.000 ₫ → 250\\.000 ₫.*")));
    assertEquals(2, jdbc.queryForObject("""
        select count(*) from employee_activity
        where target_type = 'DISH' and target_id = ? and operation = 'Thay đổi giá món'
        """, Integer.class, dish));
  }

  @Test
  void attachesMenuItemsOnlyAfterBookingAndKeepsGuestRequestsTableOnly() throws Exception {
    var customer = accounts.save(UserAccount.customer("Khách đặt món", null, "0901234567", "qa-preorder", "unused"));
    var session = new MockHttpSession();
    var buyer = user(customer.getUsername()).roles("BUYER");
    mvc.perform(get("/menu").session(session).with(buyer)).andExpect(status().isOk())
        .andExpect(content().string(containsString("<strong>Khách đặt món</strong>")))
        .andExpect(content().string(containsString("<small>Khách hàng</small>")));
    LocalDate date = schedule.today().plusDays(2);
    String draft = (String) mvc.perform(get("/reservations/new").session(session).with(buyer)
            .param("date", date.toString()).param("tableId", String.valueOf(table)))
        .andExpect(status().isOk())
        .andExpect(content().string(not(containsString("Đặt trước món ăn"))))
        .andReturn().getModelAndView().getModel().get("bookingDraft");
    String receipt = mvc.perform(post("/reservations").session(session).with(buyer).with(csrf()).param("draft", draft)
            .param("tableId", String.valueOf(table)).param("date", date.toString()).param("time", "18:00")
            .param("guests", "2").param("consentAccepted", "true"))
        .andExpect(redirectedUrlPattern("/reservations/confirmation?code=*"))
        .andReturn().getResponse().getRedirectedUrl();
    String code = jdbc.queryForObject("select code from reservations", String.class);
    String orderPath = "/reservations/" + code + "/preorder";
    assertEquals(0, jdbc.queryForObject("select count(*) from dining_orders", Integer.class));
    mvc.perform(get(receipt).session(session).with(buyer))
        .andExpect(content().string(containsString("/reservations/lookup?code=" + code)));
    mvc.perform(get("/menu").param("booking", code).session(session).with(buyer))
        .andExpect(status().isOk()).andExpect(content().string(containsString(orderPath)));
    mvc.perform(get("/menu").param("booking", code)).andExpect(status().isNotFound());
    var another = accounts.save(UserAccount.customer("Khách khác", null, "0907654000", "qa-other-preorder", "unused"));
    mvc.perform(post(orderPath).with(user(another.getUsername()).roles("BUYER")).with(csrf())
        .param("items[0].dishId", String.valueOf(dish)).param("items[0].quantity", "3")).andExpect(status().isNotFound());
    mvc.perform(post(orderPath).session(session).with(buyer).with(csrf())
            .param("items[0].dishId", String.valueOf(dish)).param("items[0].quantity", "0"))
        .andExpect(redirectedUrl("/menu?booking=" + code)).andExpect(flash().attributeExists("error"));
    mvc.perform(post(orderPath).session(session).with(buyer).with(csrf())
            .param("items[0].dishId", String.valueOf(dish)).param("items[0].quantity", "3")
            .param("items[0].note", "x".repeat(121)))
        .andExpect(redirectedUrl("/menu?booking=" + code)).andExpect(flash().attributeExists("error"));
    assertEquals(0, jdbc.queryForObject("select count(*) from dining_order_items", Integer.class));
    mvc.perform(post(orderPath).session(session).with(buyer).with(csrf()).param("items[0].dishId", String.valueOf(dish))
            .param("items[0].quantity", "3").param("items[0].expectedUnitPrice", "200000").param("items[0].note", "  Không bỏ hành  "))
        .andExpect(redirectedUrl("/reservations/lookup?code=" + code));
    admin(post("/admin/dishes/" + dish).param("name", "Bít tết QA").param("description", "Mô tả")
        .param("price", "250000").param("categoryName", "Món chính").param("available", "true").param("published", "true"))
        .andExpect(redirectedUrl("/menu"));
    mvc.perform(post(orderPath).session(session).with(buyer).with(csrf()).param("items[0].dishId", String.valueOf(dish))
            .param("items[0].quantity", "3").param("items[0].expectedUnitPrice", "200000"))
        .andExpect(redirectedUrl("/menu?booking=" + code)).andExpect(flash().attribute("error", containsString("đã thay đổi")));
    assertEquals(1, jdbc.queryForObject("select count(*) from dining_order_items", Integer.class));
    assertEquals(420000L, jdbc.queryForObject("select deposit_amount from reservations", Long.class));
    mvc.perform(post(orderPath).session(session).with(buyer).with(csrf()).param("items[0].dishId", String.valueOf(dish))
            .param("items[0].quantity", "3").param("items[0].expectedUnitPrice", "250000").param("items[0].note", "  Không bỏ hành  "))
        .andExpect(redirectedUrl("/reservations/lookup?code=" + code));
    assertEquals(code, jdbc.queryForObject(
        "select reservations.code from dining_orders join reservations on reservation_id = reservations.id", String.class));
    assertEquals(2, jdbc.queryForObject("select count(*) from dining_order_items", Integer.class));
    assertEquals(6, jdbc.queryForObject("select sum(quantity) from dining_order_items", Integer.class));
    assertEquals("Không bỏ hành", jdbc.queryForObject("select distinct note from dining_order_items", String.class));
    assertEquals(List.of(200000L, 250000L), jdbc.queryForList("select unit_price from dining_order_items order by id", Long.class));
    assertEquals(945000L, jdbc.queryForObject("select deposit_amount from reservations", Long.class));
    mvc.perform(get("/reservations/lookup").param("code", code).session(session).with(buyer))
        .andExpect(content().string(containsString("Bít tết QA")))
        .andExpect(content().string(containsString("Không bỏ hành")));
    mvc.perform(get("/reservations/new").param("date", date.toString()).param("time", "18:00"))
        .andExpect(view().name("web/reservation-form"))
        .andExpect(model().attributeDoesNotExist("tables", "selectedTable"));
    mvc.perform(get("/reservations/new").param("date", date.toString()).param("time", "12:00"))
        .andExpect(content().string(not(containsString("Chọn bàn A01"))));

    var guestRequest = post("/reservations").with(csrf()).param("tableId", String.valueOf(table))
        .param("date", date.plusDays(1).toString()).param("time", "18:00").param("guests", "2")
        .param("guestName", "Khách giữ chỗ").param("consentAccepted", "true").param("preorderDishIds", String.valueOf(dish));
    mvc.perform(guestRequest).andExpect(status().isOk()).andExpect(model().attributeHasFieldErrors("form", "guestPhone"));
    var guest = new MockHttpSession();
    String guestReceipt = mvc.perform(guestRequest.session(guest).param("guestPhone", "0907654321"))
        .andExpect(redirectedUrlPattern("/reservations/confirmation?code=*"))
        .andReturn().getResponse().getRedirectedUrl();
    mvc.perform(get(guestReceipt).session(guest))
        .andExpect(content().string(not(containsString("Bạn có muốn đặt kèm món không?"))));
    assertEquals("PENDING_CONFIRMATION", jdbc.queryForObject(
        "select status from reservations where guest_phone='0907654321'", String.class));
    assertEquals(0, jdbc.queryForObject("""
        select count(*) from dining_orders o join reservations r on o.reservation_id = r.id
        where r.guest_phone = '0907654321'
        """, Integer.class));
  }

  @Test
  void filtersAuditByActorAndDisplaysReasonsOnlyInConfirmationDialogs() throws Exception {
    var now = schedule.today().atTime(12, 0);
    long adminId = accounts.findByUsername("admin").orElseThrow().getId();
    jdbc.update("""
        insert into employee_activity(actor,actor_id,actor_role,operation,target_type,target_label,occurred_at)
        values (?,?,'ADMIN','Cập nhật đặt bàn','RESERVATION','FILTER-ADMIN',?)
        """, "admin", adminId, now);
    jdbc.update("insert into admin_activity(actor,operation,target,occurred_at) values (?,?,?,?)",
        "other-staff", "Cập nhật đặt bàn", "FILTER-OTHER", now);
    jdbc.update("""
        insert into employee_activity(actor,actor_id,actor_role,operation,target_type,target_label,occurred_at,details)
        values (?,?,'ADMIN','Mở khóa tài khoản','ACCOUNT','FILTER-OLD',?,?)
        """, "admin", adminId, now, "Trước: hoạt động=false → Sau: hoạt động=true; lý do: không cung cấp");
    for (String actor : List.of("ADM", "admin (#" + adminId + ")")) {
      admin(get("/admin/activity").param("employee", actor).param("action", "đặt bàn")
          .header("X-T3L-Fragment", "main"))
          .andExpect(status().isOk()).andExpect(header().string("X-T3L-Fragment", "main"))
          .andExpect(content().string(containsString("FILTER-ADMIN")))
          .andExpect(content().string(containsString("ID tài khoản: " + adminId)))
          .andExpect(content().string(not(containsString("FILTER-OTHER"))));
    }
    admin(get("/admin/accounts")).andExpect(status().isOk())
        .andExpect(content().string(containsString("data-reason-open")))
        .andExpect(content().string(containsString("data-reason-dialog")));
    admin(get("/admin/dishes/" + dish + "/edit")).andExpect(status().isOk())
        .andExpect(content().string(containsString("id=\"delete-dish-reason\"")));
    long staffId = accounts.findByUsername("staff").orElseThrow().getId();
    admin(post("/admin/accounts/" + staffId + "/availability").param("enabled", "false")
        .param("reason", "Tạm nghỉ kiểm thử")).andExpect(flash().attributeExists("notice"));
    admin(post("/admin/accounts/" + staffId + "/availability").param("enabled", "true"))
        .andExpect(flash().attributeExists("notice"));
    admin(post("/admin/dishes/" + dish + "/delete").param("reason", "Gỡ món kiểm thử"))
        .andExpect(flash().attributeExists("notice"));
    admin(get("/admin/activity").param("employee", "ADM"))
        .andExpect(content().string(containsString("Tạm nghỉ kiểm thử")))
        .andExpect(content().string(containsString("Gỡ món kiểm thử")))
        .andExpect(content().string(containsString("Đã mở khóa tài khoản. Người dùng có thể đăng nhập lại.")))
        .andExpect(content().string(not(containsString("hoạt động=false"))));
  }

  @Test
  void protectsLastAdminAndRevokesSessionsAndTokensWhenAnEmployeeIsLocked() throws Exception {
    admin(post("/admin/accounts").param("username", "qa-staff").param("fullName", "Nhân viên Kiểm thử")
        .param("role", "STAFF").param("enabled", "true").param("password", PASSWORD))
        .andExpect(redirectedUrl("/admin/accounts"));
    var staff = accounts.findByUsername("qa-staff").orElseThrow();
    assertNotEquals(PASSWORD, staff.getPassword());
    admin(get("/admin/accounts").param("role", "STAFF").param("q", "Kiểm thử"))
        .andExpect(status().isOk()).andExpect(content().string(containsString("Nhân viên Kiểm thử")))
        .andExpect(content().string(not(containsString(staff.getPassword()))));
    var session = (MockHttpSession) mvc.perform(post("/staff/login").with(csrf()).param("username", "qa-staff").param("password", PASSWORD))
        .andExpect(redirectedUrl("/staff/dashboard")).andReturn().getRequest().getSession(false);
    mvc.perform(get("/staff/dashboard").session(session)).andExpect(status().isOk())
        .andExpect(content().string(matchesPattern(MENU_LINK)))
        .andExpect(content().string(containsString("<strong>Nhân viên Kiểm thử</strong>")))
        .andExpect(content().string(containsString("<small>Nhân viên</small>")));
    var tokenBody = mvc.perform(post("/api/auth/login").contentType("application/json")
        .content(json.writeValueAsString(java.util.Map.of("username", "qa-staff", "password", PASSWORD))))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    String bearer = "Bearer " + json.readTree(tokenBody).get("accessToken").asText();
    mvc.perform(get("/api/staff/reservations").header("Authorization", bearer)).andExpect(status().isOk());

    long admin = accounts.findByUsername("admin").orElseThrow().getId();
    admin(post("/admin/accounts/" + admin + "/availability").param("enabled", "false")).andExpect(flash().attributeExists("error"));
    admin(post("/admin/accounts/" + admin).param("username", "admin").param("fullName", "Admin")
        .param("role", "STAFF").param("enabled", "true")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Không thể tự khóa hoặc tự hạ quyền")));
    assertEquals("ADMIN", accounts.findByUsername("admin").orElseThrow().getRole());

    admin(post("/admin/accounts/" + staff.getId() + "/availability").param("enabled", "false")).andExpect(flash().attributeExists("notice"));
    mvc.perform(get("/staff/dashboard").session(session)).andExpect(redirectedUrlPattern("**/staff/login"));
    mvc.perform(get("/api/staff/reservations").header("Authorization", bearer)).andExpect(status().isUnauthorized());
    admin(post("/admin/accounts/" + staff.getId() + "/availability").param("enabled", "true")).andExpect(flash().attributeExists("notice"));
    mvc.perform(get("/api/staff/reservations").header("Authorization", bearer)).andExpect(status().isUnauthorized());
    admin(get("/admin/activity")).andExpect(status().isOk()).andExpect(content().string(containsString("Khóa tài khoản")));
  }

  @Test
  void restoresTheSameCustomerProfileWithoutUnlockingIt() throws Exception {
    var customer = accounts.saveAndFlush(UserAccount.customer("Khách lưu trữ", "archive-qa@example.test",
        "0901234345", "qa-archive", "unused"));
    String base = "/admin/accounts/" + customer.getId();
    admin(post(base + "/archive").param("archived", "true")).andExpect(flash().attributeExists("error"));
    admin(post(base + "/archive").param("archived", "true").param("reason", "Lưu hồ sơ theo yêu cầu"))
        .andExpect(flash().attributeExists("notice"));
    admin(get("/admin/accounts").param("role", "CUSTOMER").param("q", "qa-archive"))
        .andExpect(content().string(not(containsString("Khách lưu trữ"))));
    admin(get("/admin/accounts").param("role", "CUSTOMER").param("state", "ARCHIVED").param("q", "qa-archive"))
        .andExpect(status().isOk()).andExpect(content().string(containsString("Khôi phục")));
    admin(get(base)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Lưu trữ lúc")));
    admin(post(base + "/availability").param("enabled", "true")).andExpect(flash().attributeExists("error"));
    admin(post(base + "/archive").param("archived", "false").param("reason", "Khách yêu cầu sử dụng lại"))
        .andExpect(flash().attributeExists("notice"));
    var restored = accounts.findByEmailIgnoreCase(customer.getEmail()).orElseThrow();
    assertEquals(customer.getId(), restored.getId());
    assertNull(restored.getArchivedAt());
    assertFalse(restored.isEnabled());
    admin(post(base + "/availability").param("enabled", "true")).andExpect(flash().attributeExists("notice"));
    admin(get("/admin/activity").param("action", "khôi phục tài khoản"))
        .andExpect(content().string(containsString("Khách yêu cầu sử dụng lại")));
  }

  @Test
  void synchronizesMenuAreaAndSettingsWithoutInvalidatingConfirmedBookings() throws Exception {
    var section = id("select id from restaurant_sections where kind='MENU'");
    admin(post("/admin/categories").param("kind", "MENU").param("id", "" + section).param("name", "Món đã ẩn"))
        .andExpect(flash().attributeExists("notice"));
    assertEquals("Món đã ẩn", jdbc.queryForObject("select category_name from dishes where id=?", String.class, dish));
    mvc.perform(get("/menu")).andExpect(status().isOk()).andExpect(content().string(not(containsString("Bít tết QA"))));
    admin(post("/admin/categories").param("kind", "MENU").param("id", "" + section).param("name", "Món đã ẩn").param("active", "true"))
        .andExpect(flash().attributeExists("notice"));
    admin(post("/admin/dishes/" + dish + "/state").param("value", "false").param("stock", "true"))
        .andExpect(flash().attributeExists("notice"));
    mvc.perform(get("/menu")).andExpect(content().string(not(containsString("Bít tết QA"))));
    admin(post("/admin/dishes/" + dish + "/state").param("value", "true").param("stock", "true"));
    mvc.perform(get("/menu")).andExpect(content().string(containsString("Bít tết QA")));
    admin(post("/admin/dishes/" + dish + "/state").param("value", "false"))
        .andExpect(flash().attributeExists("notice"));
    mvc.perform(get("/menu")).andExpect(content().string(not(containsString("Bít tết QA"))));

    admin(post("/admin/inventory/" + table).param("code", "A01").param("classification", "MEDIUM").param("active", "true"))
        .andExpect(redirectedUrl("/admin/inventory"));
    long area = id("select id from restaurant_sections where kind='AREA'");
    admin(post("/admin/areas").param("kind", "AREA").param("id", "" + area).param("name", "Sảnh chính"))
        .andExpect(flash().attributeExists("notice"));
    assertThrows(BookingException.class, () -> bookings.create(booking()));
    admin(post("/admin/areas").param("kind", "AREA").param("id", "" + area).param("name", "Sảnh VIP").param("active", "true"))
        .andExpect(flash().attributeExists("notice"));
    var form = booking();
    form.setGuests(6);
    var booking = bookings.create(form);
    admin(post("/admin/reservations/" + booking.getId() + "/status").param("status", "CONFIRMED").param("from", "detail"))
        .andExpect(redirectedUrl("/admin/reservations/" + booking.getId())).andExpect(flash().attributeExists("notice"));
    admin(get("/admin/reservations/" + booking.getId())).andExpect(status().isOk())
        .andExpect(content().string(containsString("/admin/reservations/" + booking.getId() + "/status")));
    admin(post("/admin/areas").param("kind", "AREA").param("id", "" + area).param("name", "Sảnh VIP"))
        .andExpect(flash().attributeExists("error"));
    admin(post("/admin/inventory/" + table).param("code", "A01").param("classification", "SMALL").param("active", "true"))
        .andExpect(status().isOk()).andExpect(content().string(containsString("giảm sức chứa")));
    assertEquals(8, jdbc.queryForObject("select capacity from restaurant_tables where id=?", Integer.class, table));

    admin(settings("17:00", "")).andExpect(status().isOk()).andExpect(content().string(containsString("Giờ mới nằm ngoài lịch")));
    admin(settings("23:00", "javascript:alert(1)")).andExpect(status().isOk()).andExpect(content().string(containsString("URL HTTPS")));
    admin(settings("23:00", "")).andExpect(redirectedUrl("/admin/settings"));
    assertEquals(LocalTime.of(23, 0), schedule.getClosingTime());
    assertEquals(45, schedule.getCheckInMinutes());
    assertEquals(20, schedule.getNoShowMinutes());
    mvc.perform(get("/about")).andExpect(status().isOk()).andExpect(content().string(containsString("Nội dung cập nhật từ quản trị")))
        .andExpect(content().string(containsString("Địa chỉ kiểm thử")));
  }

  @Test
  void quotesAndBooksTheSelectedTableKindWithoutAnAutomaticVipFallback() throws Exception {
    for (var kind : java.util.Map.of("SMALL", 4, "MEDIUM", 8, "LARGE", 15, "VIP", 30).entrySet()) {
      admin(post("/admin/inventory").param("code", "QA-" + kind.getKey()).param("classification", kind.getKey())
          .param("capacity", "10").param("active", "true")).andExpect(redirectedUrl("/admin/inventory"));
      assertEquals(kind.getValue(), jdbc.queryForObject("select capacity from restaurant_tables where code=?", Integer.class,
          "QA-" + kind.getKey()));
    }
    admin(get("/admin/inventory").param("kind", "LARGE")).andExpect(status().isOk())
        .andExpect(content().string(containsString("QA-LARGE"))).andExpect(content().string(not(containsString("QA-VIP"))));
    jdbc.update("update restaurant_tables set capacity=7 where code='QA-MEDIUM'");
    String date = schedule.today().plusDays(2).toString();
    jdbc.update("update restaurant_tables set capacity=7 where code='QA-VIP'");
    var bookingFormHtml = mvc.perform(get("/reservations/new").param("date", date).param("guests", "8"))
        .andExpect(status().isOk()).andExpect(content().string(containsString("max=\"15\"")))
        .andExpect(content().string(containsString("Tôi muốn đặt phòng VIP")))
        .andExpect(content().string(containsString("Cọc từ 500.000 đ")))
        .andExpect(content().string(not(containsString("Tối đa 7 khách"))))
        .andReturn().getResponse().getContentAsString();
    var vipInput = java.util.regex.Pattern.compile("<input[^>]+name=\"preferredKind\"[^>]*>").matcher(bookingFormHtml);
    assertTrue(vipInput.find());
    assertTrue(vipInput.group().contains("type=\"checkbox\""));
    assertFalse(vipInput.group().contains("checked"));
    jdbc.update("update restaurant_tables set capacity=8 where code='QA-VIP'");
    mvc.perform(post("/reservations/quote").with(csrf()).param("date", date).param("time", "18:00").param("guests", "15"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.deposit").value("300000"));
    mvc.perform(post("/reservations/quote").with(csrf()).param("date", date).param("time", "18:00")
        .param("guests", "9").param("preferredKind", "VIP"))
        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.field").value("preferredKind"));
    mvc.perform(post("/reservations/quote").with(csrf()).param("date", date).param("time", "18:00")
        .param("guests", "8").param("preferredKind", "UNKNOWN"))
        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.field").value("preferredKind"));
    jdbc.update("update restaurant_tables set capacity=30 where code='QA-VIP'");
    mvc.perform(get("/reservations/new").param("date", date).param("guests", "30"))
        .andExpect(status().isOk()).andExpect(content().string(containsString("max=\"30\"")))
        .andExpect(content().string(containsString("max=\"" + schedule.lastBookingDate() + "\"")));
    mvc.perform(post("/reservations/quote").with(csrf()).param("date", schedule.lastBookingDate().plusDays(1).toString())
        .param("time", "18:00").param("guests", "30").param("preferredKind", "VIP"))
        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.field").value("date"));
    mvc.perform(post("/reservations/quote").with(csrf()).param("date", date).param("time", "18:00")
        .param("guests", "30").param("preferredKind", "VIP"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.deposit").value("500000"));
    var vipBooking = post("/reservations").with(csrf()).param("date", date).param("time", "18:00")
        .param("guests", "30").param("_preferredKind", "on").param("preferredKind", "VIP").param("expectedDeposit", "500000")
        .param("guestName", "Khách đặt phòng VIP").param("guestPhone", "0900123456").param("consentAccepted", "true");
    mvc.perform(vipBooking).andExpect(redirectedUrlPattern("/reservations/confirmation?code=*"));
    mvc.perform(vipBooking).andExpect(model().attributeHasFieldErrors("form", "preferredKind"));
    assertEquals("VIP", jdbc.queryForObject("select requested_table_kind from reservations", String.class));
    assertEquals("QA-VIP", jdbc.queryForObject("select t.code from reservations r join restaurant_tables t on t.id=r.table_id", String.class));
    assertEquals(500000, jdbc.queryForObject("select deposit_amount from reservations", Integer.class));
    assertEquals(30, jdbc.queryForObject("select guest_count from reservations", Integer.class));
    jdbc.update("update restaurant_tables set active=false where code in ('QA-LARGE','QA-MEDIUM')");
    mvc.perform(post("/reservations/quote").with(csrf()).param("date", date).param("time", "15:00").param("guests", "8"))
        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.field").value("preferredKind"));
    mvc.perform(post("/reservations").with(csrf()).param("date", date).param("time", "15:00").param("guests", "8")
        .param("guestName", "Khách đặt phòng VIP").param("guestPhone", "0900123456").param("consentAccepted", "true"))
        .andExpect(model().attributeHasFieldErrors("form", "preferredKind"));
    mvc.perform(post("/reservations").with(csrf()).param("date", date).param("time", "18:00").param("guests", "31")
        .param("guestName", "Khách đặt phòng VIP").param("guestPhone", "0900123456").param("consentAccepted", "true"))
        .andExpect(model().attributeHasFieldErrors("form", "guests"));
  }

  @Test
  void reportsOnlyCollectedRevenueAndKeepsPaidInvoiceImmutable() throws Exception {
    var first = bookings.create(booking());
    var next = booking();
    next.setDate(next.getDate().plusDays(1));
    var second = bookings.create(next);
    var now = schedule.today().atTime(15, 0);
    long employee = accounts.findByUsername("staff").orElseThrow().getId();
    jdbc.update("insert into staff_shifts(employee_id,opened_at,opening_cash,status) values(?,?,?,'OPEN')", employee, now.minusHours(1), 50000);
    long shift = id("select id from staff_shifts");
    jdbc.update("insert into dining_orders(reservation_id,status,opened_by,opened_at,finalized_at,total_amount) values (?,'PAID','staff',?,?,200000)", first.getId(),now,now);
    jdbc.update("insert into dining_orders(reservation_id,status,opened_by,opened_at,finalized_at,total_amount) values (?,'FINALIZED','staff',?,?,900000)", second.getId(),now,now);
    long order = id("select id from dining_orders where status='PAID'");
    jdbc.update("insert into dining_order_items(order_id,dish_id,dish_name,unit_price,quantity,cancelled) values(?,?,'Tên món lúc bán',200000,1,false)",order,dish);
    long item = id("select id from dining_order_items");
    jdbc.update("insert into dining_payments(order_id,shift_id,amount,payment_method,received_by,paid_at) values(?,?,200000,'CASH','staff',?)",order,shift,now);
    jdbc.update("insert into cash_sales(shift_id,dish_id,dish_name,quantity,unit_price,total_amount,payment_method,created_at) values(?,?,'Bán lẻ',1,50000,50000,'TRANSFER',?)",shift,dish,now);
    jdbc.update("update dishes set price=555000 where id=?",dish);

    admin(get("/admin/revenue")).andExpect(status().isOk()).andExpect(content().string(containsString("250.000 đ")))
        .andExpect(content().string(not(containsString("900.000 đ"))));
    admin(get("/admin/dashboard")).andExpect(status().isOk()).andExpect(content().string(containsString("250.000 đ")));
    admin(get("/admin/invoices").param("method","CASH")).andExpect(content().string(containsString("T3L-HD-" + order)))
        .andExpect(content().string(not(containsString("900.000 đ"))));
    admin(get("/admin/invoices/" + order)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Tên món lúc bán"))).andExpect(content().string(containsString("200.000 đ")));
    admin(post("/admin/orders/" + first.getId() + "/items/" + item).param("quantity", "2")).andExpect(flash().attributeExists("error"));
    admin(post("/admin/dishes/" + dish + "/delete")).andExpect(flash().attributeExists("error"));
    var csv = admin(get("/admin/revenue.csv").param("employee","staff").param("method","CASH"))
        .andExpect(status().isOk()).andExpect(header().string("Content-Disposition",containsString(".csv")))
        .andReturn().getResponse().getContentAsString();
    assertTrue(csv.contains("200000"));
    assertFalse(csv.contains("50000") || csv.contains("900000"));
    admin(get("/admin/shifts")).andExpect(status().isOk()).andExpect(content().string(containsString("Ca #" + shift)));
  }

  @Test
  void filtersVoucherAndEmployeeReportsWithoutCountingSplitReceiptsTwice() throws Exception {
    var day = LocalDate.of(2026, 6, 15);
    var paidAt = day.atStartOfDay();
    long staff = accounts.findByUsername("staff").orElseThrow().getId();
    jdbc.update("insert into staff_shifts(employee_id,opened_at,opening_cash,status) values(?,?,0,'OPEN')", staff, paidAt);
    long shift = id("select id from staff_shifts");

    long split = reportPayment(0, shift, paidAt, "PAID", "staff", "TRANSFER", 80000, 20000);
    reportVoucher(split, "SAVE10", "USED", 10000);
    reportVoucher(split, "HELD", "HELD", 80000);
    reportVoucher(split, "RELEASED", "RELEASED", 80000);
    reportVoucher(reportPayment(1, shift, paidAt.plusHours(1), "PAID", "admin", "CASH", 90000, 0), "SAVE10", "USED", 10000);
    reportVoucher(reportPayment(2, shift, paidAt.plusHours(2), "PAID", "staff", "CARD", 120000, 0), "BIG", "USED", 50000);
    reportVoucher(reportPayment(3, shift, paidAt.plusHours(3), "PAID", "admin", "TRANSFER", 40000, 0), "SMALL", "USED", 30000);
    reportVoucher(reportPayment(4, shift, paidAt.plusDays(1), "PAID", "staff", "CASH", 75000, 0), "OUTSIDE", "USED", 80000);
    long unpaid = reportPayment(5, shift, paidAt.plusHours(4), "FINALIZED", "staff", "TRANSFER", 80000, 0);
    reportVoucher(unpaid, "UNPAID", "USED", 80000);
    jdbc.update("update reservations set deposit_retained=70000, deposit_closed_at=? where id=(select reservation_id from dining_orders where id=?)",
        paidAt.plusHours(5), unpaid);
    jdbc.update("""
        insert into cash_sales(shift_id,dish_id,dish_name,quantity,unit_price,total_amount,payment_method,created_at)
        values(?,?,'Bán lẻ',1,25000,25000,'TRANSFER',?)
        """, shift, dish, paidAt.plusHours(6));

    admin(reportRequest("/admin/revenue", day)).andExpect(status().isOk())
        .andExpect(model().attribute("voucherRows", List.of(
            new AdminReportingService.VoucherRevenueRow("SAVE10", 2, BigDecimal.valueOf(20000)),
            new AdminReportingService.VoucherRevenueRow("BIG", 1, BigDecimal.valueOf(50000)),
            new AdminReportingService.VoucherRevenueRow("SMALL", 1, BigDecimal.valueOf(30000)))))
        .andExpect(model().attribute("employeeRows", List.of(
            new AdminReportingService.EmployeeRevenueRow("staff", 2, BigDecimal.valueOf(245000)),
            new AdminReportingService.EmployeeRevenueRow("admin", 2, BigDecimal.valueOf(130000)),
            new AdminReportingService.EmployeeRevenueRow("", 0, BigDecimal.valueOf(70000)))))
        .andExpect(content().string(containsString("Chưa ghi nhận nhân viên")));

    admin(reportRequest("/admin/revenue", day).param("method", "TRANSFER"))
        .andExpect(content().string(containsString("employee=staff&amp;method=TRANSFER#revenue-details")));
    admin(reportRequest("/admin/revenue", day).param("employee", "staff").param("method", "TRANSFER"))
        .andExpect(model().attribute("voucherRows", List.of(
            new AdminReportingService.VoucherRevenueRow("SAVE10", 1, BigDecimal.valueOf(10000)))))
        .andExpect(model().attribute("employeeRows", List.of(
            new AdminReportingService.EmployeeRevenueRow("staff", 1, BigDecimal.valueOf(125000)))))
        .andExpect(content().string(containsString("T3L-HD-" + split + "-COC")))
        .andExpect(content().string(not(containsString("Cọc giữ theo chính sách"))));

    String csvPath = "/admin/revenue/vouchers.csv";
    admin(reportRequest(csvPath, day).param("employee", "staff").param("method", "TRANSFER"))
        .andExpect(status().isOk()).andExpect(header().string("Content-Disposition",
            "attachment; filename=\"t3l-vouchers-2026-06-15-2026-06-15.csv\""))
        .andExpect(content().string("\uFEFF\"Mã voucher\",\"Số lần dùng\",\"Tổng tiền đã giảm (VND)\"\r\n\"SAVE10\",\"1\",\"10000\"\r\n"));
    mvc.perform(get(csvPath).with(user("staff").roles("STAFF"))).andExpect(status().isForbidden());
    mvc.perform(get(csvPath).with(user("buyer").roles("BUYER"))).andExpect(status().isForbidden());

    admin(reportRequest("/admin/revenue", day.minusDays(1))).andExpect(status().isOk())
        .andExpect(content().string(containsString("Chưa có voucher nào được dùng trong kỳ đã chọn.")))
        .andExpect(content().string(containsString("Chưa có doanh thu theo nhân viên trong kỳ đã chọn.")));
  }

  private MockHttpServletRequestBuilder reportRequest(String path, LocalDate day) {
    return get(path).param("from", day.toString()).param("to", day.toString());
  }

  private long reportPayment(int bookingOffset, long shift, LocalDateTime paidAt, String status, String employee,
      String method, int amount, int deposit) {
    var form = booking();
    form.setDate(schedule.today().plusDays(1 + bookingOffset / 3));
    form.setTime(LocalTime.of(12 + 2 * (bookingOffset % 3), 0));
    long reservation = bookings.create(form).getId();
    jdbc.update("insert into dining_orders(reservation_id,status,opened_by,opened_at,total_amount) values(?,?,?,?,?)",
        reservation, status, employee, paidAt, amount + deposit);
    long order = jdbc.queryForObject("select id from dining_orders where reservation_id=?", Long.class, reservation);
    jdbc.update("""
        insert into dining_payments(order_id,shift_id,amount,deposit_applied,payment_method,received_by,paid_at)
        values(?,?,?,?,?,?,?)
        """, order, shift, amount, deposit, method, employee, paidAt);
    return order;
  }

  private void reportVoucher(long order, String code, String status, int discount) {
    jdbc.update("""
        insert into voucher_usages(voucher_id,order_id,code,discount_type,discount_value,minimum_total,discount_amount,status,held_at,demo)
        values(999999,?,?,'FIXED',?,0,?,?,CURRENT_TIMESTAMP,FALSE)
        """, order, code, discount, discount, status);
  }

  private MockHttpServletRequestBuilder settings(String closing, String image) {
    return post("/admin/settings").param("address", "Địa chỉ kiểm thử").param("phone", "0901234567")
        .param("email", "restaurant@example.test").param("aboutText", "Nội dung cập nhật từ quản trị").param("aboutImageUrl", image)
        .param("openingTime", "09:00").param("closingTime", closing).param("durationMinutes", "120").param("slotMinutes", "30")
        .param("changeNoticeMinutes", "60").param("checkInMinutes", "45").param("noShowMinutes", "20");
  }

  private ReservationForm booking() {
    var form = new ReservationForm();
    form.setDate(schedule.lastBookingDate().minusDays(1));
    form.setTime(LocalTime.of(18,0));
    form.setGuests(3);
    form.setGuestName("Khách đặt bàn QA");
    form.setGuestPhone("0901234567");
    form.setConsentAccepted(true);
    return form;
  }

  private ResultActions admin(MockHttpServletRequestBuilder request) throws Exception {
    return mvc.perform(request.with(user("admin").roles("ADMIN")).with(csrf()));
  }

  private Long id(String sql) { return jdbc.queryForObject(sql,Long.class); }
}
