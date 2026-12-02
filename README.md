# T3L Restaurant

Đồ án môn **Lập trình WWW Java** - WEBSITE GIỚI THIỆU VÀ CHO PHÉP ĐĂNG KÝ ĐẶT BÀN NHÀ HÀNG TRỰC TUYẾN.
Mục tiêu là cho khách đặt bàn trực tuyến, giảm trùng lịch khi nhiều người cùng đặt, hỗ trợ nhân viên theo dõi từ lúc duyệt đến lúc thanh toán, và giúp quản trị viên kiểm tra doanh thu cùng lịch sử thao tác.

## Thành viên

| Họ tên | MSSV |
| --- | --- |
| Thân Trọng Thắng | 23729371 |
| Hoàng Thành Long | 23731211 |
| Lê Nhật Tân | 23668971 |
| Nguyễn Văn Tân | 23707391 |

## Công nghệ và kiến trúc phân tầng

- **Backend** dùng Java 21, Maven, Spring Boot, Spring MVC, Spring Data JPA, Spring Data MongoDB, Spring Security và Bean Validation.
- **Giao diện** dùng Thymeleaf, HTML, CSS và JavaScript, được Spring Boot phục vụ cùng ứng dụng. Có giao diện sáng/tối và bố cục thích ứng.
- **MySQL** lưu tài khoản, bàn, đặt bàn, món, hóa đơn, cọc, voucher, ca làm, nhật ký và tracking. **MongoDB** lưu FAQ, lịch sử chat và dữ liệu hỗ trợ truy xuất tri thức. **Cloudinary** lưu ảnh món.
- **Tích hợp AI trong Spring Boot** dùng Java `HttpClient` gọi Gemini và dùng MongoDB Atlas Vector Search khi có cấu hình. Dự án hiện chưa dùng thư viện **Spring AI**. Trợ lý có thể trả lời dựa trên dữ liệu nhà hàng và gợi ý tạo bản nháp khi dịch vụ AI chưa được cấu hình. Người dùng tiếp tục bằng form đặt bàn thông thường để xác nhận.

```text
Trình duyệt hoặc Postman
        ↓
Spring Security → Controller → DTO và Bean Validation
                                 ↓
                       Service và giao dịch
                                 ↓
                          Repository → MySQL / MongoDB
```

| Thành phần | Trách nhiệm |
| --- | --- |
| `controller/`, `dto/` | Nhận HTTP, ánh xạ và kiểm tra dữ liệu biểu mẫu. API trả DTO thay vì gửi trực tiếp entity. |
| `service/` | Xử lý quy tắc nghiệp vụ, giao dịch, cập nhật trạng thái và ghi nhật ký. |
| `repository/`, `entity/`, `document/` | Truy vấn, ánh xạ quan hệ JPA và làm việc với dữ liệu MongoDB. |
| `config/`, `security/`, `chat/` | Cấu hình quyền, JWT, session và tích hợp trợ lý. |
| `src/main/resources/`, `database/`, `src/test/`, `postman/` | Giao diện, cấu hình, script dữ liệu và bộ kiểm thử. |

Spring Security dùng **session và CSRF** cho form web. Các API trong `/api/**` dùng **Bearer JWT** và được phân quyền theo vai trò. Giới hạn truy cập cũng được kiểm tra ở tầng service trong các thao tác quan trọng. Xem [SecurityConfig](src/main/java/t3l/restaurant/t3l_restaurant/config/SecurityConfig.java).

## Nghiệp vụ và phân quyền

