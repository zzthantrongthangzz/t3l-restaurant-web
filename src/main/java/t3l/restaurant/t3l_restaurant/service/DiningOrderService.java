package t3l.restaurant.t3l_restaurant.service;

import java.time.LocalDateTime;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import t3l.restaurant.t3l_restaurant.entity.DiningOrder;
import t3l.restaurant.t3l_restaurant.entity.DiningOrderItem;
import t3l.restaurant.t3l_restaurant.entity.DiningPayment;
import t3l.restaurant.t3l_restaurant.entity.Dish;
import t3l.restaurant.t3l_restaurant.entity.PaymentIntent;
import t3l.restaurant.t3l_restaurant.entity.Reservation;
import t3l.restaurant.t3l_restaurant.repository.DiningOrderRepository;
import t3l.restaurant.t3l_restaurant.repository.DiningPaymentRepository;
import t3l.restaurant.t3l_restaurant.repository.DishRepository;
import t3l.restaurant.t3l_restaurant.repository.ReservationRepository;
import t3l.restaurant.t3l_restaurant.repository.RestaurantTableRepository;
import t3l.restaurant.t3l_restaurant.repository.PaymentIntentRepository;

@Service
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('STAFF', 'ADMIN')")
public class DiningOrderService {
  private final ReservationRepository reservations;
  private final RestaurantTableRepository tables;
  private final DiningOrderRepository orders;
  private final DiningPaymentRepository payments;
  private final DishRepository dishes;
  private final StaffShiftService shifts;
  private final ReservationSchedule schedule;
  private final PaymentIntentRepository paymentIntents;
  private final DiningOrderSettlement settlement;
  private final PaymentReferences references;
  private final PaymentIntentService qrPayments;
  private final VoucherService vouchers;
  private final EmployeeActivityService activity;

  public record OrderView(Reservation booking, DiningOrder order, DiningPayment payment, String receiptEmployee) {
    public OrderView(Reservation booking, DiningOrder order, DiningPayment payment) {
      this(booking, order, payment, order == null ? "" : order.getOpenedBy());
    }
    public BigDecimal getTotal() { return orderTotal(order); }
    public BigDecimal getDepositApplied() { return payment == null ? booking.getAvailableDeposit().min(getTotal()) : payment.getDepositApplied(); }
    public BigDecimal getBalance() { return payment == null ? getTotal().subtract(getDepositApplied()) : BigDecimal.ZERO; }
    public BigDecimal getExcess() {
      return payment == null ? booking.getAvailableDeposit().subtract(getDepositApplied()) : booking.getRefundRemaining();
    }
    public boolean isPosRefundPending() { return pendingCashRefund(booking, order, payment); }
  }
  public record ServingTable(Reservation booking, DiningOrder order) {
    public String getStatus() { return order == null ? Reservation.SEATED : order.getStatus(); }
    public String getStatusLabel() { return order == null ? "Chưa mở đơn" : order.getStatusLabel(); }
    public int getItemCount() { return order == null ? 0 : order.getItemCount(); }
    public BigDecimal getTotal() { return orderTotal(order); }
  }

  private static BigDecimal orderTotal(DiningOrder order) {
    if (order == null) return BigDecimal.ZERO;
    return order.getTotalAmount() == null ? order.getNetTotal() : order.getTotalAmount();
  }

  @Transactional(readOnly = true)
  public List<ServingTable> servingTables() {
    var serving = reservations.findByStatusInAndTableIsNotNull(List.of(Reservation.SEATED));
    if (serving.isEmpty()) return List.of();
    var openOrders = orders.findWithItemsByReservation_IdIn(serving.stream().map(Reservation::getId).toList()).stream()
        .collect(Collectors.toMap(order -> order.getReservation().getId(), Function.identity()));
    return serving.stream().sorted(Comparator.comparing(Reservation::getStartsAt))
        .map(booking -> new ServingTable(booking, openOrders.get(booking.getId()))).toList();
  }

  @Transactional(readOnly = true)
  public OrderView view(Long reservationId) {
    Reservation booking = reservations.findOneById(reservationId).orElse(null);
    if (booking == null) return null;
    DiningOrder order = orders.findByReservation_Id(reservationId).orElse(null);
    DiningPayment payment = order == null ? null : payments.findByOrder_Id(order.getId()).orElse(null);
    String employee = order == null ? "" : order.getOpenedBy();
    if ("CUSTOMER".equals(employee)) {
      employee = booking.getServiceShift() == null ? ""
          : booking.getServiceShift().getEmployee().getUsername();
    }
    return new OrderView(booking, order, payment, employee);
  }

