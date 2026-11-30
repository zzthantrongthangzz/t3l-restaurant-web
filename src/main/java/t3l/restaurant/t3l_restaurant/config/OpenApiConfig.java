package t3l.restaurant.t3l_restaurant.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem.HttpMethod;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import java.util.Map;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {
  private static final String BEARER = "bearerJwt";
  private static final String SESSION = "webSession";

  @Bean
  OpenAPI restaurantApi() {
    return new OpenAPI().info(new Info().title("T3L Restaurant API").version("1.0")
        .description("""
            Đăng nhập STAFF hoặc ADMIN tại POST /api/auth/login. Sao chép accessToken vào Authorize (bearerJwt).
            Các route web dùng session cùng nguồn. Với form và JSON ghi dữ liệu, mở phiên web hoặc gọi
            GET /chat/session hay GET /tracking/preferences để lấy tên header và token CSRF phù hợp.
            """))
        .components(new Components()
            .addSecuritySchemes(BEARER, new SecurityScheme().type(SecurityScheme.Type.HTTP)
                .scheme("bearer").bearerFormat("JWT")
                .description("Dán accessToken lấy từ API đăng nhập. Swagger UI tự thêm tiền tố Bearer."))
            .addSecuritySchemes(SESSION, new SecurityScheme().type(SecurityScheme.Type.APIKEY)
                .in(SecurityScheme.In.COOKIE).name("JSESSIONID")
                .description("Đăng nhập ở trang web cùng host và cổng. Trình duyệt tự gửi cookie.")));
  }

  @Bean
  OpenApiCustomizer httpExamples() {
    return api -> api.getPaths().forEach((path, item) -> item.readOperationsMap().forEach((method, operation) -> {
      boolean internal = path.startsWith("/staff/") || path.startsWith("/admin/");
      boolean account = path.startsWith("/account/");
      boolean chat = path.startsWith("/chat/");
      boolean tracking = path.startsWith("/tracking/");
      boolean quote = path.endsWith("/quote");

      if (internal || account) {
        operation.addSecurityItem(new SecurityRequirement().addList(SESSION));
        operation.getResponses().addApiResponse("302", new ApiResponse().description("Chuyển tới trang đăng nhập khi chưa có phiên."));
      }
      if (path.equals("/api/auth/login")) {
        springError(operation, 400, "Thiếu username, password hoặc JSON không hợp lệ.", path, "Bad Request");
        json(operation, "401", "Không xác thực được tài khoản nội bộ.",
            Map.of("error", "Tên đăng nhập hoặc mật khẩu không đúng."));
      }
      if (path.startsWith("/api/staff/")) {
        operation.addSecurityItem(new SecurityRequirement().addList(BEARER));
        operation.getResponses().addApiResponse("401", new ApiResponse().description("JWT thiếu, không hợp lệ hoặc hết hạn. Phản hồi không có body."));
      }
      if (internal || account || chat || tracking || quote) {
        springError(operation, 403, "Phiên không đủ quyền hoặc yêu cầu ghi thiếu CSRF.", path, "Forbidden");
      }
      if (quote || (chat || tracking) && method != HttpMethod.GET) {
        operation.addParametersItem(new Parameter().in("header").name("X-CSRF-TOKEN").required(true)
            .description("Token lấy trong cùng phiên web. Dùng tên header thực tế nếu phản hồi trả tên khác.")
            .schema(new StringSchema()));
      }
      if (quote) {
        operation.addParametersItem(new Parameter().in("query").name("voucherCode")
            .description("Mã voucher của tài khoản BUYER.").schema(new StringSchema()));
        operation.addParametersItem(new Parameter().in("query").name("preorderExpectedTotal")
            .description("Tổng tiền món dự kiến, nếu tính trước.").schema(new StringSchema()));
        operation.addParametersItem(new Parameter().in("query").name("preorderQuantities[1]")
            .description("Ví dụ gửi số phần cho món có ID 1. Thay 1 bằng ID lấy từ GET /api/menu.")
            .schema(new IntegerSchema()));
        json(operation, "400", "Dữ liệu hoặc điều kiện báo giá không hợp lệ.", path.startsWith("/account/")
            ? Map.of("field", "voucherCode", "message", "Hãy chọn bàn đang phục vụ.")
            : Map.of("field", "guests", "message", "Số khách phải là số nguyên hợp lệ."));
      }
      if (path.contains("/reservations/") && path.endsWith("/payment-status")) {
        springError(operation, 404, "Không có lượt đặt có thể xem.", path, "Not Found");
      }
      if (path.equals("/chat/messages") || path.equals("/chat/booking-draft")) {
        json(operation, "409", "Lựa chọn hết hiệu lực hoặc bản nháp thiếu thông tin.",
            Map.of("error", path.endsWith("/messages")
                ? "Lựa chọn đã hết hạn. Bạn hãy kiểm tra lại với trợ lý."
                : "Bạn hãy kiểm tra lại ngày, giờ và số khách trước."));
      }
      if (path.equals("/chat/messages")) {
        json(operation, "400", "JSON hoặc tin nhắn không hợp lệ.",
            Map.of("error", "Bạn hãy nhập tin nhắn từ 1 đến 800 ký tự."));
      }
      if (tracking && method == HttpMethod.POST) {
        operation.getResponses().remove("200");
        operation.getResponses().addApiResponse("204", new ApiResponse().description("Đã tiếp nhận."));
        springError(operation, 400, "JSON hoặc dữ liệu tracking không hợp lệ.", path, "Bad Request");
      }
      if (path.endsWith(".csv")) {
        operation.getResponses().addApiResponse("200", new ApiResponse().description("Tệp CSV UTF-8.")
            .content(new Content().addMediaType("text/csv", new MediaType().schema(new StringSchema()))));
        operation.getResponses().addApiResponse("400", new ApiResponse().description("Bộ lọc báo cáo không hợp lệ."));
      }
    }));
  }

  private void springError(Operation operation, int status, String description, String path, String error) {
    json(operation, Integer.toString(status), description, Map.of("status", status, "error", error, "path", path));
  }

  private void json(Operation operation, String status, String description, Object example) {
    operation.getResponses().addApiResponse(status, new ApiResponse().description(description)
        .content(new Content().addMediaType("application/json", new MediaType().example(example))));
  }
}
