# TRANG BÌA / THÔNG TIN ĐỒ ÁN

**ĐẠI HỌC QUỐC GIA THÀNH PHỐ HỒ CHÍ MINH**  
**TRƯỜNG ĐẠI HỌC CÔNG NGHỆ THÔNG TIN (UIT)**  
**KHOA MẠNG MÁY TÍNH VÀ TRUYỀN THÔNG**

[Chèn biểu trưng Trường Đại học Công nghệ Thông tin]

## BÁO CÁO ĐỒ ÁN MÔN HỌC

**Môn học** — Lập trình trên thiết bị di động  
**Lớp** — NT118.R11  
**Tên đề tài** — **ShareBox**  
*Ứng dụng Android hỗ trợ cho thuê và thuê đồ dùng giữa các cá nhân*

- **Giảng viên hướng dẫn (GVHD)** — [Học hàm, học vị, họ và tên]
- **Sinh viên thực hiện (SVTH) 1** — [Họ và tên] · MSSV [________] · Lớp [________]
- **Sinh viên thực hiện (SVTH) 2** — [Họ và tên] · MSSV [________] · Lớp [________]
- **Thời gian thực hiện** — Từ [ngày/tháng/năm] đến [ngày/tháng/năm]
- **Mức độ hoàn thành** — [____ % theo tiêu chí nghiệm thu]
- **Tự chấm điểm** — [____ / 10]

**Thành phố Hồ Chí Minh, tháng [__] năm [____]**

---

# LỜI CẢM ƠN

Em xin chân thành cảm ơn quý thầy cô Khoa Mạng máy tính và Truyền thông, Trường Đại học Công nghệ Thông tin, đã trang bị cho em những kiến thức nền tảng về lập trình trên thiết bị di động. Em đặc biệt cảm ơn giảng viên hướng dẫn học phần NT118.R11 đã đồng hành cùng em trong quá trình thực hiện đồ án ShareBox.

Trong quá trình xây dựng ứng dụng, em có dịp vận dụng kiến thức về thiết kế giao diện, xử lý bất đồng bộ và phân quyền dữ liệu. Bài toán cho thuê đồ dùng giúp em hiểu rõ hơn trách nhiệm của từng bên khi cùng tham gia một giao dịch. Em mong nhận được góp ý của quý thầy cô về quy trình thuê, trải nghiệm người dùng và phương pháp kiểm thử để tiếp tục hoàn thiện ứng dụng.

**Em xin chân thành cảm ơn!**

---

# MỤC LỤC

- Trang bìa / Thông tin đồ án
- Lời cảm ơn
- Mục lục
- Danh mục hình ảnh
- Danh mục bảng
- Danh mục từ viết tắt
- **Chương I. Khái quát về ứng dụng**
  - 1.1. Bài toán và đối tượng sử dụng
  - 1.2. Chức năng chính
  - 1.3. Điểm mới và ứng dụng
- **Chương II. Công nghệ áp dụng**
  - 2.1. Kiến trúc hệ thống
  - 2.2. Công nghệ và vai trò
  - 2.3. Luồng dữ liệu chính của ứng dụng
  - 2.4. Phân tích và thiết kế hệ thống
    - 2.4.1. Yêu cầu chức năng và phi chức năng
    - 2.4.2. Sơ đồ Use Case
    - 2.4.3. Thiết kế cơ sở dữ liệu (ERD)
    - 2.4.4. Thiết kế luồng gửi yêu cầu thuê và xác nhận giao dịch
- **Chương III. Các chức năng chính**
  - 3.1. Xây dựng giao diện và tổ chức Activity/Fragment
  - 3.2. Mô tả màn hình và chức năng
    - 3.2.1. Đăng nhập, đăng ký và xác minh email
    - 3.2.2. Trang chủ, Khám phá và bộ lọc
    - 3.2.3. Chi tiết sản phẩm
    - 3.2.4. Đăng tin mới và chỉnh sửa sản phẩm
    - 3.2.5. Nhắn tin và gửi yêu cầu thuê
    - 3.2.6. Tiến độ thuê, tài chính và tranh chấp
    - 3.2.7. Hồ sơ cá nhân, đánh giá và cài đặt
    - 3.2.8. Trợ lý tìm kiếm, thông báo và quản trị
  - 3.3. Kiểm thử và triển khai
    - 3.3.1. Kiểm thử chức năng và tự động
    - 3.3.2. Kiểm thử trên máy ảo và thiết bị thật
    - 3.3.3. Đóng gói và cài đặt bản Release
- **Chương IV. Tổng kết**
  - 4.1. Kết quả đạt được
  - 4.2. Hạn chế
  - 4.3. Hướng phát triển tương lai
  - 4.4. Kiến thức rút ra
- Bảng đóng góp
- Tài liệu tham khảo

*Số trang được cập nhật sau khi chèn hình và dàn trang trong Word.*

# DANH MỤC HÌNH ẢNH

- Hình 2.1: Kiến trúc Android, Supabase và Web Admin
- Hình 2.2: Sơ đồ Use Case tổng quát của ShareBox
- Hình 2.3: Sơ đồ ERD các bảng chính trên Supabase
- Hình 2.4: Sơ đồ tuần tự luồng gửi yêu cầu thuê và xác nhận giao dịch
- Hình 3.1: Điều hướng giữa các màn hình của ShareBox
- Hình 3.2: Đăng nhập bằng email và chọn tài khoản Google
- Hình 3.3: Đăng ký, xác minh email và khôi phục mật khẩu
- Hình 3.4: Trang chủ và danh sách sản phẩm trong Khám phá
- Hình 3.5: Bộ lọc địa điểm, danh mục và sắp xếp
- Hình 3.6: Chi tiết sản phẩm, lịch thuê và đánh giá
- Hình 3.7: Đăng tin, định dạng giá và quản lý tin của chủ đồ
- Hình 3.8: Box Chat và trạng thái gửi ảnh
- Hình 3.9: Chọn ngày, gửi yêu cầu thuê và phản hồi của chủ đồ
- Hình 3.10: Bàn giao, trả đồ và theo dõi tiền cọc
- Hình 3.11: Báo cáo tranh chấp và xem xét bằng chứng
- Hình 3.12: Hồ sơ, đánh giá sau giao dịch và giao diện sáng, tối
- Hình 3.13: Tìm kiếm bằng giọng nói và gợi ý sản phẩm
- Hình 3.14: Danh sách thông báo và màn hình đích
- Hình 3.15: Quản trị người dùng, sản phẩm và nhật ký hoạt động
- Hình 3.16: Kiểm tra gói cài đặt và khởi chạy trên Pixel 7

# DANH MỤC BẢNG

- Bảng 1.1: Các chức năng của ShareBox
- Bảng 2.1: Công nghệ sử dụng và vai trò
- Bảng 2.2: Dữ liệu chính lưu trên Supabase và bộ nhớ đệm cục bộ
- Bảng 2.3: Yêu cầu chức năng và phi chức năng của ShareBox
- Bảng 3.1: Vai trò của các Activity/Fragment chính
- Bảng 3.2: Kết quả kiểm thử
- Bảng 3.3: Kết quả quan sát trên emulator/thiết bị
- Bảng 3.4: Đối chiếu thông tin bản phát hành

# DANH MỤC TỪ VIẾT TẮT

| Từ viết tắt | Nghĩa tiếng Anh | Nghĩa tiếng Việt / Giải thích |
|---|---|---|
| AGP | Android Gradle Plugin | Trình bổ trợ Gradle cho Android |
| AI | Artificial Intelligence | Trí tuệ nhân tạo |
| API | Application Programming Interface | Giao diện lập trình ứng dụng |
| APK | Android Package | Gói cài đặt Android |
| BaaS | Backend as a Service | Dịch vụ cung cấp hạ tầng xử lý phía máy chủ |
| HTTP | Hypertext Transfer Protocol | Giao thức truyền siêu văn bản |
| HTTPS | Hypertext Transfer Protocol Secure | HTTP có bảo vệ đường truyền |
| JPEG | Joint Photographic Experts Group | Chuẩn nén ảnh dùng khi gửi ảnh trò chuyện |
| JSON | JavaScript Object Notation | Định dạng trao đổi dữ liệu |
| LRU | Least Recently Used | Cơ chế loại bỏ mục lâu không được sử dụng nhất |
| MVP | Minimum Viable Product | Phiên bản sản phẩm tối thiểu có thể sử dụng |
| OAuth | Open Authorization | Khuôn khổ ủy quyền, được sử dụng trong tích hợp Google |
| OTP | One-Time Password | Mã dùng một lần |
| REST | Representational State Transfer | Kiểu kiến trúc giao tiếp theo tài nguyên |
| RLS | Row-Level Security | Kiểm soát quyền truy cập theo từng dòng dữ liệu |
| RPC | Remote Procedure Call | Gọi thủ tục từ xa |
| SDK | Software Development Kit | Bộ công cụ phát triển phần mềm |
| SQL | Structured Query Language | Ngôn ngữ truy vấn có cấu trúc |
| UI | User Interface | Giao diện người dùng |
| URL | Uniform Resource Locator | Địa chỉ tài nguyên |
| XML | Extensible Markup Language | Ngôn ngữ đánh dấu dùng để khai báo giao diện và tài nguyên |