  @PreAuthorize("hasAnyRole('STAFF', 'ADMIN') and #actor == authentication.name")
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void open(Long reservationId, String actor) {
    Reservation booking = lockBooking(reservationId);
    requireSeated(booking);
    openIfMissing(booking, actor);
  }

  private DiningOrder openIfMissing(Reservation booking, String actor) {
    return orders.findByReservation_Id(booking.getId()).orElseGet(() -> {
      DiningOrder opened = orders.saveAndFlush(new DiningOrder(booking, actor, now()));
      activity.record("Mở hóa đơn", "DINING_ORDER", opened.getId(), opened.getInvoiceNumber(), null);
      return opened;
    });
  }

  @PreAuthorize("hasAnyRole('STAFF', 'ADMIN') and #actor == authentication.name")
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void addItemOpeningOrder(Long reservationId, Long dishId, int quantity, BigDecimal expectedUnitPrice, String actor) {
    Reservation booking = lockBooking(reservationId);
    requireSeated(booking);
    addItem(requireDraft(openIfMissing(booking, actor)), dishId, quantity, expectedUnitPrice);
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void addItem(Long reservationId, Long dishId, int quantity, BigDecimal expectedUnitPrice) {
    addItem(draft(reservationId), dishId, quantity, expectedUnitPrice);
  }

  private void addItem(DiningOrder order, Long dishId, int quantity, BigDecimal expectedUnitPrice) {
    validateQuantity(quantity);
    Dish dish = sellableDish(dishId);
    if (expectedUnitPrice != null && expectedUnitPrice.compareTo(dish.getPrice()) != 0) {
      throw new BookingException(null, "Giá món đã thay đổi. Vui lòng xem lại giá trong thực đơn rồi thêm món.");
    }
    order.addItem(dish, quantity);
    vouchers.reprice(order,order.getCurrentTotal());
    activity.record("Thêm món vào hóa đơn", "DINING_ORDER", order.getId(), order.getInvoiceNumber(),
        dish.getName() + " × " + quantity + " · Tổng tạm tính " + order.getCurrentTotal().toPlainString() + " đ");
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public boolean adjustItem(Long reservationId, Long itemId, Integer quantity, Integer delta, boolean cancel) {
    DiningOrder order = draft(reservationId);
    DiningOrderItem item = order.getItems().stream().filter(line -> line.getId().equals(itemId)).findFirst()
        .orElseThrow(() -> new BookingException(null, "Không tìm thấy món trong hóa đơn này."));
    int addedPortions = 0;
    if (cancel) item.cancel();
    else {
      if (item.isCancelled()) throw new BookingException(null, "Món này đã bị hủy.");
      if (delta != null) {
        if (quantity != null || (delta != -1 && delta != 1)) {
          throw new BookingException(null, "Thao tác đổi số lượng không hợp lệ.");
        }
        quantity = item.getQuantity() + delta;
      }
      validateQuantity(quantity);
      int increase = quantity - item.getQuantity();
      if (increase > 0) {
        Dish dish = sellableDish(item.getDishId());
        if (item.getUnitPrice().compareTo(dish.getPrice()) != 0) {
          throw new BookingException(null, "Món đã đổi giá. Hãy gọi thêm từ thực đơn để áp dụng giá mới cho phần thêm.");
        }
        if (item.isPreordered()) {
          order.addItem(dish, increase, item.getNote());
          addedPortions = increase;
        }
      }
      if (addedPortions == 0) item.changeQuantity(quantity);
    }
    boolean voucherChanged = vouchers.reprice(order,order.getCurrentTotal());
    if (addedPortions > 0) {
      activity.record("Thêm món vào hóa đơn", "DINING_ORDER", order.getId(), order.getInvoiceNumber(),
          item.getDishName() + " × " + addedPortions + " · Gọi thêm trong lúc phục vụ");
    } else {
      activity.record(cancel ? "Hủy món khỏi hóa đơn" : "Đổi số lượng món", "DINING_ORDER_ITEM", item.getId(),
          order.getInvoiceNumber(), item.getDishName() + (cancel ? " · Đã hủy" : " · Số lượng " + quantity));
    }
    return voucherChanged;
  }

  private Dish sellableDish(Long dishId) {
    return dishes.findSellable(dishId).orElseThrow(() -> new BookingException(null, "Món không còn được bán."));
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void note(Long reservationId, Long itemId, String note) {
    var order = draft(reservationId);
    var item = order.getItems().stream().filter(line -> line.getId().equals(itemId)).findFirst()
        .orElseThrow(() -> new BookingException(null, "Không tìm thấy món trong hóa đơn này."));
    if (item.isCancelled()) throw new BookingException(null, "Món này đã bị hủy.");
    item.changeNote(note);
    activity.record("Cập nhật ghi chú món", "DINING_ORDER_ITEM", item.getId(), order.getInvoiceNumber(), item.getDishName());
  }

  @Transactional(isolation=Isolation.READ_COMMITTED)
  public void voucher(Long reservationId, String code, String operation, boolean pos) {
    Reservation booking=lockBooking(reservationId);
    requireSeated(booking);
    DiningOrder order=requireOrder(reservationId);
    if (!List.of(DiningOrder.DRAFT,DiningOrder.FINALIZED).contains(order.getStatus()) || payments.findByOrder_Id(order.getId()).isPresent())
      throw new BookingException("voucherCode","Hóa đơn đã đóng hoặc đã thanh toán.");
    if (!List.of("apply","replace","remove").contains(operation))
      throw new BookingException("voucherCode","Thao tác voucher không hợp lệ.");
    if ("apply".equals(operation) && order.getVoucherCode()!=null)
      throw new BookingException("voucherCode","Hóa đơn đã giữ một voucher. Chọn thay mã hoặc gỡ mã hiện tại.");
    if (!"remove".equals(operation) && (code==null || code.isBlank()))
      throw new BookingException("voucherCode","Hãy nhập mã voucher.");
    if (!pos) vouchers.guardInvoice(order);
    String previousCode = order.getVoucherCode();
    vouchers.change(order,booking,"remove".equals(operation) ? "" : code,order.getCurrentTotal());
    if (DiningOrder.FINALIZED.equals(order.getStatus())) {
      order.finalizeOrder(now());
      if (pos) qrPayments.replaceAfterReprice(booking, order);
    }
    String action = "remove".equals(operation) ? "Gỡ voucher hóa đơn"
        : previousCode == null ? "Áp dụng voucher hóa đơn" : "Thay voucher hóa đơn";
    activity.record(action, "DINING_ORDER", order.getId(), order.getInvoiceNumber(),
        "Mã voucher: " + (order.getVoucherCode() == null ? "đã gỡ" : order.getVoucherCode())
            + " · Giảm " + order.getVoucherDiscount().toPlainString() + " đ");
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void finalizeOrder(Long reservationId, boolean pos) {
    Reservation booking = lockBooking(reservationId);
    requireSeated(booking);
    DiningOrder order = requireOrder(reservationId);
    if (DiningOrder.FINALIZED.equals(order.getStatus()) || DiningOrder.PAID.equals(order.getStatus())) return;
    if (!DiningOrder.DRAFT.equals(order.getStatus()) || !order.hasItems()) {
      throw new BookingException(null, "Thêm ít nhất một món trước khi chốt hóa đơn.");
    }
    if (order.getCurrentTotal().precision() > 16) throw new BookingException(null, "Tổng hóa đơn vượt giới hạn.");
    order.finalizeOrder(now());
    if (pos) qrPayments.issueLiveInvoiceIfDue(booking, order);
    activity.record("Chốt hóa đơn", "DINING_ORDER", order.getId(), order.getInvoiceNumber(),
        "Tổng hóa đơn " + order.getTotalAmount().toPlainString() + " đ");
  }

  @PreAuthorize("hasAnyRole('STAFF', 'ADMIN') and #actor == authentication.name")
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void collect(Long reservationId, String method, String reference, boolean received,
      BigDecimal tendered, BigDecimal expectedBalance, boolean pos, String actor) {
    if (!received) throw new BookingException(null, "Hãy xác nhận đã thực nhận tiền trước khi ghi thanh toán.");
    boolean transfer = "TRANSFER".equals(method);
    if (transfer && (pos || qrPayments.usesQr())) {
      throw new BookingException(null, "Chỉ ghi nhận chuyển khoản đã được SePay xác minh.");
    }
    if (!transfer) requireManualPaymentMethod(method);
    String transferReference = transfer ? references.normalize(reference, 1) : null;
    tables.lockInventory();
    Reservation booking = lockBooking(reservationId);
    DiningOrder order = requireOrder(reservationId);
    if (DiningOrder.PAID.equals(order.getStatus())) {
      DiningPayment previous = payments.findByOrder_Id(order.getId()).orElseThrow();
      if (method.equals(previous.getPaymentMethod()) && Objects.equals(transferReference, previous.getTransferReference())) return;
      throw new BookingException(null, "Hóa đơn đã được thanh toán.");
    }
    requireSeated(booking);
    if (!DiningOrder.FINALIZED.equals(order.getStatus())) throw new BookingException(null, "Hãy chốt hóa đơn trước khi thu tiền.");
    var invoiceQr = paymentIntents.findFirstByPaymentTypeAndOrderIdOrderByIdDesc(PaymentIntent.INVOICE, order.getId())
        .orElse(null);
    String blocked = qrPayments.invoiceManualBlockReason(invoiceQr);
    if (!blocked.isEmpty()) throw new BookingException(null, blocked);
    var applied = booking.getAvailableDeposit().min(order.getTotalAmount());
    var balance = order.getTotalAmount().subtract(applied);
    if (expectedBalance != null && expectedBalance.compareTo(balance) != 0) {
      throw new BookingException(null, "Số tiền cần thu đã thay đổi. Vui lòng kiểm tra lại hóa đơn.");
    }
    boolean covered = balance.signum() == 0;
    if (covered != "DEPOSIT".equals(method)) {
      throw new BookingException(null, covered ? "Hóa đơn không còn số tiền cần thu."
          : "Hóa đơn còn số tiền cần thu.");
    }
    if ("CASH".equals(method) && (pos || tendered != null)
        && (tendered == null || tendered.stripTrailingZeros().scale() > 0
            || tendered.compareTo(BigDecimal.TEN.pow(16)) >= 0 || tendered.compareTo(balance) < 0)) {
      throw new BookingException(null, "Tiền khách đưa phải là số nguyên đồng và ít nhất bằng số tiền cần thu.");
    }
    var shift = shifts.requireOpenShiftForUpdate(actor);
    if (transfer) references.claim(transferReference, "INVOICE", order.getId());
    var paidAt = now();
    if (invoiceQr != null) invoiceQr.close();
    settlement.complete(order, shift, method, transferReference, applied, actor, paidAt, paidAt);
    String cashDetail = "CASH".equals(method) && tendered != null
        ? " · Khách đưa " + tendered.toPlainString() + " đ · Tiền thối " + tendered.subtract(balance).toPlainString() + " đ"
        : "";
    activity.record("Xác nhận thanh toán hóa đơn", "DINING_ORDER", order.getId(), order.getInvoiceNumber(),
        "Phương thức " + method + " · Thu " + balance.toPlainString()
            + " đ · Khấu trừ cọc " + applied.toPlainString() + " đ" + cashDetail);
  }

  @PreAuthorize("hasAnyRole('STAFF', 'ADMIN') and #actor == authentication.name")
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void collectVerifiedTransfer(Long reservationId, String paymentCode, boolean pos, String actor) {
    if (paymentCode == null || paymentCode.isBlank()) {
      throw new BookingException(null, "Hãy chọn mã thanh toán đã được xác minh.");
    }
    tables.lockInventory();
    Reservation booking = lockBooking(reservationId);
    DiningOrder order = requireOrder(reservationId);
    if (DiningOrder.PAID.equals(order.getStatus())) throw new BookingException(null, "Hóa đơn đã được thanh toán.");
    requireSeated(booking);
    if (!DiningOrder.FINALIZED.equals(order.getStatus())) throw new BookingException(null, "Hãy chốt hóa đơn trước khi thu tiền.");
    PaymentIntent intent = paymentIntents.findByPaymentCode(paymentCode)
        .flatMap(found -> paymentIntents.lockById(found.getId()))
        .orElseThrow(() -> new BookingException(null, "Không tìm thấy mã thanh toán cho hóa đơn này."));
    if (!PaymentIntent.INVOICE.equals(intent.getPaymentType()) || !PaymentIntent.RECEIVED.equals(intent.getStatus())
        || !Objects.equals(intent.getReservationId(), reservationId) || !Objects.equals(intent.getOrderId(), order.getId())) {
      throw new BookingException(null, "SePay chưa xác minh giao dịch cho hóa đơn này.");
    }
    if (pos && (intent.isDemo() || Objects.toString(intent.getProviderTransactionId(), "").startsWith("SIM-"))) {
      throw new BookingException(null, "Giao dịch cần được xác minh qua SePay.");
    }
    BigDecimal applied = booking.getAvailableDeposit().min(order.getTotalAmount());
    BigDecimal balance = order.getTotalAmount().subtract(applied);
    if (balance.signum() <= 0 || balance.compareTo(intent.getAmount()) != 0) {
      throw new BookingException(null, "Số tiền cần thanh toán đã thay đổi. Hãy tạo lại mã QR.");
    }
    var shift = shifts.requireOpenShiftForUpdate(actor);
    String reference = intent.getProviderTransactionId();
    if (reference == null || payments.existsByTransferReference(reference)) {
      throw new BookingException(null, "Giao dịch này đã được ghi nhận cho một hóa đơn khác.");
    }
    var completedAt = now();
    settlement.complete(order, shift, "TRANSFER", reference, applied, actor, completedAt, completedAt);
    intent.markApplied(completedAt);
    activity.record("Xác nhận chuyển khoản hóa đơn", "DINING_ORDER", order.getId(), order.getInvoiceNumber(),
        "Thu " + balance.toPlainString() + " đ · Khấu trừ cọc " + applied.toPlainString() + " đ");
  }

  private void requireManualPaymentMethod(String method) {
    if ("CASH".equals(method) || "DEPOSIT".equals(method)) return;
    throw new BookingException(null, "Phương thức thanh toán không hợp lệ.");
  }

  private static boolean pendingCashRefund(Reservation booking, DiningOrder order, DiningPayment payment) {
    return payment != null && DiningOrder.PAID.equals(order.getStatus()) && payment.getCashRefundedAt() == null
        && Reservation.COMPLETED.equals(booking.getStatus()) && "REFUND_PENDING".equals(booking.getDepositStatus())
        && payment.getAmount().signum() == 0
        && booking.getRefundRemaining().signum() > 0
        && booking.getRefundRemaining().compareTo(booking.getDepositPaid().subtract(payment.getDepositApplied())) == 0;
  }

  @PreAuthorize("hasAnyRole('STAFF', 'ADMIN') and #actor == authentication.name")
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void refundExcessCash(Long reservationId, String actor) {
    var booking = lockBooking(reservationId);
    var order = requireOrder(reservationId);
    var payment = payments.findByOrder_Id(order.getId()).orElse(null);
    if (payment != null && payment.getCashRefundedAt() != null) {
      throw new BookingException(null, "Khoản cọc dư của hóa đơn này đã được hoàn tiền mặt.");
    }
    if (!pendingCashRefund(booking, order, payment)) {
      throw new BookingException(null, "Hóa đơn này không có khoản cọc dư chờ hoàn tại POS.");
    }
    var shift = shifts.requireOpenShiftForUpdate(actor);
    var due = booking.getRefundRemaining();
    settlement.refundExcess(payment, booking, shift, due, actor, now());
    activity.record("Hoàn cọc dư bằng tiền mặt", "DINING_ORDER", order.getId(), order.getInvoiceNumber(),
        "Chi " + due.toPlainString() + " đ · Ca #" + shift.getId());
  }

  private DiningOrder draft(Long reservationId) {
    requireSeated(lockBooking(reservationId));
    return requireDraft(requireOrder(reservationId));
  }

  private DiningOrder requireDraft(DiningOrder order) {
    if (!DiningOrder.DRAFT.equals(order.getStatus())) throw new BookingException(null, "Hóa đơn đã chốt và không thể sửa món.");
    return order;
  }

  private DiningOrder requireOrder(Long reservationId) {
    return orders.findByReservation_Id(reservationId)
        .orElseThrow(() -> new BookingException(null, "Chưa mở hóa đơn cho lượt phục vụ này."));
  }

  private Reservation lockBooking(Long reservationId) {
    // All order writers acquire the reservation row first, as do table moves and completion.
    return reservations.lockById(reservationId).orElseThrow(() -> new BookingException(null, "Không tìm thấy lượt đặt bàn."));
  }

  private void requireSeated(Reservation booking) {
    if (!Reservation.SEATED.equals(booking.getStatus())) throw new BookingException(null, "Chỉ gọi món hoặc thu tiền cho lượt đang phục vụ.");
  }

  private void validateQuantity(Integer quantity) {
    if (quantity == null || quantity < 1 || quantity > 100) throw new BookingException(null, "Số lượng phải từ 1 đến 100.");
  }

  private LocalDateTime now() { return LocalDateTime.now(schedule.getClock()); }
}