| Role | Chức năng |
| --- | --- |
| **GUEST** | Xem giới thiệu, thực đơn, FAQ, liên hệ; dùng trợ lý; gửi yêu cầu giữ chỗ theo ngày, giờ và số khách qua form. Bắt buộc có số điện thoại. Tra cứu lượt đặt bằng mã đặt bàn và số điện thoại đã dùng khi đặt. |
| **BUYER** | Có các chức năng công khai. Đăng nhập, quản lý hồ sơ, đặt món kèm bàn, dùng voucher hợp lệ, xem lịch sử và hóa đơn của mình, gửi yêu cầu đổi lịch, đổi món hoặc hủy. |
| **STAFF** | Duyệt hoặc hủy yêu cầu, mở ca, tra cứu khách, tạo đặt bàn ngay/đặt trước, check-in và nhận bàn, chuyển bàn, gọi món, chốt hóa đơn, ghi nhận thanh toán và kết ca. Dùng sơ đồ bàn nội bộ. |
| **ADMIN** | Có quyền vận hành của STAFF và các trang quản trị. Quản lý tài khoản, danh mục bàn, thực đơn, voucher, FAQ, liên hệ, cấu hình, doanh thu, phân tích hành vi và nhật ký. Các trang tài khoản khách hàng riêng yêu cầu role BUYER. |

### Quy định nghiệp vụ

- **Đặt bàn.** Nhận yêu cầu từ hôm nay đến hết ngày thứ ba tiếp theo theo giờ nhà hàng, tối đa 30 khách mỗi lượt. Hệ thống mặc định tự xếp bàn thường. Khách có thể chọn **Tôi muốn đặt phòng VIP** để tìm phòng VIP còn trống và đủ chỗ. Hệ thống kiểm tra lịch trùng và giữ bàn trong giao dịch. Dữ liệu mẫu có bàn nhỏ 4 chỗ, bàn vừa 8 chỗ, bàn lớn 15 chỗ và phòng VIP 30 chỗ.
- **Tiền cọc.** Cọc là mức lớn hơn giữa cọc tối thiểu theo loại bàn và 70% tiền món đặt trước sau giảm giá, làm tròn lên đến đồng. Bàn lớn tối thiểu 300.000 đ, VIP 500.000 đ. Bàn nhỏ/vừa chỉ có cọc khi đặt kèm món. Khách tới trực tiếp do nhân viên tiếp nhận được miễn cọc. Khi đối soát thủ công, mặc định khách có tối đa 120 phút để gửi mã giao dịch và nhân viên có tối đa 120 phút để kiểm tra. Cả hai mốc không vượt quá giờ đặt.
- **Hủy, hoàn và khấu trừ.** Mặc định hủy trước ít nhất 24 giờ hoàn 100%, hủy muộn hoàn 50%, không đến hoàn 0%. Khi nhà hàng hủy, hệ thống ghi nhận khoản phải hoàn theo chính sách. Nhân viên thực hiện chuyển hoàn rồi ghi kết quả vào hệ thống. Cọc đã thu được đối trừ khi thanh toán. Các tham số thay đổi qua biến `DEPOSIT_*`.
- **Ca làm và hóa đơn.** Nhân viên có ca mở để nhận bàn hoặc thu tiền. Đơn giữ giá từng dòng món. Sau khi chốt và thu đủ tiền, hệ thống ghi thanh toán, hoàn tất lượt và giải phóng bàn.
- **Tài khoản và nhật ký.** Khóa tài khoản kết thúc phiên truy cập. Lưu trữ giữ mã tài khoản và lịch sử. Khôi phục đưa tài khoản trở lại danh sách với trạng thái vẫn khóa. Hệ thống ghi người thao tác, đối tượng, thời gian và lý do khi có.
- **Tracking.** Người dùng có thể chọn bật hoặc tắt theo dõi. Admin xem số liệu trong **Phân tích hành vi**. Nội dung form cá nhân, chat và dữ liệu chuyển khoản nằm ngoài tracking.

Các tuyến vận hành hiển thị số yêu cầu đang chờ và cập nhật sơ đồ bàn định kỳ. Nhân viên vẫn có thể nhận khách đến trực tiếp nếu bàn trống và thời gian phục vụ dự kiến kết thúc trước hoặc đúng lịch hẹn tiếp theo.

Voucher được giữ chỗ khi lưu đơn hoặc duyệt yêu cầu đổi món, chốt khi thanh toán và trả lại nếu đơn bị hủy hoặc mã được gỡ hợp lệ. Đơn đã có tiền cọc được tính lại khi đổi lịch, đổi bàn hoặc đổi món trước check-in. Giao dịch QR đến muộn hoặc sai số tiền được chuyển sang xử lý riêng. Xem [chính sách tiền cọc](src/main/java/t3l/restaurant/t3l_restaurant/service/DepositPolicy.java) và [cấu hình](.env.example).