# Chương I: KHÁI QUÁT VỀ ỨNG DỤNG

## 1.1. Bài toán và đối tượng sử dụng

Khi cần thuê máy ảnh trong vài ngày, người thuê thường phải liên hệ với nhiều chủ đồ để hỏi giá, địa điểm nhận máy, lịch trống và mức cọc. Nếu hai bên chỉ trao đổi qua tin nhắn, việc tìm lại ngày trả đã thống nhất hay số tiền đã nhận có thể mất nhiều thời gian. Từ tình huống này, em xây dựng ShareBox để liên kết tin đăng, hội thoại và giao dịch, giúp hai bên theo dõi từng lần xác nhận và đánh giá sau khi trả đồ.

Em xác định ba nhóm người sử dụng. **Người thuê** tìm kiếm, so sánh đồ dùng, chọn thời gian và gửi yêu cầu. **Chủ đồ** quản lý tin đăng, phản hồi yêu cầu và cùng người thuê xác nhận việc giao nhận. Một người có thể vừa là chủ đồ trong giao dịch này, vừa là người thuê trong giao dịch khác. **Quản trị viên** có quyền kiểm tra nội dung và phân xử tranh chấp.

Trong phạm vi đồ án, em tập trung vào hình thức cho thuê tính phí theo ngày. Mỗi tin đăng đại diện cho một hiện vật. Chủ đồ có thể yêu cầu đặt cọc tùy theo sản phẩm. Hai bên thanh toán trực tiếp với nhau bên ngoài ứng dụng. ShareBox ghi nhận xác nhận của bên nhận tiền và theo dõi riêng tiền thuê với tiền cọc.

## 1.2. Chức năng chính

**Bảng 1.1: Các chức năng của ShareBox**

| Nhóm chức năng | Người sử dụng | Kết quả chính |
|---|---|---|
| Tài khoản | Người dùng | Đăng ký, xác minh email, đăng nhập bằng mật khẩu hoặc Google, khôi phục phiên và mật khẩu |
| Danh mục và tìm kiếm | Người thuê | Tìm theo từ khóa, lọc, sắp xếp, lưu yêu thích, xem lịch và đánh giá |
| Quản lý sản phẩm | Chủ đồ | Đăng, sửa, ẩn, hiện và đề nghị gỡ tin theo điều kiện |
| Trao đổi | Hai bên | Nhắn tin theo sản phẩm, gửi ảnh, xem trạng thái chưa đọc, chặn hoặc bỏ chặn |
| Giao dịch | Hai bên | Gửi yêu cầu, quyết định cho thuê, xác nhận giao và trả, đề nghị hủy |
| Tài chính | Hai bên | Xác nhận đã nhận tiền, theo dõi phí thuê và tất toán cọc |
| Tranh chấp | Hai bên và quản trị viên | Ghi nhận sự việc, nộp bằng chứng, xem xét và phân xử |
| Cá nhân | Người dùng | Quản lý hồ sơ, xem lịch sử, đánh giá đối tác, cài đặt và nhận thông báo |
| Hỗ trợ tìm kiếm | Người thuê | Nhập bằng giọng nói, nhận gợi ý sản phẩm qua trợ lý AI |
| Quản trị | Quản trị viên | Theo dõi tài khoản, tin đăng, danh mục, tranh chấp và nhật ký |

Em trình bày chi tiết các chức năng trong Bảng 1.1 ở mục 3.2 và kết quả kiểm thử ở mục 3.3.

## 1.3. Điểm mới và ứng dụng

Em thiết kế hai cách bắt đầu một giao dịch. Nếu muốn hỏi thêm về tình trạng sản phẩm, người thuê có thể trao đổi với chủ đồ trước khi chọn ngày. Nếu thông tin trên tin đăng đã đầy đủ, người thuê có thể chọn ngày ngay từ màn hình chi tiết. Trong cả hai trường hợp, ứng dụng kiểm tra lịch và gắn yêu cầu thuê với hội thoại về đúng sản phẩm đó.

Ví dụ, với đơn giá 100.000 đồng/ngày, một lượt thuê từ ngày 10 đến hết ngày 12 kéo dài ba ngày và có phí thuê 300.000 đồng. Nếu người thuê đặt cọc 500.000 đồng, chủ đồ nhận tổng cộng 800.000 đồng nhưng chỉ có 300.000 đồng là doanh thu thuê. Ứng dụng theo dõi riêng 500.000 đồng tiền cọc cho đến khi tất toán. Nếu không có lịch khác, lượt thuê tiếp theo có thể bắt đầu từ ngày 13.

# Chương II: CÔNG NGHỆ ÁP DỤNG

## 2.1. Kiến trúc hệ thống

[Chèn Hình 2.1: Kiến trúc Android, Supabase và Web Admin]

Em tổ chức ShareBox thành ba thành phần chính. Ứng dụng Android phục vụ người thuê và chủ đồ, Web Admin phục vụ quản trị viên, còn Supabase quản lý tài khoản và dữ liệu dùng chung. Hai giao diện gửi yêu cầu qua HTTPS và ứng dụng Android nhận sự kiện thay đổi qua WebSocket. Trong luồng gợi ý sản phẩm, Edge Function gọi Gemini thay cho thiết bị của người dùng.

- **Ứng dụng Android.** Em dùng `MainActivity` để điều phối màn hình. Các Fragment hiển thị trạng thái và chuyển thao tác của người dùng tới `ShareBoxViewModel` hoặc `SupabaseSessionViewModel`. Em tách phần xử lý hội thoại, tiến độ thuê và trợ lý tìm kiếm vào ba lớp `ChatController`, `RentalProgressController` và `AssistantController`.
- **Truy cập dữ liệu.** `SupabaseSessionRepository` quản lý phiên đăng nhập. `SupabaseDataRepository` điều phối các lớp API trong `data/supabase/api/` và chuyển dữ liệu JSON thành các đối tượng mà ứng dụng sử dụng. `SupabaseRealtime` nhận sự kiện qua WebSocket.
- **Phía máy chủ.** PostgREST hỗ trợ truy cập bảng và gọi RPC. PostgreSQL thực thi các ràng buộc, chính sách RLS, trigger và hàm kiểm tra quyền của người gọi. Storage lưu các tệp ảnh. Em tổ chức bốn Edge Function trong `supabase/functions/` gồm `sharebox-email-verification`, `sharebox-recommendations`, `box-chat-media` và `account-deletion`.
- **Web Admin.** Em xây dựng trang quản trị trong `admin-web/` bằng HTML, CSS và JavaScript để có thể triển khai tĩnh trên Vercel. Trang quản trị sử dụng chung hệ thống tài khoản và gọi các RPC theo quyền của quản trị viên. Ứng dụng Android kết nối trực tiếp với Supabase nên vẫn hoạt động độc lập với trang quản trị.

## 2.2. Công nghệ và vai trò

**Bảng 2.1: Công nghệ sử dụng và vai trò**

| Thành phần | Phiên bản hoặc cấu hình sử dụng | Vai trò |
|---|---|---|
| Java và XML | Mức tương thích Java 11, JDK 17 theo README | Xử lý nghiệp vụ, khai báo bố cục, chuỗi và màu |
| Android Studio, Android SDK | Không ấn định phiên bản IDE, minSdk 26, compileSdk và targetSdk 37 | Phát triển, chạy máy ảo, đóng gói |
| Gradle và AGP | Wrapper 9.5.0, AGP 9.3.3 | Tự động hóa biên dịch và tối ưu bản Release |
| ViewBinding, BuildConfig | Bật trong module `:app` | Truy cập View theo kiểu và đọc cấu hình bản dựng |
| AppCompat, ConstraintLayout | 1.7.0, 2.2.1 | Thành phần giao diện và bố cục |
| Navigation Fragment, Lifecycle | 2.8.9, ViewModel và LiveData 2.8.7 | Điều hướng và quan sát trạng thái |
| RecyclerView, SwipeRefreshLayout | 1.4.0, 1.2.0 | Danh sách và thao tác kéo để tải lại |
| Retrofit, OkHttp | 2.9.0, 4.12.0 | Gọi HTTP, truyền ảnh, kết nối WebSocket |
| Google Sign-In, OAuth 2.0 | Credentials và Credentials Play Services Auth 1.6.0, Google ID 1.2.1 | Chọn tài khoản và lấy mã định danh Google |
| Supabase Auth | API xác thực qua HTTP | Đăng nhập, xác minh, làm mới phiên |
| PostgreSQL, PostgREST, RLS | Quy tắc nghiệp vụ trong SQL, phiên bản máy chủ chưa xác định | Lưu quan hệ, phân quyền và cập nhật nguyên tử |
| Supabase Storage, Realtime | Đường dẫn đối tượng và đăng ký sự kiện theo mã nguồn | Lưu ảnh và thông báo thay đổi dữ liệu |
| Edge Functions, Gemini | TypeScript, mô hình chọn qua `GEMINI_MODEL` | Xử lý tác vụ phía máy chủ và diễn giải yêu cầu tìm kiếm |

