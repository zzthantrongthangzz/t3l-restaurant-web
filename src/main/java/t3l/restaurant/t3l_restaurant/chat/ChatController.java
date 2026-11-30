package t3l.restaurant.t3l_restaurant.chat;

import io.swagger.v3.oas.annotations.Parameter;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.fasterxml.jackson.databind.JsonNode;
import com.mongodb.MongoException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.io.Serializable;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import t3l.restaurant.t3l_restaurant.entity.UserAccount;
import t3l.restaurant.t3l_restaurant.service.BookingException;
import t3l.restaurant.t3l_restaurant.service.CustomerAccountService;
import t3l.restaurant.t3l_restaurant.service.PreorderService;
import t3l.restaurant.t3l_restaurant.service.ReservationDrafts;
import t3l.restaurant.t3l_restaurant.service.ReservationService;
import t3l.restaurant.t3l_restaurant.service.TrackingService;

@RestController
@RequestMapping("/chat")
class ChatController {
  private final ChatStore store;
  private final ChatSettings settings;
  private final ChatAssistant assistant;
  private final CustomerAccountService customers;
  private final ReservationDrafts drafts;
  private final ReservationService reservations;
  private final PreorderService preorders;
  private final TrackingService tracking;

  ChatController(ChatStore store, ChatSettings settings, ChatAssistant assistant, CustomerAccountService customers,
      ReservationDrafts drafts, ReservationService reservations, PreorderService preorders, TrackingService tracking) {
    this.store = store;
    this.settings = settings;
    this.assistant = assistant;
    this.customers = customers;
    this.drafts = drafts;
    this.reservations = reservations;
    this.preorders = preorders;
    this.tracking = tracking;
  }

  record Message(@NotBlank @Size(max = 800)
                 @Pattern(regexp = "(?sU)(?=.*\\S)[^\\p{Cc}&&[^\\t\\r\\n]]+") String text) {
    @JsonCreator
    static Message fromJson(@JsonProperty("text") JsonNode text) {
      return new Message(text != null && text.isTextual() ? text.textValue() : null);
    }
  }
  record Entry(String user, String reply) {}
  record SessionView(String csrfHeader, String csrfToken, List<Entry> history,
                     boolean conversationAvailable, boolean aiConfigured, boolean draftAvailable, String draftToken,
                     MessageView activeReply) {}
  record MessageView(@JsonUnwrapped ChatAssistant.Reply reply, String draftToken) implements Serializable {}
  private record Scope(String id, Long accountId, boolean adminPreview) implements Serializable {}
  private record Actions(String scopeId, MessageView view, ChatAssistant.Prepared prepared,
                         Map<String,ChatAssistant.Action> choices) implements Serializable {}
  private static final String SCOPE = ChatController.class.getName();
  private static final String ACTIONS = SCOPE + ".actions";

  @GetMapping("/session")
  ResponseEntity<SessionView> session(HttpServletRequest request, Authentication auth, @Parameter(hidden = true) CsrfToken csrf) {
    var session = request.getSession();
    var customer = customers.signedInCustomer(auth);
    synchronized (session) {
      var scope = scope(session, customer, auth);
      try {
        var history = store.history(scope.id()).stream().map(turn -> new Entry(turn.user(), turn.reply())).toList();
        var active = history.isEmpty() ? null : actions(session, scope);
        var view = active == null ? null : active.view();
        String token = view == null ? null : view.draftToken();
        return response(HttpStatus.OK, new SessionView(csrf.getHeaderName(), csrf.getToken(), history,
            true, settings.configured(), token != null, token, view));
      } catch (MongoException | DataAccessException error) {
        return response(HttpStatus.OK, new SessionView(csrf.getHeaderName(), csrf.getToken(), List.of(), false,
            settings.configured(), false, null, null));
      }
    }
  }

  @PostMapping(path = "/messages", consumes = "application/json")
  ResponseEntity<?> message(@Valid @RequestBody Message message,
      @RequestHeader(name = "X-Chat-Choice", required = false) String choice,
      HttpServletRequest request, Authentication auth) {
    UserAccount customer = customers.signedInCustomer(auth);
    var session = request.getSession();
    var minute = Duration.ofMinutes(1);
    if (!store.allow("ip:" + ChatStore.hash(request.getRemoteAddr()), minute, settings.requestsPerMinute * 6)) return limited();
    synchronized (session) {
      var scope = scope(session, customer, auth);
      if (!store.allow(customer == null ? "guest:" + scope.id() : "customer:" + customer.getId(),
          minute, settings.requestsPerMinute)) return limited();
      var prior = actions(session, scope);
      ChatAssistant.Action selected = choice == null || prior == null ? null : prior.choices().get(choice);
      if (choice != null && selected == null) {
        return response(HttpStatus.CONFLICT, Map.of("error", "Lựa chọn đã hết hạn. Bạn hãy kiểm tra lại với trợ lý."));
      }
      var history = store.history(scope.id());
      if (selected != null && history.isEmpty()) {
        session.removeAttribute(ACTIONS);
        return response(HttpStatus.CONFLICT, Map.of("error", "Cuộc trò chuyện đã hết hạn. Vui lòng gửi lại yêu cầu."));
      }
      var result = assistant.reply(message.text().strip(), history, customer, selected);
      store.append(scope.id(), result.turn());
      tracking.chatMessage(request, auth);
      String token = result.reply().draft() ? UUID.randomUUID().toString() : null;
      var view = new MessageView(result.reply(), token);
      if (token == null && result.choices().isEmpty()) session.removeAttribute(ACTIONS);
      else session.setAttribute(ACTIONS, new Actions(scope.id(), view, result.prepared(), result.choices()));
      return response(HttpStatus.OK, view);
    }
  }