## Hướng dẫn chạy dự án

Cần **Git và JDK 21**. Nếu chạy MySQL hoặc MongoDB trên máy, mở Docker Desktop. Bộ thực hành cần Docker Compose hỗ trợ `!override` (v2.24.4 trở lên). Maven Wrapper tự tải Maven và thư viện trong lần chạy đầu. Ảnh thực đơn mẫu tải từ URL công khai.

### 1. Clone và tạo cấu hình cục bộ

Mở PowerShell và chạy:

```powershell
git clone --branch main https://github.com/zzthantrongthangzz/t3l-restaurant-web.git
cd t3l-restaurant-web
java -version
docker compose version

if (-not (Test-Path -LiteralPath '.env')) {
    $random = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try {
        $bytes = New-Object byte[] 48
        $random.GetBytes($bytes)
        $jwt = [Convert]::ToBase64String($bytes)
        $dbPassword = [Guid]::NewGuid().ToString('N')
        $rootPassword = [Guid]::NewGuid().ToString('N')
        $staffPassword = [Guid]::NewGuid().ToString('N')
        $adminPassword = [Guid]::NewGuid().ToString('N')
        (Get-Content -LiteralPath '.env.example' -Raw) `
            -replace '(?m)^APP_JWT_SECRET=[^\r\n]*', "APP_JWT_SECRET=$jwt" `
            -replace '(?m)^MYSQL_PASSWORD=[^\r\n]*', "MYSQL_PASSWORD=$dbPassword" `
            -replace '(?m)^MYSQL_ROOT_PASSWORD=[^\r\n]*', "MYSQL_ROOT_PASSWORD=$rootPassword" `
            -replace '(?m)^APP_STAFF_PASSWORD=[^\r\n]*', "APP_STAFF_PASSWORD=$staffPassword" `
            -replace '(?m)^APP_ADMIN_PASSWORD=[^\r\n]*', "APP_ADMIN_PASSWORD=$adminPassword" `
            -replace '(?m)=\.{10,}(?=\r?$)', '=' |
            Set-Content -LiteralPath '.env' -Encoding Ascii
    } finally {
        $random.Dispose()
    }
}
```

Lệnh tạo khóa JWT, mật khẩu database và mật khẩu khởi tạo riêng trên máy chạy. Các dịch vụ tùy chọn được để trống. Tài khoản có sẵn trong seed vẫn dùng mật khẩu thực hành ở bảng bên dưới. Git chỉ theo dõi [`.env.example`](.env.example). Nếu tạo `.env` thủ công, thay các dòng có dấu chấm bằng giá trị phù hợp, hoặc để trống phần giá trị của dịch vụ tùy chọn khi chưa dùng. Nếu đã có volume MySQL thực hành, giữ file `.env` đã dùng để tạo volume đó.

### 2. Khởi động MySQL, MongoDB và website

Chạy các lệnh từ thư mục gốc của repo. Dùng `t3l-demo` cho môi trường thực hành. MySQL, MongoDB và Atlas Local (nếu bật) lắng nghe lần lượt ở `127.0.0.1:3308`, `127.0.0.1:27020` và `127.0.0.1:27021`. Stack cơ sở `t3l-restaurant-web` dùng `3307`, `27018` và `27019` với `docker-compose.yml` và có volume riêng. Các URL trong `.env.example` dành cho stack cơ sở. Nếu dùng volume cũ của stack cơ sở, dùng thông tin xác thực đã tạo cho volume đó. Khối lệnh bên dưới đặt URL cho demo trong phiên PowerShell hiện tại.