Em khai báo các thư viện trong `app/build.gradle.kts`, phiên bản AGP trong `gradle/libs.versions.toml` và phiên bản Gradle trong `gradle/wrapper/gradle-wrapper.properties`. Tệp `README.md` hướng dẫn chuẩn bị JDK 17. Em dùng Kotlin DSL trong các tệp `.kts` để cấu hình bản dựng và dùng Java, XML để xây dựng các màn hình Android.

## 2.3. Luồng dữ liệu chính của ứng dụng

**Bảng 2.2: Dữ liệu chính lưu trên Supabase và bộ nhớ đệm cục bộ**

| Nhóm dữ liệu | Nguồn lưu trữ phía máy chủ | Biểu diễn và xử lý cục bộ |
|---|---|---|
| Tài khoản | Supabase Auth, `profiles`, `user_settings` | `SupabaseSessionStore` dùng AES/GCM và Android Keystore để bảo vệ phiên |
| Sản phẩm | `categories`, `products`, `product_media`, `favorites` | Danh mục trong bộ nhớ, lọc và sắp xếp theo lựa chọn |
| Ảnh đại diện và tin đăng | Bucket `avatar`, `product-media` | `PageImageLoader` giải mã theo kích thước hiển thị, lưu ảnh đủ điều kiện vào bộ đệm đĩa tối đa 48 MiB |
| Trò chuyện | `conversations`, `messages`, hàm `box-chat-media` | Ảnh nháp trong vùng cache, hàng đợi gửi và bong bóng tạm trong phiên |
| Thuê và lịch | `transactions`, `rental_reservations`, `sharebox_chat_private.rental_progress` | Lịch hiển thị, ngày đang chọn và trạng thái giao nhận |
| Thu chi | `payment_obligations`, `payment_confirmations`, `finance_entries` | Tổng hợp tiền thuê, cọc, khoản chờ thu và chờ hoàn |
| Tranh chấp | `disputes`, `dispute_evidences` | Hiển thị hồ sơ tranh chấp và bằng chứng được phép xem |
| Đánh giá | `ratings`, điểm tổng hợp trên `profiles` | `feedbackCache` có tối đa 32 mục, hiệu lực 30 giây cho mỗi sản phẩm |
| Thông báo | `notifications`, tùy chọn trong `user_settings` | Danh sách, chỉ báo chưa đọc và thông báo hệ thống khi nhận sự kiện |

**Luồng đọc.** Sau khi xác định phiên đăng nhập, ứng dụng tải danh mục và liên kết mã sản phẩm cục bộ với định danh tương ứng trên Supabase. Khi người dùng mở một sản phẩm, ứng dụng truy vấn lịch đã đặt và các đánh giá. Để giảm số lần tải lại ảnh, em dành tối đa `48 × 1024 × 1024` byte, tương đương 48 MiB, cho bộ đệm đĩa của `PageImageLoader`. Ứng dụng có thể dùng lại ảnh công khai và ảnh sản phẩm có URL ký hợp lệ trong thời gian dưới một giờ. Ảnh riêng tư trong hội thoại có cơ chế truy cập riêng.

**Luồng ghi.** Trường `products.owner_id` xác định chủ tin đăng. Mỗi hội thoại liên kết một sản phẩm với chủ đồ và người thuê. Khi hai bên bắt đầu giao dịch, máy chủ ghi mã hội thoại vào `transactions.conversation_id` và mã giao dịch vào `conversations.transaction_id`. Nhờ liên kết này, hai bên có thể tra cứu khoản thanh toán, đánh giá và tranh chấp theo từng giao dịch.

**Kiểm soát quyền.** Em sử dụng khóa công khai và phiên đăng nhập để ứng dụng gửi yêu cầu đến Supabase. Máy chủ kiểm tra quyền của người gọi trong các RPC đặc quyền. Chẳng hạn, khi nhận yêu cầu thuê, máy chủ xác định người gửi có phải người thuê trong hội thoại hay không, kiểm tra trạng thái tài khoản, quan hệ chặn giữa hai bên và lịch của sản phẩm. Trên giao diện, ứng dụng chỉ hiển thị các thao tác phù hợp với vai trò của người dùng.

## 2.4. Phân tích và thiết kế hệ thống

### 2.4.1. Yêu cầu chức năng và phi chức năng

Nhóm phân loại yêu cầu theo nghiệp vụ của từng tác nhân (FR) và các tiêu chí chất lượng dùng chung cho ứng dụng (NFR).

**Bảng 2.3: Yêu cầu chức năng và phi chức năng của ShareBox**

| Mã | Đối tượng hoặc tiêu chí | Yêu cầu |
|---|---|---|
| FR01 | Người thuê | Tìm sản phẩm, xem lịch thuê, trao đổi với chủ đồ, gửi yêu cầu thuê và đánh giá sau giao dịch. |
| FR02 | Chủ đồ | Quản lý tin đăng, chấp nhận hoặc từ chối yêu cầu thuê và xác nhận các khoản tiền đã nhận. |
| FR03 | Hai bên giao dịch | Xác nhận bàn giao và trả đồ, theo dõi tiền cọc, mở tranh chấp và gửi bằng chứng khi cần. |
| FR04 | Quản trị viên | Xem hồ sơ tranh chấp, xem xét bằng chứng và ghi nhận phán quyết. |
| NFR01 | Bảo mật | Hỗ trợ đăng nhập Google qua OAuth 2.0, bảo vệ khóa mã hóa phiên bằng Android Keystore, giới hạn truy cập theo hàng bằng RLS và kiểm tra quyền trong các RPC đặc quyền. |
| NFR02 | Hiệu năng | Giới hạn bộ đệm ảnh trên đĩa ở 48 MiB, lưu kết quả đánh giá trong 30 giây và tải ảnh trò chuyện lên bất đồng bộ sau khi thu nhỏ cạnh dài còn tối đa 1.280 px và nén JPEG ở mức chất lượng 80. |
| NFR03 | Giao diện | Hỗ trợ chế độ sáng và tối, phân biệt văn bản gợi ý với nội dung người dùng nhập ở cả hai chế độ. |

### 2.4.2. Sơ đồ Use Case

[Chèn Hình 2.2: Sơ đồ Use Case tổng quát của ShareBox]

Nhóm xác định vai trò người thuê và chủ đồ theo từng sản phẩm. Một người có thể đăng đồ của mình và thuê đồ của người khác. Trong cùng một giao dịch, người thuê khởi tạo yêu cầu, chủ đồ phản hồi và hai bên cùng xác nhận việc giao nhận. Khi phát sinh tranh chấp, quản trị viên xem xét bằng chứng và quyết định cách phân chia tiền cọc.

### 2.4.3. Thiết kế cơ sở dữ liệu (ERD)

[Chèn Hình 2.3: Sơ đồ ERD các bảng chính trên Supabase]

Nhóm tổ chức dữ liệu quanh sản phẩm và giao dịch thuê. Các quan hệ chính gồm:

- **Người dùng và tin đăng.** Mỗi hồ sơ (`profiles`) tương ứng với một người dùng có thể sở hữu nhiều sản phẩm (`products.owner_id`). Mỗi sản phẩm có thể có nhiều ảnh liên kết qua `product_media.product_id`.
- **Trao đổi.** Mỗi hội thoại (`conversations`) gắn với một sản phẩm, một chủ đồ và một người thuê. Các tin nhắn thuộc hội thoại thông qua `messages.conversation_id`. Hội thoại có thể tồn tại trước khi hai bên phát sinh giao dịch.
- **Giao dịch.** Mỗi bản ghi `transactions` liên kết với sản phẩm và hội thoại tương ứng. Lịch giữ chỗ (`rental_reservations`), nghĩa vụ thanh toán (`payment_obligations`), tranh chấp (`disputes`) và đánh giá (`ratings`) cùng tham chiếu đến giao dịch qua `transaction_id`.
- **Thông báo.** Hệ thống xác định người nhận qua `notifications.user_id` và dùng `reference_id` kết hợp với loại thông báo để mở hội thoại hoặc giao dịch liên quan.

