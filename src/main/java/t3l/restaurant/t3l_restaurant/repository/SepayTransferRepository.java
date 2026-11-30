package t3l.restaurant.t3l_restaurant.repository;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import t3l.restaurant.t3l_restaurant.entity.SepayTransfer;

public interface SepayTransferRepository extends JpaRepository<SepayTransfer, Long> {
  boolean existsByProviderTransactionId(String id);
  boolean existsByIntent_IdAndReviewReasonIsNotNullAndResolvedAtIsNull(Long intentId);

  @Query("""
      select t from SepayTransfer t join fetch t.intent p
      where p.reservationId = :reservation and p.paymentType = :type and t.reviewReason is not null
      order by case when t.resolvedAt is null then 0 else 1 end, t.id desc
      """)
  List<SepayTransfer> reviews(@Param("reservation") Long reservation, @Param("type") String type, Pageable page);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("""
      select t from SepayTransfer t join t.intent p
      where t.id = :id and p.reservationId = :reservation and p.paymentType = :type
        and t.reviewReason is not null
      """)
  Optional<SepayTransfer> lockReview(@Param("id") Long id, @Param("reservation") Long reservation,
      @Param("type") String type);
}
