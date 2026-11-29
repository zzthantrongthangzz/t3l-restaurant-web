package t3l.restaurant.t3l_restaurant.service;

import java.io.PrintWriter;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TrackingReportService {
  private static final String TRACKING = """
      FROM tracking_events e JOIN tracking_sessions s ON s.id=e.session_id
      LEFT JOIN app_users u ON u.id=s.user_id
      """;
  private static final String ELIGIBLE = """
      WHERE e.occurred_at>=:start AND e.occurred_at<:end AND (:actor='' OR e.actor_kind=:actor)
        AND e.actor_kind IN ('GUEST','BUYER') AND e.event_key NOT LIKE 'hanh-trinh:%'
        AND (u.id IS NULL OR (u.role='BUYER' AND u.username NOT LIKE 'local-sms:%'
          AND (u.email IS NULL OR (LOWER(u.email) NOT LIKE '%.test' AND LOWER(u.email) NOT LIKE '%.invalid'
            AND LOWER(u.email) NOT LIKE 't3l.886413+%@gmail.com'))))
      """;
  private static final String EVENTS = TRACKING + ELIGIBLE;
  private static final String VISIT_IN_PERIOD = """
      v.session_id=e.session_id AND v.event_type='PAGE_VIEW' AND v.occurred_at>=:start AND v.occurred_at<:end
        AND (:actor='' OR v.actor_kind=:actor)
        AND v.actor_kind IN ('GUEST','BUYER') AND v.event_key NOT LIKE 'hanh-trinh:%'
      """;
  private static final String OUTCOMES = """
      SELECT e.session_id,e.flow_key,e.reservation_id,e.occurred_at,COALESCE(e.requires_deposit,FALSE) AS required,
        CASE WHEN r.deposit_paid > 0 AND r.deposit_paid >= r.deposit_amount THEN 1 ELSE 0 END AS paid,
        CASE WHEN (r.status IN ('CONFIRMED','CHECKED_IN','SEATED','COMPLETED','NO_SHOW')
          OR EXISTS (SELECT 1 FROM reservation_events h WHERE h.reservation_id=r.id AND h.description='Đã xác nhận.'))
          THEN 1 ELSE 0 END AS confirmed,
        CASE WHEN EXISTS (SELECT 1 FROM tracking_events pay WHERE pay.reservation_id=r.id
          AND pay.event_type='DEPOSIT_START' AND pay.event_key NOT LIKE 'hanh-trinh:%'
          AND pay.actor_kind IN ('GUEST','BUYER')) THEN 1 ELSE 0 END AS payment_started
      """ + TRACKING + " JOIN reservations r ON r.id=e.reservation_id " + ELIGIBLE + """
        AND e.event_type='BOOKING_SUBMITTED' AND r.deposit_demo=FALSE
      """;
  private static final String STARTS = """
      SELECT COUNT(DISTINCT e.session_id), COUNT(DISTINCT CASE WHEN EXISTS (
          SELECT 1 FROM tracking_events v WHERE
      """ + VISIT_IN_PERIOD + """
          AND v.page_key='menu' AND v.occurred_at<=e.occurred_at
        ) THEN e.session_id END),
        COUNT(DISTINCT CASE WHEN NOT EXISTS (
          SELECT 1 FROM tracking_events x WHERE x.flow_key=e.flow_key AND x.actor_kind IN ('GUEST','BUYER')
            AND x.event_key NOT LIKE 'hanh-trinh:%' AND (x.event_type='BOOKING_SUBMITTED' OR x.occurred_at>:idle)
        ) THEN e.flow_key END)
      """ + EVENTS + """
        AND e.event_type='BOOKING_START'
        AND NOT EXISTS (SELECT 1 FROM tracking_events x JOIN reservations r ON r.id=x.reservation_id
          WHERE x.flow_key=e.flow_key AND x.event_type='BOOKING_SUBMITTED' AND r.deposit_demo=TRUE)
      """;
  private static final String COMPLETIONS = """
      SELECT COUNT(DISTINCT CASE WHEN e.confirmed=1 AND (e.required=FALSE OR e.paid=1) THEN e.reservation_id END),
        COUNT(DISTINCT CASE WHEN e.confirmed=1 AND (e.required=FALSE OR e.paid=1) AND EXISTS (
          SELECT 1 FROM tracking_events v WHERE
      """ + VISIT_IN_PERIOD + """
        ) THEN e.session_id END),
        COUNT(DISTINCT CASE WHEN e.confirmed=1 AND (e.required=FALSE OR e.paid=1) AND EXISTS (
          SELECT 1 FROM tracking_events v JOIN tracking_events a ON a.session_id=v.session_id
          WHERE a.flow_key=e.flow_key AND
      """ + VISIT_IN_PERIOD + """
          AND v.page_key='menu' AND v.occurred_at<=a.occurred_at AND a.occurred_at<=e.occurred_at
          AND a.event_type='BOOKING_START' AND (:actor='' OR a.actor_kind=:actor)
          AND a.actor_kind IN ('GUEST','BUYER') AND a.event_key NOT LIKE 'hanh-trinh:%'
        ) THEN e.session_id END),
        COUNT(DISTINCT e.flow_key)
      FROM (
      """ + OUTCOMES + ") e";

  public record Filter(LocalDate from, LocalDate to, String preset, String actor, String grain) {}
  public record Summary(long views, long visitors, long sessions, long activeSeconds, long activeAverage,
                        long menuViews, long bookingStarts, long bookings, double conversion,
                        double abandonment, long abandoned) {}
  public record Comparison(LocalDate from, LocalDate to, Summary summary) {}
  public record Card(String label, String help, String value, Double change, String unit) {}
  public record Metric(String label, long count, long secondary) {
    public Metric(String label, long count) { this(label, count, 0); }
  }
  public record Step(String label, long count, double rate) {}
  public record Branch(String label, List<Step> steps) {}
  public record Report(Filter filter, Summary summary, Comparison comparison, List<Card> cards, List<Metric> series,
                       List<Metric> devices, List<Metric> audiences,
                       List<Metric> pages, List<Metric> dishes, List<Metric> searches, List<Metric> categories,
                       List<Metric> hours, List<Metric> chat, List<Metric> cart, List<Metric> behaviors, List<Step> funnel, List<Branch> branches) {}
  private record Totals(long views, long visitors, long sessions, long active, long menuViews, long menuSessions) {}
  private record Starts(long sessions, long afterMenu, long abandoned) {}
  private record Completions(long bookings, long converted, long afterMenu, long submitted) {}
  private record Pipeline(Starts starts, Completions completions) {}
  private record Deposit(boolean required, long submitted, long started, long paid, long confirmed) {}
  private record Window(LocalDateTime start, LocalDateTime end) {}

  private final NamedParameterJdbcTemplate jdbc;
  public TrackingReportService(NamedParameterJdbcTemplate jdbc) { this.jdbc = jdbc; }

  public Filter filter(String preset, LocalDate from, LocalDate to, String actor, String grain) {
    LocalDate today = TrackingService.now().toLocalDate();
    preset = Set.of("today", "7", "30", "custom").contains(Objects.toString(preset, "")) ? preset : "7";
    actor = Set.of("GUEST", "BUYER").contains(Objects.toString(actor, "")) ? actor : "";
    grain = Set.of("day", "week", "month").contains(Objects.toString(grain, "")) ? grain : "day";
    if (!"custom".equals(preset)) {
      to = today;
      from = today.minusDays("today".equals(preset) ? 0 : Integer.parseInt(preset) - 1L);
    }
    if (from == null || to == null || from.isAfter(to) || to.isAfter(today)
        || from.isBefore(today.minusDays(TrackingService.RETENTION_DAYS - 1))) {
      throw new IllegalArgumentException("Chọn khoảng ngày hợp lệ trong 90 ngày gần nhất.");
    }
    return new Filter(from, to, preset, actor, grain);
  }

  @Transactional(readOnly = true)
  public Summary summary(Filter filter) {
    var now = TrackingService.now();
    var params = params(filter, window(filter, now), now);
    return summary(totals(params), pipeline(params));
  }

  @Transactional(readOnly = true)
  public Report report(Filter filter) {
    var now = TrackingService.now();
    var window = window(filter, now);
    var params = params(filter, window, now);
    var pipeline = pipeline(params);
    var totals = totals(params);
    var summary = summary(totals, pipeline);
    long days = ChronoUnit.DAYS.between(filter.from(), filter.to()) + 1;
    var previous = new Window(window.start().minusDays(days), window.end().minusDays(days));
    Summary prior = null;
    if (!previous.start().toLocalDate().isBefore(now.toLocalDate().minusDays(TrackingService.RETENTION_DAYS - 1))) {
      var priorParams = params(filter, previous, now);
      prior = summary(totals(priorParams), pipeline(priorParams));
    }
    var comparison = new Comparison(filter.from().minusDays(days), filter.from().minusDays(1), prior);
    var series = series(filter, params, window.end());
    var devices = jdbc.query("""
        SELECT COALESCE(s.device_type,'UNKNOWN'),COUNT(DISTINCT e.session_id)
        """ + EVENTS + " AND e.event_type='PAGE_VIEW' GROUP BY COALESCE(s.device_type,'UNKNOWN') ORDER BY 2 DESC,1",
        params, (rs,row) -> new Metric(label(rs.getString(1)),rs.getLong(2)));
    var audience = jdbc.query("SELECT e.actor_kind,COUNT(*) " + EVENTS
        + " AND e.event_type='PAGE_VIEW' GROUP BY e.actor_kind ORDER BY e.actor_kind",
        params, (rs, row) -> new Metric(label(rs.getString(1)), rs.getLong(2)));
    var pages = jdbc.query("""
        SELECT e.page_key,SUM(CASE WHEN e.event_type='PAGE_VIEW' THEN 1 ELSE 0 END),
          COALESCE(SUM(e.active_seconds),0)
        """ + EVENTS + """
        AND e.event_type IN ('PAGE_VIEW','ACTIVE') GROUP BY e.page_key
        HAVING SUM(CASE WHEN e.event_type='PAGE_VIEW' THEN 1 ELSE 0 END)>0 ORDER BY 2 DESC,e.page_key LIMIT 15
        """,
        params, (rs,row) -> new Metric(label(rs.getString(1)),rs.getLong(2),rs.getLong(3)));
    var dishes = jdbc.query("""
        SELECT COALESCE(d.name,'Món đã xóa'),
          SUM(CASE WHEN e.event_type='DISH_VIEW' THEN 1 ELSE 0 END),
          SUM(CASE WHEN e.event_type='DISH_CLICK' THEN 1 ELSE 0 END)
        """ + TRACKING + " LEFT JOIN dishes d ON d.id=e.dish_id " + ELIGIBLE
        + """
          AND e.event_type IN ('DISH_VIEW','DISH_CLICK')
        GROUP BY e.dish_id,d.name HAVING SUM(CASE WHEN e.event_type='DISH_VIEW' THEN 1 ELSE 0 END)>0
        ORDER BY 2 DESC,1,e.dish_id LIMIT 10
        """, params, (rs,row) -> new Metric(rs.getString(1),rs.getLong(2),rs.getLong(3)));
    var searches = topTerms(params, "SEARCH");
    var categories = topTerms(params, "CATEGORY");
    var hours = jdbc.query("SELECT EXTRACT(HOUR FROM e.occurred_at),COUNT(*) " + EVENTS
        + " AND e.event_type='PAGE_VIEW' GROUP BY EXTRACT(HOUR FROM e.occurred_at) ORDER BY 2 DESC,1",
        params, (rs,row) -> new Metric("%02d:00".formatted(rs.getInt(1)),rs.getLong(2)));
    var chat = eventCounts(params, "('CHAT_OPEN','CHAT_MESSAGE')");
    var cart = eventCounts(params, "('CART_ADD','CART_REMOVE','CART_QUANTITY')");
    var behaviors = new ArrayList<>(eventCounts(params, "('TABLE_MAP_VIEW','VOUCHER_VIEW','VOUCHER_QUOTE','VOUCHER_APPLY')"));
    Long voucherUsed=jdbc.queryForObject("""
        SELECT COUNT(*) FROM voucher_usages u JOIN dining_orders o ON o.id=u.order_id
        WHERE u.status='USED' AND u.demo=FALSE AND u.closed_at>=:start AND u.closed_at<:end
          AND EXISTS (SELECT 1
        """ + EVENTS + " AND e.reservation_id=o.reservation_id AND e.event_type='BOOKING_SUBMITTED')",params,Long.class);
    behaviors.add(new Metric("Voucher đã dùng",voucherUsed));
    var deposits = jdbc.query("""
        SELECT required,COUNT(DISTINCT reservation_id),
          COUNT(DISTINCT CASE WHEN payment_started=1 OR paid=1 THEN reservation_id END),
          COUNT(DISTINCT CASE WHEN paid=1 THEN reservation_id END),
          COUNT(DISTINCT CASE WHEN confirmed=1 AND (required=FALSE OR paid=1) THEN reservation_id END)
        FROM (
        """ + OUTCOMES + ") outcomes GROUP BY required",
        params, (rs,row) -> new Deposit(rs.getBoolean(1),rs.getLong(2),rs.getLong(3),rs.getLong(4),rs.getLong(5)));
    var deposit = deposits.stream().filter(Deposit::required).findFirst().orElse(new Deposit(true,0,0,0,0));
    var noDeposit = deposits.stream().filter(d -> !d.required()).findFirst().orElse(new Deposit(false,0,0,0,0));
    behaviors.add(new Metric("Bắt đầu thanh toán cọc", deposit.started()));
    behaviors.add(new Metric("Hoàn tất thanh toán cọc", deposit.paid()));
    var funnel = new ArrayList<Step>();
    add(funnel, "Truy cập website", summary.sessions());
    add(funnel, "Xem thực đơn", totals.menuSessions());
    add(funnel, "Bắt đầu đặt bàn", pipeline.starts().afterMenu());
    add(funnel, "Hoàn tất đặt bàn", pipeline.completions().afterMenu());
    return new Report(filter, summary, comparison, cards(summary, prior), series, devices, audience, pages, dishes, searches, categories,
        hours, chat, cart, behaviors, funnel, List.of(branch("Cần cọc", deposit), branch("Không cần cọc", noDeposit)));
  }

  private Totals totals(Map<String,?> params) {
    return jdbc.queryForObject("""
        SELECT COALESCE(SUM(v.views),0), COUNT(DISTINCT COALESCE(
          CASE WHEN v.user_id IS NOT NULL THEN CONCAT('u:',v.user_id) END, (
          SELECT CASE WHEN COUNT(DISTINCT s.user_id)=1 THEN CONCAT('u:',MIN(s.user_id)) END
          FROM tracking_sessions s JOIN app_users u ON u.id=s.user_id
          WHERE s.browser_id=v.browser_id AND s.last_activity_at>=:retained AND u.role='BUYER'
            AND u.username NOT LIKE 'local-sms:%'
        ), CONCAT('b:',v.browser_id))),
          COUNT(*), (SELECT COALESCE(SUM(e.active_seconds),0)
        """ + EVENTS + """
          AND e.event_type='ACTIVE'), COALESCE(SUM(v.menu_views),0),
          COUNT(CASE WHEN v.menu_views>0 THEN 1 END)
        FROM (
          SELECT s.user_id,s.browser_id,COUNT(*) AS views,
            SUM(CASE WHEN e.page_key='menu' THEN 1 ELSE 0 END) AS menu_views
        """ + EVENTS + """
          AND e.event_type='PAGE_VIEW' GROUP BY e.session_id,s.user_id,s.browser_id
        ) v
        """, params, (rs,row) -> new Totals(rs.getLong(1),rs.getLong(2),rs.getLong(3),rs.getLong(4),rs.getLong(5),rs.getLong(6)));
  }

  private Pipeline pipeline(Map<String,?> params) {
    var starts = jdbc.queryForObject(STARTS, params, (rs,row) -> new Starts(rs.getLong(1),rs.getLong(2),rs.getLong(3)));
    var completions = jdbc.queryForObject(COMPLETIONS, params,
        (rs,row) -> new Completions(rs.getLong(1),rs.getLong(2),rs.getLong(3),rs.getLong(4)));
    return new Pipeline(starts, completions);
  }

  private Summary summary(Totals t, Pipeline p) {
    long abandoned = p.starts().abandoned();
    return new Summary(t.views(),t.visitors(),t.sessions(),t.active(), t.sessions()==0 ? 0 : Math.round((double)t.active()/t.sessions()),
        t.menuViews(), p.starts().sessions(), p.completions().bookings(), percent(p.completions().converted(), t.sessions()),
        percent(abandoned, p.completions().submitted() + abandoned), abandoned);
  }

  private List<Card> cards(Summary t, Summary previous) {
    return List.of(
        card("Lượt truy cập", "Mỗi lần mở hoặc tải lại một trang được tính là một lượt xem.", t.views(), previous, Summary::views),
        card("Khách truy cập duy nhất", "Gộp theo tài khoản đã liên kết hoặc mã trình duyệt đã đồng ý phân tích.", t.visitors(), previous, Summary::visitors),
        card("Lượt xem thực đơn", "Số lượt xem trang Thực đơn.", t.menuViews(), previous, Summary::menuViews),
        card("Bắt đầu đặt bàn", "Số phiên mở form đặt bàn trực tuyến, mỗi phiên tính một lần.", t.bookingStarts(), previous, Summary::bookingStarts),
        card("Đặt bàn thành công", "Số lượt đặt web gửi trong kỳ đã được xác nhận và đáp ứng điều kiện cọc tại thời điểm xem.",
            t.bookings(), previous, Summary::bookings),
        new Card("Tỷ lệ chuyển đổi", "Tỷ lệ phiên truy cập có ít nhất một lượt đặt web thành công trong kỳ.",
            decimal(t.conversion()) + "%", previous == null || previous.sessions() == 0 || t.sessions() == 0
                ? null : t.conversion() - previous.conversion(), "điểm %"));
  }

  private Card card(String label, String help, long count, Summary previous, java.util.function.ToLongFunction<Summary> metric) {
    Long baseline = previous == null ? null : metric.applyAsLong(previous);
    Double change = null;
    if (baseline != null && baseline != 0) change = (count - baseline) * 100d / baseline;
    if (baseline != null && baseline == 0 && count == 0) change = 0d;
    return new Card(label, help, java.text.NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(count),
        change, "%");
  }

  private String decimal(double value) { return String.format(Locale.forLanguageTag("vi-VN"), "%.1f", value); }

  private Branch branch(String title, Deposit deposit) {
    var steps = new ArrayList<Step>();
    add(steps, "Gửi yêu cầu", deposit.submitted());
    if (deposit.required()) {
      add(steps, "Bắt đầu thanh toán", deposit.started());
      add(steps, "Hoàn tất cọc", deposit.paid());
    }
    add(steps, "Được xác nhận", deposit.confirmed());
    return new Branch(title, steps);
  }

  private void add(List<Step> steps, String label, long count) {
    steps.add(new Step(label, count, steps.isEmpty() ? percent(count,count) : percent(count,steps.getLast().count())));
  }
  private double percent(long count, long denominator) {
    return denominator == 0 ? 0 : Math.round(count * 1000d / denominator) / 10d;
  }

  private List<Metric> series(Filter filter, Map<String,?> params, LocalDateTime end) {
    if (filter.from().equals(filter.to())) {
      long[] hourly = new long[24];
      jdbc.query("SELECT EXTRACT(HOUR FROM e.occurred_at),COUNT(*) " + EVENTS
          + " AND e.event_type='PAGE_VIEW' GROUP BY EXTRACT(HOUR FROM e.occurred_at)", params, rs -> {
        hourly[rs.getInt(1)] = rs.getLong(2);
      });
      int lastHour = end.toLocalDate().equals(filter.to()) ? end.getHour() : 23;
      return java.util.stream.IntStream.rangeClosed(0, lastHour)
          .mapToObj(hour -> new Metric("%02d:00".formatted(hour), hourly[hour])).toList();
    }
    Map<LocalDate,Long> daily = new HashMap<>();
    jdbc.query("SELECT CAST(e.occurred_at AS DATE),COUNT(*) " + EVENTS
        + " AND e.event_type='PAGE_VIEW' GROUP BY CAST(e.occurred_at AS DATE)", params, rs -> {
      daily.put(rs.getObject(1,LocalDate.class),rs.getLong(2));
    });
    Map<LocalDate,Long> buckets = new LinkedHashMap<>();
    for (LocalDate date = filter.from(); !date.isAfter(filter.to()); date = date.plusDays(1)) {
      LocalDate bucket = switch (filter.grain()) {
        case "week" -> date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        case "month" -> date.withDayOfMonth(1);
        default -> date;
      };
      buckets.merge(bucket,daily.getOrDefault(date,0L),Long::sum);
    }
    return buckets.entrySet().stream().map(entry -> new Metric(entry.getKey().toString(),entry.getValue())).toList();
  }

  private List<Metric> topTerms(Map<String,?> params, String type) {
    var filtered = new HashMap<String,Object>(params);
    filtered.put("metric",type);
    return jdbc.query("SELECT e.term,COUNT(*) " + EVENTS
        + " AND e.event_type=:metric AND e.term IS NOT NULL GROUP BY e.term ORDER BY 2 DESC,e.term LIMIT 10",
        filtered,(rs,row)->new Metric(rs.getString(1),rs.getLong(2)));
  }

  private List<Metric> eventCounts(Map<String,?> params, String events) {
    return jdbc.query("SELECT e.event_type,COUNT(*) " + EVENTS + " AND e.event_type IN " + events
        + " GROUP BY e.event_type ORDER BY e.event_type",params,(rs,row)->new Metric(label(rs.getString(1)),rs.getLong(2)));
  }

  private String label(String value) {
    return switch (value) {
      case "GUEST" -> "Khách vãng lai";
      case "BUYER" -> "Khách đã đăng nhập";
      case "DESKTOP" -> "Máy tính";
      case "TABLET" -> "Máy tính bảng";
      case "MOBILE" -> "Điện thoại";
      case "UNKNOWN" -> "Chưa xác định";
      case "home" -> "Trang chủ";
      case "menu" -> "Thực đơn";
      case "about" -> "Giới thiệu";
      case "contact" -> "Liên hệ";
      case "faq" -> "Câu hỏi thường gặp";
      case "booking" -> "Sơ đồ và đặt bàn";
      case "lookup" -> "Tra cứu đặt bàn";
      case "confirmation" -> "Xác nhận đặt bàn";
      case "login" -> "Đăng nhập và đăng ký";
      case "account" -> "Thông tin cá nhân";
      case "history" -> "Lịch sử đặt bàn";
      case "orders" -> "Đơn hàng";
      case "vouchers" -> "Ví voucher";
      case "addresses" -> "Địa chỉ";
      case "invoices" -> "Hóa đơn";
      case "preorder" -> "Đặt món trước";
      case "TABLE_MAP_VIEW" -> "Xem sơ đồ bàn";
      case "VOUCHER_VIEW" -> "Xem ví voucher";
      case "VOUCHER_QUOTE" -> "Kiểm tra mã voucher thành công";
      case "VOUCHER_APPLY" -> "Áp dụng voucher vào đặt món";
      case "CART_ADD" -> "Thêm món";
      case "CART_REMOVE" -> "Xóa món";
      case "CART_QUANTITY" -> "Đổi số lượng";
      case "CHAT_OPEN" -> "Mở ChatBox";
      case "CHAT_MESSAGE" -> "Lượt gửi tin thành công";
      default -> value;
    };
  }

  private Window window(Filter filter, LocalDateTime now) {
    var end = filter.to().plusDays(1).atStartOfDay();
    return new Window(filter.from().atStartOfDay(), end.isAfter(now) ? now : end);
  }

  private Map<String,?> params(Filter filter, Window window, LocalDateTime now) {
    return Map.of("start",window.start(),"end",window.end(),"actor",filter.actor(),
        "idle", now.minusMinutes(TrackingService.IDLE_MINUTES), "retained", now.minusDays(TrackingService.RETENTION_DAYS));
  }

  public void export(Report report, PrintWriter writer) {
    writer.print('\ufeff');
    row(writer,"Báo cáo","Chỉ số","Số lượng","Giá trị bổ sung");
    row(writer,"Bộ lọc","Từ ngày",report.filter().from(),report.filter().actor());
    row(writer,"Bộ lọc","Đến ngày",report.filter().to(),report.filter().grain());
    var t = report.summary();
    row(writer,"Tổng quan","Lượt truy cập",t.views(),"");
    row(writer,"Tổng quan","Khách duy nhất",t.visitors(),"");
    row(writer,"Tổng quan","Phiên",t.sessions(),"");
    row(writer,"Tổng quan","Lượt xem thực đơn",t.menuViews(),"");
    row(writer,"Tổng quan","Phiên bắt đầu đặt bàn",t.bookingStarts(),"");
    row(writer,"Tổng quan","Đặt bàn thành công",t.bookings(),"");
    row(writer,"Tổng quan","Hoạt động trung bình (giây)",t.activeAverage(),"");
    row(writer,"Tổng quan","Chuyển đổi (%)",t.conversion(),"");
    row(writer,"Tổng quan","Bỏ dở (%)",t.abandonment(),t.abandoned());
    metrics(writer,"Theo thời gian",report.series());
    metrics(writer,"Đối tượng",report.audiences());
    metrics(writer,"Trang (lượt, giây)",report.pages());
    metrics(writer,"Món (xem, nhấn)",report.dishes());
    metrics(writer,"Từ khóa",report.searches());
    metrics(writer,"Danh mục",report.categories());
    metrics(writer,"Giờ",report.hours());
    metrics(writer,"Thiết bị (phiên)",report.devices());
    metrics(writer,"ChatBox",report.chat());
    metrics(writer,"Giỏ món",report.cart());
    metrics(writer,"Sơ đồ bàn và thanh toán",report.behaviors());
    report.funnel().forEach(step -> row(writer,"Phễu",step.label(),step.count(),step.rate()));
    report.branches().forEach(branch -> branch.steps().forEach(step -> row(writer,branch.label(),step.label(),step.count(),step.rate())));
  }

  private void metrics(PrintWriter writer, String group, List<Metric> metrics) {
    metrics.forEach(metric -> row(writer,group,metric.label(),metric.count(),metric.secondary()));
  }
  private void row(PrintWriter writer, Object... cells) {
    writer.println(Arrays.stream(cells).map(Object::toString).map(s -> {
      if (!s.isBlank() && "=+-@\t\r\n".indexOf(s.stripLeading().isEmpty() ? ' ' : s.stripLeading().charAt(0)) >= 0) s = "'" + s;
      return "\"" + s.replace("\"","\"\"") + "\"";
    }).collect(java.util.stream.Collectors.joining(",")));
  }
}
