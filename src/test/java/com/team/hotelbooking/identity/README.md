# Kiểm thử module identity

Bộ test mô tả hành vi xác thực, phiên đăng nhập, hồ sơ và quản trị tài khoản theo source hiện tại.
Ưu tiên bảo vệ tài khoản và tính toàn vẹn dữ liệu; số lượng test và phần trăm coverage không phải
tiêu chí duy nhất để giữ hoặc thêm bài kiểm.

## Các nhóm test

| Vị trí | Nội dung | Ranh giới kiểm chứng |
| --- | --- | --- |
| `domain/service` | Mật khẩu 8–128 ký tự; chuẩn hóa số Việt Nam/quốc tế | Java thuần, không DB |
| `application/usecase/impl` | Đăng ký/xác minh/gửi lại email, đăng nhập, Google, refresh, khôi phục/đổi mật khẩu, trạng thái/vai trò và điều kiện truy vấn quản trị | Port/repository giả lập; Clock cố định |
| `api/dto/request` | Validation từng request và trường bị lỗi | Bean Validation; không chạy security chain |
| `api/dto/response` | Che access/refresh token khi chuyển thành chuỗi | Record thuần, không HTTP |
| `api/AuthCookieManagerTests` | Hạn và thuộc tính cookie; kiểm CSRF | Servlet request/response giả lập |
| `api/controller` | JSON, status, lỗi, cookie, ánh xạ input của API auth | MockMvc standalone; use case giả lập |
| `infrastructure/integration` | Chữ ký Google; adapter email và afterCommit | RSA cục bộ/SMTP giả lập; không gọi Google hoặc gửi thư thật |
| `integration` | Google, hồ sơ, phiên, đổi mật khẩu, trạng thái/vai trò, đồng thời và rollback | Spring Boot và PostgreSQL 17 Testcontainers; nhóm bảo mật mới gửi Bearer JWT thật |

## Kịch bản cần được giữ rõ

- **Đăng nhập:** email chuẩn hóa; sai thông tin không tiết lộ email có tồn tại; không cấp phiên cho
  tài khoản bị khóa/chưa xác minh; mật khẩu đổi trước khi khóa user làm đăng nhập bị từ chối.
- **Đăng ký/xác minh:** tạo tài khoản pending với CUSTOMER; lưu hash token, cấp phiên sau xác minh;
  token hết hạn, đã dùng, đã thu hồi hoặc sai chủ bị từ chối. Lỗi lưu token rollback đăng ký;
  lỗi tiêu thụ token rollback kích hoạt và không tạo phiên.
- **Gửi lại email:** kiểm quyền Admin và trạng thái đích; chặn trước cooldown, cho phép ngay tại biên;
  thu hồi token cũ và chỉ chấp nhận token thay thế.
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
- **Đổi mật khẩu:** kiểm mật khẩu hiện tại; lưu hash mới, tăng authVersion, thu hồi refresh token
  và token khôi phục chưa dùng. JWT cũ bị từ chối qua HTTP; phiên của tài khoản khác được giữ.
  Lỗi DB khi thu hồi phiên phải rollback cả thay đổi mật khẩu và token khôi phục.
- **Trạng thái:** kiểm quyền/trạng thái Admin, expectedVersion, cấm tự đổi trạng thái và chặn
  chuyển trạng thái trái với xác minh email. Lưu lịch sử, tăng authVersion/version và thu hồi phiên
  trong cùng transaction; không ghi lịch sử khi trạng thái không đổi hoặc version cũ.
- **Vai trò:** chỉ Admin khả dụng được thao tác; cấp lại/thu hồi lại không tạo tác động trùng;
  giữ CUSTOMER mặc định, cấm tự bỏ ADMIN và kiểm điều kiện bảo vệ admin hoạt động cuối cùng.
  Cùng JWT phải nhận quyền hiện tại từ DB sau khi cấp/thu hồi vai trò.
