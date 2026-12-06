# Rà soát chất lượng test các module ngoài identity

Mốc bắt đầu: commit `f82695f`, ngày 06/12/2026. Phạm vi là các module/package trong báo cáo JaCoCo:
booking, pricing, shared, hotel, payment, inventory và media. Đợt này giữ nguyên code production,
Maven/CI và nhóm test identity đã chuẩn hóa trước đó.

## Ưu tiên theo coverage ban đầu

Số liệu được tổng hợp từ counter package trong XML của lần `clean verify` toàn backend.
Module gồm package gốc và tất cả package con; không lấy trung bình phần trăm từng class.

| Nhóm | Line | Branch | Trọng tâm rà soát |
| --- | --- | --- | --- |
| booking | 94,36% | 65,56% | Báo cáo vận hành, phân quyền, đặt test đúng lớp được kiểm |
| pricing | 94,19% | 70,03% | Giá từng đêm, voucher, ngày và phạm vi khách sạn |
| shared | 93,88% | 74,14% | Phân trang, ánh xạ metadata và tính bất biến của response |
| hotel | 91,69% | 70,52% | Bài trùng, vai trò, chính sách hủy và dữ liệu liên hệ |
| payment | 88,00% | 61,73% | Quyền đọc/tạo thanh toán, hạn URL, cấu hình VNPay, IPN đồng thời |
| inventory | 85,93% | 64,91% | Ngày, lọc tìm kiếm, tranh phòng và trạng thái đã lưu |
| media | 80,00% | 51,74% | Gallery công khai, album rỗng và mã lỗi chính xác |

Coverage cao chỉ giúp chọn nơi cần kiểm tra kỹ. Quyết định giữ/xóa dựa trên hành vi được bảo vệ
và khả năng phát hiện lỗi của assertion.

## Những thay đổi đã thực hiện

| Phát hiện | Quyết định | Bài kiểm liên quan |
| --- | --- | --- |
| Ba cặp test có cùng input, cùng lời gọi và cùng assertion; tên nói đến khách sạn không tồn tại nhưng không dựng input phân biệt | Xóa ba bản trùng; giữ bài từ chối Admin trước khi truy cập repository | `UpdateHotelServiceTests`, `UpdateRoomServiceTests`, `UpdateRoomTypeServiceTests` |
| Một bài unit báo cáo gộp sai ngày, khách sạn ngoài phạm vi và người gọi sai vai trò | Tách từng điều kiện; dùng mock strict và stub theo case | `GetOperationsReportServiceTests` |
| Phép tính occupancy/ADR/RevPAR nằm trong file test service dù gọi trực tiếp result | Chuyển sang package/lớp tương ứng, tách metric và mẫu số bằng 0 | `booking/application/result/OperationsReportResultTests` |
| API báo cáo gộp sáu tình huống quyền và validation | Tách quyền Owner, lọc Admin, ngày sai, thiếu ngày và Customer | `OperationsReportIntegrationTests` |
| Bài giá từng đêm lấy kết quả một hàm production làm expected cho hàm production khác | Thay bằng bảng tám trường hợp có số tiền/nguồn giá kỳ vọng cố định; kiểm cả hai đường vào | `NightlyPriceResolverTests` |
| Nhiều lỗi ngày, catalog, vai trò, contact, nội dung khiếu nại và hợp đồng nằm chung một bài | Tách hoặc parameterize với tên điều kiện rõ; giữ các mã lỗi và ràng buộc quan trọng | Các bài service/domain của pricing, inventory, hotel, booking, payment |
| Voucher gộp cap, làm tròn, minimum, sàn tiền, mã không tồn tại, trạng thái và thời gian | Tách ca; dùng bảng số tiền kỳ vọng; kiểm DB khi request bị từ chối | `VoucherIntegrationTests` |
| Kiểm rollback khi hết phòng chỉ bắt `RuntimeException` | Bắt đúng `InventoryException/INSUFFICIENT_INVENTORY`, giữ kiểm không có booking/lượt voucher bị ghi dở | `VoucherIntegrationTests` |
| Test thanh toán gộp cổng tắt với booking của người khác; gộp URL còn hạn/hết hạn với quyền đọc | Tách các điều kiện; kiểm URL và mã lỗi cụ thể | `VnpayPaymentServiceTests` |
| Test cấu hình VNPay gộp adapter bị tắt, cấu hình thiếu, URL không tin cậy và sai merchant | Tách từng quy tắc; giữ kiểm chứng cấu hình/bảo mật | `VnpayGatewayAdapterTests` |
| Bài tranh phòng chỉ kiểm bộ đếm thành công/thất bại và chỉ đóng executor khi bài qua | Hiện rõ một phòng/20 luồng; cleanup trong finally; kiểm mỗi đêm có đúng một hold, chỉ một booking và khả dụng bằng 0 | `InventoryConcurrencyIntegrationTests` |
| Tạo payment đồng thời và IPN đồng thời chung một bài, chưa có barrier xuất phát | Tách hai bài, barrier, thời hạn chờ và cleanup executor; kiểm số giao dịch, số xác nhận và reservation | `VnpayPaymentIntegrationTests` |
| Bài rollback khoản thu muộn chấp nhận mọi runtime error | Yêu cầu lỗi data access và dấu hiệu chính xác của fault injection `refund failure`; giữ rollback và retry | `VnpayPaymentIntegrationTests` |
| Test gallery/phân trang có giá trị nhưng tên và bố cục thiếu nhất quán | Đổi tên theo hành vi, Given–When–Then; tăng kiểm mã lỗi/ảnh bìa và giữ assertion metadata | `GetPublicHotelGalleryServiceTests`, `PageResultMapperTests`, `PageResponseTests` |