### 2.4.4. Thiết kế luồng gửi yêu cầu thuê và xác nhận giao dịch

[Chèn Hình 2.4: Sơ đồ tuần tự luồng gửi yêu cầu thuê và xác nhận giao dịch]

1. **Người thuê chọn ngày.** Ứng dụng mở lại hoặc tạo hội thoại cho sản phẩm. Người thuê có thể gửi yêu cầu ngay cả khi chưa gửi tin nhắn.
2. **Ứng dụng gửi yêu cầu.** `ChatController` chuyển mã hội thoại, ngày bắt đầu và ngày kết thúc đến RPC `request_box_chat_rent` qua lớp dữ liệu và `ChatApi`.
3. **Máy chủ kiểm tra và ghi nhận.** Hệ thống kiểm tra tài khoản, vai trò người thuê, quyền trao đổi và lịch trống. Nếu hợp lệ, hệ thống tạo giao dịch `PENDING` với thời hạn phản hồi 48 giờ, liên kết giao dịch với hội thoại và gửi thông báo trong cuộc trò chuyện. Tiền thuê tính cả ngày bắt đầu và ngày kết thúc.
4. **Chủ đồ phản hồi.** Ứng dụng gọi `resolve_box_chat_rent`. Nếu chủ đồ từ chối, giao dịch chuyển sang `REJECTED`. Nếu chủ đồ chấp nhận, máy chủ kiểm tra lại lịch để tránh trùng ngày với giao dịch khác vừa được xác nhận.
5. **Hệ thống xác nhận lịch thuê.** Khi lịch vẫn trống, máy chủ tạo bản ghi `ACTIVE` trong `rental_reservations` và chuyển giao dịch sang `ACCEPTED`. Nếu lịch đã trùng, hệ thống báo xung đột và không tạo thêm lịch đặt.

# Chương III: CÁC CHỨC NĂNG CHÍNH

## 3.1. Xây dựng giao diện và tổ chức Activity/Fragment

### 3.1.1. Thiết kế giao diện

Em tổ chức các lớp Java trong `app/src/main/java/com/example/shareboxapp/` và các bố cục XML trong `app/src/main/res/layout/`. Ba tệp `screen_frame.xml`, `component_field.xml` và `component_composer.xml` lần lượt định nghĩa khung màn hình, ô nhập liệu và vùng soạn tin. Từ các thành phần dùng chung này, em sử dụng `Page` và `PageWidgets` để bổ sung nội dung bằng Java theo dữ liệu và vai trò của người xem.

Em dùng ViewBinding để truy cập các thành phần giao diện qua những lớp như `ComponentAuthHeaderBinding` và `ComponentComposerBinding`. Khi người dùng đổi chế độ sáng hoặc tối, `MainActivity` gọi `AppCompatDelegate` và Android chọn bộ màu tương ứng trong `values/` hoặc `values-night/`. Để người dùng dễ phân biệt lời gợi ý với nội dung đã nhập, em dùng màu `sb_input_hint` với giá trị `#94A3B8` trên nền sáng và `#64748B` trên nền tối. Nội dung đã nhập sử dụng màu `sb_ink`. Em dự kiến đo thêm độ tương phản trên từng nền.

Trong lúc chờ tải lịch và đánh giá, ứng dụng hiển thị các thanh mô phỏng dòng chữ (*skeleton*) ở vị trí nội dung sắp xuất hiện. Với ảnh đang tải, em dùng `sb_image_loading.xml`. Cách này giúp người xem phân biệt trạng thái đang tải với trường hợp sản phẩm chưa có đánh giá. Riêng màn hình khởi động dùng thanh tiến độ tuyến tính đến 100% để báo hiệu quá trình chuyển vào ứng dụng. Tỷ lệ này không biểu thị tốc độ mạng.

### 3.1.2. Tổ chức điều hướng

[Chèn Hình 3.1: Điều hướng giữa các màn hình của ShareBox]

Khi mở ứng dụng, người dùng đi từ `MainActivity` qua `splash` đến `auth` hoặc `home` tùy theo trạng thái phiên. Từ `explore`, người dùng mở `product` để xem chi tiết. Chủ đồ có thể chuyển đến `create_product` để chỉnh sửa tin, còn người thuê có thể vào `chat` rồi mở `tx_detail` để theo dõi giao dịch. Em tập hợp các chức năng tài khoản trong nhánh `profile`.

**Bảng 3.1: Vai trò của các Activity/Fragment chính**

| Activity/Fragment | Bố cục hoặc thành phần liên quan | Vai trò |
|---|---|---|
| `MainActivity` | `activity_main.xml`, `NavHostFragment` | Quản lý đích hiện tại, thanh điều hướng dưới và chuyển màn hình theo phiên |
| `SplashFragment` | `screen_splash.xml` | Hiển thị tiến trình ban đầu và báo hoàn tất cho Activity |
| `AuthenticationFragment`, `VerifyEmailFragment` | `screen_auth.xml`, `component_auth_header.xml` | Đăng nhập, đăng ký, khôi phục mật khẩu và chờ xác minh |
| `HomeFragment`, `ExploreFragment`, `WishlistFragment` | `screen_home.xml`, `screen_explore.xml`, `screen_wishlist.xml` | Khám phá, lọc và lưu sản phẩm |
| `ProductDetailFragment` | `screen_product.xml` | Hiển thị ảnh, thông tin thuê, lịch, đánh giá và hành động theo vai trò |
| `ListingEditorFragment`, `MyListingsFragment` | `screen_create_product.xml`, `screen_my_products.xml` | Soạn tin, sửa thông tin và quản lý trạng thái |
| `InboxFragment`, `BoxChatFragment` | `screen_chats.xml`, `screen_chat.xml` | Quản lý hội thoại, gửi ảnh và bắt đầu thuê |
| `AiChatFragment` | `screen_ai_chat.xml` | Tiếp nhận yêu cầu tìm kiếm và hiển thị gợi ý |
| `TransactionsFragment`, `TransactionDetailFragment` | `screen_transactions.xml`, `screen_tx_detail.xml` | Theo dõi giao dịch và các mốc xác nhận |
| `PaymentFragment`, `FinanceFragment` | `screen_payment.xml`, `screen_finance.xml` | Nghĩa vụ thanh toán và thống kê thu chi |
| `ProfileFragment`, `EditProfileFragment`, `SettingsFragment` | `screen_profile.xml`, `screen_edit_profile.xml`, `screen_settings.xml` | Hồ sơ, thông tin liên hệ và cài đặt |
| `NotificationsFragment` | `screen_notifications.xml` | Xem thông báo và mở đối tượng liên quan |
| `AdminDisputesFragment` | `screen_admin_disputes.xml` | Quản trị viên xem xét và phân xử tranh chấp |

Em khai báo các đích điều hướng trong `res/navigation/sharebox_graph.xml`. `MainActivity` sử dụng `ScreenFragmentFactory` và bộ điều khiển của `NavHostFragment` để chuyển màn hình theo trạng thái phiên. Thanh điều hướng dưới gồm Trang chủ, Khám phá, Tin nhắn và Cá nhân. Nút ở giữa mở trình đăng tin từ các khu vực này.

## 3.2. Mô tả màn hình và chức năng

### 3.2.1. Đăng nhập, đăng ký và xác minh email

**Đăng nhập bằng email.** Người dùng nhập email và mật khẩu. Khi Supabase cấp phiên đăng nhập hợp lệ, ứng dụng lưu thông tin cần thiết để khôi phục phiên ở lần mở sau. Em dùng `PasswordValidator` cho ba thao tác đăng ký, đặt lại và đổi mật khẩu. Mật khẩu mới phải có ít nhất tám ký tự, gồm chữ hoa và chữ thường Latin, chữ số và ký tự đặc biệt. Ở màn hình đăng nhập, ứng dụng vẫn tiếp nhận mật khẩu cũ để người dùng có thể truy cập tài khoản.

**Đăng nhập Google.** Em tích hợp Credential Manager trong `GoogleIdTokenRequest` và lấy mã ứng dụng web từ `default_web_client_id`. Ứng dụng gửi giá trị băm SHA-256 của nonce trong yêu cầu tới Google. Sau khi người dùng chọn tài khoản, `AuthApi` gửi ID token cùng nonce gốc tới Supabase với tên nhà cung cấp `google`. Ứng dụng hoàn tất đăng nhập khi Supabase cấp phiên hợp lệ.

