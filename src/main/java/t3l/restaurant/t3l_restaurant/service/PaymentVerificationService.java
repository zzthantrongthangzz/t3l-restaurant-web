package t3l.restaurant.t3l_restaurant.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import t3l.restaurant.t3l_restaurant.entity.DiningOrder;
import t3l.restaurant.t3l_restaurant.entity.PaymentIntent;
import t3l.restaurant.t3l_restaurant.entity.Reservation;
import t3l.restaurant.t3l_restaurant.entity.SepayTransfer;
import t3l.restaurant.t3l_restaurant.repository.DiningOrderRepository;
import t3l.restaurant.t3l_restaurant.repository.DiningPaymentRepository;
import t3l.restaurant.t3l_restaurant.repository.PaymentIntentRepository;
import t3l.restaurant.t3l_restaurant.repository.ReservationRepository;
import t3l.restaurant.t3l_restaurant.repository.RestaurantTableRepository;
import t3l.restaurant.t3l_restaurant.repository.SepayTransferRepository;
import t3l.restaurant.t3l_restaurant.repository.UserAccountRepository;

@Service
@RequiredArgsConstructor
public class PaymentVerificationService {
  private static final String CLOSED_CODE = "Mã thanh toán đã đóng; cần đối soát giao dịch đến muộn";
  private final PaymentIntentRepository intents;
  private final ReservationRepository reservations;
  private final RestaurantTableRepository tables;
  private final DiningOrderRepository orders;
  private final SepayTransferRepository transfers;
  private final ReservationService bookings;
  private final EmployeeActivityService activity;
  private final SepayProperties properties;
  private final ReservationSchedule schedule;
  private final DiningOrderSettlement settlement;
  private final DiningPaymentRepository payments;
  private final UserAccountRepository accounts;

  public record Incoming(String id, String reference, String account, String direction, BigDecimal amountIn,
                         BigDecimal amountOut, String content, LocalDateTime transactionAt) {}

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void process(Long intentId, Incoming incoming, boolean demo) {
    process(intentId, incoming, demo, false);
  }

  private void process(Long intentId, Incoming incoming, boolean demo, boolean simulation) {
    if (incoming == null || incoming.id() == null || incoming.id().isBlank() || incoming.transactionAt() == null) return;
    Long reservationId = intents.findReservationId(intentId)
        .orElseThrow(() -> new BookingException(null, "Không tìm thấy yêu cầu thanh toán."));
    // Keep the same lock order as allocation, deposit expiry and checkout.
    tables.lockInventory();
    Reservation booking = reservations.lockById(reservationId).orElse(null);
    PaymentIntent intent = intents.lockById(intentId)
        .orElseThrow(() -> new BookingException(null, "Không tìm thấy yêu cầu thanh toán."));
    if (!belongsToIntent(intent, incoming, demo || simulation) || alreadyRecorded(incoming.id())) return;

    var order = intent.getOrderId() == null ? null : orders.findById(intent.getOrderId()).orElse(null);
    String reason = reviewReason(intent, incoming, demo, booking, order);
    String transactionId = demo ? "DEMO-" + intentId + "-" + UUID.randomUUID() : incoming.id();
    transfers.saveAndFlush(new SepayTransfer(intent, transactionId, incoming.reference(), incoming.amountIn(),
        incoming.transactionAt(), reason));
    if (reason != null) {
      if (!PaymentIntent.REVIEW_REQUIRED.equals(intent.getStatus()) && !PaymentIntent.CLOSED.equals(intent.getStatus())) {
        intent.requireReview(transactionId, incoming.reference(), incoming.account(), incoming.content(),
            incoming.transactionAt(), reason, demo);
      }
      return;
    }
    // Retain an earlier review on databases upgraded locally by Hibernate without the SQL backfill.
    if (intent.awaitsCorrectAmount() && intent.getProviderTransactionId() != null
        && !transfers.existsByProviderTransactionId(intent.getProviderTransactionId())) {
      transfers.save(new SepayTransfer(intent, intent.getProviderTransactionId(), intent.getProviderReference(),
          null, intent.getTransactionAt(), intent.getReviewReason()));
    }
    intent.markReceived(transactionId, incoming.reference(), incoming.account(), incoming.content(),
        incoming.transactionAt(), now(), demo);
    if (order != null && booking != null && booking.getServiceShift() != null && !demo && !simulation) {
      completeInvoice(order, booking, intent, incoming);
    }
  }

