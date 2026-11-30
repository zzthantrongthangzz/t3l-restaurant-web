package t3l.restaurant.t3l_restaurant.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.MongoTimeoutException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import t3l.restaurant.t3l_restaurant.dto.ReservationForm;
import t3l.restaurant.t3l_restaurant.entity.Dish;
import t3l.restaurant.t3l_restaurant.entity.RestaurantTable;
import t3l.restaurant.t3l_restaurant.entity.UserAccount;
import t3l.restaurant.t3l_restaurant.repository.DishRepository;
import t3l.restaurant.t3l_restaurant.repository.FaqRepository;
import t3l.restaurant.t3l_restaurant.repository.ReservationRepository;
import t3l.restaurant.t3l_restaurant.repository.RestaurantTableRepository;
import t3l.restaurant.t3l_restaurant.repository.UserAccountRepository;
import t3l.restaurant.t3l_restaurant.service.ReservationSchedule;
import t3l.restaurant.t3l_restaurant.service.ReservationService;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:chatWeb;MODE=MySQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.username=sa", "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.sql.init.mode=never", "app.chat.api-key=", "app.chat.vector-uri=", "spring.mail.username=",
    "app.jwt.secret=Y3VzdG9tZXItYWNjb3VudHMtdGVzdC1rZXktdGhpcy1pcy1mb3ItdGVzdHMtb25seQ=="
})
@AutoConfigureMockMvc
class ChatWebIntegrationTest {
  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired ReservationSchedule schedule;
  @Autowired ReservationService service;
  @Autowired ReservationRepository reservations;
  @Autowired RestaurantTableRepository tables;
  @Autowired DishRepository dishes;
  @Autowired UserAccountRepository accounts;
  @MockBean ChatStore store;
  @MockBean FaqRepository faqs;

  @BeforeEach
  void history() {
    var turns = new ConcurrentHashMap<String, List<ChatStore.Turn>>();
    when(faqs.findByPublishedTrueOrderByDisplayOrderAsc()).thenReturn(List.of());
    when(store.allow(anyString(), any(), anyInt())).thenReturn(true);
    when(store.history(anyString())).thenAnswer(call -> turns.getOrDefault(call.getArgument(0), List.of()));
    doAnswer(call -> {
      turns.compute(call.getArgument(0), (id, previous) -> {
        var next = new java.util.ArrayList<>(previous == null ? List.<ChatStore.Turn>of() : previous);
        next.add(call.getArgument(1));
        return next;
      });
      return null;
    }).when(store).append(anyString(), any());
    doAnswer(call -> turns.remove(call.getArgument(0))).when(store).clear(anyString());
  }

  @Test
  void protectsChatWithCsrfRolesIsolatedHistoryAndRateLimits() throws Exception {
    var guest = new MockHttpSession();
    mvc.perform(get("/chat/session").with(user("staff").roles("STAFF"))).andExpect(status().isForbidden());
    mvc.perform(post("/chat/messages").session(guest).contentType(MediaType.APPLICATION_JSON)
        .content("{\"text\":\"Chào\"}")).andExpect(status().isForbidden());
    mvc.perform(post("/chat/messages").session(guest).with(csrf()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"text\":\"" + "a".repeat(801) + "\"}")).andExpect(status().isBadRequest());
    for (String invalid : List.of("{\"text\":123}", "{\"text\":null}", "{\"text\":[]}", "{}",
        "{\"text\":\"\\u0000\"}", "{\"text\":\"\\u00a0\"}", "{")) {
      mvc.perform(post("/chat/messages").session(guest).with(csrf()).contentType(MediaType.APPLICATION_JSON)
          .content(invalid)).andExpect(status().isBadRequest());
    }
    verify(store, never()).append(anyString(), any());
    mvc.perform(post("/chat/messages").session(guest).with(csrf()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"text\":\"Chào\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.text").value(containsString("T3L")));
    mvc.perform(get("/chat/session").session(guest)).andExpect(status().isOk())
        .andExpect(header().string("Cache-Control", containsString("no-store"))).andExpect(jsonPath("$.history[0].user").value("Chào"));
    mvc.perform(get("/chat/session")).andExpect(status().isOk()).andExpect(jsonPath("$.history").isEmpty());
    mvc.perform(get("/chat/session").session(guest).with(user("admin").roles("ADMIN")))
        .andExpect(status().isOk()).andExpect(jsonPath("$.history").isEmpty());
    var buyer = customer();
    mvc.perform(get("/chat/session").session(guest).with(user(buyer.getUsername()).roles("BUYER")))
        .andExpect(status().isOk()).andExpect(jsonPath("$.history").isEmpty());
    mvc.perform(delete("/chat/session").session(guest)).andExpect(status().isForbidden());
    mvc.perform(delete("/chat/session").session(guest).with(csrf())).andExpect(status().isOk());
    when(store.allow(anyString(), any(), anyInt())).thenReturn(false);
    mvc.perform(post("/chat/messages").with(csrf()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"text\":\"Chào\"}")).andExpect(status().isTooManyRequests());
  }

