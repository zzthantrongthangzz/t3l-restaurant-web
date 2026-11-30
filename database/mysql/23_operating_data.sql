-- Dữ liệu vận hành thực hành. Các mốc thời gian được tính tại thời điểm khởi tạo.
USE t3l_restaurant;
SET NAMES utf8mb4 COLLATE utf8mb4_0900_ai_ci;

-- Tài khoản, ca làm, đặt bàn và hóa đơn.
DROP PROCEDURE IF EXISTS t3l_seed_operations;
DELIMITER //
CREATE PROCEDURE t3l_seed_operations()
seed: BEGIN
  DECLARE local_now DATETIME DEFAULT (UTC_TIMESTAMP() + INTERVAL 7 HOUR);
  DECLARE duration INT DEFAULT 120;
  DECLARE next_slot DATETIME;
  DECLARE service_shift BIGINT;
  DECLARE host_id BIGINT;
  DECLARE host_username VARCHAR(80) DEFAULT 'nguyen.hoang.an';
  DECLARE cashier_username VARCHAR(80) DEFAULT 'pham.thu.ha';
  DECLARE demo_staff BOOLEAN DEFAULT FALSE;
  DECLARE order_anchor CHAR(20) DEFAULT 'T3L-8C4F74D6B9472A10';
  DECLARE history_table BIGINT;
  DECLARE squid BIGINT;
  DECLARE shrimp BIGINT;
  DECLARE salad BIGINT;
  DECLARE rice BIGINT;
  DECLARE tea BIGINT;
  DECLARE EXIT HANDLER FOR SQLEXCEPTION
  BEGIN
    ROLLBACK;
    DROP TEMPORARY TABLE IF EXISTS t3l_operating_plan, t3l_paid_orders;
    RESIGNAL;
  END;

  IF EXISTS (SELECT 1 FROM reservations WHERE code = order_anchor) THEN
    LEAVE seed;
  END IF;

  SET duration = COALESCE((SELECT duration_minutes FROM restaurant_settings WHERE id=1),120);
  SET next_slot = TIMESTAMP(DATE(local_now), '18:00:00');
  IF local_now + INTERVAL duration MINUTE > next_slot THEN
    SET next_slot = next_slot + INTERVAL 1 DAY;
  END IF;
  SET history_table = (SELECT id FROM restaurant_tables WHERE code='Bàn 018');
  SET squid = (SELECT id FROM dishes WHERE name='Chả mực Hạ Long');
  SET shrimp = (SELECT id FROM dishes WHERE name='Chạo tôm mía');
  SET salad = (SELECT id FROM dishes WHERE name='Gỏi bò bóp thấu');
  SET rice = (SELECT id FROM dishes WHERE name='Cơm sen ngũ sắc');
  SET tea = (SELECT id FROM dishes WHERE name='Trà đào cam sả');
  IF history_table IS NULL OR squid IS NULL OR shrimp IS NULL OR salad IS NULL THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Cần nạp danh mục bàn và món trước khi nạp dữ liệu vận hành.';
  END IF;

  START TRANSACTION;
  SET demo_staff=(SELECT COUNT(*)=4 FROM app_users WHERE role='STAFF' AND enabled
    AND username IN ('23729371','23731211','23668971','23707391'));
  IF demo_staff THEN
    SET host_username='23729371', cashier_username='23668971';
  ELSE
    INSERT INTO app_users(username,password,role,enabled,full_name,email,phone) VALUES
      ('nguyen.hoang.an',CONCAT('!',UUID()),'STAFF',TRUE,'Nguyễn Hoàng An','t3l.886413+nguyen.hoang.an@gmail.com','0900000011'),
      ('tran.minh.binh',CONCAT('!',UUID()),'STAFF',TRUE,'Trần Minh Bình','t3l.886413+tran.minh.binh@gmail.com','0900000012'),
      ('pham.thu.ha',CONCAT('!',UUID()),'STAFF',TRUE,'Phạm Thu Hà','t3l.886413+pham.thu.ha@gmail.com','0900000013'),
      ('vo.quoc.huy',CONCAT('!',UUID()),'STAFF',TRUE,'Võ Quốc Huy','t3l.886413+vo.quoc.huy@gmail.com','0900000017')
    ON DUPLICATE KEY UPDATE id=app_users.id;
  END IF;

  INSERT INTO app_users(username,password,role,enabled,full_name,email,phone) VALUES
    ('local-sms:0900000014',CONCAT('!',UUID()),'BUYER',TRUE,'Trần Ngọc Mai','t3l.886413+tran.ngoc.mai@gmail.com','0900000014'),
    ('desk:0900000021',CONCAT('!',UUID()),'BUYER',TRUE,'Nguyễn Gia Hân','t3l.886413+nguyen.gia.han@gmail.com','0900000021'),
    ('desk:0900000022',CONCAT('!',UUID()),'BUYER',TRUE,'Phạm Quốc Bảo','t3l.886413+pham.quoc.bao@gmail.com','0900000022'),
    ('desk:0900000023',CONCAT('!',UUID()),'BUYER',TRUE,'Vũ Minh Châu','t3l.886413+vu.minh.chau@gmail.com','0900000023'),
    ('desk:0900000024',CONCAT('!',UUID()),'BUYER',TRUE,'Lê Thanh Tâm','t3l.886413+le.thanh.tam@gmail.com','0900000024'),
    ('desk:0900000025',CONCAT('!',UUID()),'BUYER',TRUE,'Đỗ Hoàng Nam','t3l.886413+do.hoang.nam@gmail.com','0900000025'),
    ('desk:0900000026',CONCAT('!',UUID()),'BUYER',TRUE,'Hồ Thiên An','t3l.886413+ho.thien.an@gmail.com','0900000026')
  ON DUPLICATE KEY UPDATE id=app_users.id;

  SET host_id=(SELECT id FROM app_users WHERE username=host_username AND role='STAFF');
  SET service_shift=(SELECT id FROM staff_shifts WHERE employee_id=host_id AND status='OPEN' ORDER BY opened_at DESC LIMIT 1);
  IF service_shift IS NULL THEN
    INSERT INTO staff_shifts(employee_id,opened_at,opening_cash,status)
    VALUES (host_id,local_now - INTERVAL 50 MINUTE,500000,'OPEN');
    SET service_shift=LAST_INSERT_ID();
  END IF;

  CREATE TEMPORARY TABLE t3l_operating_plan (
    code VARCHAR(24) PRIMARY KEY, table_code VARCHAR(40), customer VARCHAR(80),
    start_at DATETIME, status VARCHAR(32), guests INT, note VARCHAR(500)
  ) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
  INSERT INTO t3l_operating_plan VALUES
    ('T3L-4F37A1B680E9C522','Bàn 008','desk:0900000021',local_now - INTERVAL 12 MINUTE,'SEATED',3,'Khách muốn ngồi gần cửa sổ'),
    ('T3L-937DEA2F618B5E44','Bàn 017','desk:0900000022',local_now - INTERVAL 25 MINUTE,'SEATED',5,NULL),
    ('T3L-56C0FF1A2E73BB19','Bàn 008','local-sms:0900000014',next_slot,'CONFIRMED',4,'Kỷ niệm sinh nhật'),
    ('T3L-9AF02ED64163CD76','Bàn 010','desk:0900000024',next_slot + INTERVAL 30 MINUTE,'CONFIRMED',3,'Dọn món khai vị trước'),
    ('T3L-D8E2C31F597E6047','Bàn 011','desk:0900000025',next_slot + INTERVAL 1 DAY,'CONFIRMED',4,NULL);

  INSERT INTO reservations(code,guest_name,guest_phone,guest_email,table_id,customer_id,reservation_date,
    reservation_time,ends_at,guest_count,note,consent_accepted,status,created_at,checked_in_at,seated_at,service_shift_id,
    deposit_amount,deposit_status,deposit_due_at)
  SELECT p.code,u.full_name,u.phone,u.email,t.id,u.id,DATE(p.start_at),TIME(p.start_at),p.start_at + INTERVAL duration MINUTE,
    p.guests,p.note,TRUE,p.status,IF(p.status='SEATED',p.start_at - INTERVAL 1 MINUTE,local_now),
    IF(p.status='SEATED',p.start_at,NULL),IF(p.status='SEATED',p.start_at,NULL),IF(p.status='SEATED',service_shift,NULL),
    IF(p.code='T3L-9AF02ED64163CD76',CEIL(d.price*2*0.70),0),
    IF(p.code='T3L-9AF02ED64163CD76','WAITING_PAYMENT','NOT_REQUIRED'),
    IF(p.code='T3L-9AF02ED64163CD76',LEAST(local_now + INTERVAL 2 HOUR,p.start_at),NULL)
  FROM t3l_operating_plan p
  JOIN restaurant_tables t ON t.code=p.table_code AND t.active=TRUE AND t.capacity>=p.guests
  JOIN app_users u ON u.username=p.customer AND u.role='BUYER'
  JOIN dishes d ON d.id=shrimp
  WHERE NOT EXISTS (
    SELECT 1 FROM reservations r WHERE r.table_id=t.id
      AND r.status IN ('PENDING_CONFIRMATION','CONFIRMED','CHECKED_IN','SEATED')
      AND ((p.status='SEATED' AND r.status IN ('CHECKED_IN','SEATED'))
        OR (TIMESTAMP(r.reservation_date,r.reservation_time) < p.start_at + INTERVAL duration MINUTE
          AND COALESCE(r.ends_at,TIMESTAMP(r.reservation_date,r.reservation_time) + INTERVAL duration MINUTE)>p.start_at))
  );

  INSERT INTO dining_orders(reservation_id,status,opened_by,opened_at)
  SELECT id,'DRAFT',host_username,created_at FROM reservations
  WHERE code IN ('T3L-4F37A1B680E9C522','T3L-937DEA2F618B5E44','T3L-9AF02ED64163CD76');
  INSERT INTO dining_order_items(order_id,dish_id,dish_name,unit_price,quantity,note,preordered)
  SELECT o.id,d.id,d.name,d.price,2,IF(r.code='T3L-4F37A1B680E9C522','Không hành',NULL),r.code='T3L-9AF02ED64163CD76'
  FROM dining_orders o JOIN reservations r ON r.id=o.reservation_id
  JOIN dishes d ON d.id=IF(r.code='T3L-937DEA2F618B5E44',salad,shrimp)
  WHERE r.code IN ('T3L-4F37A1B680E9C522','T3L-937DEA2F618B5E44','T3L-9AF02ED64163CD76');

  CREATE TEMPORARY TABLE t3l_paid_orders (
    n INT PRIMARY KEY, code CHAR(20), paid_at DATETIME, shift_id BIGINT, method VARCHAR(20),
    employee_username VARCHAR(80) NOT NULL
  ) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
  INSERT INTO t3l_paid_orders(n,code,paid_at,method,employee_username)
  SELECT n,IF(n=1,order_anchor,CONCAT('T3L-',LEFT(UPPER(SHA2(CONCAT('t3l-paid-order:',n),256)),16))),
    TIMESTAMP(DATE(local_now) - INTERVAL n DAY,IF(MOD(n,3)=0,'13:20:00','19:30:00')),
    IF(MOD(n,2)=0,'CASH','TRANSFER'),
    IF(demo_staff,ELT(1+MOD(n,4),'23729371','23731211','23668971','23707391'),cashier_username)
  FROM (SELECT 1 n UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 5 UNION ALL SELECT 7 UNION ALL
        SELECT 9 UNION ALL SELECT 13 UNION ALL SELECT 21 UNION ALL SELECT 27 UNION ALL SELECT 35 UNION ALL
        SELECT 60 UNION ALL SELECT 90 UNION ALL SELECT 180 UNION ALL SELECT 310) offsets;

  INSERT INTO staff_shifts(employee_id,opened_at,closed_at,opening_cash,status)
  SELECT u.id,p.paid_at - INTERVAL 4 HOUR,p.paid_at + INTERVAL 5 MINUTE,300000,'CLOSED'
  FROM t3l_paid_orders p JOIN app_users u ON u.username=p.employee_username;
  UPDATE t3l_paid_orders p JOIN app_users u ON u.username=p.employee_username
  JOIN staff_shifts sh ON sh.employee_id=u.id AND sh.opened_at=p.paid_at - INTERVAL 4 HOUR
  SET p.shift_id=sh.id;
  INSERT INTO reservations(code,guest_name,guest_phone,guest_email,table_id,customer_id,reservation_date,reservation_time,
    ends_at,guest_count,consent_accepted,status,created_at,checked_in_at,seated_at,completed_at,service_shift_id)
  SELECT p.code,u.full_name,u.phone,u.email,history_table,u.id,DATE(p.paid_at),TIME(p.paid_at - INTERVAL 80 MINUTE),
    p.paid_at,2 + MOD(p.n,4),TRUE,'COMPLETED',p.paid_at - INTERVAL 1 DAY,
    p.paid_at - INTERVAL 80 MINUTE,p.paid_at - INTERVAL 80 MINUTE,p.paid_at,p.shift_id
  FROM t3l_paid_orders p JOIN app_users u ON u.username=ELT(1+MOD(p.n,7),
    'desk:0900000021','desk:0900000022','desk:0900000023','desk:0900000024',
    'desk:0900000025','desk:0900000026','local-sms:0900000014');
  INSERT INTO dining_orders(reservation_id,status,opened_by,opened_at,finalized_at)
  SELECT r.id,'PAID',p.employee_username,r.seated_at,r.completed_at
  FROM t3l_paid_orders p JOIN reservations r ON r.code=p.code;
  INSERT INTO dining_order_items(order_id,dish_id,dish_name,unit_price,quantity)
  SELECT o.id,d.id,d.name,d.price,1 + MOD(p.n+d.id,4)
  FROM t3l_paid_orders p JOIN reservations r ON r.code=p.code JOIN dining_orders o ON o.reservation_id=r.id
  JOIN dishes d ON d.id IN (squid, shrimp, IF(MOD(p.n,2)=0,salad,COALESCE(rice,salad)), COALESCE(tea,shrimp));
  UPDATE dining_orders o JOIN reservations r ON r.id=o.reservation_id JOIN t3l_paid_orders p ON p.code=r.code
  JOIN (SELECT order_id,SUM(unit_price*quantity) amount FROM dining_order_items GROUP BY order_id) i ON i.order_id=o.id
  SET o.total_amount=i.amount;
  INSERT INTO dining_payments(order_id,shift_id,amount,payment_method,transfer_reference,received_by,paid_at)
  SELECT o.id,p.shift_id,o.total_amount,p.method,IF(p.method='TRANSFER',CONCAT('FT',LEFT(SUBSTRING(p.code,5),12)),NULL),
    p.employee_username,p.paid_at
  FROM t3l_paid_orders p JOIN reservations r ON r.code=p.code JOIN dining_orders o ON o.reservation_id=r.id;
  INSERT INTO payment_reference_claims(reference_code,purpose,record_id)
  SELECT x.transfer_reference,'INVOICE',x.order_id FROM t3l_paid_orders p JOIN dining_payments x ON x.shift_id=p.shift_id
  WHERE x.transfer_reference IS NOT NULL;
  UPDATE staff_shifts sh JOIN t3l_paid_orders p ON p.shift_id=sh.id JOIN dining_payments x ON x.shift_id=sh.id
  SET sh.cash_sales=IF(x.payment_method='CASH',x.amount,0),sh.other_sales=IF(x.payment_method='TRANSFER',x.amount,0),
    sh.counted_cash=sh.opening_cash+IF(x.payment_method='CASH',x.amount,0),sh.cash_difference=0;

  INSERT INTO reservation_events(reservation_id,actor,description,created_at)
  SELECT r.id,host_username,IF(p.status='SEATED','Đã nhận khách tại bàn.',
    IF(p.status='CONFIRMED','Đã gọi khách xác nhận lịch đặt.','Tiếp nhận yêu cầu giữ chỗ.')),r.created_at
  FROM t3l_operating_plan p JOIN reservations r ON r.code=p.code;

  DROP TEMPORARY TABLE t3l_operating_plan, t3l_paid_orders;
  COMMIT;
