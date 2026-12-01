package t3l.restaurant.t3l_restaurant.repository;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import t3l.restaurant.t3l_restaurant.entity.CashSale;

public interface CashSaleRepository extends JpaRepository<CashSale, Long> {
  boolean existsByDish_Id(Long dishId);
  List<CashSale> findByShift_IdOrderByCreatedAtDesc(Long shiftId);
}
