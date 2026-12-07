# ShareBox

ShareBox là ứng dụng Android giúp người cần thuê đồ dùng ngắn hạn tìm và trao đổi trực tiếp với người có đồ cho thuê. Mỗi tin đại diện cho một món đồ, với giá thuê theo ngày và tiền cọc tùy chọn. Phạm vi đồ án là **thuê có phí (RENT)**.

## Chức năng

- Đăng ký, xác minh email, đăng nhập bằng email hoặc Google, khôi phục mật khẩu và chỉnh sửa hồ sơ.
- Tìm, lọc, xem chi tiết và lưu sản phẩm yêu thích. Chủ tin có thể đăng tin không ảnh, sửa, ẩn hoặc hiện tin. Gỡ tin sử dụng RPC đã được kiểm tra trên Staging.
- **Box Chat** kết nối người thuê với chủ tin, gửi và nhận tin nhắn chữ qua Realtime.
- **ShareBox AI** nhận yêu cầu bằng ngôn ngữ tự nhiên, dùng Gemini để phân tích tiêu chí và gợi ý tối đa ba tin thật từ Supabase.
- Xem thông báo, đánh dấu đã đọc, xem giao dịch và lịch sử tài chính. Luồng tạo và xử lý giao dịch thuê, xác nhận thanh toán, bàn giao, trả đồ và tải ảnh lên vẫn đang chờ tích hợp.

[Trạng thái chức năng và bằng chứng kiểm thử](docs/FEATURES.md)

## Kiến trúc

Android **Java, XML và ViewBinding** gọi Supabase qua Retrofit/OkHttp. Supabase cung cấp Auth, PostgreSQL/PostgREST, Storage, Realtime và Edge Functions. Chức năng gợi ý gọi Gemini từ Edge Function. Khóa Gemini được lưu phía máy chủ. [Kiến trúc và dữ liệu](docs/ARCHITECTURE.md)

| Đường dẫn | Nội dung |
| --- | --- |
| [Mã Android](app/src/main/java/com/example/shareboxapp/) | Fragment theo tính năng, ViewModel, mô hình và lớp truy cập Supabase |
| [Tài nguyên Android](app/src/main/res/) | XML layout, điều hướng, chuỗi và giao diện |
| [Supabase](supabase/) | Edge Functions, migration Box Chat và migration riêng cho Staging |
| [Tài liệu](docs/) | Thiết lập, kiến trúc, kế hoạch và báo cáo kiểm thử |

## Chạy trên Staging

1. Mở thư mục gốc bằng Android Studio. Chuẩn bị JDK 17, Android SDK 37 và thiết bị hoặc máy ảo API 26 trở lên.
2. Thêm vào `local.properties`, dùng publishable key của **Staging**.

   ```properties
   sharebox.stagingDebug=true
   supabase.stagingPublishableKey=sb_publishable_YOUR_STAGING_KEY
   ```

3. Chọn biến thể **debug**, chạy Gradle Sync rồi bấm **Run**. Có thể build và cài bằng PowerShell.

   ```powershell
   .\gradlew.bat :app:assembleDebug
   .\gradlew.bat :app:installDebug
   ```

Bản Staging Debug dùng package `com.example.shareboxapp` và lưu phiên riêng theo dự án Supabase. APK nằm tại `app/build/outputs/apk/debug/app-debug.apk`. Đăng nhập bằng tài khoản đã xác minh trên Staging. Trên macOS/Linux, dùng `./gradlew` với cùng tên tác vụ.

Tác vụ `:app:testDebugUnitTest` hiện báo `NO-SOURCE` vì checkout không có mã kiểm thử tự động. [Hướng dẫn thiết lập và kiểm thử](docs/DEVELOPMENT_SETUP.md)

## Tài liệu

- [Hướng dẫn AI Chatbox](docs/guides/AI_CHATBOX_RECOMMENDATION.md)
- [Lộ trình đồ án](docs/planning/DEVELOPMENT_ROADMAP.md) và [kế hoạch backend](docs/planning/BACKEND_PLAN.md)
- [Báo cáo Staging](docs/reports/SUPABASE_PRODUCTION_STAGING_PARITY_REPORT.md) và [báo cáo sửa tải danh mục](docs/reports/CREATE_LISTING_CATEGORY_BUG_FIX_REPORT.md)