[Chèn Hình 3.2: Đăng nhập bằng email và chọn tài khoản Google]

**Đăng ký.** Sau khi người dùng gửi thông tin hợp lệ, `VerifyEmailFragment` hiển thị địa chỉ nhận thư và hướng dẫn mở liên kết. Em thiết kế luồng này để người dùng có thể mở thư trên máy tính rồi quay lại điện thoại. Ứng dụng hỗ trợ liên kết `com.example.shareboxapp://auth/confirm` và kiểm tra trạng thái xác minh với Supabase qua lớp quản lý phiên. Khi email đã được xác minh, ứng dụng đưa người dùng về màn hình đăng nhập.

**Quên mật khẩu.** Để đặt lại mật khẩu, người dùng nhập mã nhận qua email. `AuthenticationFragment` chấp nhận chuỗi 6–10 chữ số và `AuthApi` gửi mã với loại `recovery`. Sau khi xác thực mã, người dùng có thể đặt mật khẩu mới. Em dùng chung `ResendCooldown` cho hai thao tác gửi lại liên kết đăng ký và gửi lại mã khôi phục. Nút gửi lại hiển thị thời gian đếm ngược trong 60 giây. Máy chủ vẫn áp dụng giới hạn gửi thư riêng.

[Chèn Hình 3.3: Đăng ký, xác minh email và khôi phục mật khẩu]

### 3.2.2. Trang chủ, Khám phá và bộ lọc

Trên Trang chủ, người dùng có thể tìm kiếm, xem các tin đăng, mở chi tiết hoặc lưu sản phẩm yêu thích. Em dùng `ProductCardRenderer` để trình bày ảnh và các thao tác trên thẻ sản phẩm một cách nhất quán giữa Trang chủ và Khám phá.

[Chèn Hình 3.4: Trang chủ và danh sách sản phẩm trong Khám phá]

Trong `ExploreFragment`, em bố trí danh mục trên một hàng cuộn ngang và đặt ba bộ lọc giá thuê theo ngày, địa điểm, tình trạng bên dưới. Người dùng có thể nhập tên địa điểm để tìm nhanh trong danh sách, sắp xếp theo tin mới nhất hoặc theo giá tăng, giảm dần và chuyển giữa dạng lưới với danh sách. Khi người dùng bỏ lọc, ứng dụng giữ nguyên từ khóa, cách sắp xếp và chế độ xem. Em đã bỏ lựa chọn “Miễn phí” để phù hợp với hình thức cho thuê có tính phí.

[Chèn Hình 3.5: Bộ lọc địa điểm, danh mục và sắp xếp]

### 3.2.3. Chi tiết sản phẩm

Trước khi gửi yêu cầu, người thuê có thể xem ảnh, giá theo ngày, mức cọc, mô tả, tình trạng, khu vực và thông tin chủ đồ. Em dùng RPC `get_product_booked_ranges` để hiển thị các khoảng ngày đã có người đặt. Vì lịch có thể thay đổi trong lúc người thuê đang chọn ngày, máy chủ kiểm tra lại khoảng thuê khi nhận yêu cầu.

Để tính điểm của từng sản phẩm, em dùng `get_product_public_reviews` để nối ba bảng `ratings`, `transactions` và `profiles`. Hàm chỉ lấy đánh giá mà người thuê gửi cho chủ đồ trong các giao dịch của sản phẩm đó. Hàm tính điểm trung bình và tổng số lượt trước khi chọn năm nhận xét mới nhất. Chẳng hạn, nếu một sản phẩm có 12 đánh giá, người xem đọc được tối đa năm nhận xét nhưng điểm trung bình vẫn phản ánh cả 12 lượt.

Trong `SupabaseDataRepository.feedback()`, em cho hai truy vấn lấy đánh giá sản phẩm và uy tín chủ đồ chạy song song. Nếu sản phẩm chưa có nhận xét, ứng dụng có thể hiển thị điểm của chủ đồ kèm nhãn ghi rõ nguồn điểm. Sau khi người dùng gửi đánh giá, ứng dụng xóa bộ đệm kết quả để lần đọc tiếp theo lấy dữ liệu mới.

Chủ đồ thấy nút **Chỉnh sửa sản phẩm** dẫn đến `create_product` kèm mã sản phẩm. Người khác thấy thao tác nhắn tin và **Yêu cầu giao dịch**.

[Chèn Hình 3.6: Chi tiết sản phẩm, lịch thuê và đánh giá]

### 3.2.4. Đăng tin mới và chỉnh sửa sản phẩm

Người dùng đã đăng nhập bằng tài khoản đang hoạt động và có quyền ghi có thể đăng tin. Em dùng `ListingEditorFragment` cho cả thao tác tạo và sửa tin. Màn hình tải các danh mục đang hoạt động và cho phép nhập tên, mô tả, ảnh, tình trạng, địa điểm, giá thuê và tiền cọc. Khi sửa tin, ứng dụng kiểm tra quyền sở hữu và trạng thái tin trước khi mở biểu mẫu.

Để người dùng dễ đọc các khoản tiền lớn, em dùng `TextWatcher` trong `formatAmount()` để phân nhóm ba chữ số bằng dấu chấm. Khi người dùng sửa số tiền, ứng dụng tính lại vị trí con trỏ theo số chữ số bên trái. Ví dụ, dãy `597349789` hiển thị thành `597.349.789`. Trước khi lưu vào `daily_rate` hoặc `deposit_amount`, ứng dụng bỏ dấu chấm và chuyển chuỗi thành số. Mỗi ô nhận tối đa chín chữ số. Giá thuê theo ngày phải dương, còn tiền cọc có thể để trống.

`CatalogApi.createListing()` gửi dữ liệu đến `products`. Ảnh được lưu tại `product-media` và đồng bộ với `product_media` qua `sync_product_gallery`. Chủ đồ có thể quản lý tin tại **Sản phẩm của tôi**. RPC `soft_remove_owned_product` kiểm tra quyền sở hữu và các ràng buộc như giao dịch chưa kết thúc hoặc tiền cọc chưa tất toán trước khi gỡ tin.

[Chèn Hình 3.7: Đăng tin, định dạng giá và quản lý tin của chủ đồ]

### 3.2.5. Nhắn tin và gửi yêu cầu thuê

**Box Chat.** Từ danh sách hội thoại trong `InboxFragment`, người dùng mở `BoxChatFragment` để xem sản phẩm, soạn tin, gửi ảnh hoặc chọn câu trả lời nhanh. Em giao cho `ChatController` việc theo dõi hội thoại đang mở, tải lịch sử và xử lý sự kiện mới. Khi một bên chặn bên kia, ứng dụng hạn chế gửi tin nhắn và tạo yêu cầu thuê mới.

**Gửi ảnh bất đồng bộ.** Người dùng có thể chọn tối đa ba ảnh mỗi lần gửi. `BoxChatDraftImage` tạo bản nháp, thu nhỏ ảnh để cạnh dài không vượt quá 1.280 pixel và nén JPEG ở mức chất lượng 80/100. Em áp dụng kỹ thuật cập nhật giao diện lạc quan (*Optimistic UI*) để ảnh cục bộ xuất hiện ngay trong bong bóng tin nhắn khi người dùng nhấn gửi. Trong lúc ảnh đang tải lên, người dùng có thể tiếp tục soạn và gửi tin khác.

Tác vụ nền gửi ảnh qua `StorageApi` và hàm `box-chat-media`. Ứng dụng kiểm tra trạng thái, giữ chỗ cho từng ảnh, tải lên phần còn thiếu rồi gọi `publish_box_chat_images`. Khi lịch sử hội thoại trả về tin có cùng mã, ứng dụng thay bong bóng tạm bằng tin đã gửi. Nếu quá trình gửi gặp lỗi, người dùng có thể thử lại. Em đặt hàng đợi trong phiên ứng dụng để tác vụ tiếp tục khi người dùng chuyển màn hình. Em chưa kiểm thử khả năng khôi phục toàn bộ hàng đợi sau khi hệ điều hành kết thúc tiến trình.

[Chèn Hình 3.8: Box Chat và trạng thái gửi ảnh]

**Gửi yêu cầu thuê.** Người thuê không cần gửi tin nhắn trước. Từ trang chi tiết, `requestRental()` gọi `startLiveChat()` để tạo hoặc lấy hội thoại qua `open_box_chat`. Màn hình chat nhận cờ `requestRent` và mở bước chọn ngày. Nếu hội thoại đã liên kết giao dịch, ứng dụng mở chi tiết giao dịch đó.