  @Test
  void adminCanTryThePublicChatAndOpenAnalyticsWithoutCustomerTracking() throws Exception {
    var admin = user("admin").roles("ADMIN");
    mvc.perform(get("/").with(admin)).andExpect(status().isOk())
        .andExpect(content().string(containsString("t3l-chat-launcher")))
        .andExpect(content().string(containsString("class=\"tracking-report-link\" href=\"/admin/analytics\"")))
        .andExpect(content().string(not(containsString("data-endpoint=\"/tracking/\""))));
    mvc.perform(get("/tracking/preferences").with(admin)).andExpect(status().isForbidden());
    mvc.perform(post("/chat/messages").with(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"text\":\"Nhà hàng mở cửa lúc nào?\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.text", containsString("T3L Restaurant phục vụ từ")));
    mvc.perform(get("/")).andExpect(status().isOk())
        .andExpect(content().string(containsString("t3l-chat-launcher")))
        .andExpect(content().string(containsString("data-endpoint=\"/tracking/\"")))
        .andExpect(content().string(not(containsString("tracking-report-link"))));
  }

  @Test
  void reportsMongoFailureAndRecovers() throws Exception {
    when(store.history(anyString())).thenThrow(new MongoTimeoutException("private database detail"));
    var guest = new MockHttpSession();
    mvc.perform(get("/chat/session").session(guest)).andExpect(status().isOk())
        .andExpect(jsonPath("$.conversationAvailable").value(false)).andExpect(jsonPath("$.history").isEmpty());
    mvc.perform(post("/chat/messages").session(guest).with(csrf()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"text\":\"Chào\"}")).andExpect(status().isServiceUnavailable())
        .andExpect(content().string(not(containsString("private database detail"))));
    verify(store, never()).append(anyString(), any());
    doReturn(List.of()).when(store).history(anyString());
    mvc.perform(get("/chat/session").session(guest)).andExpect(status().isOk())
        .andExpect(jsonPath("$.conversationAvailable").value(true));
  }

  @Test
  void previewsAvailabilityAndPrefillsExistingFormWithoutCreatingReservation() throws Exception {
    var date = schedule.today().plusDays(10);
    var slot = schedule.getOpeningTime();
    var table = new RestaurantTable();
    table.configure("CHAT-QA", "Phòng chính", "Chuẩn", 20, true);
    tables.save(table);
    var guest = new MockHttpSession();
    long count = reservations.count();
    mvc.perform(post("/chat/booking-draft").session(guest).with(csrf())).andExpect(status().isConflict());
    var preview = mvc.perform(post("/chat/messages").session(guest).with(csrf()).contentType(MediaType.APPLICATION_JSON)
        .content(json.writeValueAsString(new ChatController.Message("Đặt bàn " + date + " " + slot + " cho 16 khách"))))
        .andExpect(status().isOk()).andExpect(jsonPath("$.draft").value(true)).andReturn();
    var oldToken = json.readTree(preview.getResponse().getContentAsString()).get("draftToken").asText();
    mvc.perform(post("/chat/messages").session(guest).with(csrf()).contentType(MediaType.APPLICATION_JSON)
        .content(json.writeValueAsString(new ChatController.Message("17 khách"))))
        .andExpect(status().isOk()).andExpect(jsonPath("$.draft").value(true));
    var snapshot = mvc.perform(get("/chat/session").session(guest)).andExpect(status().isOk())
        .andExpect(jsonPath("$.draftAvailable").value(true)).andReturn();
    var token = json.readTree(snapshot.getResponse().getContentAsString()).get("draftToken").asText();
    assertThat(token).isNotEqualTo(oldToken);
    mvc.perform(post("/chat/booking-draft").session(guest).with(csrf()).header("X-Chat-Draft", oldToken))
        .andExpect(status().isConflict());
    mvc.perform(post("/chat/booking-draft").with(csrf()).header("X-Chat-Draft", token)).andExpect(status().isConflict());
    var draft = mvc.perform(post("/chat/booking-draft").session(guest).with(csrf()).header("X-Chat-Draft", token))
        .andExpect(status().isOk()).andReturn();
    var reopened = mvc.perform(get("/chat/session").session(guest)).andExpect(status().isOk())
        .andExpect(jsonPath("$.history.length()").value(2))
        .andExpect(jsonPath("$.activeReply.booking.guests").value(17))
        .andExpect(jsonPath("$.draftAvailable").value(true)).andReturn();
    String refreshedToken = json.readTree(reopened.getResponse().getContentAsString()).path("activeReply").path("draftToken").asText();
    assertThat(refreshedToken).isNotBlank().isNotEqualTo(token);
    mvc.perform(post("/chat/booking-draft").session(guest).with(csrf()).header("X-Chat-Draft", token))
        .andExpect(status().isConflict());
    var url = json.readTree(draft.getResponse().getContentAsString()).get("url").asText();
    mvc.perform(get(url).session(guest)).andExpect(status().isOk())
        .andExpect(model().attributeExists("form"))
        .andExpect(result -> {
          var form = (ReservationForm) result.getModelAndView().getModel().get("form");
          assertThat(form.getDate()).isEqualTo(date);
          assertThat(form.getTime()).isEqualTo(slot);
          assertThat(form.getGuests()).isEqualTo(17);
          assertThat(form.isConsentAccepted()).isFalse();
        });
    assertThat(reservations.count()).isEqualTo(count);
  }

