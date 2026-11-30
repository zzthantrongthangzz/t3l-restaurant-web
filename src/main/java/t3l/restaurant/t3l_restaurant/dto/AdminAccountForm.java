package t3l.restaurant.t3l_restaurant.dto;

import jakarta.validation.constraints.*;
import lombok.Getter;
import lombok.Setter;

@Getter @Setter
public class AdminAccountForm {
  @Size(max = 80) private String username;
  @NotBlank(message = "Vui lòng nhập họ và tên.")
  @Size(max = 120, message = "Họ và tên không vượt quá 120 ký tự.")
  @Pattern(regexp = InputFormats.OPTIONAL_PERSON_NAME, message = InputFormats.NAME_MESSAGE)
  private String fullName;

  @Email(regexp = InputFormats.OPTIONAL_EMAIL, message = InputFormats.EMAIL_MESSAGE)
  @Size(max = 254, message = "Email không vượt quá 254 ký tự.")
  private String email;

  @Size(max = 30, message = "Số điện thoại không vượt quá 30 ký tự.")
  @Pattern(regexp = InputFormats.OPTIONAL_PHONE, message = InputFormats.PHONE_MESSAGE)
  private String phone;
  @Size(max = 72) private String password;
  @NotBlank private String role = "STAFF";
  private boolean enabled = true;
}