END //
DELIMITER ;

CALL t3l_seed_operations();
DROP PROCEDURE t3l_seed_operations;

-- Liên hệ, voucher và lịch sử phân tích hành vi.
DROP PROCEDURE IF EXISTS t3l_seed_operating_examples;
DELIMITER //
CREATE PROCEDURE t3l_seed_operating_examples()
seed: BEGIN
  DECLARE local_now DATETIME DEFAULT (UTC_TIMESTAMP() + INTERVAL 7 HOUR);
  DECLARE paid_at DATETIME;
  DECLARE future_start DATETIME;
  DECLARE duration INT DEFAULT 120;
  DECLARE buyer_id BIGINT;
  DECLARE employee_id BIGINT;
  DECLARE employee_username VARCHAR(80);
  DECLARE table_id_value BIGINT;
  DECLARE shrimp_id BIGINT;
  DECLARE drink_id BIGINT;
  DECLARE paid_reservation BIGINT;
  DECLARE waiting_reservation BIGINT;
  DECLARE confirmed_reservation BIGINT;
  DECLARE paid_order BIGINT;
  DECLARE closed_shift BIGINT;
  DECLARE bill_total DECIMAL(16,0);
  DECLARE counter_total DECIMAL(16,0);
  DECLARE discount DECIMAL(16,0);
  DECLARE EXIT HANDLER FOR SQLEXCEPTION
  BEGIN
    ROLLBACK;
    DROP TEMPORARY TABLE IF EXISTS t3l_journeys;
    RESIGNAL;
  END;

  IF EXISTS (SELECT 1 FROM reservations WHERE code='T3L-E7D94105DB2CF638') THEN
    LEAVE seed;
  END IF;
  SET buyer_id=(SELECT id FROM app_users WHERE username='local-sms:0900000014');
  SELECT id,username INTO employee_id,employee_username
  FROM app_users WHERE role='STAFF' AND username IN ('23731211','tran.minh.binh')
  ORDER BY (username='23731211') DESC LIMIT 1;
  SET table_id_value=(SELECT id FROM restaurant_tables WHERE code='Bàn 018');
  SET shrimp_id=(SELECT id FROM dishes WHERE name='Chạo tôm mía');
  SET drink_id=(SELECT id FROM dishes WHERE name='Coca-Cola');
  IF buyer_id IS NULL OR employee_id IS NULL OR table_id_value IS NULL OR shrimp_id IS NULL OR drink_id IS NULL THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Cần nạp đủ danh mục và dữ liệu vận hành từ script 23.';
  END IF;

  SET paid_at=TIMESTAMP(DATE(local_now) - INTERVAL 2 DAY,'19:45:00');
  SET future_start=TIMESTAMP(DATE(local_now) + INTERVAL 2 DAY,'18:00:00');
  SET duration=COALESCE((SELECT duration_minutes FROM restaurant_settings WHERE id=1),120);
  START TRANSACTION;
  INSERT INTO vouchers(code,title,discount_type,discount_value,minimum_total,maximum_discount,
    starts_at,ends_at,total_limit,customer_limit,public_offer,enabled) VALUES
    ('HENBAN10','Hẹn bàn cùng T3L','PERCENT',10,350000,100000,local_now - INTERVAL 3 DAY,local_now + INTERVAL 21 DAY,150,2,TRUE,TRUE),
    ('BANBE80','Bữa tối cùng bạn bè','FIXED',80000,700000,NULL,local_now - INTERVAL 14 DAY,local_now + INTERVAL 25 DAY,70,2,TRUE,TRUE),
    ('BUATRUA50','Bữa trưa tiết kiệm','FIXED',50000,400000,NULL,local_now - INTERVAL 2 DAY,local_now + INTERVAL 3 DAY,50,1,TRUE,TRUE),
    ('SUMHOP15','Ưu đãi tiệc sum họp','PERCENT',15,1000000,200000,local_now + INTERVAL 3 DAY,local_now + INTERVAL 30 DAY,80,1,TRUE,TRUE),
    ('THANHVIEN12','Ưu đãi riêng cho thành viên','PERCENT',12,500000,120000,local_now - INTERVAL 1 DAY,local_now + INTERVAL 45 DAY,120,1,FALSE,TRUE),
    ('MONNGON30','Ưu đãi món mới tháng trước','FIXED',30000,250000,NULL,local_now - INTERVAL 30 DAY,local_now - INTERVAL 3 DAY,40,1,TRUE,TRUE)
  ON DUPLICATE KEY UPDATE id=vouchers.id;

  INSERT INTO staff_shifts(employee_id,opened_at,closed_at,opening_cash,status)
  VALUES (employee_id,paid_at - INTERVAL 4 HOUR,paid_at + INTERVAL 15 MINUTE,300000,'CLOSED');
  SET closed_shift=LAST_INSERT_ID();
  INSERT INTO reservations(code,guest_name,guest_phone,guest_email,table_id,customer_id,reservation_date,reservation_time,
    ends_at,guest_count,consent_accepted,status,created_at,checked_in_at,seated_at,completed_at,service_shift_id)
  SELECT 'T3L-E7D94105DB2CF638',full_name,phone,email,table_id_value,id,DATE(paid_at),TIME(paid_at - INTERVAL 80 MINUTE),
    paid_at,6,TRUE,'COMPLETED',paid_at - INTERVAL 1 DAY,paid_at - INTERVAL 80 MINUTE,paid_at - INTERVAL 80 MINUTE,paid_at,closed_shift
  FROM app_users WHERE id=buyer_id;
  SET paid_reservation=LAST_INSERT_ID();
  -- Chỉ dùng cấu hình voucher gốc cho hóa đơn giả định nếu mã chưa được quản trị viên thay đổi.
  SET discount=COALESCE((SELECT discount_value FROM vouchers WHERE code='BANBE80' AND discount_type='FIXED'
    AND discount_value=80000 AND minimum_total=700000 AND paid_at BETWEEN starts_at AND ends_at
    AND minimum_total <= (SELECT SUM(price * IF(id=shrimp_id,8,6)) FROM dishes WHERE id IN (shrimp_id,drink_id))),0);
  INSERT INTO dining_orders(reservation_id,status,opened_by,opened_at,finalized_at,voucher_code,voucher_discount)
  VALUES (paid_reservation,'PAID',employee_username,paid_at - INTERVAL 80 MINUTE,paid_at,IF(discount>0,'BANBE80',NULL),discount);
  SET paid_order=LAST_INSERT_ID();
  INSERT INTO dining_order_items(order_id,dish_id,dish_name,unit_price,quantity)
  SELECT paid_order,id,name,price,IF(id=shrimp_id,8,6) FROM dishes WHERE id IN (shrimp_id,drink_id);
  SELECT SUM(unit_price*quantity) - discount INTO bill_total FROM dining_order_items WHERE order_id=paid_order;
  UPDATE dining_orders SET total_amount=bill_total WHERE id=paid_order;
  INSERT INTO voucher_usages(voucher_id,order_id,active_order_id,customer_key,code,discount_type,discount_value,
    minimum_total,maximum_discount,discount_amount,status,held_at,closed_at,demo)
  SELECT id,paid_order,paid_order,CONCAT('buyer:',buyer_id),code,discount_type,discount_value,minimum_total,maximum_discount,
    discount,'USED',paid_at - INTERVAL 20 MINUTE,paid_at,FALSE FROM vouchers WHERE code='BANBE80' AND discount>0;
  INSERT INTO dining_payments(order_id,shift_id,amount,payment_method,received_by,paid_at)
  VALUES (paid_order,closed_shift,bill_total,'CASH',employee_username,paid_at);
  INSERT INTO cash_sales(shift_id,dish_id,dish_name,quantity,unit_price,total_amount,payment_method,created_at)
  SELECT closed_shift,id,name,3,price,3*price,'CASH',paid_at - INTERVAL 35 MINUTE FROM dishes WHERE id=drink_id;
  SELECT total_amount INTO counter_total FROM cash_sales WHERE shift_id=closed_shift;
  UPDATE staff_shifts SET cash_sales=bill_total+counter_total,other_sales=0,
    counted_cash=opening_cash+bill_total+counter_total,cash_difference=0 WHERE id=closed_shift;

  INSERT INTO customer_profiles(user_id,family_name,given_name,dietary_preferences)
  SELECT id,'Trần Ngọc','Mai','Không hành sống' FROM app_users WHERE id=buyer_id
  ON DUPLICATE KEY UPDATE user_id=customer_profiles.user_id;
  INSERT INTO customer_addresses(user_id,recipient_name,phone,street_address,is_default)
  SELECT id,full_name,phone,'38 đường Hoàng Lan, phường An Phú, TP. Hồ Chí Minh',TRUE
  FROM app_users WHERE id=buyer_id AND NOT EXISTS (SELECT 1 FROM customer_addresses WHERE user_id=buyer_id);

  INSERT INTO contact_messages(name,email,phone,subject,message,status,created_at,updated_at,handled_by,admin_note)
  VALUES
    ('Vũ Minh Châu','t3l.886413+vu.minh.chau@gmail.com','0900000023','Chỗ ngồi cho trẻ em','Nhà hàng có ghế ăn cho bé hai tuổi không?','NEW',local_now,local_now,NULL,NULL),
    ('Đỗ Hoàng Nam','t3l.886413+do.hoang.nam@gmail.com','0900000025','Đặt tiệc nhóm 12 người','Tôi muốn hỏi về bàn và các món phù hợp cho nhóm 12 người.','IN_PROGRESS',
      local_now - INTERVAL 1 DAY,local_now,'admin','Đang kiểm tra sức chứa và gửi thực đơn nhóm.'),
    ('Trần Ngọc Mai','t3l.886413+tran.ngoc.mai@gmail.com','0900000014','Xuất hóa đơn cho công ty','Tôi cần xuất hóa đơn cho bữa ăn đã thanh toán.','RESOLVED',
      paid_at + INTERVAL 25 MINUTE,paid_at + INTERVAL 50 MINUTE,'admin','Đã tiếp nhận thông tin xuất hóa đơn.');

  INSERT INTO reservations(code,guest_name,guest_phone,guest_email,table_id,customer_id,reservation_date,reservation_time,
    ends_at,guest_count,consent_accepted,status,created_at)
  SELECT 'T3L-25BA63EC91D847F2',u.full_name,u.phone,u.email,table_id_value,u.id,DATE(future_start),TIME(future_start),
    future_start + INTERVAL duration MINUTE,4,TRUE,'CONFIRMED',local_now - INTERVAL 2 HOUR
  FROM app_users u WHERE u.username='desk:0900000025'
    AND NOT EXISTS (SELECT 1 FROM reservations r WHERE r.table_id=table_id_value
      AND r.status IN ('PENDING_CONFIRMATION','CONFIRMED','CHECKED_IN','SEATED')
      AND TIMESTAMP(r.reservation_date,r.reservation_time)<future_start + INTERVAL duration MINUTE
      AND COALESCE(r.ends_at,TIMESTAMP(r.reservation_date,r.reservation_time)+INTERVAL duration MINUTE)>future_start);
  SET confirmed_reservation=(SELECT id FROM reservations WHERE code='T3L-25BA63EC91D847F2');
  INSERT INTO reservation_events(reservation_id,actor,description,created_at)
  VALUES (paid_reservation,employee_username,'Đã thanh toán hóa đơn.',paid_at);

  SET waiting_reservation=(SELECT id FROM reservations WHERE code='T3L-9AF02ED64163CD76');
  CREATE TEMPORARY TABLE t3l_journeys (n INT PRIMARY KEY, sid VARCHAR(36), bid VARCHAR(36), flow VARCHAR(36),
    start_at DATETIME, kind VARCHAR(8), account BIGINT);
  INSERT INTO t3l_journeys
  SELECT n,CONCAT('7c16230b-39c5-4da4-8881-',LPAD(n,12,'0')),CONCAT('bb03f3a6-cb34-40a6-9145-',LPAD(n,12,'0')),
    CONCAT('1b45f0fe-64a6-401d-8397-',LPAD(n,12,'0')),
    CASE n
      WHEN 2 THEN paid_at - INTERVAL 1 DAY - INTERVAL 5 MINUTE
      WHEN 4 THEN COALESCE((SELECT created_at FROM reservations WHERE id=waiting_reservation) - INTERVAL 5 MINUTE,local_now - INTERVAL 1 DAY)
      WHEN 6 THEN COALESCE((SELECT created_at FROM reservations WHERE id=confirmed_reservation) - INTERVAL 5 MINUTE,local_now - INTERVAL 1 DAY)
      ELSE local_now - INTERVAL (15 + n*450) MINUTE
    END,
    IF(MOD(n,2)=0,'BUYER','GUEST'),CASE n
      WHEN 4 THEN COALESCE((SELECT customer_id FROM reservations WHERE id=waiting_reservation),buyer_id)
      WHEN 6 THEN COALESCE((SELECT customer_id FROM reservations WHERE id=confirmed_reservation),buyer_id)
      ELSE IF(MOD(n,2)=0,buyer_id,NULL) END
  FROM (SELECT 1 n UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4 UNION ALL SELECT 5 UNION ALL SELECT 6
        UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9 UNION ALL SELECT 10 UNION ALL SELECT 11 UNION ALL SELECT 12) steps;

  INSERT INTO tracking_sessions(id,browser_id,user_id,started_at,last_activity_at,ended_at,request_count)
  SELECT sid,bid,account,start_at,start_at + INTERVAL 5 MINUTE,start_at + INTERVAL 6 MINUTE,0 FROM t3l_journeys;
  INSERT INTO tracking_events(session_id,event_key,event_type,occurred_at,actor_kind,page_key,dish_id,term,quantity,
    active_seconds,flow_key,reservation_id,requires_deposit)
  SELECT j.sid,CONCAT('hanh-trinh:',j.n,':',s.step_no),s.kind,j.start_at + INTERVAL (s.step_no*15) SECOND,j.kind,s.page,
    IF(s.kind IN ('DISH_VIEW','DISH_CLICK','CART_ADD','CART_REMOVE','CART_QUANTITY'),IF(MOD(j.n,3)=0,drink_id,shrimp_id),NULL),
    CASE s.kind WHEN 'SEARCH' THEN IF(MOD(j.n,3)=0,'coca-cola','chạo tôm') WHEN 'CATEGORY' THEN 'Khai vị' ELSE NULL END,
    IF(s.kind LIKE 'CART_%',2,NULL),IF(s.kind='ACTIVE',35+j.n*4,NULL),
    IF(s.step_no>=12,j.flow,NULL),NULL,NULL
  FROM t3l_journeys j JOIN (
    SELECT 0 step_no,'PAGE_VIEW' kind,'home' page,1 cadence UNION ALL SELECT 1,'PAGE_VIEW','menu',1
    UNION ALL SELECT 2,'ACTIVE','menu',1 UNION ALL SELECT 3,'DISH_VIEW','menu',1 UNION ALL SELECT 4,'DISH_CLICK','menu',2
    UNION ALL SELECT 5,'SEARCH','menu',2 UNION ALL SELECT 6,'CATEGORY','menu',3 UNION ALL SELECT 7,'CHAT_OPEN','chat',3
    UNION ALL SELECT 8,'CHAT_MESSAGE','chat',4 UNION ALL SELECT 9,'CART_ADD','menu',2 UNION ALL SELECT 10,'CART_QUANTITY','menu',4
    UNION ALL SELECT 11,'CART_REMOVE','menu',6 UNION ALL SELECT 12,'BOOKING_START','booking',1
    UNION ALL SELECT 15,'PAGE_VIEW','vouchers',4 UNION ALL SELECT 16,'VOUCHER_VIEW','vouchers',4
    UNION ALL SELECT 17,'VOUCHER_QUOTE','vouchers',6
  ) s ON MOD(j.n,s.cadence)=0;
  INSERT INTO tracking_events(session_id,event_key,event_type,occurred_at,actor_kind,page_key,flow_key)
  SELECT sid,CONCAT('hanh-trinh:',n,':xep-ban'),'TABLE_SELECTED',start_at + INTERVAL 299 SECOND,kind,'booking',flow
  FROM t3l_journeys WHERE n=2 OR (n=4 AND waiting_reservation IS NOT NULL) OR (n=6 AND confirmed_reservation IS NOT NULL);
  INSERT INTO tracking_events(session_id,event_key,event_type,occurred_at,actor_kind,page_key,flow_key,reservation_id,requires_deposit)
  SELECT sid,CONCAT('hanh-trinh:',n,':gui'), 'BOOKING_SUBMITTED',start_at + INTERVAL 5 MINUTE,kind,'booking',flow,
    CASE n WHEN 2 THEN paid_reservation WHEN 4 THEN waiting_reservation ELSE confirmed_reservation END,n=4
  FROM t3l_journeys WHERE n=2 OR (n=4 AND waiting_reservation IS NOT NULL) OR (n=6 AND confirmed_reservation IS NOT NULL);
  INSERT INTO tracking_events(session_id,event_key,event_type,occurred_at,actor_kind,page_key,flow_key,reservation_id)
  SELECT sid,CONCAT('hanh-trinh:',n,':coc'),'DEPOSIT_START',start_at + INTERVAL 325 SECOND,kind,'confirmation',flow,waiting_reservation
  FROM t3l_journeys WHERE n=4 AND waiting_reservation IS NOT NULL;

  DROP TEMPORARY TABLE t3l_journeys;
  COMMIT;