```powershell
docker compose -p t3l-demo -f docker-compose.demo.yml up -d --wait --wait-timeout 300 mysql mongodb
if ($LASTEXITCODE -ne 0) { throw 'MySQL hoặc MongoDB chưa sẵn sàng. Kiểm tra Docker Desktop và log của Compose.' }

$env:MYSQL_URL = 'jdbc:mysql://127.0.0.1:3308/t3l_restaurant?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Ho_Chi_Minh&allowPublicKeyRetrieval=true&sslMode=DISABLED'
$env:MONGODB_URI = 'mongodb://127.0.0.1:27020/t3l_restaurant'
$env:SERVER_ADDRESS = '127.0.0.1'
$env:SERVER_PORT = '8086'
$env:PUBLIC_BASE_URL = 'http://127.0.0.1:8086'
$env:APP_STAFF_USERNAME = '23729371'
$env:APP_ADMIN_USERNAME = 'admin'
$env:TRACKING_ENABLED = 'true'
$env:SEPAY_ENABLED = 'false'
$env:SEPAY_DEMO_ENABLED = 'false'

.\mvnw.cmd '-Dspring-boot.run.arguments=--spring.jpa.hibernate.ddl-auto=validate --app.reservation-mail.worker-enabled=false --app.chat.vector-uri=' spring-boot:run
```

