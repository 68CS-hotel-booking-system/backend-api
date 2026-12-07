# Cấu trúc kiểm thử backend

Test được nhóm theo module nghiệp vụ. Trong từng module, các test nhỏ bám theo package của code được kiểm;
các bài kiểm thử toàn ứng dụng với Spring Boot/PostgreSQL được đặt trong `integration/` của module phụ trách.

## Cây thư mục

```text
src/test/
├── README.md
└── java/com/team/hotelbooking/
    ├── architecture/              # Quy tắc module và vị trí package-info
    ├── bootstrap/                 # Khởi động application context, kiểm seed
    ├── database/
    │   └── migration/             # Nâng cấp schema, bảo toàn dữ liệu cũ
    ├── support/
    │   ├── config/                # TestcontainersConfiguration dùng chung
    │   ├── fixture/               # Fixture nghiệp vụ dùng qua nhiều module
    │   └── TestHotelBookingApplication.java
    ├── identity/
    ├── hotel/
    ├── inventory/
    ├── pricing/
    ├── booking/
    ├── payment/
    ├── media/
    └── shared/
```

Các nhánh trong một module được tạo khi có test tương ứng:

```text
<module>/
├── api/                           # Controller, DTO, validation, response/cookie
├── application/                   # Use case/service với dependency được kiểm soát
├── domain/                        # Quy tắc và mô hình domain
├── infrastructure/                # Adapter persistence/provider và cấu hình
└── integration/                   # Luồng toàn ứng dụng, API + PostgreSQL thật
```

Ví dụ:

- `hotel/application/usecase/impl/HotelStaffServiceTests.java`: test service bằng dependency mock.
- `hotel/integration/HotelStaffIntegrationTests.java`: kiểm API, phân quyền và DB cùng nhau.
- `inventory/integration/InventoryConcurrencyIntegrationTests.java`: tranh phòng và transaction.
- `payment/integration/VnpayPaymentIntegrationTests.java`: thanh toán/IPN đi qua các module liên quan.
- `database/migration/RefundMigrationUpgradeTests.java`: kiểm nâng cấp DB và dữ liệu hoàn tiền.

## Quy ước đặt test

1. Package Java phải khớp đường dẫn thư mục bên dưới `src/test/java`.
2. Unit/controller/adapter test đặt cùng package với lớp production tương ứng để có thể kiểm cả thành phần
   package-private. Ví dụ `hotel/domain/model/RoomTypeTests` tương ứng `RoomType` trong `src/main/java`.
3. Test có `@SpringBootTest` thuộc nghiệp vụ nào thì đặt ở `<module>/integration`; test về khởi động và seed nằm
   ở `bootstrap`. Với luồng qua nhiều module, chọn module sở hữu hành vi chính đang kiểm.
4. `infrastructure/integration` trong một module là package adapter theo cấu trúc production; khác với
   `<module>/integration` dành cho kiểm thử toàn ứng dụng. Xác định dependency cần chạy từ nội dung test.
5. Fixture chỉ dùng trong một package được giữ cạnh test đó. Fixture/cấu hình dùng qua nhiều module nằm trong
   `support/fixture` hoặc `support/config`; helper không mang hậu tố `Tests`.
6. Giữ tên lớp `*Tests` và `*IntegrationTests` để Maven Surefire tự phát hiện. Hiện mọi nhóm vẫn chạy bằng
   Surefire; chưa tách lifecycle sang Failsafe hoặc đổi hậu tố thành `*IT`.
7. Dữ liệu test độc lập, dùng tài khoản/DB/provider kiểm thử. Test tích hợp dùng profile `test` và PostgreSQL
   Testcontainers; Docker Engine phải hoạt động.

## Chạy test

Các lệnh dưới đây chạy bằng PowerShell tại thư mục gốc backend:

```powershell
# Toàn bộ test và báo cáo JaCoCo mới
mvn clean verify

# Các test của một module, gồm cả package con
mvn "-Dtest=com.team.hotelbooking.hotel.**.*Tests" test

# Một lớp test
mvn "-Dtest=InventoryConcurrencyIntegrationTests" test

# Kiểm kiến trúc
mvn "-Dtest=ModularityTests,PackageInfoPlacementTests" test

# Kiểm các bài nâng cấp migration
mvn "-Dtest=*MigrationUpgradeTests" test
```

Lần chạy chọn lọc chỉ chứng minh các test được chọn. Dùng `mvn clean verify` để lấy coverage toàn bộ suite;
JaCoCo tạo báo cáo tại `target/site/jacoco/index.html`. Lệnh `clean` loại class và coverage cũ sau khi đổi package.

Test đồng thời có thể đi qua các nhánh phát hiện xung đột khác nhau giữa các lần chạy. Khi so sánh coverage,
đối chiếu cả danh sách test và nhánh source thay vì chỉ phần trăm tổng.

## Viết test theo hành vi

- Một bài kiểm một hành vi, nêu rõ điều kiện và kết quả trong tên; tách Given–When–Then.
- Dữ liệu quyết định kết quả phải xuất hiện rõ; fixture chỉ giấu phần hợp lệ lặp lại.
- Kiểm kết quả trả về, JSON hoặc trạng thái lưu; chỉ verify mock khi tác động đó thuộc yêu cầu.
- Cố định thời gian khi ảnh hưởng kết quả, cô lập dữ liệu và đóng tài nguyên kể cả khi test hỏng.
- Giữ hoặc thêm test theo rủi ro được bảo vệ; có thể bỏ bài trùng/hình thức, không đặt chỉ tiêu số lượng.
- Tag UC hỗ trợ truy vết, không thay thế đánh giá đầy đủ tiêu chí nghiệm thu UC/NFR.

[Test identity](java/com/team/hotelbooking/identity/README.md) là nhóm đã chuẩn hóa theo các quy ước này,
gồm phạm vi kiểm chứng, kịch bản, truy vết và các lệnh chạy riêng.

[Rà soát các module còn lại](test-quality-review.md) ghi coverage ban đầu, lý do giữ/xóa/viết lại test
và những thay đổi về kiểm giá, phân quyền, rollback và xử lý đồng thời.

## Fixture và launcher dùng chung

- `support/config/TestcontainersConfiguration`: cấu hình PostgreSQL qua `@ServiceConnection`; import tường minh
  trong test cần sử dụng.
- `support/fixture/BookableContractFixture`: chuẩn bị hợp đồng mở bán cho fixture hotel ở các module khác nhau.
- `support/TestHotelBookingApplication`: launcher chạy ứng dụng với profile `test` và cấu hình Testcontainers;
  đây là helper chạy local, không phải lớp chứa test case.

Các helper công khai trong `support` chỉ thuộc test classpath. Khi chỉ di chuyển file, giữ nguyên hành vi
và đối chiếu danh sách test trước/sau. Khi chuẩn hóa test, có thể gộp, xóa hoặc thêm bài theo rủi ro được bảo vệ;
ghi rõ lý do và kiểm lại toàn bộ suite, không lấy số lượng test làm mục tiêu.