  @Test
  void searchesOwnedBookingsOnlyAndReportsOccupiedTable() throws Exception {
    var owner = customer();
    var other = customer();
    var table = new RestaurantTable();
    table.configure("CHAT-OCCUPIED", "Phòng riêng", "Chuẩn", 22, true);
    tables.save(table);
    var form = new ReservationForm();
    form.setDate(schedule.today().plusDays(12));
    form.setTime(schedule.getOpeningTime());
    form.setGuests(19);
    form.setGuestName("Bảo mật");
    form.setGuestPhone("0901111111");
    form.setConsentAccepted(true);
    var booking = service.create(form, owner);
    String lookup = json.writeValueAsString(new ChatController.Message("Tra cứu " + booking.getCode()));
    mvc.perform(post("/chat/messages").with(user(owner.getUsername()).roles("BUYER")).with(csrf())
        .contentType(MediaType.APPLICATION_JSON).content(lookup)).andExpect(status().isOk())
        .andExpect(jsonPath("$.text").value(containsString(booking.getCode())));
    mvc.perform(post("/chat/messages").with(user(other.getUsername()).roles("BUYER")).with(csrf())
        .contentType(MediaType.APPLICATION_JSON).content(lookup)).andExpect(status().isOk())
        .andExpect(jsonPath("$.text").value(not(containsString(booking.getCode()))));
    var ownerSession = new MockHttpSession();
    mvc.perform(post("/chat/messages").session(ownerSession).with(user(owner.getUsername()).roles("BUYER")).with(csrf())
        .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"Xem lịch đã đặt\"}"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.text").value(containsString(booking.getCode())));
    mvc.perform(get("/chat/session").session(ownerSession).with(user(owner.getUsername()).roles("BUYER")))
        .andExpect(status().isOk()).andExpect(content().string(not(containsString(booking.getCode()))));

    // Both server queries use the same capacity and overlap rules.
    for (var candidate : tables.findByActiveTrueOrderByCodeAsc()) {
      if (!candidate.getId().equals(booking.getTable().getId())) {
        candidate.setActive(false);
        tables.save(candidate);
      }
    }
    var availability = new ChatController.Message("Kiểm tra bàn trống " + form.getDate() + " " + form.getTime() + " cho 19 khách");
    var availabilitySession = new MockHttpSession();
    var unavailable = mvc.perform(post("/chat/messages").session(availabilitySession).with(csrf()).contentType(MediaType.APPLICATION_JSON)
        .content(json.writeValueAsString(availability))).andExpect(status().isOk()).andExpect(jsonPath("$.draft").value(false))
        .andExpect(jsonPath("$.text").value(containsString("không còn bàn phù hợp")))
        .andExpect(jsonPath("$.times.length()").value(3)).andReturn();
    var alternative = json.readTree(unavailable.getResponse().getContentAsString()).path("times").get(0);
    assertThat(alternative.path("label").asText()).matches("\\d{2}/\\d{2}/\\d{4} · \\d{2}:\\d{2}");
    mvc.perform(post("/chat/messages").session(availabilitySession).with(csrf())
        .header("X-Chat-Choice", alternative.path("token").asText())
        .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"Chọn giờ gần nhất\"}"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.draft").value(true))
        .andExpect(jsonPath("$.booking.guests").value(19)).andExpect(jsonPath("$.tables").doesNotExist());
  }

  @Test
  void editsMenuAndRechecksAutomaticTableAssignmentStockAndDepositBeforeBooking() throws Exception {
    var starter = dish("Gỏi rau QA", "Khai vị", 45_000, true);
    var main = dish("Gà nướng QA", "Món chính", 120_000, true);
    var drink = dish("Nước chanh QA", "Đồ uống", 20_000, true);
    var dessert = dish("Chè sen QA", "Tráng miệng", 30_000, true);
    var soldOut = dish("Gà hấp đã hết", "Món chính", 1_000, false);
    var vip = new RestaurantTable();
    vip.configure("CHAT-PLAN-VIP", "Phòng VIP", "VIP", 30, true);
    tables.save(vip);
    var standard = new RestaurantTable();
    standard.configure("CHAT-PLAN-M", "Sảnh chính", "MEDIUM", 8, true);
    tables.save(standard);

    var buyer = customer();
    var session = new MockHttpSession();
    var identity = user(buyer.getUsername()).roles("BUYER");
    long before = reservations.count();
    var initial = prompt(session, buyer, "Tư vấn thực đơn cho 4 người ngân sách 2 triệu");
    var offer = initial.path("menus").get(0);
    assertThat(offer.path("meal").path("complete").asBoolean()).isTrue();
    assertThat(offer.path("meal").path("lines").size()).isEqualTo(4);
    assertThat(offer.path("meal").path("total").decimalValue()).isLessThanOrEqualTo(BigDecimal.valueOf(2_000_000));
    assertThat(offer.path("meal").path("lines").findValuesAsText("name")).doesNotContain(soldOut.getName());
    String menu = offer.path("use").path("token").asText();
    assertThat(choose(session, buyer, menu).path("selected").path("meal").path("lines").size()).isEqualTo(4);
    mvc.perform(post("/chat/messages").session(session).with(identity).with(csrf()).header("X-Chat-Choice", menu)
        .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"Chọn thực đơn\"}")).andExpect(status().isConflict());

    var day = schedule.today().plusDays(8);
    var start = prompt(session, buyer, "Đặt bàn VIP ngày " + day + " lúc 18h");
    assertThat(start.has("tables")).isFalse();
    assertThat(start.path("booking").has("table")).isFalse();
    assertThat(start.path("booking").path("deposit").decimalValue()).isEqualByComparingTo(
        start.path("booking").path("foodTotal").decimalValue().multiply(new BigDecimal("0.70")));
    var repeated = prompt(session, buyer, "Chọn phòng VIP");
    assertThat(repeated.path("booking")).isEqualTo(start.path("booking"));
    var restored = mvc.perform(get("/chat/session").session(session).with(identity)).andExpect(status().isOk())
        .andExpect(jsonPath("$.history.length()").value(4)).andReturn();
    var activeReply = json.readTree(restored.getResponse().getContentAsString()).path("activeReply");
    assertThat(activeReply.path("booking")).isEqualTo(repeated.path("booking"));
    assertThat(activeReply.has("tables")).isFalse();
    assertThat(activeReply.path("selected")).isEqualTo(repeated.path("selected"));
    assertThat(activeReply.path("draftToken").asText()).isEqualTo(repeated.path("draftToken").asText());

    var edited = prompt(session, buyer, "Đổi số lượng " + main.getName() + " thành 3 phần");
    assertThat(edited.path("selected").path("meal").path("lines").findValuesAsText("quantity")).contains("3");
    assertThat(prompt(session, buyer, "Đổi sang 6 người").path("booking").path("guests").asInt()).isEqualTo(6);
    var later = prompt(session, buyer, "Đổi sang 19 giờ");
    assertThat(later.path("booking").path("time").asText()).startsWith("19:00");
    var fewer = prompt(session, buyer, "Bỏ món này");
    assertThat(fewer.path("selected").path("meal").path("lines").findValuesAsText("name")).doesNotContain(main.getName());
    assertThat(fewer.path("booking").path("deposit").decimalValue()).isEqualByComparingTo(
        fewer.path("booking").path("foodTotal").decimalValue().multiply(new BigDecimal("0.70")));

    String token = fewer.path("draftToken").asText();
    drink.setAvailable(false);
    dishes.save(drink);
    mvc.perform(post("/chat/booking-draft").session(session).with(identity).with(csrf()).header("X-Chat-Draft", token))
        .andExpect(status().isConflict()).andExpect(jsonPath("$.error", containsString("hết")));
    drink.update(drink.getName(), drink.getDescription(), drink.getPrice().add(BigDecimal.valueOf(5_000)),
        drink.getImageUrl(), drink.getImagePublicId(), drink.getDietaryLabel(), drink.getCategoryName(), true);
    dishes.save(drink);
    mvc.perform(post("/chat/booking-draft").session(session).with(identity).with(csrf()).header("X-Chat-Draft", token))
        .andExpect(status().isConflict()).andExpect(jsonPath("$.error", containsString("đã thay đổi")));
    var updated = mvc.perform(get("/chat/session").session(session).with(identity)).andExpect(status().isOk()).andReturn();
    var refreshed = json.readTree(updated.getResponse().getContentAsString()).path("activeReply");
    assertThat(refreshed.path("booking").path("foodTotal").decimalValue())
        .isGreaterThan(fewer.path("booking").path("foodTotal").decimalValue());
    String refreshedToken = refreshed.path("draftToken").asText();
    assertThat(refreshedToken).isNotBlank().isNotEqualTo(token);
    var draftResult = mvc.perform(post("/chat/booking-draft").session(session).with(identity).with(csrf()).header("X-Chat-Draft", refreshedToken))
        .andExpect(status().isOk()).andReturn();
    String url = json.readTree(draftResult.getResponse().getContentAsString()).path("url").asText();
    String draft = url.substring(url.indexOf("draft=") + 6);
    var draftForm = (ReservationForm) mvc.perform(get(url).session(session).with(identity)).andExpect(status().isOk())
        .andReturn().getModelAndView().getModel().get("form");
    assertThat(draftForm.getPreferredKind()).isNull();
    assertThat(draftForm.getPreferredArea()).isNull();
    assertThat(draftForm.getPreorderQuantities()).containsOnlyKeys(starter.getId(), drink.getId(), dessert.getId());
    assertThat(draftForm.isConsentAccepted()).isFalse();

    var booking = post("/reservations").session(session).with(identity).with(csrf()).param("draft", draft)
        .param("date", day.toString()).param("time", "19:00").param("guests", "6").param("consentAccepted", "true")
        .param("preferredKind", "VIP").param("expectedDeposit", "100");
    draftForm.getPreorderQuantities().forEach((id, quantity) -> booking.param("preorderQuantities[" + id + "]", quantity.toString()));
    mvc.perform(booking).andExpect(status().isOk()).andExpect(model().attributeHasFieldErrors("form", "expectedDeposit"));
    assertThat(reservations.count()).isEqualTo(before);

    var accepted = post("/reservations").session(session).with(identity).with(csrf()).param("draft", draft)
        .param("date", day.toString()).param("time", "19:00").param("guests", "6").param("consentAccepted", "true")
        .param("preferredKind", "VIP").param("expectedDeposit", draftForm.getExpectedDeposit().toPlainString());
    draftForm.getPreorderQuantities().forEach((id, quantity) -> accepted.param("preorderQuantities[" + id + "]", quantity.toString()));
    var redirect = mvc.perform(accepted).andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
    assertThat(redirect).startsWith("/reservations/confirmation?code=");
    var saved = reservations.findByCode(redirect.substring(redirect.indexOf("code=") + 5)).orElseThrow();
    assertThat(saved.getTable().getId()).isEqualTo(standard.getId());
  }

  private JsonNode prompt(MockHttpSession session, UserAccount buyer, String text) throws Exception {
    return exchange(session, buyer, text, null);
  }

  private JsonNode choose(MockHttpSession session, UserAccount buyer, String token) throws Exception {
    return exchange(session, buyer, "Chọn phương án", token);
  }

  private JsonNode exchange(MockHttpSession session, UserAccount buyer, String text, String token) throws Exception {
    var request = post("/chat/messages").session(session).with(user(buyer.getUsername()).roles("BUYER")).with(csrf())
        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(new ChatController.Message(text)));
    if (token != null) request.header("X-Chat-Choice", token);
    var result = mvc.perform(request).andExpect(status().isOk()).andReturn();
    return json.readTree(result.getResponse().getContentAsString());
  }

  private Dish dish(String name, String course, long price, boolean available) {
    var dish = new Dish();
    dish.update(name, "", BigDecimal.valueOf(price), "/images/menu/dish-placeholder.svg", null, null, course, available);
    return dishes.save(dish);
  }

  private UserAccount customer() {
    var id = UUID.randomUUID().toString();
    return accounts.save(UserAccount.customer("Bảo mật", id + "@example.test", "0901111111", id, "encoded"));
  }
}