  private void completeInvoice(DiningOrder order, Reservation booking, PaymentIntent intent, Incoming incoming) {
    var shift = booking.getServiceShift();
    accounts.lockById(shift.getEmployee().getId());
    var applied = booking.getAvailableDeposit().min(order.getTotalAmount());
    var completedAt = now();
    settlement.complete(order, shift, "TRANSFER", incoming.id(), applied, "SePay", incoming.transactionAt(), completedAt);
    intent.markApplied(completedAt);
    activity.recordSePayInvoice(order.getId(), order.getInvoiceNumber(),
        "Thu " + intent.getAmount().toPlainString() + " đ · Khấu trừ cọc " + applied.toPlainString() + " đ");
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public PaymentIntent simulateDepositAsPaid(String paymentCode) {
    return simulateAsPaid(paymentCode, PaymentIntent.DEPOSIT);
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public PaymentIntent simulateInvoiceAsPaid(String paymentCode) {
    return simulateAsPaid(paymentCode, PaymentIntent.INVOICE);
  }

  private PaymentIntent simulateAsPaid(String paymentCode, String expectedType) {
    if (!properties.demoAllowed()) throw new org.springframework.web.server.ResponseStatusException(
        org.springframework.http.HttpStatus.NOT_FOUND);
    PaymentIntent intent = intents.findByPaymentCode(paymentCode)
        .orElseThrow(() -> new BookingException(null, "Không tìm thấy yêu cầu thanh toán."));
    if (!expectedType.equals(intent.getPaymentType())) {
      throw new BookingException(null, "Yêu cầu thanh toán không đúng loại.");
    }
    var now = now();
    var incoming = new Incoming("SIM-" + intent.getId(), "SIM-" + intent.getPaymentCode(), properties.bankAccount(),
        "in", intent.getAmount(), BigDecimal.ZERO, intent.getPaymentCode(), now);
    process(intent.getId(), incoming, false, true);
    return intents.findByPaymentCode(paymentCode).orElseThrow();
  }

  @Transactional(readOnly = true)
  public List<SepayTransfer> reviews(Long reservationId, String type) {
    return transfers.reviews(reservationId, type, PageRequest.of(0, 30));
  }

  @PreAuthorize("hasAnyRole('STAFF', 'ADMIN') and #actor == authentication.name")
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void resolveReview(Long reservationId, String type, Long transferId, String note, String actor) {
    String resolution = note.strip();
    if (resolution.isEmpty() || resolution.length() > 300) {
      throw new BookingException(null, "Nhập kết quả đối soát từ 1 đến 300 ký tự.");
    }
    var transfer = transfers.lockReview(transferId, reservationId, type)
        .orElseThrow(() -> new BookingException(null, "Không tìm thấy giao dịch cần đối soát."));
    if (transfer.getResolvedAt() != null) return;
    transfer.resolve(now(), actor, resolution);
    activity.record("Đối soát SePay", "PAYMENT_INTENT", transfer.getIntent().getId(),
        transfer.getIntent().getPaymentCode(), "Đã ghi nhận kết quả đối soát giao dịch #" + transferId + ".");
  }

  private boolean alreadyRecorded(String id) {
    return transfers.existsByProviderTransactionId(id) || intents.existsByProviderTransactionId(id);
  }

  private boolean belongsToIntent(PaymentIntent intent, Incoming transaction, boolean demo) {
    return normalize(transaction.content()).contains(normalize(intent.getPaymentCode()))
        && (demo || !digits(properties.bankAccount()).isEmpty()
            && digits(transaction.account()).equals(digits(properties.bankAccount())))
        && "in".equalsIgnoreCase(transaction.direction()) && transaction.amountIn() != null
        && transaction.amountIn().signum() > 0 && transaction.amountOut() != null && transaction.amountOut().signum() == 0;
  }

  private String reviewReason(PaymentIntent intent, Incoming transaction, boolean demo,
      Reservation booking, DiningOrder order) {
    if (PaymentIntent.RECEIVED.equals(intent.getStatus()) || PaymentIntent.APPLIED.equals(intent.getStatus())) {
      return "Mã thanh toán đã ghi nhận một giao dịch khác";
    }
    if (PaymentIntent.CLOSED.equals(intent.getStatus())) return CLOSED_CODE;
    if (PaymentIntent.REVIEW_REQUIRED.equals(intent.getStatus())
        && (!intent.awaitsCorrectAmount() || !isLatestIntent(intent))) return CLOSED_CODE;
    if (transaction.transactionAt().isBefore(intent.getCreatedAt().minusMinutes(2))) return "Giao dịch phát sinh trước khi tạo QR";
    if (transaction.transactionAt().isAfter(intent.getExpiresAt())) return "Giao dịch đến sau hạn thanh toán";
    if (transaction.amountIn().compareTo(intent.getAmount()) != 0) return PaymentIntent.AMOUNT_MISMATCH;
    if (PaymentIntent.DEPOSIT.equals(intent.getPaymentType()) && !bookings.receiveVerifiedDeposit(intent.getReservationId(),
        intent.getAmount(), transaction.reference(), transaction.transactionAt(), demo)) {
      return "Bàn đã giải phóng hoặc lượt đặt không còn chờ khoản cọc này";
    }
    if (PaymentIntent.INVOICE.equals(intent.getPaymentType())) {
      if (!invoiceStillPayable(intent, booking, order)) return "Hóa đơn đã thay đổi trạng thái hoặc số tiền cần thanh toán";
      if (payments.existsByTransferReference(transaction.id())) return "Mã giao dịch đã ghi nhận cho hóa đơn khác";
    }
    return null;
  }

  private boolean isLatestIntent(PaymentIntent intent) {
    var latest = PaymentIntent.DEPOSIT.equals(intent.getPaymentType())
        ? intents.findFirstByPaymentTypeAndReservationIdOrderByIdDesc(PaymentIntent.DEPOSIT, intent.getReservationId())
        : intents.findFirstByPaymentTypeAndOrderIdOrderByIdDesc(PaymentIntent.INVOICE, intent.getOrderId());
    return latest.filter(current -> Objects.equals(current.getId(), intent.getId())).isPresent();
  }

  private boolean invoiceStillPayable(PaymentIntent intent, Reservation booking, DiningOrder order) {
    if (order == null || booking == null || !DiningOrder.FINALIZED.equals(order.getStatus())
        || !Reservation.SEATED.equals(booking.getStatus()) || !order.getReservation().getId().equals(booking.getId())) return false;
    BigDecimal due = order.getTotalAmount().subtract(booking.getAvailableDeposit().min(order.getTotalAmount()));
    return due.compareTo(intent.getAmount()) == 0;
  }

  private String normalize(String value) {
    return value == null ? "" : value.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
  }

  private String digits(String value) { return value == null ? "" : value.replaceAll("\\D", ""); }

  private LocalDateTime now() { return LocalDateTime.now(schedule.getClock()); }
}
