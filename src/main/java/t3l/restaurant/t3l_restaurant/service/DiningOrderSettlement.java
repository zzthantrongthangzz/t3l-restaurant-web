package t3l.restaurant.t3l_restaurant.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import t3l.restaurant.t3l_restaurant.entity.DiningOrder;
import t3l.restaurant.t3l_restaurant.entity.DiningPayment;
import t3l.restaurant.t3l_restaurant.entity.PaymentIntent;
import t3l.restaurant.t3l_restaurant.entity.Reservation;
import t3l.restaurant.t3l_restaurant.entity.ReservationEmail;
import t3l.restaurant.t3l_restaurant.entity.StaffShift;
import t3l.restaurant.t3l_restaurant.repository.DiningPaymentRepository;
import t3l.restaurant.t3l_restaurant.repository.PaymentIntentRepository;

@Service
@RequiredArgsConstructor
class DiningOrderSettlement {
  private final DiningPaymentRepository payments;
  private final PaymentIntentRepository intents;
  private final ReservationService bookings;
  private final VoucherService vouchers;
  private final ReservationEmailQueue emails;

  // The callers hold the inventory and reservation locks throughout settlement.
  void complete(DiningOrder order, StaffShift shift, String method, String reference, BigDecimal applied,
      String actor, LocalDateTime paidAt, LocalDateTime completedAt) {
    var booking = order.getReservation();
    payments.saveAndFlush(new DiningPayment(order, shift, method, reference, applied, actor, paidAt));
    booking.settleDeposit(applied, completedAt);
    if (applied.signum() > 0) {
      intents.findFirstByPaymentTypeAndReservationIdOrderByIdDesc(PaymentIntent.DEPOSIT, booking.getId())
          .filter(intent -> PaymentIntent.RECEIVED.equals(intent.getStatus()))
          .ifPresent(intent -> intent.markApplied(completedAt));
    }
    vouchers.consume(order, false);
    order.markPaid();
    bookings.finishService(booking, actor, completedAt);
    if (applied.signum() > 0) {
      var balance = order.getTotalAmount().subtract(applied);
      emails.enqueue(booking, ReservationEmail.Kind.DEPOSIT_APPLIED, null,
          "Đã khấu trừ " + applied.toPlainString() + " đ, thu thêm " + balance.toPlainString() + " đ.");
    }
  }

  void refundExcess(DiningPayment payment, Reservation booking, StaffShift shift, BigDecimal amount, String actor, LocalDateTime now) {
    payment.recordCashRefund(shift, amount, actor, now);
    bookings.completeDepositRefund(booking, amount, actor, true);
  }
}