Giữ cửa sổ PowerShell đang chạy. Lần đầu, Docker có thể mất vài phút để khởi tạo thực đơn, bàn, FAQ, tài khoản và hóa đơn mẫu. Có thể mở [thực đơn](http://127.0.0.1:8086/menu) hoặc gọi [API thực đơn](http://127.0.0.1:8086/api/menu) để xác nhận ứng dụng đã chạy.

Nếu container cũ báo lỗi mount `06_reservation_timeslots.sql`, chạy lại lệnh `up` ở trên với `--force-recreate`. Giữ nguyên tên project để Compose gắn lại các volume hiện có. Các script SQL hiện tại dùng schema `t3l_restaurant` và chỉ chạy lúc tạo database trên volume mới. Với volume đã có dữ liệu, `MYSQL_USER` và `MYSQL_PASSWORD` trong `.env` phải khớp với tài khoản MySQL đã được tạo. Xem trạng thái bằng `docker compose -p t3l-demo -f docker-compose.demo.yml ps` và log bằng `docker compose -p t3l-demo -f docker-compose.demo.yml logs --tail 100 mysql mongodb`.

### 3. Tài khoản thực hành

| Vai trò | Trang vào | Tên đăng nhập | Mật khẩu thực hành |
| --- | --- | --- | --- |
| GUEST | [Trang khách](http://127.0.0.1:8086/) | — | — |
| BUYER | [Đăng nhập khách hàng](http://127.0.0.1:8086/login) | `0900000099` | `T3LBuyer@123` |
| STAFF | [Đăng nhập nội bộ](http://127.0.0.1:8086/staff/login) | MSSV bất kỳ trong bảng thành viên | `12345678` |
| ADMIN | [Đăng nhập nội bộ](http://127.0.0.1:8086/staff/login) | `admin` | `12345678` |

Các tài khoản trên chỉ dùng cho [bộ dữ liệu thực hành](database/mysql/22a_demo_accounts.sql). Với volume thực hành tạo trước khi có tài khoản BUYER này, chạy lệnh dưới đây từ thư mục repo. Nhập `MYSQL_ROOT_PASSWORD` trong file `.env` khi MySQL hỏi. Script giữ nguyên tài khoản đã tồn tại.

```powershell
docker compose -f docker-compose.demo.yml exec mysql mysql -uroot -p --default-character-set=utf8mb4 -e 'SOURCE /docker-entrypoint-initdb.d/22a_demo_accounts.sql'
```

Các tích hợp SMTP, Google, tải ảnh mới qua Cloudinary, Gemini và SePay cần cấu hình riêng trong `.env` khi muốn sử dụng. Môi trường thực hành có thể chạy các luồng đặt bàn, đặt món, quản trị và thu tiền mặt với dữ liệu cục bộ. Giữ `.env` và khóa dịch vụ ở máy cá nhân.

## Kiểm thử và tài liệu API

- Chạy Maven từ thư mục repo bằng `.\mvnw.cmd verify`. Có unit test và test tích hợp Service/Controller. Các ca bao gồm dữ liệu rỗng, sai định dạng, email trùng, yêu cầu không tồn tại, sai quyền và hai lượt đặt cạnh tranh cùng bàn.
- Import [Collection](postman/T3L-Restaurant.postman_collection.json) và [Environment](postman/T3L-Local.postman_environment.json) vào Postman. Chọn **T3L Local**, giữ `baseUrl=http://127.0.0.1:8086`, điền `staffPassword` và `adminPassword` cục bộ rồi chạy theo thứ tự có sẵn. Collection tự lấy JWT, cookie và CSRF ở các bước chuẩn bị. Bộ ca kiểm tra cả `400`, `401`, `403`, `404`, `409`. Nhóm BUYER tùy chọn nhận thêm `buyerPhone`, `buyerPassword` và mã đặt bàn thuộc chính khách nếu thử quyền xem cọc. Với cơ sở dữ liệu khác seed, cập nhật các ID trong Environment.
- Test kết nối MongoDB và Atlas chỉ chạy khi cấu hình `T3L_CHAT_MONGO_TEST_URI` và `T3L_CHAT_VECTOR_TEST_URI` tương ứng. Dùng database QA độc lập cho các ca này.

### Swagger UI và OpenAPI

Mở [Swagger UI](http://127.0.0.1:8086/swagger-ui.html) hoặc tải [OpenAPI JSON](http://127.0.0.1:8086/v3/api-docs) và [OpenAPI YAML](http://127.0.0.1:8086/v3/api-docs.yaml). Đổi cổng sang `8085` nếu chạy cấu hình mặc định. Đặc tả gồm API đăng nhập, thực đơn, đặt bàn nội bộ, báo giá, trạng thái thanh toán, chatbot, tracking và xuất CSV.

**Thử API nội bộ với Bearer JWT**

1. Mở `POST /api/auth/login`, chọn **Try it out** và gửi JSON của một tài khoản STAFF hoặc ADMIN thực hành. Dùng hai trường `username` và `password`.
2. Sao chép giá trị `accessToken` trong phản hồi `200`. Bấm **Authorize**, chọn `bearerJwt` và dán token. Swagger UI tự thêm `Authorization: Bearer <token>`.
3. Chạy `GET /api/staff/reservations` để đọc danh sách đặt bàn. API `GET /api/menu` truy cập công khai. Dùng **Logout** tại hộp Authorize để thử trường hợp thiếu token.

Các route theo phiên như `/staff/**`, `/admin/**` và báo giá tài khoản sử dụng cookie cùng nguồn. Đăng nhập web ở tab khác với đúng host và cổng, rồi quay lại Swagger. Với chatbot, tracking và báo giá ghi qua POST, dùng CSRF của chính phiên đó. Lấy cặp `csrfHeader` / `csrfToken` từ `GET /chat/session` hoặc `header` / `token` từ `GET /tracking/preferences` với vai trò được phép, rồi điền vào header yêu cầu. Cookie JSESSIONID do trình duyệt gửi tự động. Postman Collection có sẵn bước chuẩn bị phiên và token cho các ca này.

| HTTP | Thử trên endpoint | Kết quả ví dụ |
| --- | --- | --- |
| 400 | `POST /api/auth/login` với `username` rỗng, hoặc `POST /reservations/quote` với `guests=2e0` và CSRF hợp lệ | Lỗi đầu vào. Báo giá trả `{"field":"guests","message":"Số khách phải là số nguyên hợp lệ."}`. |
| 401 | `GET /api/staff/reservations` khi chưa Authorize, hoặc đăng nhập API sai mật khẩu | Thiếu JWT trả body rỗng. Đăng nhập sai trả `{"error":"Tên đăng nhập hoặc mật khẩu không đúng."}`. |
| 403 | Đăng nhập web bằng STAFF rồi mở `GET /admin/notifications/pending-bookings` | Từ chối do thiếu quyền ADMIN. Yêu cầu ghi qua web thiếu CSRF cũng có thể trả 403. |
| 404 | `GET /reservations/T3L-POSTMAN-MISSING/payment-status` | Không có lượt đặt bàn có thể xem. |
| 409 | `POST /chat/booking-draft` với CSRF hợp lệ nhưng chưa có gợi ý đặt bàn | Trả thông báo kiểm tra lại ngày, giờ và số khách. |

### Thành viên cập nhật từ bản đã clone

```powershell
git switch main
git pull --ff-only
```

Giữ file `.env` của máy. Nếu dùng bộ thực hành cũ, xem mục **Tài khoản thực hành** để nạp BUYER vào volume hiện có. Docker giữ dữ liệu trong volume hiện có. Xem phần **Cấu trúc script và dữ liệu** để cập nhật sức chứa phòng VIP và cột loại bàn mong muốn.

## Cấu trúc script và dữ liệu

Docker Compose nạp dữ liệu khi tạo volume mới. MySQL dùng ba file chính và một file tài khoản riêng cho bản thực hành. MongoDB khởi tạo FAQ bằng [script riêng](database/mongodb/01_faq_seed.js).

| File | Nội dung |
| --- | --- |
| [`01_schema_seed.sql`](database/mysql/01_schema_seed.sql) | Tạo trực tiếp schema hiện tại, gồm bảng, khóa ngoại, index và trigger bảo vệ nhật ký. |
| [`04_menu_catalog_seed.sql`](database/mysql/04_menu_catalog_seed.sql) | Nạp 54 món kèm ảnh, danh mục và 24 bàn/phòng. Bốn phòng VIP có 30 chỗ/phòng ngay khi nạp. |
| [`22a_demo_accounts.sql`](database/mysql/22a_demo_accounts.sql) | Tài khoản BUYER, STAFF và ADMIN. Chỉ được nạp bởi Compose thực hành. |
| [`23_operating_data.sql`](database/mysql/23_operating_data.sql) | Nạp đặt bàn, món, hóa đơn, ca làm, voucher, liên hệ, tracking và nhật ký có liên kết. Các mốc ngày giờ được tính lúc khởi tạo. |

[Script phân quyền MySQL](database/mysql/29_runtime_grants.sql) dành cho người quản trị cơ sở dữ liệu khi cần cấp quyền runtime riêng.

Với volume thực hành hiện có, cập nhật sức chứa VIP và cột lưu loại bàn mong muốn. Mở MySQL bằng lệnh sau và nhập `MYSQL_ROOT_PASSWORD` khi được hỏi.

```powershell
docker compose -f docker-compose.demo.yml exec mysql mysql -uroot -p --default-character-set=utf8mb4 t3l_restaurant
```

```sql
SHOW COLUMNS FROM reservations LIKE 'requested_table_kind';
-- Chỉ chạy ALTER TABLE nếu cột chưa có.
ALTER TABLE reservations ADD COLUMN requested_table_kind varchar(10) DEFAULT NULL;
UPDATE restaurant_tables SET capacity = 30
WHERE capacity <> 30 AND (table_kind = 'VIP' OR (COALESCE(table_kind, '') = '' AND LOWER(table_type) LIKE '%vip%'));
SELECT code, capacity FROM restaurant_tables WHERE table_kind = 'VIP' ORDER BY code;
```

Lệnh cập nhật sức chứa cũng có trong [`37_vip_capacity_30.sql`](database/mysql/37_vip_capacity_30.sql).

Với volume MySQL sử dụng `ddl-auto=validate`, kiểm tra các cột hoàn tiền và chạy lệnh nâng cấp nếu bảng chưa có chúng.

```sql
SHOW COLUMNS FROM dining_payments LIKE 'cash_refund%';
ALTER TABLE dining_payments
  ADD COLUMN cash_refund_shift_id bigint DEFAULT NULL,
  ADD COLUMN cash_refund_amount decimal(16,0) DEFAULT NULL,
  ADD COLUMN cash_refunded_by varchar(80) DEFAULT NULL,
  ADD COLUMN cash_refunded_at datetime(6) DEFAULT NULL,
  ADD KEY ix_dining_payment_refund_shift (cash_refund_shift_id, cash_refunded_at),
  ADD CONSTRAINT fk_dining_payment_refund_shift FOREIGN KEY (cash_refund_shift_id) REFERENCES staff_shifts (id);
```
