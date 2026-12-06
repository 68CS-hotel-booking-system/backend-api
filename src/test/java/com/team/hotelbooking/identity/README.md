# Kiểm thử module identity

Bộ test mô tả hành vi xác thực, phiên đăng nhập và hồ sơ cá nhân theo source hiện tại.
Ưu tiên bảo vệ tài khoản và tính toàn vẹn dữ liệu; số lượng test và phần trăm coverage không phải
tiêu chí duy nhất để giữ hoặc thêm bài kiểm.

## Các nhóm test

| Vị trí | Nội dung | Ranh giới kiểm chứng |
| --- | --- | --- |
| `domain/service` | Mật khẩu 8–128 ký tự; chuẩn hóa số Việt Nam/quốc tế | Java thuần, không DB |
| `application/usecase/impl` | Đăng nhập, Google, refresh, quên và đặt lại mật khẩu | Port/repository giả lập; Clock cố định |
| `api/dto/request` | Validation từng request và trường bị lỗi | Bean Validation; không chạy security chain |
| `api/dto/response` | Che access/refresh token khi chuyển thành chuỗi | Record thuần, không HTTP |
| `api/AuthCookieManagerTests` | Hạn và thuộc tính cookie; kiểm CSRF | Servlet request/response giả lập |
| `api/controller` | JSON, status, lỗi, cookie, ánh xạ input của API auth | MockMvc standalone; use case giả lập |
| `infrastructure/integration` | Chữ ký Google; adapter email và afterCommit | RSA cục bộ/SMTP giả lập; không gọi Google hoặc gửi thư thật |
| `integration` | Tạo tài khoản Google, cập nhật hồ sơ, vòng đời phiên và rollback | Spring Boot và PostgreSQL 17 Testcontainers |

## Kịch bản cần được giữ rõ

- **Đăng nhập:** email chuẩn hóa; sai thông tin không tiết lộ email có tồn tại; không cấp phiên cho
  tài khoản bị khóa/chưa xác minh; mật khẩu đổi trước khi khóa user làm đăng nhập bị từ chối.
- **Refresh:** xoay token giữ family, hạn phiên và rememberMe; token hết hạn không được thay mới;
  replay thu hồi family. Bài unit chỉ kiểm yêu cầu thu hồi; bài PostgreSQL kiểm việc thu hồi thực sự
  commit khi use case trả lỗi, đồng thời giữ phiên thuộc family khác.
- **Khôi phục mật khẩu:** phản hồi chung cho email không tồn tại/tài khoản bị khóa/cooldown;
  token chỉ lưu hash và có hạn; reset tăng authVersion, tiêu thụ token và thu hồi phiên.
  Lỗi DB khi đánh dấu token đã dùng phải rollback mật khẩu, authVersion và trạng thái phiên.
- **Google:** thiếu điện thoại không tạo tài khoản; tài khoản mới được xác minh/liên kết đúng;
  subject cũ dùng lại user cũ; subject khác không được chiếm email đã có.
- **Hồ sơ:** chuẩn hóa dữ liệu; giữ thông tin định danh và phiên; không ghi đè bằng version cũ;
  hai tab cạnh tranh chỉ có một bản cập nhật được lưu.
- **HTTP và email:** refresh token đi qua cookie, access token đi qua JSON; cookie auth phải qua
  kiểm CSRF; logout vẫn xóa cookie khi lưu thu hồi gặp lỗi. Email chỉ được giao cho executor sau
  commit; rollback không gửi và lỗi SMTP/executor không lan ngược vào luồng gọi.

## Cách viết và lựa chọn test

1. Tên Java dùng `should...When...`, `@DisplayName` tiếng Việt mô tả điều kiện và kết quả.
   Dùng Given–When–Then; kiểm ngoại lệ có thể gộp When/Then trong một assertion.
2. Một bài kiểm một hành vi. Replay cần hai lần gọi; lần gọi chuẩn bị dữ liệu thuộc Given.
   Kết quả của cùng một giao dịch có thể cần nhiều assertion.
3. Hiện ngay dữ liệu quyết định kết quả: mốc hết hạn, rememberMe, version và trạng thái tài khoản.
   `IdentityTestFixtures` chỉ giấu dữ liệu hợp lệ lặp lại của nhóm application.
4. Kiểm JSON/DB/kết quả thay cho tên lớp hoặc generic return type bằng reflection.
   Expected JSON không được sinh từ chính factory response đang được kiểm.
5. Chỉ kiểm interaction khi tác động đó thuộc yêu cầu: không cấp phiên khi bị từ chối,
   chỉ lưu hash, thu hồi token hoặc xếp hàng email. Không buộc thứ tự/lần gọi nội bộ vô cớ.
6. Clock được cố định khi ảnh hưởng kết quả; kiểm thời gian Java và fixture DB dùng cùng mốc.
   ID/khóa RSA/nonce ngẫu nhiên được giữ khi chỉ phục vụ tính duy nhất hoặc kiểm chữ ký,
   không quyết định kết quả mong đợi.
7. Dữ liệu PostgreSQL thuộc từng bài được xóa sau khi chạy. Test tranh chấp có barrier, timeout,
   kiểm dữ liệu cuối và đóng executor; không dùng transaction của test để rollback worker thread.
