package t3l.restaurant.t3l_restaurant.controller;

import t3l.restaurant.t3l_restaurant.entity.Reservation;

final class ReservationHistoryLink {
  private ReservationHistoryLink() {}

  static String toOrder(Reservation booking, boolean past) {
    String code = booking.getCode();
    return "/account/reservations?" + (past ? "tab=past&" : "") + "booking=" + code + "#booking-" + code;
  }
}