Em quy định ngày trả phải sau ngày nhận và thời gian thuê kéo dài từ 2 đến 14 ngày, tính cả ngày nhận lẫn ngày trả. Để tránh hai yêu cầu đồng thời cùng chiếm một khoảng thuê, máy chủ lần lượt khóa sản phẩm, cặp người dùng và hội thoại. Sau khi kiểm tra vai trò, quan hệ chặn, trạng thái tin và lịch trùng, máy chủ tạo giao dịch `PENDING`, lưu giá thuê và tiền cọc lúc gửi yêu cầu, rồi liên kết giao dịch với hội thoại. Chủ đồ có 48 giờ để phản hồi.

Trong `20261220173213_allow_active_requesters_to_submit_rentals.sql`, em điều chỉnh hàm nội bộ của `request_box_chat_rent` để người thuê có tài khoản đang hoạt động được gửi yêu cầu mà không cần thuộc nhóm thử nghiệm. Riêng bước quyết định yêu cầu và xác nhận tiến độ vẫn sử dụng `require_rental_write_access()` theo migration `20261211075110`. Vì vậy, em tách việc kiểm thử quyền gửi yêu cầu khỏi việc kiểm thử quyền xử lý giao dịch.

[Chèn Hình 3.9: Chọn ngày, gửi yêu cầu thuê và phản hồi của chủ đồ]

### 3.2.6. Tiến độ thuê, tài chính và tranh chấp

Chủ đồ chấp nhận hoặc từ chối yêu cầu qua `resolve_box_chat_rent`. Khi chủ đồ đồng ý, ứng dụng ghi nhận nghĩa vụ thanh toán phí thuê và tiền cọc nếu có. Hai bên lần lượt xác nhận bàn giao và trả đồ qua `confirm_box_chat_rental_progress`. Em lưu dữ liệu tiến độ trong lược đồ riêng để máy chủ kiểm tra thứ tự và phiên bản của từng thao tác.

Chỉ người nhận tiền mới được xác nhận đã nhận đủ tiền mặt hoặc chuyển khoản qua `confirm_box_chat_payment`. Ứng dụng ghi khoản thu của một bên và khoản chi tương ứng của bên kia vào sổ thu chi. Em tách tiền cọc đang giữ khỏi doanh thu thuê. Khi tất toán, `settle_box_chat_deposit` kiểm tra tổng số tiền hoàn và khấu trừ có bằng số tiền cọc ban đầu hay không. Người thuê xác nhận khi thực nhận khoản hoàn. Màn hình tài chính lấy số liệu từ `get_my_finance_summary`.

[Chèn Hình 3.10: Bàn giao, trả đồ và theo dõi tiền cọc]

Đề nghị hủy cần phản hồi từ bên còn lại trong thời hạn 72 giờ. Khi có dấu hiệu tiền đã chuyển hoặc phát sinh tranh chấp, quy trình có thể chuyển sang `HOLD` hoặc `DISPUTED` để ngăn tất toán không phù hợp. Người tham gia báo tranh chấp, cung cấp mô tả và bằng chứng. Quyền ra phán quyết thuộc về quản trị viên. Hai RPC `admin_list_disputes` và `resolve_dispute_by_admin` phục vụ luồng phân xử trên Android.

[Chèn Hình 3.11: Báo cáo tranh chấp và xem xét bằng chứng]

### 3.2.7. Hồ sơ cá nhân, đánh giá và cài đặt

Người dùng xem tên, ảnh đại diện, thông tin liên hệ, khu vực, giới thiệu và uy tín. `EditProfileFragment` tách email đã xác minh khỏi các trường chỉnh sửa. Ảnh đại diện dùng bucket `avatar`, số điện thoại được quản lý qua `user_settings`. Người dùng có thể xem tin cá nhân, lịch sử giao dịch, đổi mật khẩu và chọn giao diện sáng hoặc tối.

Trong luồng trả đồ thông thường, thời hạn đánh giá 48 giờ tính từ lần xác nhận trả muộn hơn của hai bên. Người tham gia đủ điều kiện có thể chấm từ 1 đến 5 sao và nhập nhận xét. Trigger `recalculate_reviewee` tính lại điểm trung bình và số lượt cho người được đánh giá. Giao diện sửa hồ sơ không cho tự nhập điểm uy tín.

Em chia quy trình xóa tài khoản thành ba trường hợp. Ứng dụng chặn yêu cầu khi người dùng còn nghĩa vụ chưa hoàn tất, cho phép xóa ngay khi đủ điều kiện hoặc áp dụng thời gian chờ 30 ngày khi cần bảo toàn lịch sử giao dịch. Tệp `20261218180000_account_deletion.sql` định nghĩa hàm xử lý yêu cầu hết hạn. Khi triển khai, em còn phải kiểm tra lịch chạy tự động và việc dọn tệp trên Storage.

[Chèn Hình 3.12: Hồ sơ, đánh giá sau giao dịch và giao diện sáng, tối]

### 3.2.8. Trợ lý tìm kiếm, thông báo và quản trị

**Trợ lý tìm kiếm.** `VoiceInputController` nhận tiếng Việt với mã `vi-VN`. Từ khóa ngắn có thể đi vào tìm kiếm cục bộ. Yêu cầu nhiều điều kiện được chuyển sang trợ lý. `AiChatFragment` và `AssistantController` tiếp nhận câu hỏi và hiển thị thẻ sản phẩm. Hàm `sharebox-recommendations` sử dụng Gemini để diễn giải yêu cầu, truy vấn sản phẩm `PUBLISHED`, xếp hạng và lấy tối đa ba gợi ý. Ứng dụng có bước kiểm tra lịch và phân biệt trạng thái chưa xác định với còn trống. Người dùng có thể mở thẻ để xem chi tiết. Trợ lý tìm kiếm tách biệt với cuộc trò chuyện giữa hai cá nhân.

[Chèn Hình 3.13: Tìm kiếm bằng giọng nói và gợi ý sản phẩm]

**Thông báo.** Trong `20261212020808_create_notification_triggers_and_realtime.sql`, em dùng trigger để tạo thông báo khi có tin nhắn, giao dịch, xác nhận thanh toán hoặc đánh giá. `SupabaseRealtime` theo dõi tin nhắn mới theo hội thoại và thông báo mới theo người nhận. Khi nhận dữ liệu và có quyền hiển thị, `ShareBoxSystemNotifier` tạo thông báo trên Android. Cơ chế này phụ thuộc vào kết nối Realtime nên có thể gián đoạn khi hệ điều hành dừng hẳn ứng dụng.

[Chèn Hình 3.14: Danh sách thông báo và màn hình đích]

**Quản trị.** Trên Android, `ProfileFragment` kiểm tra `isAdmin` trước khi hiển thị mục phân xử tranh chấp. Trên web, quản trị viên có thể xem tổng quan, quản lý người dùng, sản phẩm, danh mục, tranh chấp và theo dõi nhật ký. Em đặt chu kỳ tải lại dữ liệu 30 giây trong `admin-web/app.js`. Ứng dụng chỉ tự tải lại khi quản trị viên đang đăng nhập, trang đang hiển thị, không có hộp thoại mở hay yêu cầu đang xử lý. Nhật ký kết hợp các thao tác quản trị đã lưu với sự kiện suy ra từ dữ liệu nghiệp vụ. Với những bản ghi chỉ lưu thời điểm cập nhật gần nhất, quản trị viên không thể xem lại toàn bộ các lần chỉnh sửa trước đó.

[Chèn Hình 3.15: Quản trị người dùng, sản phẩm và nhật ký hoạt động]

## 3.3. Kiểm thử và triển khai

### 3.3.1. Kiểm thử chức năng và tự động

Em chia việc kiểm thử thành ba phần gồm kiểm tra cấu trúc ứng dụng, kiểm tra gói cài đặt và thử các luồng nghiệp vụ trên thiết bị. Bảng 3.2 ghi phương pháp và kết quả của từng ca. Với các chức năng mới được kiểm tra ở mức mã nguồn, em ghi rõ thao tác cần thử tiếp trên thiết bị.

**Bảng 3.2: Kết quả kiểm thử**

