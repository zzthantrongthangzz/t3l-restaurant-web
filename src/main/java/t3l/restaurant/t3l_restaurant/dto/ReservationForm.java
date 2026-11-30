package t3l.restaurant.t3l_restaurant.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import lombok.Getter;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;
import t3l.restaurant.t3l_restaurant.entity.TableKind;

@Getter
@Setter
public class ReservationForm extends PreorderForm {
  public interface EnteredName {}

  private java.util.List<Long> preorderDishIds = new java.util.ArrayList<>();
  @NotBlank(message = "Vui lòng nhập họ tên.")
  @Size(max = 120, message = "Họ tên không vượt quá 120 ký tự.")
  @Pattern(regexp = InputFormats.OPTIONAL_PERSON_NAME, message = InputFormats.NAME_MESSAGE, groups = EnteredName.class)
  private String guestName;

  @NotBlank(message = "Vui lòng nhập số điện thoại.")
  @Size(max = 30, message = "Số điện thoại không hợp lệ.")
  @Pattern(regexp = InputFormats.PHONE, message = InputFormats.PHONE_MESSAGE)
  private String guestPhone;

  @Email(regexp = InputFormats.OPTIONAL_EMAIL, message = InputFormats.EMAIL_MESSAGE)
  @Size(max = 254, message = "Email không vượt quá 254 ký tự.")
  private String guestEmail;

  @Size(max = 40, message = "Khu vực ưu tiên không hợp lệ.")
  private String preferredArea;

  private TableKind preferredKind;
  @PositiveOrZero @Digits(integer = 16, fraction = 0)
  private BigDecimal expectedDeposit;

  private Long tableId;

  @NotNull(message = "Vui lòng chọn ngày đến.")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
  private LocalDate date;
  @NotNull(message = "Vui lòng chọn giờ đến.")
  @DateTimeFormat(iso = DateTimeFormat.ISO.TIME)
  private LocalTime time;

  @NotNull(message = "Vui lòng chọn số khách.")
  @Min(value = 1, message = "Số khách phải từ 1 người.")
  @Max(value = TableKind.MAX_CAPACITY, message = "Mỗi yêu cầu nhận tối đa {value} khách.")
  private Integer guests;

  @Size(max = 500, message = "Ghi chú không vượt quá 500 ký tự.")
  private String note;

  @AssertTrue(message = "Vui lòng đồng ý với chính sách đặt bàn và quyền riêng tư.")
  private boolean consentAccepted;
}