- **Truy vấn quản trị:** giữ ký tự `%`, `_`, `!` của từ khóa như dữ liệu; lọc trạng thái/vai trò/ngày,
  loại tài khoản đã xóa và phân trang có thứ tự phụ theo ID. Khách hàng không được đọc danh sách
  quản trị hoặc danh mục vai trò; vai trò bị vô hiệu hóa không xuất hiện trong danh mục.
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
| UC-003 — Đăng ký | `RegisterServiceTests`, `RegistrationVerificationIntegrationTests`, nhóm Register HTTP và validation |
| UC-004 — Xác minh email | `VerifyEmailServiceTests`, `RegistrationVerificationIntegrationTests`, bài cấp phiên HTTP |
| UC-005 — Google | `GoogleAccountServiceTests`, `GoogleIdTokensTests`, `GoogleAuthIntegrationTests` |
| UC-006 — Đăng xuất | Nhóm Logout HTTP và bài thu hồi đúng family trong `AuthSessionIntegrationTests` |
| UC-007 — Hồ sơ | `UserProfileIntegrationTests` |
| `auth-session` — Cơ chế phiên dùng chung | `RefreshTokenServiceTests`, nhóm Refresh HTTP và bài replay PostgreSQL |
| `identity-password` — Đổi mật khẩu | `ChangePasswordServiceTests`, `PasswordChangeIntegrationTests` |
| `identity-status` — Trạng thái tài khoản | `UpdateUserStatusServiceTests`, nhóm trạng thái trong `AccountAdministrationIntegrationTests` |
| `identity-roles` — Cấp/thu hồi quyền | `GrantRoleServiceTests`, `RevokeRoleServiceTests`, nhóm vai trò trong `AccountAdministrationIntegrationTests` |
| `identity-verification` — Gửi lại/xác minh email | `ResendUserVerificationEmailServiceTests`, `RegistrationVerificationIntegrationTests` |
| `identity-administration` — Truy vấn quản trị | `ListAdminUsersServiceTests`, `AdminUserQueriesIntegrationTests` |

Các nhãn `identity-*` mô tả phạm vi test, không tự gán thành mã UC/NFR chưa được đối chiếu tài liệu.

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
Nhóm `PasswordChangeIntegrationTests` đã bổ sung đường xác minh JWT thật qua HTTP trước/sau đổi mật khẩu;
nhóm `AccountAdministrationIntegrationTests` kiểm JWT khi khóa tài khoản và quyền hiện tại sau cấp/thu hồi.
Đường reset mật khẩu vẫn chưa có bài HTTP tương ứng chứng minh access token cũ bị từ chối.
không suy từ các bài hiện có rằng toàn bộ identity hoặc mọi NFR đã được kiểm hết.

Các lớp integration mới dùng chung `IdentityAccountFixture` trong package `integration`.
Fixture chỉ dựng/dọn tài khoản hợp lệ; vai trò, ID, số phiên, version và kết quả quyết định nằm trong test.
Mốc thời gian được chụp một lần để khớp decoder JWT dùng giờ hệ thống, rồi giữ cố định qua Clock nghiệp vụ;
các bài này không kiểm biên hết hạn JWT. Bài kiểm biên thời gian ở unit vẫn dùng mốc tuyệt đối cố định.

## Đợt bổ sung nghiệp vụ identity — nền `07a5ea6`

Giữ package/hậu tố hiện có: unit trong `application/usecase/impl`, PostgreSQL trong `integration`.
Không đổi code production, migration, Maven hoặc CI và không loại class khỏi JaCoCo.

| Nhóm | Bài kiểm và hành vi chính |
| --- | --- |
| Đổi mật khẩu | `ChangePasswordServiceTests`, `PasswordChangeIntegrationTests`: đúng/sai mật khẩu cũ, tài khoản bị khóa, thu hồi token, JWT cũ/mới và rollback khi thu hồi phiên lỗi |
| Trạng thái | `UpdateUserStatusServiceTests`, `AccountAdministrationIntegrationTests`: xác minh email, version cũ, no-op, tự thay đổi, lịch sử, thu hồi phiên và rollback |
| Cấp/thu hồi quyền | `GrantRoleServiceTests`, `RevokeRoleServiceTests`, `AccountAdministrationIntegrationTests`: quyền/trạng thái người gọi và đích, thao tác lặp lại, giữ CUSTOMER, bảo vệ ADMIN, quyền hiện tại trong DB và tranh chấp |
| Đăng ký/xác minh | `RegisterServiceTests`, `VerifyEmailServiceTests`, `RegistrationVerificationIntegrationTests`: chuẩn hóa, hash, tài khoản pending, hạn/token đã dùng/thu hồi/sai chủ, cấp phiên và rollback |
| Gửi lại xác minh | `ResendUserVerificationEmailServiceTests`, `RegistrationVerificationIntegrationTests`: cooldown trước/đúng biên, trạng thái đích, thu hồi token cũ và chấp nhận token thay thế |
| Truy vấn quản trị | `ListAdminUsersServiceTests`, `AdminUserQueriesIntegrationTests`: thời gian lọc, ký tự SQL LIKE, vai trò/trạng thái, tài khoản đã xóa, phân trang ổn định và cấm Customer đọc dữ liệu quản trị |
| Đăng xuất | Bài mới trong `AuthSessionIntegrationTests`: thu hồi family đã xoay và giữ family đăng nhập khác |