Các vòng lặp/mẫu dữ liệu được đưa thành từng invocation để tên báo cáo chỉ rõ điều kiện hỏng.
Việc số test thay đổi không đồng nghĩa bổ sung cùng số lượng quy tắc mới.

## Các bài được giữ

- Test HTTP có expected JSON/status/header/field cụ thể được giữ vì bảo vệ đặc tả và dữ liệu được phép công khai.
- Test ownership, vai trò thật trong DB và từ chối JWT giả quyền được giữ; không thay bằng kiểm annotation hoặc mock đơn thuần.
- Test replay, version, rollback, migration và lịch sử tài chính được giữ vì kiểm trạng thái và transaction thật.
- Luồng hủy/hoàn tiền, từ chối rồi gửi duyệt lại, thu hồi quyền hoặc callback lỗi rồi retry có thể cần nhiều bước.
  Không tự động xóa hoặc chia chỉ vì tên có “and” hay bài gọi API nhiều lần; các bước phải phục vụ cùng hợp đồng nghiệp vụ.
- Barrier tăng khả năng tạo cạnh tranh và timeout tránh chờ vô hạn; một lần chạy không chứng minh mọi cách xen kẽ thread.
- Test kiến trúc và bootstrap vẫn có giá trị dù không có assertion dữ liệu thông thường: lỗi phụ thuộc module hoặc lỗi khởi tạo context làm bài thất bại.

## Cách kiểm chứng

```powershell
# Toàn bộ test và báo cáo JaCoCo mới, cần Docker.
mvn clean verify

# Kiểm riêng các luồng tích hợp vừa sửa.
mvn "-Dtest=InventoryConcurrencyIntegrationTests,VoucherIntegrationTests,VnpayPaymentIntegrationTests,OperationsReportIntegrationTests,VnpayGatewayAdapterTests" test

# Kiểm định dạng và whitespace.
mvn fmt:check
git diff --check
```

Giữ phạm vi đo JaCoCo như baseline; không loại class/nhánh khỏi báo cáo để làm tăng phần trăm.

## Kết quả kiểm chứng

- Nhóm unit/service/domain liên quan: **186 trường hợp qua**.
- Nhóm integration/adapter liên quan tại mốc kiểm tra: **66 trường hợp qua**.
- Lần cuối `mvn --offline --batch-mode --no-transfer-progress clean verify`: **1.021 test qua**,
  không lỗi hoặc bỏ qua; thời gian **3 phút 06 giây**. Lần này đã gồm assertion lỗi DB chính xác của VNPay.
- Coverage toàn backend giữ nguyên: **86,49% line**, **62,82% branch**, cùng **919 class**.
  Counter gốc trước/sau đều là 12.447/14.392 line và 3.167/5.041 branch; coverage của từng module
  trong bảng đầu cũng giữ nguyên.
- Số invocation trước/sau là 964/1.021. Ba bản trùng bị xóa; việc tách các trường hợp đang ẩn trong
  cùng một test/vòng lặp làm số invocation tăng. Đây không phải mục tiêu số lượng.
- Code production, cấu hình Maven/CI và toàn bộ test identity giữ nguyên so với baseline.

Các luồng tranh phòng, callback đồng thời và rollback đã chạy với PostgreSQL thật. Kết quả kiểm thử
được báo theo phạm vi này; không thay thế phép đo tải, kiểm dịch vụ ngoài thật hoặc nghiệm thu toàn bộ NFR.