| Mã | Nội dung và tiêu chí | Phương pháp kiểm tra | Kết quả |
|---|---|---|---|
| KT01 | Các đích điều hướng tham chiếu lớp có thật | Phân tích XML của `sharebox_graph.xml`, ánh xạ tên lớp sang đường dẫn Java | Đạt. Cả 23 khai báo Fragment có tệp tương ứng. Một số đích dùng chung lớp |
| KT02 | Phân biệt màu gợi ý giữa hai chế độ | Đọc `sb_input_hint` trong hai tệp `colors.xml` | Đạt ở mức tài nguyên. Chưa đo tương phản trên thiết bị |
| KT03 | Tên gói và phiên bản APK khớp Gradle | Đối chiếu `aapt dump badging` với cấu hình module và metadata Release | Đạt. Gói `com.example.shareboxapp`, tên phiên bản 1.0.2, mã 2 |
| KT04 | Xác minh chữ ký APK | Chạy `apksigner verify --verbose` trên tệp APK | Đạt. Công cụ báo `Verifies`, xác minh được chữ ký v2 |
| KT05 | Đăng ký qua liên kết và khôi phục bằng mã | Phân tích `VerifyEmailFragment`, `AuthenticationFragment`, `ResendCooldown` | Đã kiểm tra logic. Cần đo đủ 60 giây và thử gửi lại khi hết hạn |
| KT06 | Giá có dấu chấm được lưu dạng số | Theo dõi `formatAmount()`, `amount()` và `saveListing()` | Đã kiểm tra logic. Cần thử nhập, dán, xóa giữa chuỗi và mở lại tin |
| KT07 | Người thuê chưa có hội thoại gửi được yêu cầu | Phân tích `requestRental()`, `openRentAction()` và migration `20261220173213` | Đã kiểm tra luồng xử lý. Chưa thử tạo giao dịch bằng tài khoản ngoài nhóm thử nghiệm cũ |
| KT08 | Gửi ảnh, mất mạng rồi thử lại không nhân đôi tin | Đối chiếu hàng đợi, mã tin và bước công bố ảnh | Chưa kiểm thử đầu cuối trên bản phát hành |
| KT09 | Điểm trung bình dùng toàn bộ đánh giá | SQL trong `20261216144733_product_review_totals_and_latest_five.sql` dùng hàm cửa sổ trước `LIMIT 5` | Đã kiểm tra cách tính trong SQL. Cần thử với sản phẩm có hơn năm đánh giá |
| KT10 | Bộ kiểm thử tự động Android | Thư mục `app/src/` chỉ có `main`. Báo cáo Google Sign-In ghi tác vụ `testDebugUnitTest` trả về `NO-SOURCE` | Gradle chưa chạy ca kiểm thử đơn vị nào trong lần này |
| KT11 | 63 ca Box Chat của đợt kiểm thử cũ | `BOX_CHAT_63_TEST_CASE_EXECUTION_REPORT.md` và báo cáo máy ảo ngày 09/12/2026 | 63 ca bị chặn, 0 ca thực thi, 0 ca đạt và 0 ca thất bại |

Ở đợt kiểm thử tiếp theo, em dự kiến chuẩn bị hai tài khoản có vai trò khác nhau và một tin đăng trong môi trường cho phép ghi dữ liệu thử. Em sẽ gửi hai yêu cầu trùng ngày từ hai phiên, kiểm tra giao dịch và lịch đặt, sau đó theo dõi các bước giao nhận, tất toán cọc, nhận thông báo và đánh giá. Với chức năng gửi ảnh, em sẽ ngắt mạng sau bước giữ chỗ rồi gửi lại cùng mã tin. Kết quả mong đợi là hệ thống chỉ công bố một tin và người ngoài hội thoại không đọc được ảnh.

### 3.3.2. Kiểm thử trên máy ảo và thiết bị thật

**Bảng 3.3: Kết quả quan sát trên emulator/thiết bị**

| Môi trường | Thao tác | Quan sát và giới hạn |
|---|---|---|
| Pixel 7, Android 15, API 35, x86_64 | Cài lại APK Debug, khởi động nguội | Báo cáo Box Chat ngày 09/12/2026 ghi `Status: ok`, `LaunchState: COLD`. Lần quan sát này dừng ở màn hình đăng nhập |
| Pixel 7 API 35, bản Debug dùng Staging | Mở trình chọn tài khoản Google và nhấn Back | Theo báo cáo Google Sign-In, trình chọn mở được và nút đăng nhập hoạt động trở lại sau khi hủy. Ca này chỉ kiểm tra thao tác mở và hủy |
| Pixel 7 API 35, bản Release 1.0.2 | Kiểm tra giao diện sáng/tối, lịch thuê, ảnh trò chuyện và tải lại phiên | Em cần thử lại các thao tác này trên chính tệp APK Release đã kiểm tra chữ ký |
| Điện thoại Android thật | Thử Google, camera, micro, thông báo, mạng yếu và quay lại sau khi chạy nền | Kết quả bản Release đang chờ bổ sung. [Điền mẫu máy, phiên bản Android, ngày chạy và kết quả] |

Em tổng hợp hai lần chạy trên máy ảo từ `docs/reports/BOX_CHAT_ANDROID_EMULATOR_TEST_REPORT.md` và `docs/reports/GOOGLE_SIGN_IN_APK_AND_FULL_STACK_FIX_REPORT.md`. Mỗi lần chạy sử dụng một bản dựng và có mục tiêu riêng. Khi trình bày kết quả, em ghi phiên bản và môi trường dưới từng hình, đồng thời che email, số điện thoại, mã xác minh và thông tin phiên.

[Chèn Hình 3.16: Kiểm tra gói cài đặt và khởi chạy trên Pixel 7]

### 3.3.3. Đóng gói và cài đặt bản Release

**Bảng 3.4: Đối chiếu thông tin bản phát hành**

| Thuộc tính | Thông tin từ cấu hình và gói APK | Yêu cầu đóng gói |
|---|---|---|
| Tên gói | `com.example.shareboxapp` | Trùng giữa Gradle và APK |
| Tên phiên bản | `versionName = "1.0.2"` | Có thể ghi v1.0.2 trên bìa bản phát hành |
| Mã phiên bản | `versionCode = 2` trong Gradle, metadata và APK | `versionCode = 3` là giá trị theo mẫu, chưa phải giá trị của gói hiện có |
| Tên tệp | `app/release/ShareBox-v1.0.2.apk` | Mẫu yêu cầu `ShareBoxv1.0.2.apk`. Metadata ghi tên đầu ra `app-release.apk` |
| Khóa ký | Xác minh thành công chữ ký APK v2 | [Xác nhận tên kho khóa hoặc bí danh `sharebox-release` với người giữ khóa]. Tên kho khóa được quản lý riêng khi ký ứng dụng |

Khi kiểm tra `app/release/output-metadata.json`, em phân biệt trường `version: 3` ở cấp ngoài, dùng để mô tả định dạng metadata, với `elements[0].versionCode`, nơi lưu mã phiên bản ứng dụng. Vì mã này nằm trong gói cài đặt, việc đổi tên tệp APK vẫn giữ nguyên mã phiên bản.

**Quy trình tái lập bản dựng**

1. Em mở thư mục gốc bằng Android Studio, chuẩn bị JDK 17 và Android SDK 37, sau đó kiểm tra cấu hình Supabase, khóa công khai, Google OAuth và dấu vân tay chứng thư ký cho từng bản dựng. Em lưu riêng khóa ký, mật khẩu và khóa đặc quyền, không đưa các thông tin này vào Git.
2. Trên môi trường đích, em cần kiểm tra danh sách migration đã áp dụng, chính sách RLS, các bucket, Realtime và bốn Edge Function. Những cấu hình cần kiểm tra thêm gồm email, địa chỉ chuyển hướng, khóa Gemini phía máy chủ và lịch xử lý yêu cầu xóa tài khoản.
3. Để tạo bản dựng từ thư mục gốc, em sử dụng các lệnh PowerShell dưới đây. Cấu hình `shareboxStaging` chỉ dành cho Debug. Khi bật cấu hình này, Gradle vô hiệu hóa biến thể Release.

```powershell
.\gradlew.bat :app:assembleDebug :app:lintDebug
.\gradlew.bat :app:assembleRelease
```

4. Bản Release đã bật tối ưu hóa. Để ký APK trong Android Studio, em chọn **Build → Generate Signed Bundle / APK → APK**, chọn module `app`, kho khóa, bí danh và biến thể Release. Sau bước `assembleRelease`, em kiểm tra riêng chữ ký bằng `apksigner`.
5. Sau khi thêm Android SDK Build Tools và Platform Tools vào `PATH`, em dùng hai lệnh đầu để kiểm tra thông tin gói và chữ ký. Hai lệnh ADB tiếp theo dành cho lần cài thử trên thiết bị được phép sử dụng.

```powershell
aapt dump badging .\app\release\ShareBox-v1.0.2.apk
apksigner verify --verbose .\app\release\ShareBox-v1.0.2.apk
adb devices
adb -s <serial> install -r .\app\release\ShareBox-v1.0.2.apk
```

