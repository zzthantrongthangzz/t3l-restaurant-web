package t3l.restaurant.t3l_restaurant.dto;

import jakarta.validation.constraints.*;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ReservationLookupForm {
  @NotBlank(message = "Vui lòng nhập số điện thoại đã đặt bàn.")
  @Size(max = 30, message = "Số điện thoại không hợp lệ.")
  @Pattern(regexp = InputFormats.PHONE,
      message = "Số điện thoại không hợp lệ.")
  private String phone;

  public void setPhone(String phone) {
    this.phone = phone == null ? null : phone.strip();
  }
}