8. Các test tạo trigger lỗi tự xóa trigger/function sau khi chạy. Chưa cấu hình chạy song song
   các lớp integration dùng chung DB.

Đã loại nhóm kiểm tên response/nested DTO bằng reflection, các fixture phiên có user null không
đại diện luồng đăng nhập, và các bài lặp lại cùng một kiểm tra che token qua hai endpoint.
Kiểm che token được giữ thành bài riêng; những kịch bản Google, email và hồ sơ gộp nhiều hành vi
đã được tách hoặc parameterize để chỉ rõ tình huống hỏng.

## Truy vết

| Nhãn/yêu cầu | Bài kiểm tiêu biểu |
| --- | --- |
| UC-001 — Đăng nhập | `LoginServiceTests`, nhóm Login trong `AuthControllerResponseTests` |
| UC-002 — Khôi phục mật khẩu | `ForgotPasswordServiceTests`, `ResetPasswordServiceTests`, các bài reset trong `AuthSessionIntegrationTests` |
| UC-003 — Đăng ký | Nhóm Register trong `AuthControllerResponseTests`; các bài validation liên quan |
| UC-004 — Xác minh email | Bài xác minh email cấp phiên trong `AuthControllerResponseTests` |
| UC-005 — Google | `GoogleAccountServiceTests`, `GoogleIdTokensTests`, `GoogleAuthIntegrationTests` |
| UC-006 — Đăng xuất | Nhóm Logout trong `AuthControllerResponseTests` |
| UC-007 — Hồ sơ | `UserProfileIntegrationTests` |
| `auth-session` — Cơ chế phiên dùng chung | `RefreshTokenServiceTests`, nhóm Refresh HTTP và bài replay PostgreSQL |

Mã UC đối chiếu với `DO_AN/docs/usecase/auth`. Tag cho biết bài hỗ trợ chứng minh yêu cầu nào;
không đồng nghĩa UC/NFR đã được nghiệm thu toàn bộ. Validation dùng chung được ánh xạ trong bảng,
không gắn hàng loạt mã UC cho mọi request trong cùng bài.

## Chạy bằng PowerShell tại gốc backend

```powershell
# Tất cả test identity và JaCoCo mới; cần Docker Engine.
mvn "-Dtest=com.team.hotelbooking.identity.**.*Tests" clean verify

# Nhóm identity không dùng PostgreSQL/Testcontainers.
mvn "-Dtest=com.team.hotelbooking.identity.**.*Tests,!com.team.hotelbooking.identity.integration.*Tests" test

# Lọc test nhanh hỗ trợ UC-002; kiểm kết quả phải có test được chạy.
mvn "-Dtest=com.team.hotelbooking.identity.**.*Tests,!com.team.hotelbooking.identity.integration.*Tests" "-Dgroups=UC-002" test

# Kiểm hồi quy toàn backend và tạo báo cáo đầy đủ.
mvn clean verify
```

Hiện test vẫn chạy bằng Surefire; đợt chuẩn hóa identity không thay đổi Maven lifecycle hoặc CI.
Báo cáo ở `target/surefire-reports` và `target/site/jacoco/index.html`.
Coverage của lần chỉ chạy identity và lần chạy toàn backend phải được ghi rõ phạm vi; dùng
`clean` để tránh dữ liệu coverage cũ cộng vào lần đo sau.

Các bài hồ sơ dùng principal từ `jwt()`, chưa chứng minh toàn bộ đường xác minh JWT thật.
Bài Google HTTP giả lập dịch vụ xác minh Google; bài adapter ký RSA cục bộ không kiểm JWKS mạng.
Bài SMTP giả lập callback giao dịch; bài rollback phiên dùng transaction PostgreSQL thật.
Việc tăng authVersion được kiểm trong DB, chưa thay thế bài HTTP chứng minh access token cũ
bị từ chối. Các chức năng quản trị tài khoản/vai trò và đổi mật khẩu là phạm vi cần rà soát tiếp;
không suy từ các bài hiện có rằng toàn bộ identity hoặc mọi NFR đã được kiểm hết.

## Kiểm chứng đợt chuẩn hóa ngày 06/12/2026

- `mvn --offline --batch-mode --no-transfer-progress clean verify`: **964 test qua**, không lỗi hoặc
  bỏ qua; trong đó **196 trường hợp identity**. Thời gian toàn backend: 5 phút 28 giây.
- Lệnh lọc test nhanh theo `UC-002`: **13 test qua**, xác nhận tag có chọn đúng bài kiểm.
- Baseline và lần đo cuối cùng đều dùng bộ test toàn backend và cùng code production.
  Identity được tính từ package `com/team/hotelbooking/identity` và mọi package con trong XML JaCoCo.

| Phạm vi | Line trước → sau | Branch trước → sau |
| --- | --- | --- |
| Identity | 52,95% → 63,47% | 32,19% → 42,51% |
| Toàn backend | 85,12% → 86,49% | 61,46% → 62,82% |

Phạm vi JaCoCo toàn backend giữ nguyên 919 class. Kết quả trên là mốc của đợt chuẩn hóa,
không phải ngưỡng nghiệm thu hoặc cam kết coverage của những lần sửa code tiếp theo.