Khi cài thử, em thay `<serial>` bằng mã thiết bị do ADB trả về. Nếu thiết bị đã có bản Debug cùng tên gói, em kiểm tra chứng thư trước khi cài. Trường hợp hai bản có chữ ký khác nhau, em ưu tiên dùng thiết bị thử riêng để tránh mất dữ liệu khi gỡ ứng dụng. Nếu yêu cầu nộp bài quy định mã phiên bản 3, em cần cập nhật mã, tạo và ký lại APK rồi kiểm tra bằng `aapt`.

# Chương IV: TỔNG KẾT

## 4.1. Kết quả đạt được

Qua đồ án ShareBox, em đã xây dựng ứng dụng Android cho thuê đồ dùng, giao diện quản trị và các chức năng xử lý dữ liệu trên Supabase. Người thuê có thể tìm sản phẩm, trao đổi với chủ đồ, gửi yêu cầu và theo dõi tiến độ giao nhận trong cùng ứng dụng. Em tách hội thoại khỏi yêu cầu thuê để hai bên có thể trao đổi trước khi quyết định giao dịch. Ở phần tài chính và đánh giá, ứng dụng phân biệt tiền thuê với tiền cọc, điểm của từng sản phẩm với uy tín chung của chủ đồ.

Em đã kiểm tra 23 khai báo Fragment trong đồ thị điều hướng và xác minh chữ ký của gói Release 1.0.2. Bước tiếp theo là kiểm thử trọn vẹn một giao dịch trên chính bản phát hành này, từ lúc người thuê chọn ngày đến khi hai bên hoàn tất việc trả đồ và đánh giá.

## 4.2. Hạn chế

- **Kiểm thử.** Em cần bổ sung bộ kiểm thử hồi quy có thể chạy lại và ghi kết quả trên thiết bị thật theo từng APK. Việc gắn mỗi APK với phiên bản mã nguồn sẽ giúp em xác định chính xác các thay đổi có trong bản phát hành.
- **Phân quyền thuê.** Tài khoản hoạt động có thể gửi yêu cầu thuê. Một số bước duyệt và xác nhận tiến độ vẫn giới hạn theo nhóm tài khoản. Em cần kiểm tra riêng các bước này với người dùng ngoài nhóm thử nghiệm.
- **Khôi phục trạng thái.** Hàng đợi gửi ảnh phụ thuộc vào tiến trình ứng dụng. Khi mất kết nối, màn hình có thể hiển thị dữ liệu cũ. Nhật ký tổng hợp cũng chưa lưu đầy đủ lịch sử chỉnh sửa của từng bản ghi.
- **Tài chính và gợi ý.** Việc ghi nhận thanh toán phụ thuộc vào xác nhận thủ công của bên nhận tiền. Chất lượng gợi ý phụ thuộc vào các sản phẩm đang công bố, dữ liệu lịch và khả năng đáp ứng của dịch vụ AI.
- **Triển khai.** Em cần kiểm tra riêng cấu hình OAuth, email, lịch chạy nền và bí danh kho khóa trên từng môi trường triển khai.

## 4.3. Hướng phát triển tương lai

1. Ưu tiên kiểm thử đầy đủ một vòng thuê với hai tài khoản thông thường. Bổ sung kiểm thử tự động cho giới hạn ngày, tranh chấp, giao dịch đồng thời và tổng tiền hoàn cộng khấu trừ.
2. Chuẩn hóa quy trình phát hành với mã phiên bản tăng dần, định danh phiên bản mã nguồn, chứng thư ký và biên bản kiểm thử cho từng APK.
3. Bổ sung cơ chế phục hồi tác vụ gửi ảnh sau khi tiến trình dừng, kiểm soát vòng đời tệp nháp và đo thời gian hiển thị ảnh trên mạng yếu.
4. Đánh giá độ tương phản, khả năng đọc bằng TalkBack và thao tác trên màn hình nhỏ. Đo chất lượng gợi ý bằng tập câu hỏi tiếng Việt có tiêu chí đối chiếu rõ ràng.
5. Xem xét lưu sự kiện quản trị theo từng thay đổi và bổ sung cơ chế chuyển thông báo khi ứng dụng không còn kết nối Realtime.

## 4.4. Kiến thức rút ra

Bài học quan trọng nhất với em là phải phân biệt thời điểm người dùng nhìn thấy dữ liệu và thời điểm máy chủ ghi nhận thao tác. Chẳng hạn, hai người có thể cùng nhìn thấy một khoảng ngày còn trống. Bộ chọn ngày giúp mỗi người tránh lịch đã đặt, còn máy chủ phải kiểm tra lại lịch trong giao dịch cơ sở dữ liệu để ngăn đặt trùng. Em cũng áp dụng cách phân biệt này khi gửi ảnh. Người gửi thấy ảnh ngay sau khi nhấn gửi, còn ứng dụng dựa vào mã tin trả về để xác định ảnh đã được công bố.

Khi đóng gói ứng dụng, em học được cách đọc thông tin phiên bản trong Gradle, kiểm tra mã phiên bản bên trong APK và xác minh chữ ký. Từ đó, em nhận thấy việc ghi rõ bản dựng, thiết bị, môi trường và tiêu chí của từng ca kiểm thử giúp người khác có thể lặp lại phép thử và giải thích kết quả.

# BẢNG ĐÓNG GÓP

| STT | Họ và tên | MSSV | Nội dung thực hiện | Minh chứng công việc | Tỷ lệ đóng góp | Xác nhận |
|---|---|---|---|---|---|---|
| 1 | [Họ tên SV 1] | [MSSV] | [Chức năng, tài liệu, kiểm thử] | [Commit, PR hoặc biên bản] | [__ %] | [Ký tên] |
| 2 | [Họ tên SV 2] | [MSSV] | [Chức năng, tài liệu, kiểm thử] | [Commit, PR hoặc biên bản] | [__ %] | [Ký tên] |
| | **Tổng cộng** | | | | **100%** | |

# TÀI LIỆU THAM KHẢO

**Tài liệu nội bộ và mã nguồn ShareBox**

1. Nhóm ShareBox. `README.md`, `docs/ARCHITECTURE.md`, `docs/DEVELOPMENT_SETUP.md`, `docs/FEATURES.md`. Tổng quan, kiến trúc và môi trường phát triển.
2. Nhóm ShareBox. `app/build.gradle.kts`, `gradle/libs.versions.toml`, `gradle/gradle-daemon-jvm.properties`, `gradle/wrapper/gradle-wrapper.properties`, `app/src/main/AndroidManifest.xml` và `app/src/main/res/navigation/sharebox_graph.xml`. Cấu hình, phiên bản và điều hướng.
3. Nhóm ShareBox. `app/src/main/java/com/example/shareboxapp/`, `app/src/main/res/`, `admin-web/` và `supabase/functions/`. Mã nguồn giao diện, lớp dữ liệu và hàm phía máy chủ.
4. Nhóm ShareBox. `supabase/migrations/`. Các phiên bản migration chính gồm `20261208072037` (Box Chat), `20261211075110` (tiến độ), `20261213135515` (thanh toán), `20261213141740` (hủy và tranh chấp), `20261214011905` (ảnh và uy tín), `20261214132551` (lịch và tài chính), `20261215014209` (phân xử), `20261216144733` (đánh giá), `20261219170000` (quản trị) và `20261220173213` (quyền gửi yêu cầu).
5. Nhóm ShareBox. `docs/reports/BOX_CHAT_63_TEST_CASE_EXECUTION_REPORT.md`, `BOX_CHAT_ANDROID_EMULATOR_TEST_REPORT.md`, `BOX_CHAT_HANDOVER_RETURN_IMPLEMENTATION_REPORT.md` và `GOOGLE_SIGN_IN_APK_AND_FULL_STACK_FIX_REPORT.md` trong cùng thư mục. Kết quả kiểm thử theo từng đợt.
6. Nhóm ShareBox. `app/release/output-metadata.json` và `app/release/ShareBox-v1.0.2.apk`. Thông tin bản phát hành.

**Tài liệu kỹ thuật chính thức dùng để tra cứu**

7. Android Developers. [Fragments](https://developer.android.com/guide/fragments) và [View Binding](https://developer.android.com/topic/libraries/view-binding).
8. Android Developers. [Sign your app](https://developer.android.com/studio/publish/app-signing).
9. Google Identity và Android Developers. [Sign in with Google using Credential Manager](https://developer.android.com/identity/sign-in/credential-manager-siwg).
10. Supabase. [Login with Google](https://supabase.com/docs/guides/auth/social-login/auth-google).
11. Supabase. [Row Level Security](https://supabase.com/docs/guides/database/postgres/row-level-security).
12. Supabase. [Postgres Changes](https://supabase.com/docs/guides/realtime/postgres-changes).
