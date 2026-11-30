package t3l.restaurant.t3l_restaurant.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "sepay_transfers", uniqueConstraints =
    @UniqueConstraint(name = "uk_sepay_transfer_provider_tx", columnNames = "provider_transaction_id"),
    indexes = @Index(name = "ix_sepay_transfer_intent", columnList = "payment_intent_id,id"))
@Getter
@NoArgsConstructor(access = lombok.AccessLevel.PROTECTED)
public class SepayTransfer {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "payment_intent_id", foreignKey = @ForeignKey(name = "fk_sepay_transfer_intent"))
  private PaymentIntent intent;

  @Column(name = "provider_transaction_id", nullable = false, length = 80)
  private String providerTransactionId;
  @Column(name = "provider_reference", length = 100)
  private String providerReference;
  @Column(precision = 16, scale = 0)
  private BigDecimal amount;
  private LocalDateTime transactionAt;
  @Column(length = 120)
  private String reviewReason;
  private LocalDateTime resolvedAt;
  @Column(length = 80)
  private String resolvedBy;
  @Column(length = 300)
  private String resolutionNote;

  public SepayTransfer(PaymentIntent intent, String providerTransactionId, String providerReference,
      BigDecimal amount, LocalDateTime transactionAt, String reviewReason) {
    this.intent = intent;
    this.providerTransactionId = providerTransactionId;
    this.providerReference = providerReference;
    this.amount = amount;
    this.transactionAt = transactionAt;
    this.reviewReason = reviewReason;
  }

  public void resolve(LocalDateTime at, String actor, String note) {
    if (resolvedAt != null) return;
    resolvedAt = at;
    resolvedBy = actor;
    resolutionNote = note;
  }
}
