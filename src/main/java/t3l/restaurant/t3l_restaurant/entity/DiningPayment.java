package t3l.restaurant.t3l_restaurant.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "dining_payments", uniqueConstraints = {
    @UniqueConstraint(name = "uk_dining_payment_order", columnNames = "order_id"),
    @UniqueConstraint(name = "uk_dining_payment_transfer", columnNames = "transfer_reference")
}, indexes = {
    @Index(name = "ix_dining_payment_shift", columnList = "shift_id,paid_at"),
    @Index(name = "ix_dining_payment_refund_shift", columnList = "cash_refund_shift_id,cash_refunded_at")
})
@Getter
@NoArgsConstructor(access = lombok.AccessLevel.PROTECTED)
public class DiningPayment {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @OneToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "order_id", nullable = false, foreignKey = @ForeignKey(name = "fk_dining_payment_order"))
  private DiningOrder order;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "shift_id", nullable = false, foreignKey = @ForeignKey(name = "fk_dining_payment_shift"))
  private StaffShift shift;

  @Column(nullable = false, precision = 16, scale = 0)
  private BigDecimal amount;

  @Column(name = "deposit_applied", nullable = false, precision = 16, scale = 0)
  @org.hibernate.annotations.ColumnDefault("0")
  private BigDecimal depositApplied = BigDecimal.ZERO;

  @Column(name = "payment_method", nullable = false, length = 20)
  private String paymentMethod;

  @Column(name = "transfer_reference", length = 80)
  private String transferReference;

  @Column(name = "received_by", nullable = false, length = 80)
  private String receivedBy;

  @Column(name = "paid_at", nullable = false)
  private LocalDateTime paidAt;

  @Column(name = "is_demo", nullable = false)
  @org.hibernate.annotations.ColumnDefault("false")
  private boolean demo;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "cash_refund_shift_id", foreignKey = @ForeignKey(name = "fk_dining_payment_refund_shift"))
  private StaffShift cashRefundShift;

  @Column(name = "cash_refund_amount", precision = 16, scale = 0)
  private BigDecimal cashRefundAmount;

  @Column(name = "cash_refunded_by", length = 80)
  private String cashRefundedBy;

  @Column(name = "cash_refunded_at")
  private LocalDateTime cashRefundedAt;

  public DiningPayment(DiningOrder order, StaffShift shift, String method, String reference,
      BigDecimal depositApplied, String receivedBy, LocalDateTime now) {
    this(order, shift, method, reference, depositApplied, receivedBy, now, false);
  }

  public DiningPayment(DiningOrder order, StaffShift shift, String method, String reference,
      BigDecimal depositApplied, String receivedBy, LocalDateTime now, boolean demo) {
    this.order = order;
    this.shift = shift;
    this.depositApplied = depositApplied;
    this.amount = order.getTotalAmount().subtract(depositApplied);
    this.paymentMethod = method;
    this.transferReference = reference;
    this.receivedBy = receivedBy;
    this.paidAt = now;
    this.demo = demo;
  }

  public String getMethodLabel() {
    return switch (paymentMethod) {
      case "CASH" -> "Tiền mặt";
      case "DEPOSIT" -> depositApplied.signum() > 0 ? "Đã thanh toán bằng cọc" : "Không phát sinh thu tiền";
      default -> "Chuyển khoản";
    };
  }

  public void recordCashRefund(StaffShift shift, BigDecimal amount, String actor, LocalDateTime now) {
    if (cashRefundedAt != null) throw new IllegalStateException("Hóa đơn đã ghi nhận hoàn tiền mặt.");
    cashRefundShift = shift;
    cashRefundAmount = amount;
    cashRefundedBy = actor;
    cashRefundedAt = now;
  }
}
