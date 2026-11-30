-- Chuẩn hóa phòng VIP cho các database đã khởi tạo trước khi giới hạn đổi thành 8.
USE t3l_restaurant;

DROP PROCEDURE IF EXISTS t3l_update_vip_capacity;
DELIMITER //
CREATE PROCEDURE t3l_update_vip_capacity()
BEGIN
  IF EXISTS (
    SELECT 1 FROM reservations r JOIN restaurant_tables t ON t.id=r.table_id
    WHERE t.table_kind='VIP' AND r.guest_count>8
      AND (r.status IN ('CHECKED_IN','SEATED')
        OR (r.status IN ('PENDING_CONFIRMATION','CONFIRMED') AND r.reservation_date >= CURRENT_DATE))
  ) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Co luot dat phong VIP dang mo tren 8 khach. Hay xu ly luot dat truoc khi cap nhat.';
  END IF;

  UPDATE restaurant_tables SET capacity=8 WHERE table_kind='VIP' AND capacity<>8;
END//
DELIMITER ;

CALL t3l_update_vip_capacity();
DROP PROCEDURE t3l_update_vip_capacity;