END //
DELIMITER ;

CALL t3l_seed_operating_examples();
DROP PROCEDURE t3l_seed_operating_examples;

-- Nhật ký, các mốc xử lý đặt bàn và dữ liệu liên kết.
DROP PROCEDURE IF EXISTS t3l_seed_workflows;
DELIMITER //
CREATE PROCEDURE t3l_seed_workflows()
BEGIN
  DECLARE local_now DATETIME DEFAULT (UTC_TIMESTAMP() + INTERVAL 7 HOUR);
  DECLARE opening TIME DEFAULT '10:00:00';
  DECLARE closing TIME DEFAULT '22:00:00';
  DECLARE duration INT DEFAULT 120;
  DECLARE slot_minutes INT DEFAULT 30;
  DECLARE slot_start DATETIME;
  DECLARE slot_end DATETIME;
  DECLARE confirmed_booking_code CHAR(20);
  DECLARE host_username VARCHAR(80);
  DECLARE EXIT HANDLER FOR SQLEXCEPTION
  BEGIN
    ROLLBACK;
    DROP TEMPORARY TABLE IF EXISTS t3l_seed_accounts, t3l_seed_scope, t3l_seed_events;
    RESIGNAL;
  END;

  SELECT COALESCE(MAX(s.opening_time), opening), COALESCE(MAX(s.closing_time), closing),
    COALESCE(MAX(s.duration_minutes), duration), COALESCE(MAX(s.slot_minutes), slot_minutes)
    INTO opening, closing, duration, slot_minutes FROM restaurant_settings s WHERE s.id=1;
  IF slot_minutes <= 0 OR duration <= 0 OR TIME_TO_SEC(TIMEDIFF(closing, opening)) < 60 * duration THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Khung gio dat ban khong hop le. Hay kiem tra cau hinh nha hang.';
  END IF;
  SET slot_start=TIMESTAMP(DATE(local_now), opening);
  WHILE slot_start <= local_now DO
    SET slot_start=slot_start + INTERVAL slot_minutes MINUTE;
  END WHILE;
  IF slot_start + INTERVAL duration MINUTE > TIMESTAMP(DATE(local_now), closing) THEN
    SET slot_start=TIMESTAMP(DATE(local_now) + INTERVAL 1 DAY, opening);
  END IF;
  SET slot_end=slot_start + INTERVAL duration MINUTE;
  SET confirmed_booking_code=CONCAT('T3L-',UPPER(LEFT(SHA2(CONCAT('t3l-ready-hold/',DATE(local_now)),256),16)));

  START TRANSACTION;
  SET host_username=(SELECT username FROM app_users WHERE role='STAFF' AND username IN ('23729371','nguyen.hoang.an')
    ORDER BY (username='23729371') DESC LIMIT 1);
  UPDATE app_users SET full_name='Admin' WHERE username='admin' AND role='ADMIN'
    AND (full_name IS NULL OR TRIM(full_name) IN ('', 'Nguyễn Minh Quân', 'Restaurant Administrator'));

  CREATE TEMPORARY TABLE t3l_seed_accounts AS
  SELECT id, email AS previous_address, CONCAT('t3l.886413+', SUBSTRING_INDEX(email,'@',1), '@gmail.com') AS next_address
  FROM app_users WHERE username IN ('nguyen.hoang.an','tran.minh.binh','pham.thu.ha','vo.quoc.huy',
    'local-sms:0900000014','desk:0900000021','desk:0900000022','desk:0900000023','desk:0900000024','desk:0900000025','desk:0900000026')
    AND email LIKE '%@example.test';
  UPDATE app_users u JOIN t3l_seed_accounts a ON a.id=u.id SET u.email=a.next_address;
  UPDATE reservations r JOIN t3l_seed_accounts a ON a.id=r.customer_id AND r.guest_email=a.previous_address
  SET r.guest_email=a.next_address;
  UPDATE contact_messages c JOIN t3l_seed_accounts a ON c.email COLLATE utf8mb4_0900_ai_ci=a.previous_address
  SET c.email=a.next_address;
  UPDATE tracking_sessions s JOIN tracking_events e ON e.session_id=s.id
  JOIN reservations r ON r.id=e.reservation_id
  SET s.user_id=r.customer_id
  WHERE e.event_key IN ('hanh-trinh:4:gui','hanh-trinh:6:gui') AND r.customer_id IS NOT NULL
    AND NOT (s.user_id <=> r.customer_id);

  -- Mã cố định theo ngày để chạy lại không tạo trùng lượt đã xác nhận.
  INSERT INTO reservations(code,guest_name,guest_phone,guest_email,table_id,customer_id,reservation_date,reservation_time,
    ends_at,guest_count,note,consent_accepted,status,created_at,deposit_amount,deposit_status)
  SELECT confirmed_booking_code,u.full_name,u.phone,u.email,t.id,u.id,
    DATE(slot_start),TIME(slot_start),slot_end,3,'Liên hệ qua điện thoại khi cần đổi lịch.',
    TRUE,'CONFIRMED',local_now - INTERVAL 1 MINUTE,0,'NOT_REQUIRED'
  FROM app_users u JOIN restaurant_tables t ON t.code='Bàn 013' AND t.active=TRUE AND t.capacity>=3
  WHERE u.username='desk:0900000025' AND u.role='BUYER'
    AND NOT EXISTS (SELECT 1 FROM reservations r WHERE r.code=confirmed_booking_code)
    AND NOT EXISTS (
      SELECT 1 FROM reservations current_booking WHERE current_booking.table_id=t.id
        AND current_booking.status IN ('PENDING_CONFIRMATION','CONFIRMED','CHECKED_IN','SEATED')
        AND TIMESTAMP(current_booking.reservation_date,current_booking.reservation_time)<slot_end
        AND COALESCE(current_booking.ends_at,TIMESTAMP(current_booking.reservation_date,current_booking.reservation_time)+INTERVAL duration MINUTE)>slot_start
    );

  -- Các mốc được lấy trực tiếp từ ngày của lượt đặt, đơn và giao dịch liên kết.
  CREATE TEMPORARY TABLE t3l_seed_scope (reservation_id BIGINT PRIMARY KEY);
  INSERT INTO t3l_seed_scope
  SELECT r.id FROM reservations r
  WHERE r.code=confirmed_booking_code OR r.code IN ('T3L-4F37A1B680E9C522','T3L-937DEA2F618B5E44',
    'T3L-56C0FF1A2E73BB19','T3L-76AB20FC795D2741','T3L-9AF02ED64163CD76','T3L-D8E2C31F597E6047',
    'T3L-0D27C5E9B63A184F','T3L-25BA63EC91D847F2','T3L-E7D94105DB2CF638','T3L-8C4F74D6B9472A10')
    OR r.code IN (SELECT CONCAT('T3L-',LEFT(UPPER(SHA2(CONCAT('t3l-paid-order:',offsets.n),256)),16))
                   FROM (SELECT 2 n UNION ALL SELECT 3 UNION ALL SELECT 5 UNION ALL SELECT 7 UNION ALL SELECT 9
                     UNION ALL SELECT 13 UNION ALL SELECT 21 UNION ALL SELECT 27 UNION ALL SELECT 35 UNION ALL SELECT 60
                     UNION ALL SELECT 90 UNION ALL SELECT 180 UNION ALL SELECT 310) offsets);
  CREATE TEMPORARY TABLE t3l_seed_events (
    reservation_id BIGINT NOT NULL, actor VARCHAR(80), description VARCHAR(250), happened DATETIME(6)
  ) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
  INSERT INTO t3l_seed_events
  SELECT r.id,'Hệ thống','Tiếp nhận yêu cầu đặt bàn.',r.created_at
  FROM reservations r JOIN t3l_seed_scope selected ON selected.reservation_id=r.id;
  INSERT INTO t3l_seed_events
  SELECT r.id,host_username,'Đã gọi khách và xác nhận lịch đặt.',r.created_at + INTERVAL 15 SECOND
  FROM reservations r
  WHERE r.code=confirmed_booking_code AND host_username IS NOT NULL;
  INSERT INTO t3l_seed_events
  SELECT r.id,o.opened_by,'Đã gọi khách và xác nhận lịch đặt.',r.created_at + INTERVAL 1 MINUTE
  FROM t3l_seed_scope selected JOIN reservations r ON r.id=selected.reservation_id
  JOIN dining_orders o ON o.reservation_id=r.id
  WHERE r.status='COMPLETED' AND r.created_at + INTERVAL 1 MINUTE < r.seated_at
    AND NOT EXISTS (SELECT 1 FROM reservation_events old WHERE old.reservation_id=r.id AND old.description LIKE '%xác nhận%');
  INSERT INTO t3l_seed_events
  SELECT r.id,o.opened_by,'Đã nhận bàn và bắt đầu phục vụ.',r.seated_at
  FROM t3l_seed_scope selected JOIN reservations r ON r.id=selected.reservation_id JOIN dining_orders o ON o.reservation_id=r.id
  WHERE r.seated_at IS NOT NULL;
  INSERT INTO t3l_seed_events
  SELECT r.id,p.received_by,'Đã thanh toán hóa đơn.',p.paid_at FROM t3l_seed_scope selected
  JOIN reservations r ON r.id=selected.reservation_id JOIN dining_orders o ON o.reservation_id=r.id
  JOIN dining_payments p ON p.order_id=o.id;

  INSERT INTO reservation_events(reservation_id,actor,description,created_at)
  SELECT e.reservation_id,e.actor,e.description,e.happened FROM t3l_seed_events e
  WHERE NOT EXISTS (SELECT 1 FROM reservation_events old WHERE old.reservation_id=e.reservation_id AND old.description=e.description);

  INSERT INTO employee_activity(actor,actor_id,actor_role,operation,target_type,target_id,target_label,details,occurred_at)
  SELECT 'admin',administrator.id,'ADMIN','Tạo bàn','TABLE',t.id,t.code,
    CONCAT('Thêm bàn vào danh mục nhà hàng. Sức chứa ', t.capacity, ' khách.'),
    COALESCE((SELECT MIN(r.created_at) FROM reservations r WHERE r.table_id=t.id),local_now) - INTERVAL 1 SECOND
  FROM restaurant_tables t LEFT JOIN app_users administrator ON administrator.username='admin' AND administrator.role='ADMIN'
  WHERE REGEXP_LIKE(t.code,'^(Bàn 0(0[5-9]|1[0-9]|2[0-4])|VIP-0[1-4])$')
    AND NOT EXISTS (SELECT 1 FROM employee_activity old WHERE old.target_type='TABLE' AND old.target_id=t.id AND old.operation='Tạo bàn');

  INSERT INTO employee_activity(actor,actor_id,actor_role,operation,target_type,target_id,target_label,details,occurred_at)
  SELECT u.username,u.id,u.role,
    CASE e.description WHEN 'Đã gọi khách và xác nhận lịch đặt.' THEN 'Xác nhận đặt bàn'
      WHEN 'Đã nhận bàn và bắt đầu phục vụ.' THEN 'Nhận khách'
      ELSE 'Xác nhận thanh toán hóa đơn' END,
    IF(e.description='Đã thanh toán hóa đơn.','DINING_ORDER','RESERVATION'),
    IF(e.description='Đã thanh toán hóa đơn.',o.id,r.id),
    IF(e.description='Đã thanh toán hóa đơn.',CONCAT('T3L-HD-',o.id),r.code),e.description,e.happened
  FROM t3l_seed_events e JOIN app_users u ON u.username=e.actor
  JOIN reservations r ON r.id=e.reservation_id LEFT JOIN dining_orders o ON o.reservation_id=r.id
  WHERE u.role IN ('STAFF','ADMIN') AND NOT EXISTS (SELECT 1 FROM employee_activity old WHERE old.actor=u.username AND old.details=e.description
    AND old.target_label=IF(e.description='Đã thanh toán hóa đơn.',CONCAT('T3L-HD-',o.id),r.code));

  INSERT INTO employee_activity(actor,actor_id,actor_role,operation,target_type,target_id,target_label,details,occurred_at)
  SELECT u.username,u.id,u.role,m.operation,'SHIFT',sh.id,CONCAT('Ca #',sh.id),
    IF(m.closed,CONCAT('Đã đối soát ca. Tiền mặt kiểm đếm ',sh.counted_cash,' đ.'), 'Đã mở ca để tiếp nhận khách.'),
    IF(m.closed,sh.closed_at,sh.opened_at)
  FROM staff_shifts sh JOIN app_users u ON u.id=sh.employee_id
  CROSS JOIN (SELECT 'Mở ca làm việc' operation,FALSE closed UNION ALL SELECT 'Kết ca',TRUE) m
  WHERE EXISTS (SELECT 1 FROM t3l_seed_scope selected JOIN reservations r ON r.id=selected.reservation_id WHERE r.service_shift_id=sh.id)
    AND (NOT m.closed OR sh.closed_at IS NOT NULL)
    AND NOT EXISTS (SELECT 1 FROM employee_activity old WHERE old.target_type='SHIFT' AND old.target_id=sh.id AND old.operation=m.operation);

  DROP TEMPORARY TABLE t3l_seed_accounts, t3l_seed_scope, t3l_seed_events;
  COMMIT;
END //
DELIMITER ;

CALL t3l_seed_workflows();
DROP PROCEDURE t3l_seed_workflows;
