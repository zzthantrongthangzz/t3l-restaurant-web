-- Chỉ nạp khi khởi tạo database thực hành bằng docker-compose.demo.yml.
USE t3l_restaurant;
SET NAMES utf8mb4 COLLATE utf8mb4_0900_ai_ci;

INSERT INTO app_users(username, password, role, enabled, full_name) VALUES
  ('23729371', '$2a$10$W7.rQQgO5k6fKeydNcAjw.lG7eKT0wH3p3VzdkZ7TdwOFyvqW9Hau', 'STAFF', TRUE, 'Thân Trọng Thắng'),
  ('23731211', '$2a$10$vh5BQXbwPS/O6XqaSRr3xe0SlQHa1e2MYxbc1EJ9N2MyL0VBLyxSu', 'STAFF', TRUE, 'Hoàng Thành Long'),
  ('23668971', '$2a$10$96wbYyjDQP1VLDAqjYx5J.sYITkc1HtTc.yAdGgDEI2wL6Axtj6eW', 'STAFF', TRUE, 'Lê Nhật Tân'),
  ('23707391', '$2a$10$M/05MyAXIqAaIFYbf2ytX.Nvp/nv8Xt7rIroffkO5G4HXWUPqgWIW', 'STAFF', TRUE, 'Nguyễn Văn Tân'),
  ('admin', '$2a$10$nqhMzelPgIBnR7rMGtAHqOTxhEH5xb6Of6X0ml1YTRQwyQao9EqKu', 'ADMIN', TRUE, 'Admin')
ON DUPLICATE KEY UPDATE id=app_users.id;

-- Tài khoản BUYER thực hành dùng để thử đặt món trước mà không cần SMTP.
INSERT INTO app_users(username, password, role, enabled, full_name, phone, verified_phone)
VALUES ('phone:0900000099', '$2a$10$OmuGaoiz4K6LAqnulUR9j.hkitw/U5g31ucSLZipXAvNV8UGv.O76',
        'BUYER', TRUE, 'Nguyễn Minh An', '0900000099', '0900000099')
ON DUPLICATE KEY UPDATE id=app_users.id;