  @PostMapping("/booking-draft")
  ResponseEntity<?> draft(@RequestHeader(name = "X-Chat-Draft", required = false) String token,
      HttpServletRequest request, Authentication auth) {
    var session = request.getSession();
    var customer = customers.signedInCustomer(auth);
    synchronized (session) {
      var scope = scope(session, customer, auth);
      if (!store.allow("draft:" + scope.id(), Duration.ofMinutes(1), 5)) return limited();
      var pending = actions(session, scope);
      if (token == null || pending == null || !token.equals(pending.view().draftToken()) || pending.prepared() == null) {
        return response(HttpStatus.CONFLICT, Map.of("error", "Bạn hãy kiểm tra lại ngày, giờ và số khách trước."));
      }
      var history = store.history(scope.id());
      if (history.isEmpty()) {
        session.removeAttribute(ACTIONS);
        return response(HttpStatus.CONFLICT, Map.of("error", "Phiên đặt bàn đã hết hạn. Vui lòng gửi lại yêu cầu."));
      }
      var form = pending.prepared().form();
      form.setPreorderExpectedTotal(null);
      var total = preorders.quote(form, null).total();
      form.setPreorderExpectedTotal(total);
      String issue = null;
      try {
        var deposit = reservations.estimateWebsiteDeposit(form, total);
        if (deposit.compareTo(form.getExpectedDeposit()) != 0 || total.compareTo(pending.prepared().total()) != 0) {
          issue = "Tiền món hoặc tiền cọc đã thay đổi. Hãy xem lại tóm tắt trước khi tiếp tục.";
        }
      } catch (BookingException error) {
        issue = error.getMessage();
      }
      if (issue != null) {
        var refreshed = assistant.recheckBooking(history);
        var view = new MessageView(refreshed.reply(), refreshed.prepared() == null ? null : UUID.randomUUID().toString());
        session.setAttribute(ACTIONS, new Actions(scope.id(), view, refreshed.prepared(), refreshed.choices()));
        return response(HttpStatus.CONFLICT, Map.of("error", issue));
      }
      String draft = drafts.save(session, form, scope.accountId(), null);
      var refreshed = new MessageView(pending.view().reply(), UUID.randomUUID().toString());
      session.setAttribute(ACTIONS, new Actions(scope.id(), refreshed, pending.prepared(), pending.choices()));
      return response(HttpStatus.OK, Map.of("url", request.getContextPath() + "/reservations/new?draft=" + draft));
    }
  }

  @DeleteMapping("/session")
  ResponseEntity<?> clear(HttpServletRequest request, Authentication auth) {
    var session = request.getSession();
    var customer = customers.signedInCustomer(auth);
    synchronized (session) {
      store.clear(scope(session, customer, auth).id());
      session.removeAttribute(ACTIONS);
    }
    return response(HttpStatus.OK, Map.of());
  }

  private Scope scope(HttpSession session, UserAccount customer, Authentication auth) {
    Long account = customer == null ? null : customer.getId();
    boolean adminPreview = auth != null && auth.getAuthorities().stream().anyMatch(role -> "ROLE_ADMIN".equals(role.getAuthority()));
    if (session.getAttribute(SCOPE) instanceof Scope current && Objects.equals(current.accountId(), account)
        && current.adminPreview() == adminPreview) {
      return current;
    }
    var scope = new Scope(UUID.randomUUID().toString(), account, adminPreview);
    session.setAttribute(SCOPE, scope);
    session.removeAttribute(ACTIONS);
    return scope;
  }

  private static Actions actions(HttpSession session, Scope scope) {
    return session.getAttribute(ACTIONS) instanceof Actions current && scope.id().equals(current.scopeId())
        ? current : null;
  }

  @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
  ResponseEntity<?> invalid() {
    return response(HttpStatus.BAD_REQUEST, Map.of("error", "Bạn hãy nhập tin nhắn từ 1 đến 800 ký tự."));
  }

  @ExceptionHandler({MongoException.class, DataAccessException.class})
  ResponseEntity<?> unavailable() {
    return response(HttpStatus.SERVICE_UNAVAILABLE, Map.of("error", "Trợ lý đang gián đoạn. Bạn vui lòng thử lại sau."));
  }

  @ExceptionHandler(BookingException.class)
  ResponseEntity<?> bookingError(BookingException error) {
    return response(HttpStatus.CONFLICT, Map.of("error", error.getMessage()));
  }

  private static ResponseEntity<?> limited() {
    return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).cacheControl(CacheControl.noStore())
        .header("Retry-After", "60").body(Map.of("error", "Bạn đã gửi nhiều tin nhắn. Vui lòng thử lại sau một phút."));
  }

  private static <T> ResponseEntity<T> response(HttpStatus status, T body) {
    return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(body);
  }
}
