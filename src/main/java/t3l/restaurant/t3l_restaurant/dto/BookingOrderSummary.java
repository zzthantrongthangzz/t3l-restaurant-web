package t3l.restaurant.t3l_restaurant.dto;

import java.math.BigDecimal;
import t3l.restaurant.t3l_restaurant.entity.DiningOrder;
import t3l.restaurant.t3l_restaurant.entity.DiningPayment;
import t3l.restaurant.t3l_restaurant.entity.Reservation;
import t3l.restaurant.t3l_restaurant.service.DiningOrderService.OrderView;

public record BookingOrderSummary(DiningOrder order, String status, String statusLabel,
                                  BigDecimal mealTotal, BigDecimal paid, BigDecimal balance) {
  public static BookingOrderSummary of(Reservation booking, DiningOrder order, DiningPayment payment) {
    BigDecimal zero = BigDecimal.ZERO;
    if (order == null) return new BookingOrderSummary(null, "NO_ITEMS", "Chưa đặt món", zero, zero, zero);

    var totals = new OrderView(booking, order, payment);
    var mealTotal = order.getItems().isEmpty() && order.getTotalAmount() != null
        ? order.getTotalAmount().add(order.getVoucherDiscount()) : order.getCurrentTotal();
    if (payment != null || DiningOrder.PAID.equals(order.getStatus())) {
      // Older paid orders may have a finalized total without a separate payment row.
      var paid = payment == null ? totals.getTotal() : payment.getAmount().add(payment.getDepositApplied());
      return new BookingOrderSummary(order, DiningOrder.PAID, "Đã thanh toán", mealTotal, paid, zero);
    }
    if (Reservation.CANCELLED.equals(booking.getStatus()) || Reservation.NO_SHOW.equals(booking.getStatus())) {
      return new BookingOrderSummary(order, DiningOrder.VOID, "Đã hủy đơn", mealTotal, zero, zero);
    }
    if (DiningOrder.VOID.equals(order.getStatus())) {
      return new BookingOrderSummary(order, DiningOrder.VOID, order.getStatusLabel(), mealTotal, zero, zero);
    }
    if (!order.hasItems()) {
      return new BookingOrderSummary(order, "NO_ITEMS", "Chưa đặt món", zero, zero, zero);
    }
    if (DiningOrder.DRAFT.equals(order.getStatus()) && booking.isOpenBooking()) {
      return new BookingOrderSummary(order, "PREORDERED", "Đã đặt món trước", mealTotal, zero, totals.getBalance());
    }
    return new BookingOrderSummary(order, order.getStatus(), order.getStatusLabel(), mealTotal, zero, totals.getBalance());
  }
}
