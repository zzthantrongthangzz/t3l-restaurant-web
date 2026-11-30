package t3l.restaurant.t3l_restaurant.controller;

import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import lombok.RequiredArgsConstructor;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.*;
import t3l.restaurant.t3l_restaurant.service.TrackingReportService;

@Controller
@RequestMapping("/admin")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminAnalyticsController {
  private static final org.slf4j.Logger LOG = LoggerFactory.getLogger(AdminAnalyticsController.class);
  private final TrackingReportService tracking;

  @GetMapping("/analytics")
  public String report(@RequestParam(defaultValue = "7") String period,
      @RequestParam(required = false) String from, @RequestParam(required = false) String to,
      @RequestParam(defaultValue = "") String actor, @RequestParam(defaultValue = "day") String grain,
      HttpServletResponse response, Model model) {
    response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
    try {
      var filter = filter(period, from, to, actor, grain);
      model.addAttribute("filter", filter);
      model.addAttribute("report", tracking.report(filter));
    } catch (IllegalArgumentException error) {
      response.setStatus(400);
      var base = tracking.filter("7", null, null, actor, grain);
      model.addAttribute("filter", new TrackingReportService.Filter(safeDate(from), safeDate(to), "custom", base.actor(), base.grain()));
      model.addAttribute("analyticsError", error.getMessage());
    } catch (DataAccessException | TransactionException error) {
      response.setStatus(503);
      model.addAttribute("analyticsError", unavailable(error));
    }
    return "admin/analytics";
  }

  @GetMapping("/analytics.csv")
  @Operation(summary = "Xuất báo cáo phân tích hành vi")
  public void csv(@RequestParam(defaultValue = "7") String period,
      @RequestParam(required = false) String from, @RequestParam(required = false) String to,
      @RequestParam(defaultValue = "") String actor, @RequestParam(defaultValue = "day") String grain,
      HttpServletResponse response) throws IOException {
    response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
    var filter = filter(period, from, to, actor, grain);
    var report = tracking.report(filter);
    response.setContentType("text/csv;charset=UTF-8");
    response.setHeader(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"t3l-analytics-"
        + filter.from() + "-" + filter.to() + ".csv\"");
    tracking.export(report, response.getWriter());
  }

  private TrackingReportService.Filter filter(String period, String from, String to, String actor, String grain) {
    return tracking.filter(period, safeDate(from), safeDate(to), actor, grain);
  }

  private LocalDate safeDate(String value) {
    try {
      return value == null || value.isBlank() ? null : LocalDate.parse(value);
    } catch (DateTimeParseException invalid) {
      return null;
    }
  }

  private String unavailable(Exception error) {
    LOG.warn("Could not load customer analytics: {}", error.getClass().getSimpleName());
    return "Chưa tải được dữ liệu phân tích. Vui lòng thử lại.";
  }

  @ExceptionHandler({IllegalArgumentException.class, DataAccessException.class, TransactionException.class})
  public void exportError(Exception error, HttpServletResponse response) throws IOException {
    boolean invalid = error instanceof IllegalArgumentException;
    response.setStatus(invalid ? 400 : 503);
    response.setContentType("text/plain;charset=UTF-8");
    response.getWriter().write(invalid ? error.getMessage() : unavailable(error));
  }
}
