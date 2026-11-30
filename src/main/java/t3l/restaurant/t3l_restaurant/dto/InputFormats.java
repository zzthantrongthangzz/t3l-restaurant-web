package t3l.restaurant.t3l_restaurant.dto;

public final class InputFormats {
  public static final String PERSON_NAME = "\\p{Zs}*\\p{L}[\\p{L}\\p{M}]*(?:\\p{Zs}+\\p{L}[\\p{L}\\p{M}]*)*\\p{Zs}*";
  public static final String OPTIONAL_PERSON_NAME = "(?:" + PERSON_NAME + "| *)";
  public static final String NAME_MESSAGE = "Họ tên chỉ được gồm chữ cái và khoảng trắng.";

  private static final String DOMAIN_LABEL = "[A-Za-z0-9](?:[A-Za-z0-9\\-]{0,61}[A-Za-z0-9])?";
  public static final String EMAIL = "[^\\s@]+@" + DOMAIN_LABEL + "(?:\\." + DOMAIN_LABEL + ")+";
  public static final String OPTIONAL_EMAIL = "(?:" + EMAIL + ")?";
  public static final String EMAIL_MESSAGE = "Email không đúng định dạng, ví dụ ten@gmail.com.";

  public static final String PHONE = "(?=(?:[^0-9]*[0-9]){8,15}[^0-9]*$)\\+?[0-9\\(\\) .\\-]+";
  public static final String OPTIONAL_PHONE = "(?:" + PHONE + ")?";
  public static final String PHONE_MESSAGE = "Số điện thoại cần có từ 8 đến 15 chữ số.";
  public static final String GUESTS_MESSAGE = "Số khách phải là số nguyên hợp lệ.";

  private InputFormats() {}

  public static Integer parseGuestCount(String input) {
    if (input == null || input.isBlank()) return null;
    String value = input.strip();
    if (!value.matches("[0-9]+")) throw new IllegalArgumentException(GUESTS_MESSAGE);
    return Integer.valueOf(value);
  }
}