Bài unit bảo vệ admin cuối mô phỏng kết quả đếm từ port; bài đồng thời kiểm invariant trên dữ liệu thật
và đọc lại quyền/trạng thái sau khi chờ khóa. Barrier có timeout, worker được đóng trong `finally`.
Trigger gây lỗi được giới hạn theo dữ liệu fixture và tự xóa sau từng test. Các bài đăng ký/xác minh
giả lập kênh gửi email; kiểm afterCommit/SMTP thuộc nhóm adapter đã có.
Các bài tìm kiếm/phân trang giới hạn theo dấu nhận diện riêng trong tên fixture để không đếm dữ liệu
từ nhóm khác trong DB dùng chung; vẫn kiểm đủ số dòng, thứ tự, bộ lọc và các bản ghi đối chứng.

`CreateAdminUserService` vẫn là khung ném `NOT_IMPLEMENTED`; không thêm bài chỉ kiểm hằng số lỗi này
hoặc xem đó là nghiệp vụ tạo tài khoản quản trị đã triển khai.

```powershell
# Nhóm ưu tiên, cần Docker Engine.
mvn "-Dtest=ChangePasswordServiceTests,UpdateUserStatusServiceTests,GrantRoleServiceTests,RevokeRoleServiceTests,PasswordChangeIntegrationTests,AccountAdministrationIntegrationTests" test

# Tất cả test identity.
mvn "-Dtest=com.team.hotelbooking.identity.**.*Tests" test

# Đo đầy đủ, tránh cộng coverage của các lần chạy chọn lọc.
mvn clean verify
```

## Kiểm chứng cuối ngày 06/12/2026

- Bổ sung tám lớp unit, bốn lớp integration và bài đăng xuất trong `AuthSessionIntegrationTests`;
  tổng cộng **113 invocation mới**. Một số bài parameterized biểu diễn nhiều điều kiện;
  đây không phải số lượng quy tắc nghiệp vụ mới.
- `mvn --offline --batch-mode --no-transfer-progress clean verify`: **1.134 test qua**,
  không failure/error/skipped; **309 trường hợp identity**. Thời gian **5 phút 51 giây**.
- Các bài truy vấn quản trị đã qua cả lần chạy chọn lọc và full suite sau khi cô lập phạm vi fixture.
- Format, UTF-8/LF, package/đường dẫn và `git diff --check` đã được kiểm.

| Phạm vi | Line trước → sau | Branch trước → sau |
| --- | --- | --- |
| Identity | 63,47% → **91,09%** | 42,51% → **71,56%** |
| Identity `application/usecase/impl` | 47,87% → **93,90%** | 27,66% → **77,66%** |
| Toàn backend | 86,49% → **90,11%** | 62,82% → **66,67%** |

| Service ưu tiên | Line sau | Branch sau |
| --- | --- | --- |
| `ChangePasswordService` | 100% | 100% |
| `UpdateUserStatusService` | 100% | 91,67% |
| `GrantRoleService` | 100% | 100% |
| `RevokeRoleService` | 100% | 96,67% |

Hai lần đo đều chạy toàn bộ suite trên cùng **919 class production**; không thay exclusion để tăng điểm.
Module được tổng hợp từ counter package gốc và mọi package con trong XML, không lấy trung bình phần trăm class.
Số test đếm theo phần tử `testcase` trong XML và đối chiếu tổng Maven.

Coverage mô tả code đã chạy; các assertion và phạm vi phía trên mô tả hành vi được kiểm.
Bài đồng thời có giới hạn số luồng/lần chạy, không thay thế phép đo tải hoặc nghiệm thu toàn bộ NFR.
