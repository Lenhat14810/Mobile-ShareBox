# SHAREBOX — BÁO CÁO KỸ THUẬT HỆ THỐNG CHO THUÊ ĐỒ DÙNG

**Phạm vi khảo sát** · Kho mã `ShareBox-Java-Frontend/Sharebox`, mốc Git `020db73`, gồm ứng dụng Android, cổng quản trị web, mã phía máy chủ và tài nguyên cấu hình cục bộ liên quan.

**Phương pháp** · Đọc tĩnh mã nguồn, đối chiếu điểm điều hướng với lớp giao diện, lời gọi API với định nghĩa SQL, kiểm tra thứ tự các bản thay đổi và tách tệp đang được Git quản lý khỏi bản tham khảo. Không chạy ứng dụng, truy vấn cơ sở dữ liệu, gửi thư, áp dụng SQL hay triển khai dịch vụ trong lần lập báo cáo này. Không sử dụng số liệu người dùng, doanh thu hoặc hiệu năng giả định.

| Ký hiệu | Ý nghĩa khi đánh giá |
|---|---|
| **Đã có mã** | Có thể lần theo phần thực hiện trong kho mã. Với chức năng kết nối mạng, kết quả vận hành còn phụ thuộc hệ thống đích. |
| **Cần thiết lập** | Cần cấu hình, quyền, dữ liệu nền hoặc triển khai ngoài mã nguồn. Trạng thái thực tế của Production chưa được xác minh. |
| **Giới hạn** | Mã chỉ bao quát một phần nghiệp vụ, hoặc chưa tìm thấy đường thực thi đầy đủ. |

## 1. Tổng quan dự án

### 1.1. Bài toán và phạm vi

ShareBox kết nối người có đồ dùng nhàn rỗi với người cần thuê ngắn hạn. Mô hình hiện tại là thuê có phí theo ngày (`RENT`). Mỗi tin đại diện một vật phẩm. Người thuê có thể tìm đồ, xem lịch, trao đổi trước khi yêu cầu thuê và theo dõi giao nhận, tiền cọc, tranh chấp, đánh giá sau giao dịch. Chủ đồ quản lý tin và xét duyệt yêu cầu. Quản trị viên giám sát, điều tiết hiển thị và phân xử.

Có hai loại hội thoại. **Box Chat** liên kết hai người với một sản phẩm và có thể dẫn tới giao dịch. **Trợ lý AI** hỗ trợ khám phá sản phẩm qua ngôn ngữ tự nhiên. Việc đề xuất sản phẩm không đặt chỗ, xác nhận thanh toán hay ra phán quyết.

### 1.2. Vai trò và trách nhiệm

| Thành phần | Trách nhiệm đã thể hiện trong mã | Điều kiện vận hành |
|---|---|---|
| Android | Giao diện cho người thuê, chủ đồ và màn hình phân xử dành cho quản trị viên | Có tài khoản đủ điều kiện, quyền truy cập dữ liệu, thiết bị hỗ trợ các chức năng tùy chọn |
| Web Admin | Tổng quan, danh sách người dùng và tin, xử lý tranh chấp, nhật ký và bảo mật tài khoản | Cấu hình công khai hợp lệ, tài khoản quản trị, RPC web phù hợp |
| Supabase | Xác thực, lưu dữ liệu, kiểm soát quyền, giao dịch SQL, tệp, sự kiện và hàm máy chủ | Schema nền, migration, chính sách, cấu hình Auth, Storage, Realtime và Edge Functions |

Chủ đồ và người thuê là vai trò theo từng giao dịch. Quyền quản trị được kiểm tra riêng bằng `profiles.is_admin`. Việc chuyển tiền diễn ra bên ngoài ShareBox. Sổ tài chính phản ánh xác nhận của các bên và các bút toán nghiệp vụ.

**Căn cứ:** [README](README.md), [đồ thị điều hướng](app/src/main/res/navigation/sharebox_graph.xml), [giao diện quản trị](admin-web/index.html), các migration yêu cầu thuê và thanh toán tại mục 4.

## 2. Kiến trúc hệ thống và công nghệ sử dụng

### 2.1. Luồng kiến trúc

```mermaid
flowchart LR
    A["Android · Java/XML"] --> V["ViewModel, Controller, Repository"]
    V --> C["Retrofit, OkHttp, WebSocket"]
    W["Web Admin tĩnh · đích triển khai Vercel"] --> J["app.js và api.js"]
    C <--> S["Supabase Auth và Data API"]
    J <--> S
    S <--> D["PostgreSQL · RLS, RPC, trigger"]
    C <--> B["Supabase Storage"]
    J --> B
    D --> R["Supabase Realtime"]
    R --> C
    C <--> F["Edge Functions"]
    F --> S
    F --> B
    F --> G["Gemini · trích xuất nhu cầu"]
```

Android và web sử dụng chung các hợp đồng dữ liệu. Android xử lý nhiều trạng thái màn hình qua ViewModel và các bộ điều khiển. Web giữ phiên trong bộ nhớ của tab, dùng SDK cho Auth và `fetch` cho RPC hoặc tệp. Máy chủ Node cục bộ phục vụ tài nguyên tĩnh và cấu hình công khai. PostgreSQL xử lý những thay đổi cần tính nguyên tử, chẳng hạn gắn giao dịch vào hội thoại và ghi nhận thanh toán.

**Ví dụ xuyên suốt.** Từ chi tiết sản phẩm, người dùng mở hội thoại. `ChatApi` gửi mã hội thoại và khoảng ngày đến RPC. SQL xác định người gọi từ phiên, khóa dữ liệu liên quan, tính phí từ giá trong cơ sở dữ liệu và trả trạng thái. Giao diện tải lại dữ liệu tương ứng. Các thay đổi được công bố qua Realtime có thể kích hoạt việc đồng bộ bổ sung.

### 2.2. Công nghệ và phiên bản khai báo

| Hạng mục | Giá trị đọc được | Căn cứ |
|---|---|---|
| Android | Một module `:app`, namespace và applicationId `com.example.shareboxapp`, versionCode 1, versionName 1.0 | [settings.gradle.kts](settings.gradle.kts), [app/build.gradle.kts](app/build.gradle.kts) |
| Nền tảng | minSdk 26, compileSdk 37, targetSdk 37, Java nguồn và đích 11, XML, ViewBinding, BuildConfig | Khối `android` trong Gradle của app |
| Công cụ build | Gradle Wrapper 9.5.0, Android Gradle Plugin 9.3.3, JVM daemon Adoptium 17, trình phân giải Foojay 1.0.0 | [Wrapper](gradle/wrapper/gradle-wrapper.properties), [phiên bản AGP](gradle/libs.versions.toml), [JVM](gradle/gradle-daemon-jvm.properties), settings |
| Giao diện | AppCompat 1.7.0, ConstraintLayout 2.2.1, RecyclerView 1.4.0, SwipeRefreshLayout 1.2.0 | `app/build.gradle.kts`, theme `Theme.AppCompat.DayNight.NoActionBar` |
| Điều hướng và trạng thái | Navigation Fragment 2.8.9, Lifecycle ViewModel và LiveData 2.8.7 | Khối `dependencies` |
| Mạng Android | Retrofit 2.9.0, OkHttp 4.12.0, xử lý JSON qua `org.json` | Khối `dependencies`, `data/supabase/api/` |
| Đăng nhập Google | AndroidX Credentials và Credentials Play Services Auth 1.6.0, Google ID 1.2.1 | Gradle và `GoogleIdTokenRequest.java` |
| Web | HTML, CSS, JavaScript mô-đun, Supabase JS 2.120.1 đóng gói cục bộ, Node.js cho máy chủ phát triển | [index.html](admin-web/index.html), [server.mjs](admin-web/server.mjs), [giấy phép](admin-web/assets/supabase-LICENSE) |
| Dịch vụ dữ liệu | Supabase Auth, PostgREST, PostgreSQL, SQL/PLpgSQL, Storage, Realtime | SQL và mã gọi API. Phiên bản máy chủ thực tế chưa xác định từ mã |
| Hàm máy chủ và AI | TypeScript dùng API Deno, Gemini qua HTTP. Mô hình dự phòng `gemini-3.1-flash-lite` khi không đặt `GEMINI_MODEL` | [Cấu hình hàm](supabase/config.toml), [điểm vào gợi ý](supabase/functions/sharebox-recommendations/index.ts) |

Gradle dùng Kotlin DSL để mô tả build. Mã ứng dụng được kiểm kê có 64 tệp Java và 33 layout XML. Phiên bản khai báo chưa chứng minh bộ công cụ đang cài, gói dịch vụ Gemini, phiên bản PostgreSQL thực chạy hoặc việc ký bản phát hành.

## 3. Cấu trúc thư mục và chức năng chính

### 3.1. Bản đồ mã nguồn

Các đường dẫn Java dưới đây tính từ [gói gốc Android](app/src/main/java/com/example/shareboxapp/).

| Vị trí | Vai trò |
|---|---|
| `MainActivity.java`, `BottomNavBar.java`, `ui/Page.java`, `ui/ScreenFragmentFactory.java` | Khung màn hình, thanh điều hướng, lớp giao diện dùng chung và ánh xạ lớp cũ khi phục hồi Fragment |
| `ui/ShareBoxViewModel.java`, `ui/SupabaseSessionViewModel.java` | Trạng thái ứng dụng, tác vụ dữ liệu, xác thực và khôi phục phiên |
| `ui/controllers/`, `ui/components/` | Điều phối hội thoại, trợ lý, tiến trình thuê, dựng thẻ sản phẩm, hiển thị và tải ảnh |
| `data/Models.java`, `data/ListingFilters.java` | Mô hình dữ liệu và tiêu chí lọc |
| `data/supabase/` | `SupabaseDataRepository`, `SupabaseSessionRepository`, `SupabaseSessionStore` kết nối trạng thái với API và lưu phiên |
| `data/supabase/api/` | `AuthApi`, `ProfileApi`, `CatalogApi`, `ChatApi`, `AccountActivityApi`, `ArbitrationApi`, `RecommendationsApi`, `StorageApi`, `PostgrestApi`, `SupabaseClient`, `SupabaseRealtime` và lớp phản hồi/lỗi |
| `app/src/main/res/` | Layout, tài nguyên ảnh, màu, chuỗi tiếng Việt, kích thước, theme, navigation và XML cấu hình |
| `admin-web/` | HTML định nghĩa biểu mẫu, CSS định dạng, JS quản lý giao diện và truy cập dịch vụ. Có logo, SDK, cấu hình, ba tệp SQL riêng |
| `supabase/`, `scripts/supabase/` | Migration chính, nhánh Staging, bản lưu, Edge Functions và kịch bản hỗ trợ |
| `assets/logo/`, `docs/`, `.agent/` | Logo gốc, tài liệu và hướng dẫn phát triển. Cần phân biệt tài liệu cục bộ với tệp đã đưa lên Git |

### 3.2. Màn hình và luồng Android đã có mã

[Đồ thị điều hướng](app/src/main/res/navigation/sharebox_graph.xml) có 23 đích Fragment ứng với 21 lớp khác nhau. `tx_request` và `transactions` dùng chung `TransactionsFragment`, còn `states` và `explore` dùng chung `ExploreFragment`. Nhiều bước xác thực cũng dùng lại một Fragment.

| Nhóm / lớp trong `ui/` | Hành vi thể hiện trong mã |
|---|---|
| `auth/SplashFragment`, `AuthenticationFragment`, `VerifyEmailFragment` | Khởi động và kiểm tra phiên, đăng nhập email hoặc Google, đăng ký, chờ và gửi lại xác minh, phục hồi bằng OTP, đặt mật khẩu mới, thử lại khi lỗi |
| `catalog/HomeFragment`, `ExploreFragment` | Trang chủ, tìm kiếm, danh mục, lọc theo giá, khu vực và tình trạng, sắp xếp và chế độ hiển thị. `CatalogSearch` và `ExploreCategoryStrip` hỗ trợ tìm/lọc |
| `catalog/ProductDetailFragment`, `WishlistFragment` | Ảnh, thông tin sản phẩm, giá và cọc, lịch đã đặt, điểm và nhận xét, yêu thích và mở trò chuyện. Lịch hiển thị không bảo đảm giữ chỗ |
| `listing/ListingEditorFragment`, `MyListingsFragment` | Tạo và sửa tin, chọn danh mục, nhập mô tả, giá, cọc, tình trạng, khu vực, thêm ảnh từ camera hoặc thư viện, quản lý tin hiển thị/ẩn và gỡ có điều kiện. Giao diện giới hạn 8 ảnh |
| `messaging/InboxFragment`, `BoxChatFragment` | Danh sách hội thoại, ảnh đại diện, tin gần nhất, chưa đọc, đánh dấu đã đọc, chặn/bỏ chặn, thao tác xóa khỏi hộp thư, nhắn tin, ảnh, trả lời nhanh và yêu cầu thuê. Xem khác biệt giữa ẩn và xóa ở mục 7 |
| `messaging/AiChatFragment`, `controllers/AssistantController`, `VoiceInputController` | Gợi ý câu hỏi, bổ sung yêu cầu, mở thẻ sản phẩm, tìm đồ còn trống. Nhận giọng nói `vi-VN`, xin quyền micro, dùng trình nhận dạng hoặc Intent dự phòng, phân luồng từ khóa và yêu cầu phức tạp |
| `transactions/TransactionsFragment`, `TransactionDetailFragment`, `TransactionPage` | Danh sách theo vai trò/trạng thái, chi tiết và tiến trình, duyệt hoặc từ chối, xác nhận giao và trả, hủy, mở tranh chấp, gửi bằng chứng, đánh giá |
| `transactions/PaymentFragment`, `finance/FinanceFragment` | Nghĩa vụ thanh toán, xác nhận nhận tiền, phân bổ tiền cọc, tổng hợp thu chi và các bút toán gần nhất |
| `notifications/NotificationsFragment`, `ShareBoxSystemNotifier` | Danh sách, phân loại, trạng thái đọc, điều hướng theo đối tượng, thông báo hệ thống khi nhận dữ liệu mới và chống lặp ID |
| `account/ProfileFragment`, `EditProfileFragment`, `PhoneReminder` | Hồ sơ, ảnh đại diện, tên, giới thiệu, khu vực, số điện thoại, uy tín và lối vào lịch sử giao dịch. `ProfileApi` chấp nhận số gồm 9–11 chữ số hoặc xóa giá trị |
| `account/SettingsFragment` | Chế độ tối, bật/tắt lối tắt AI, sửa tài khoản, đổi mật khẩu, khu vực mặc định, trợ giúp, giới thiệu và đăng xuất |
| `account/AdminDisputesFragment` | Xem hồ sơ, bằng chứng và phán quyết chia cọc. `ArbitrationApi` bỏ qua hồ sơ `REJECTED` khi dựng danh sách Android |

**Tệp và thiết bị.** [Manifest](app/src/main/AndroidManifest.xml) khai báo Internet, trạng thái mạng, camera, thu âm và thông báo. Camera và micro là phần cứng tùy chọn. `FileProvider` cấp URI cho `TakePicture`. Trong `StorageApi`, giới hạn phía ứng dụng là 2 MiB cho ảnh đại diện, 5 MiB cho ảnh sản phẩm và 10 MiB cho ảnh chat. Cấu hình bucket và quyền truy cập phải được kiểm tra riêng.

### 3.3. Web Admin

| Khu vực | Đã có mã | Phụ thuộc / giới hạn |
|---|---|---|
| Tổng quan | Thẻ tổng người dùng, sản phẩm và số hồ sơ từng trạng thái. Danh sách ưu tiên các vụ mở hoặc đang xem xét | Số liệu được tính từ danh sách vừa tải. Khi thiếu dữ liệu, giao diện có trạng thái không sẵn có |
| Người dùng | Tìm theo tên, email, điện thoại hoặc mã, xem avatar, vai trò và ngày tạo | `admin_web_list_users`. Không thấy công cụ cấp Admin hoặc khóa tài khoản ở tab này |
| Sản phẩm | Tìm, lọc, xem ảnh, giá thuê/ngày, chủ đồ và trạng thái. Xác nhận trước khi ẩn/hiện | Kiểm tra phiên bản tin và dấu vết quản trị trước khi cho hiện lại |
| Xử lý tranh chấp | Bốn trạng thái, tìm kiếm, thông tin hai bên, chứng cứ, phóng to ảnh, tải PDF nếu có quyền, ghi chú, xem xét, giải quyết hoặc từ chối | Nếu thiếu RPC danh sách web và nhận `PGRST202`, dùng `admin_list_disputes` ở chế độ chỉ đọc |
| Nhật ký hoạt động | Tìm theo tên, lọc loại hành động, giờ Việt Nam, nhãn vai trò, mục tiêu rút gọn, phân trang | Lấy tối đa 100 dòng, không chứa nội dung tin nhắn. Vai trò hiển thị dựa trên hồ sơ hiện tại và loại sự kiện |
| Đăng nhập và hồ sơ | Đăng nhập, quên mật khẩu, mã OTP 6 chữ số, đếm ngược gửi lại 60 giây, liên kết dự phòng, xác minh mật khẩu hiện tại trước khi đổi và đăng xuất | Cần cấu hình Auth và ít nhất một tài khoản quản trị hợp lệ |

Mã tham chiếu gồm [HTML](admin-web/index.html), [CSS](admin-web/styles.css), [điều khiển giao diện](admin-web/app.js) và [lớp API](admin-web/api.js). Các tab dùng dữ liệu tải theo yêu cầu và nút làm mới. Không thấy đăng ký kênh Realtime trên web tương đương Android.

## 4. Thiết kế cơ sở dữ liệu và RPC

### 4.1. Mô hình quan hệ suy ra từ mã và SQL

Bảng dưới mô tả quan hệ được dùng trong truy vấn, phép nối hoặc chính sách. Đây là mô hình logic, chưa phải bản xuất khóa ngoại và quyền hiệu lực của một cơ sở dữ liệu đang chạy. Chuỗi migration chính bắt đầu bằng lệnh thu hồi quyền trên bảng đã có. Chỉ chạy chuỗi này trên dự án trống sẽ thiếu đối tượng nền.

| Bảng hoặc nhóm bảng | Quan hệ và ý nghĩa |
|---|---|
| `auth.users`, `public.profiles`, `user_settings` | ID Auth tương ứng `profiles.id` và `user_settings.user_id`. Hồ sơ chứa tên, ảnh, mô tả, khu vực, điểm uy tín và cờ quản trị. Điện thoại và tùy chọn nhận thông báo nằm ở thiết lập người dùng |
| `categories`, `products`, `product_media`, `favorites` | Mỗi tin tham chiếu chủ đồ và danh mục. Một tin có nhiều dòng ảnh với `storage_path`, `is_primary`, `display_order`. Yêu thích liên kết người dùng với tin |
| `conversations`, `messages`, `conversation_reads`, `box_chat_images` | Hội thoại có sản phẩm, chủ đồ, người thuê và liên kết giao dịch có thể trống. Tin thuộc hội thoại. Có dữ liệu theo dõi đọc và siêu dữ liệu ảnh chat |
| `user_blocks` | Liên kết có hướng `blocker_id` → `blocked_id`. Khi ghi, nghiệp vụ còn xét chiều chặn ngược |
| `transactions`, `rental_reservations` | Giao dịch liên kết hội thoại, sản phẩm, hai bên và lưu ảnh chụp điều khoản. Lịch giữ chỗ liên kết sản phẩm và giao dịch, có trạng thái hiệu lực hoặc giải phóng |
| `payment_obligations`, `payment_confirmations`, `finance_entries` | Nghĩa vụ theo giao dịch xác định người trả, người nhận, loại và số tiền. Xác nhận và sổ thu chi liên kết nghĩa vụ để đối soát |
| `disputes`, `dispute_evidences` | Hồ sơ trỏ đến giao dịch, ghi người mở, lý do và kết quả. Bằng chứng chứa người nộp, mô tả và đường dẫn tệp nếu có |
| `ratings` | Gắn giao dịch, người đánh giá, người được đánh giá, điểm và nhận xét. Phân biệt tổng điểm cá nhân với nhận xét về sản phẩm |
| `notifications`, `admin_audit` | Thông báo có người nhận và tham chiếu nghiệp vụ. Nhật ký quản trị ghi quản trị viên, hành động, đối tượng, chi tiết và thời gian |
| `account_deletion_requests`, `admin_grants`, `user_devices` | Có định nghĩa trong SQL đồng bộ Staging. Chưa đủ căn cứ khẳng định triển khai Production hoặc có luồng ứng dụng đầy đủ tương ứng |
| `storage.objects`, `storage.buckets` | Đối tượng và cấu hình lưu trữ. Tệp trong Storage và các dòng tham chiếu Postgres phải khớp đường dẫn |

Trong `sharebox_chat_private` có `upload_limits`, `image_batches`, `image_attempts`, `rent_offers`, `rental_write_cohort`, `inbox_deletions`, `deleted_messages` và `rental_progress`. Các đối tượng này phục vụ giới hạn ảnh, theo dõi xử lý, kiểm soát quyền, mốc ẩn/xóa và thời điểm giao nhận. Bảng đề nghị thuê cũ không quyết định luồng khởi tạo hiện hành. Schema `sharebox_listing_private` chứa hàm kiểm tra trở ngại khi gỡ tin.

### 4.2. Quy trình nghiệp vụ và tính nhất quán

1. **Tin và lịch.** Trạng thái tin gồm `DRAFT`, `PUBLISHED`, `HIDDEN`, `DELETED`. `get_product_booked_ranges` chỉ trả ngày đầu, ngày cuối và trạng thái lịch, bao gồm khoảng `ACTIVE` và `HELD` theo logic truy vấn. RPC không trả danh tính người thuê. Yêu cầu đang chờ có thể giữ mềm khoảng ngày trước khi có đặt chỗ hiệu lực.
2. **Khởi tạo.** Người thuê gọi `request_box_chat_rent` từ hội thoại chưa gắn giao dịch. Hàm kiểm tra người gọi, nhóm được ghi, trạng thái tin, chặn hai chiều và lịch. Công thức là `số ngày = ngày cuối − ngày đầu + 1`. Điều kiện SQL `p_end - p_start between 1 and 13` cho phép **2–14 ngày tính cả hai đầu**. Không thể đặt trùng ngày trả. Đơn giá và cọc được chụp lại tại thời điểm gửi.
3. **Duyệt.** Giao dịch ban đầu `PENDING` có hạn 48 giờ. Chủ đồ duyệt hoặc từ chối qua `resolve_box_chat_rent`. Mã có nhánh xử lý hết hạn theo thời gian máy chủ khi được gọi. Khi chấp nhận, hệ thống ghi lịch và tạo nghĩa vụ `RENTAL_FEE`, `DEPOSIT` nếu số tiền tương ứng dương. Nhiều thao tác dùng phiên bản kỳ vọng để phát hiện dữ liệu cũ.
4. **Thanh toán và trả đồ.** Người nhận tiền xác nhận khoản phải thu qua `CASH` hoặc `BANK_TRANSFER`. Mã tạo dòng xác nhận và bút toán cho hai phía. Các mốc bàn giao và hoàn trả được lưu riêng cho từng bên. Sau khi hoàn tất và đủ điều kiện, số tiền hoàn cộng khấu trừ phải bằng tiền cọc. Hoàn cọc dương cần người thuê xác nhận đã nhận. Khấu trừ được ghi nhận theo quy tắc tất toán. Cọc đang giữ không cộng vào doanh thu thuê.
5. **Hủy.** Với `PENDING`, người yêu cầu có thể rút trước bàn giao. Với `ACCEPTED` và chưa có mốc bàn giao, đề nghị hủy chuyển sang `CANCEL_PENDING`, ghi lý do, người đề nghị và hạn 72 giờ vào `terms_snapshot`. Trước hạn, người đề nghị không thể tự phản hồi. Sau hạn điều kiện này thay đổi. Đồng ý hoàn tất hủy, từ chối trở lại `ACCEPTED`. Chưa thấy tác vụ nền tự ra quyết định ngay khi đồng hồ hết hạn.
6. **Tranh chấp.** `open_box_chat_dispute` nhận giao dịch ở `IN_PROGRESS`, `OVERDUE` hoặc `HOLD` theo điều kiện kèm theo. Hàm ngăn mở thêm khi giao dịch đã có hồ sơ, chuyển giao dịch và các nghĩa vụ đang chờ hoặc tạm giữ sang `DISPUTED`. Các đường ghi tài chính thông thường bị chặn khi có tranh chấp hoặc giữ tiền liên quan.
7. **Phán quyết.** `resolve_dispute_by_admin` kiểm tra đặc quyền, xung đột lợi ích, điều kiện tài chính, ghi chú và phân bổ cọc. Nhánh thành công ghi kết quả, giải phóng lịch và kết thúc giao dịch. Không tạo thay hai dấu xác nhận trả đồ. Web còn có nhánh `UNDER_REVIEW` và `REJECTED`. Nhánh từ chối đòi hỏi bằng chứng bàn giao, lịch hiệu lực và không có nghĩa vụ bị đóng băng theo SQL.
8. **Đánh giá.** Cửa sổ 48 giờ tính từ thời điểm muộn hơn trong hai xác nhận trả đồ. Chỉ có `COMPLETED` chưa đủ để xác lập quyền đánh giá. Trigger tính lại điểm hồ sơ người được đánh giá. `get_product_public_reviews` lọc nhận xét người thuê dành cho chủ đồ trên sản phẩm đã công bố, tính `avg` và `count` bằng hàm cửa sổ trước khi giới hạn 5 dòng mới nhất.

### 4.3. Hợp đồng RPC và quyền

| Nhóm | Điểm vào tiêu biểu | Bảo vệ hoặc giới hạn |
|---|---|---|
| Quản lý tin | `sync_product_gallery`, `soft_remove_owned_product` | Kiểm tra chủ sở hữu. Hàm gỡ xét giao dịch chưa kết thúc, lịch đang giữ, nghĩa vụ, cọc còn dư và tranh chấp. Xung đột nghiệp vụ có thể trả `PT409` |
| Trao đổi | `open_box_chat`, `send_box_chat_text`, `read_box_chat`, `box_chat_inbox_v2`, `update_box_chat_inbox` | Các hàm công khai chuyển tiếp đến logic trong schema riêng. Xét tư cách tham gia và quyền ghi |
| Ảnh chat | `reserve_box_chat_images`, `box_chat_image_status`, `publish_box_chat_images` và nhóm hàm nhận/hoàn tất công việc phía máy chủ | Phân biệt lời gọi của người dùng với xử lý đặc quyền của hàm máy chủ |
| Thuê | `request_box_chat_rent`, `resolve_box_chat_rent`, `box_chat_rental_progress`, `confirm_box_chat_rental_progress` | Luồng mới thay quyền gọi `offer_box_chat_rent` và `create_box_chat_rent`. Khóa theo sản phẩm, cặp người dùng, hội thoại rồi đến giao dịch khi có. Cần kiểm thử đồng thời để kết luận ở thời gian chạy |
| Tiền và sổ | `box_chat_payment_obligations`, `confirm_box_chat_payment`, `settle_box_chat_deposit`, `get_my_finance_summary` | Phân biệt người tham gia, người thụ hưởng và chủ đồ. Báo cáo theo người gọi, doanh thu thực nhận trừ hoàn phí, cọc còn giữ, khoản chờ và 20 bút toán gần nhất |
| Hủy, tranh chấp | `request_box_chat_cancellation`, `respond_box_chat_cancellation`, `open_box_chat_dispute`, `box_chat_dispute_detail`, `submit_box_chat_dispute_evidence` | Kiểm tra trạng thái, phiên bản và người thao tác. Xem xét quyền Storage riêng khi truy cập chứng cứ |
| Đọc và đánh giá | `get_product_booked_ranges`, `box_chat_rating_deadline`, `get_product_public_reviews` | Thu hẹp dữ liệu trả về. Đánh giá được ghi vào `ratings` theo chính sách, không cấp quyền cập nhật trực tiếp điểm hồ sơ |
| Quản trị Android | `admin_list_disputes`, `resolve_dispute_by_admin` | Yêu cầu Admin hoạt động. Phán quyết là thao tác đặc quyền |
| Quản trị web | `admin_web_disputes`, `admin_web_dispute_action`, `admin_web_list_users`, `admin_web_list_products`, `admin_web_toggle_product_status`, `admin_web_activity_log` | Có SQL riêng. Chuyển trạng thái tin nhận ID, trạng thái và `p_updated_at`. Quyết định tranh chấp đối chiếu thời điểm sửa, phiên bản giao dịch và số chứng cứ |

**Phân biệt quyền thực thi.** Một số hàm công khai Box Chat chạy theo quyền người gọi rồi gọi hàm riêng được cấp quyền cụ thể. Các RPC tài chính, đánh giá công khai và quản trị có định nghĩa `SECURITY DEFINER` với `search_path` cố định. Loại hàm này có thể thực thi bằng quyền chủ sở hữu, nên việc xác thực `auth.uid()`, giới hạn dữ liệu và thu hồi quyền không cần thiết ngay tại hàm là thiết yếu. Không thể suy ra mọi RPC đều được RLS bảo vệ theo cùng một cách.

**Thông báo.** Các trigger `trg_messages_notify`, `trg_transactions_notify`, `trg_payment_confirmations_notify` và `trg_ratings_notify` phản ứng với các sự kiện tương ứng. Hàm `fn_enqueue_notification` xét tùy chọn nhận tin. Migration hạn chế quyền thực thi của hàm phụ và bổ sung kiểm tra độ sâu trigger. Việc ghi một hàng thông báo, công bố Realtime và hiển thị trên thiết bị là ba bước độc lập.

### 4.4. Danh mục SQL đầy đủ trong thư mục khảo sát

Git theo dõi **30 tệp SQL** gồm 21 migration chính, 4 migration Staging, 3 kịch bản Web Admin, 1 tệp lưu trữ và 1 kịch bản hỗ trợ. Ngoài ra còn 3 bản rà soát trong `docs/` ở máy này. Bảng là danh mục đối chiếu, không phải thứ tự chạy chung. Với hàm được định nghĩa lại, phải đọc phiên bản sau cùng của đúng nhánh.

| Phân loại | Tệp | Vai trò |
|---|---|---|
| Web | [admin_activity_log.sql](admin-web/admin_activity_log.sql) | Tổng hợp nhật ký theo yêu cầu, lọc trường trả về và giới hạn 100 sự kiện. |
| Web | [admin_setup.sql](admin-web/admin_setup.sql) | Bổ sung đọc hồ sơ, quyết định quản trị, lịch sử và quyền đọc PDF có điều kiện. |
| Web | [admin_users_products.sql](admin-web/admin_users_products.sql) | Danh sách người dùng, sản phẩm và ẩn/hiện có kiểm tra phiên bản. |
| Kịch bản Staging | [staging_profile_and_listings.sql](scripts/supabase/staging_profile_and_listings.sql) | Kịch bản hỗ trợ hồ sơ và tin trên Staging, có định nghĩa gỡ tin. |
| Lưu trữ | [20261205023638_box_chat.sql](supabase/archive/20261205023638_box_chat.sql) | Bản Box Chat lưu trữ, trùng tên một số RPC của chuỗi chính. |
| Chính | [20261201032951_restrict_profiles_update_to_user_editable_fields.sql](supabase/migrations/20261201032951_restrict_profiles_update_to_user_editable_fields.sql) | Thu hẹp quyền cập nhật hồ sơ theo cột. |
| Chính | [20261207120000_guarded_listing_removal.sql](supabase/migrations/20261207120000_guarded_listing_removal.sql) | Gỡ tin có điều kiện và kiểm soát ghi liên quan. |
| Chính | [20261207120100_guarded_listing_removal_acl.sql](supabase/migrations/20261207120100_guarded_listing_removal_acl.sql) | Kiểm tra ACL và thu hồi quyền vượt nhu cầu. |
| Chính | [20261208072037_box_chat_complete.sql](supabase/migrations/20261208072037_box_chat_complete.sql) | Nền Box Chat, hội thoại, ảnh, nhóm được phép thuê và luồng đề nghị ban đầu. |
| Chính | [20261210150040_box_chat_inbox_actions.sql](supabase/migrations/20261210150040_box_chat_inbox_actions.sql) | Hộp thư, mốc ẩn và chặn người dùng. |
| Chính | [20261210170009_box_chat_delete_own_message.sql](supabase/migrations/20261210170009_box_chat_delete_own_message.sql) | RPC xóa tin nhắn của chính mình và dấu vết xử lý. |
| Chính | [20261211073250_harden_security_and_optimize_rls_indexes.sql](supabase/migrations/20261211073250_harden_security_and_optimize_rls_indexes.sql) | Rà soát quyền, chính sách và chỉ mục. |
| Chính | [20261211075110_box_chat_rental_progress.sql](supabase/migrations/20261211075110_box_chat_rental_progress.sql) | Tiến trình thuê, xét duyệt và xác nhận giao nhận. |
| Chính | [20261212020808_create_notification_triggers_and_realtime.sql](supabase/migrations/20261212020808_create_notification_triggers_and_realtime.sql) | Trigger tạo thông báo và công bố Realtime. |
| Chính | [20261212145051_restrict_fn_enqueue_notification_execution.sql](supabase/migrations/20261212145051_restrict_fn_enqueue_notification_execution.sql) | Hạn chế thực thi hàm phụ tạo thông báo. |
| Chính | [20261213073516_requester_initiated_box_chat_rent.sql](supabase/migrations/20261213073516_requester_initiated_box_chat_rent.sql) | Chuyển khởi tạo yêu cầu thuê sang người thuê, thu hồi quyền gọi luồng cũ. |
| Chính | [20261213135515_box_chat_manual_payments_and_deposit_settlement.sql](supabase/migrations/20261213135515_box_chat_manual_payments_and_deposit_settlement.sql) | Xác nhận tiền thủ công, sổ tài chính và tất toán cọc. |
| Chính | [20261213141740_box_chat_mutual_cancellation_and_dispute_freeze.sql](supabase/migrations/20261213141740_box_chat_mutual_cancellation_and_dispute_freeze.sql) | Hủy giao dịch, tranh chấp, bằng chứng, đóng băng tài chính. Có định nghĩa thay thế hàm thanh toán. |
| Chính | [20261214011905_product_media_and_participant_reputation.sql](supabase/migrations/20261214011905_product_media_and_participant_reputation.sql) | Thư viện ảnh, điều kiện đánh giá và cập nhật uy tín. |
| Chính | [20261214014121_notify_rental_hold_participants.sql](supabase/migrations/20261214014121_notify_rental_hold_participants.sql) | Điều chỉnh thông báo cho trạng thái HOLD. |
| Chính | [20261214020231_backfill_historical_reviewee_reputation.sql](supabase/migrations/20261214020231_backfill_historical_reviewee_reputation.sql) | Đồng bộ lại chỉ số uy tín lịch sử theo điều kiện trong tệp. |
| Chính | [20261214020233_participant_inbox_block_state.sql](supabase/migrations/20261214020233_participant_inbox_block_state.sql) | Hộp thư phiên bản 2 và trạng thái chặn theo phía. |
| Chính | [20261214132551_availability_and_my_finance_summary.sql](supabase/migrations/20261214132551_availability_and_my_finance_summary.sql) | Lịch bận và tổng hợp tài chính theo người gọi. |
| Chính | [20261215014209_admin_dispute_arbitration.sql](supabase/migrations/20261215014209_admin_dispute_arbitration.sql) | Cờ quản trị, quyền đọc chứng cứ và phân xử. |
| Chính | [20261216143400_get_product_public_reviews.sql](supabase/migrations/20261216143400_get_product_public_reviews.sql) | RPC đọc nhận xét công khai phiên bản đầu. |
| Chính | [20261216144733_product_review_totals_and_latest_five.sql](supabase/migrations/20261216144733_product_review_totals_and_latest_five.sql) | Thay thế RPC, tính toàn bộ điểm và chỉ lấy 5 dòng mới nhất. |
| Staging | [20261207090000_staging_backend_parity.sql](supabase/staging/migrations/20261207090000_staging_backend_parity.sql) | Bổ sung cấu trúc cho Staging, gồm các bảng và hàm khởi tạo. |
| Staging | [20261207090100_staging_guarded_listing_removal.sql](supabase/staging/migrations/20261207090100_staging_guarded_listing_removal.sql) | Phiên bản gỡ tin của Staging. |
| Staging | [20261207090200_staging_storage_access.sql](supabase/staging/migrations/20261207090200_staging_storage_access.sql) | Quyền Storage của Staging. |
| Staging | [20261207090300_staging_notification_ack.sql](supabase/staging/migrations/20261207090300_staging_notification_ack.sql) | Ghi nhận đã đọc thông báo trên Staging. |
| Bản rà soát cục bộ | [box-chat-production.review.sql](docs/reviews/box-chat-production.review.sql) | Bản rà soát Box Chat, có RPC tệp đính kèm cũ. |
| Bản rà soát cục bộ | [guarded-listing-removal-acl.review.sql](docs/reviews/listing-removal/guarded-listing-removal-acl.review.sql) | Bản rà soát quyền gỡ tin. |
| Bản rà soát cục bộ | [guarded-listing-removal.review.sql](docs/reviews/listing-removal/guarded-listing-removal.review.sql) | Bản rà soát gỡ tin có điều kiện. |

## 5. Bảo mật và xác thực

### 5.1. Xác thực và vòng đời phiên

- **Android.** `AuthApi` gọi Auth qua các đường dẫn đăng ký, gửi lại thư, đổi token, đọc/cập nhật người dùng, phục hồi và đăng xuất. `GoogleIdTokenRequest` sử dụng Credential Manager và Web OAuth Client ID. Ứng dụng so khớp nonce đã băm với claim của ID token, sau đó gửi ID token cùng nonce gốc cho Supabase. Việc chọn tài khoản Google chưa đồng nghĩa đã có phiên ShareBox.
- **Xác minh đăng ký.** `AuthApi.EMAIL_CONFIRM_REDIRECT` trỏ đến `https://lenhat14810.github.io/sharebox-confirm/`. Mẫu HTML cục bộ gửi `TokenHash` qua phần fragment. Trang xác nhận gọi Edge Function, nhận vé kết quả và có thể chuyển về `com.example.shareboxapp://auth/confirm`. Hàm phía máy chủ có nhánh kiểm tra trạng thái bằng bằng chứng và `email_confirmed_at`, phục vụ mở thư trên thiết bị khác. Mục tiêu sau xác minh là quay về đăng nhập.
- **Lưu phiên Android.** `SupabaseSessionStore` sử dụng AES/GCM, Android Keystore và `AtomicFile` trong `getNoBackupFilesDir()`. Tên tệp có hậu tố theo môi trường. `SupabaseSessionRepository` có nhánh làm mới token khi còn không quá 60 giây. Cần kiểm thử phiên bị thu hồi, mất mạng và nhiều yêu cầu đồng thời trên thiết bị thực.
- **Web.** SDK sử dụng `persistSession:false`, `autoRefreshToken:false`, luồng implicit cho liên kết dự phòng và chỉ bật nhận phiên từ URL khi có dấu hiệu recovery. Mã chờ SDK nhận phiên, dọn URL, kiểm tra phiên khi gọi API và đăng xuất theo phạm vi cục bộ. Tải lại trang có thể yêu cầu đăng nhập lại.

### 5.2. Mật khẩu và OTP

[PasswordValidator.java](app/src/main/java/com/example/shareboxapp/ui/auth/PasswordValidator.java) và `passwordError()` trong [app.js](admin-web/app.js) đếm tối thiểu 8 điểm mã Unicode, yêu cầu có chữ hoa ASCII, chữ thường ASCII, chữ số ASCII và ít nhất một dấu câu hoặc ký hiệu ASCII in được. Khoảng trắng không đáp ứng điều kiện ký tự đặc biệt. Giao diện báo điều kiện thiếu và kiểm tra xác nhận trùng khớp. Quy tắc áp dụng cho mật khẩu mới, không chặn đăng nhập bằng mật khẩu cũ chỉ vì thiếu độ phức tạp.

| Bước | Android | Web Admin |
|---|---|---|
| Yêu cầu phục hồi | Gọi Auth `recover` qua Retrofit | SDK `resetPasswordForEmail` với địa chỉ trả về là origin và pathname |
| Mã xác minh | `AuthenticationFragment` chấp nhận 6–10 chữ số, `AuthApi` gửi loại `recovery` | Đúng 6 chữ số, giữ số 0 ở đầu, kiểm tra qua `verifyOtp`. Có đường dự phòng qua liên kết |
| Gửi lại | Có thao tác gửi lại trong màn OTP Android | Bộ đếm 60 giây dựa trên thời hạn, cập nhật mỗi giây, dọn interval khi chuyển màn hoặc xác minh thành công |
| Đổi mật khẩu | Tách trường mật khẩu hiện tại khỏi kiểm tra độ phức tạp của mật khẩu mới | Trong hồ sơ, xác thực lại mật khẩu hiện tại và đối chiếu ID. Khi phục hồi, kiểm tra quyền trước `updateUser` |

Web dùng lại RPC đọc `admin_web_list_products` để kiểm tra quyền trước khi cập nhật mật khẩu phục hồi. RPC này kiểm tra `is_admin` và `require_active`. Kết quả sản phẩm bị bỏ qua. Đây là điều kiện của luồng Web Admin. Nó không thay đổi API phục hồi tài khoản thông thường của Supabase. Tương tự, bộ đếm phía trình duyệt không thay thế giới hạn tần suất máy chủ.

### 5.3. Phân quyền và bí mật

- Migration `20261201032951` thu hồi quyền cập nhật chung trên `profiles`, cấp lại quyền theo cột cho `display_name`, `avatar_url`, `bio`, `region`. Điểm uy tín do logic máy chủ cập nhật. Migration phân xử thêm cờ quản trị và trigger phòng tự nâng quyền. Việc ẩn nút trên giao diện chỉ hỗ trợ trải nghiệm.
- `sharebox_chat_private.require_active` kiểm tra tài khoản Auth đã xác nhận email, chưa xóa, không ẩn danh và không bị cấm tại thời điểm gọi. `require_rental_write_access` còn xét nhóm được phép ghi và mức cô lập giao dịch. Một người đăng nhập được vẫn có thể nhận `PT403` khi thực hiện nghiệp vụ thuê.
- RLS kiểm soát hàng, quyền theo bảng/cột và `EXECUTE` kiểm soát thao tác. SQL web thu hồi quyền của `PUBLIC`, `anon`, cấp quyền gọi cho `authenticated` rồi kiểm tra Admin trong hàm. Quyền hiệu lực, quyền kế thừa và cấu hình schema được mở qua Data API phải được đối chiếu trên từng môi trường.
- Android chỉ nhận URL và khóa công khai qua BuildConfig. Web tĩnh đọc `supabaseUrl` và `supabaseAnonKey` từ `admin-web/config.json`. Máy chủ cục bộ trả `url` và `key`. `api.js` chuẩn hóa cả hai và yêu cầu tiền tố `sb_publishable_`. Tách tệp cấu hình giúp đổi môi trường nhưng không che giấu nội dung khỏi trình duyệt.
- Không đưa khóa `service_role`, khóa Gemini, bí mật dọn tệp hay mật khẩu quản trị vào Android, web hoặc Git. Trong mã được khảo sát, các biến đặc quyền của Supabase được truy cập ở hàm máy chủ xác minh email và xử lý ảnh. Không suy diễn rằng mọi tài nguyên trên máy chủ đã có chính sách đúng chỉ vì máy khách không giữ bí mật.

### 5.4. Ba Edge Functions

| Hàm | Cấu hình `verify_jwt` trong repo | Cơ chế và điểm cần kiểm tra |
|---|---|---|
| [sharebox-email-verification](supabase/functions/sharebox-email-verification/index.ts) | `false` | Phục vụ cả người chưa có phiên. Kiểm tra nguồn web nếu có, loại yêu cầu, bằng chứng và vé ký HMAC. Kiểm tra origin, đường dẫn xác nhận và bí mật máy chủ |
| [sharebox-recommendations](supabase/functions/sharebox-recommendations/recommendations.ts) | `true` | Xác minh người dùng, gọi Gemini trích xuất yêu cầu, truy vấn tin `PUBLISHED`, xếp hạng và trả tối đa ba kết quả từ bản ghi thật. Có giới hạn quét, phản hồi rỗng, yêu cầu làm rõ và lỗi hạn mức |
| [box-chat-media](supabase/functions/box-chat-media/index.ts) | `false` | Có xử lý thông tin xác thực riêng cho thao tác ảnh và bí mật riêng cho dọn tệp. Xét dự án, trạng thái xử lý, kiểu, dung lượng, chữ ký tệp và đường dẫn. [image.ts](supabase/functions/box-chat-media/image.ts) nêu rõ chữ ký không bảo đảm giải mã thành công |

`verify_jwt=false` chỉ mô tả cấu hình cổng gọi hàm. Khi rà soát cần xét từng nhánh xử lý trong hàm và các RPC mà nhánh đó sử dụng.

## 6. Triển khai và vận hành

### 6.1. Kiểm tra trước khi chạy

1. Đối chiếu dự án đích. [gradle.properties](gradle.properties) khai báo Production `eonfzgegfdlppsifiqge` và Staging `afmsytcsgrqzqtponwxf`. Cấu hình web tĩnh trong bản khảo sát trỏ đến URL Production. Không thấy cấu hình biến thể QA riêng trong Gradle.
2. Chuẩn bị schema nền và đối chiếu lịch sử migration theo phiên bản. Kiểm tra trước các bảng, cột, quyền, chính sách và ràng buộc được SQL tham chiếu. Đặc biệt cần có `user_settings.phone`, dữ liệu danh mục, hồ sơ và thiết lập tương ứng với tài khoản. Không tìm thấy lệnh bổ sung cột điện thoại trong chuỗi migration chính.
3. Trên môi trường thử được phép, đối chiếu từng migration thiếu ở `supabase/migrations/` theo thứ tự thời gian. Đọc các kiểm tra điều kiện tiên quyết, chính sách cũ và ACL. Không trộn `archive/`, `staging/`, `docs/reviews/` hoặc kịch bản hỗ trợ vào chuỗi chính. Đánh giá sao lưu, khôi phục và tương thích trước khi phê duyệt triển khai thật.
4. Trong SQL Editor đúng dự án, sau khi duyệt riêng, thiết lập các RPC web còn thiếu từ `admin_setup.sql`, `admin_users_products.sql`, `admin_activity_log.sql`. Các tệp nằm trong `admin-web/`, không tự được cài khi triển khai giao diện. Đối chiếu quyền, kiểm tra người thường bị từ chối và tài khoản Admin hoạt động được phép đọc. Không cấp Admin qua biểu mẫu hồ sơ.
5. Kiểm tra quyền ghi thuê trong `rental_write_cohort`, quy tắc không trùng lịch và quyền Storage. Đối chiếu các bucket `avatar`, `product-media`, `dispute-evidence`, `box-chat-images-v2` và `chat-attachments` cho dữ liệu cũ. Kiểm tra chủ tệp, đường dẫn, dung lượng, MIME và quyền đọc riêng cho từng tình huống.
6. Kiểm tra publication Realtime và quyền nhận sự kiện đối với những bảng mà `SupabaseRealtime.java` đăng ký, gồm tin nhắn, thông báo, giao dịch, nghĩa vụ thanh toán, tranh chấp và bằng chứng. Kiểm tra hai tài khoản ở hai phía thay vì chỉ quan sát một màn hình.

### 6.2. Android

Chuẩn bị JDK 17 phù hợp daemon, Android SDK 37 và thiết bị API 26 trở lên. Ở thư mục gốc, cấu hình `sdk.dir`, `supabase.publishableKey` và nếu dùng Staging thì thêm `supabase.stagingPublishableKey` trong `local.properties` được bỏ qua bởi Git. Kiểm tra `SUPABASE_URL`, `SUPABASE_PUBLISHABLE_KEY` trong môi trường trước khi build vì chúng có thể thay đổi đích.

```powershell
.\gradlew.bat --version
.\gradlew.bat :app:assembleDebug :app:lintDebug
.\gradlew.bat -PshareboxStaging=true :app:assembleDebug
.\gradlew.bat :app:assembleRelease
```

Các dòng trên là lựa chọn kiểm tra theo môi trường. Bản debug mặc định có thể hướng tới Production. Cờ Staging thay cấu hình debug và vô hiệu hóa biến thể release khi bật. Hai cấu hình dùng cùng applicationId. Không coi việc build được APK là bằng chứng đăng nhập hoạt động, bản release đã ký hay dữ liệu đã được kiểm tra. Xem APK trong `app/build/outputs/apk/` và kết quả Lint trong `app/build/reports/`.

### 6.3. Supabase Auth và Edge Functions

- **Email.** Kiểm tra nhà cung cấp Email, xác nhận đăng ký, SMTP và giới hạn gửi. Để khớp hai máy khách, chọn độ dài OTP 6 và mẫu Reset Password chứa `{{ .Token }}`. Đây là cấu hình đề xuất từ hợp đồng mã, chưa xác nhận giá trị trên Dashboard.
- **Mật khẩu.** Tại Authentication → Providers → Email, đối chiếu Minimum password length bằng 8 và Password Requirements gồm hoa, thường, số, ký hiệu. Kiểm tra tập ký hiệu máy chủ thực sự chấp nhận. Cần kiểm tra phía máy chủ vì khách có thể gửi yêu cầu trực tiếp.
- **URL.** Trong URL Configuration, đối chiếu Site URL, Redirect URLs với `https://lenhat14810.github.io/sharebox-confirm/`, `http://127.0.0.1:4173/` và URL HTTPS chính xác của trang Admin sau triển khai. Web dựng URL từ origin và pathname. Mẫu xác nhận đăng ký và mẫu phục hồi mật khẩu là hai cấu hình riêng.
- **Google.** Đối chiếu package, chứng chỉ ký từng bản Android, Web Client ID trong tài nguyên và cấu hình nhà cung cấp Google trên Supabase. Xác nhận nonce vẫn được kiểm tra.
- **Hàm máy chủ.** Triển khai đúng ba thư mục ở mục 5.4 sau phê duyệt. Đối chiếu các biến Supabase, `GEMINI_API_KEY`, `GEMINI_MODEL` nếu thay mặc định, `BOX_CHAT_PROJECT_REF`, `BOX_CHAT_IMAGE_VALIDATION_ENABLED` và `BOX_CHAT_CLEANUP_SECRET`. Không đưa giá trị bí mật vào lệnh lưu trong tài liệu. Kiểm tra riêng đường dọn ảnh và giới hạn lượt gọi.

### 6.4. Web Admin cục bộ và Vercel

Theo [hướng dẫn web](admin-web/README.md), dùng Node.js 22 trở lên cho máy chủ cục bộ. Cung cấp khóa công khai đúng dự án qua biến môi trường hoặc `local.properties`, sau đó chạy từ thư mục gốc.

```powershell
node admin-web/server.mjs
```

Mở `http://127.0.0.1:4173/`. Khi triển khai tĩnh trên Vercel, chọn `admin-web/` làm thư mục gốc của dự án web và phục vụ tài nguyên tĩnh, không cần chạy Gradle hay dùng Node làm backend ứng dụng. Kiểm tra `index.html`, CSS, hai mô-đun JS, SDK và logo trong `assets/`, cùng `config.json`. Nên chỉ xuất các tệp trình duyệt cần dùng, không công bố SQL, tài liệu nội bộ hoặc tệp cấu hình ngoài thư mục web.

Cần xác minh cấu hình Vercel thực tế vì quy tắc giới hạn đường dẫn và các tiêu đề bảo mật của `server.mjs` chỉ được áp dụng khi chạy máy chủ đó. Kết quả HTTP 200 của `config.json` chưa bảo đảm tên trường, khóa công khai và dự án phù hợp. Sau triển khai, kiểm tra tải SDK, đăng nhập, phục hồi, phân quyền từng tab và việc xóa dữ liệu giao diện sau đăng xuất.

### 6.5. Tiêu chí nghiệm thu đề xuất

| Nhóm | Phép kiểm tra nên thực hiện trên môi trường được phép | Kết quả cần quan sát |
|---|---|---|
| Danh tính | Tài khoản chưa xác minh, mật khẩu cũ, nonce sai, OTP sai/hết hạn, Admin và người thường | Không vào sai vai trò. Phục hồi không cập nhật mật khẩu qua web khi kiểm tra Admin thất bại |
| Tin và lịch | Hai người gửi yêu cầu chồng ngày, gỡ tin đồng thời, thử khoảng 1, 2, 14 và 15 ngày | Không có hai đặt chỗ hiệu lực trùng nhau. Kết quả biên khớp SQL và lỗi có thể hiểu được |
| Tài chính | Gửi lặp xác nhận, chia cọc có hoàn lẫn khấu trừ, thử người trả tự xác nhận | Không ghi trùng sổ. Xác nhận đúng người nhận, số dư cọc và doanh thu tách biệt |
| Tranh chấp | Bổ sung chứng cứ khi Admin đang xem, hai Admin cùng xử lý, truy cập tệp ngoài phạm vi | Phát hiện hồ sơ cũ, không phân xử hai lần, không lộ chứng cứ |
| Đồng bộ | Hai phiên chat, mở để đọc, mất kết nối và nối lại, từ chối quyền thông báo | Không nhân đôi thông báo hoặc giữ số chưa đọc sai sau khi đồng bộ |
| AI | Truy vấn có ngân sách và vị trí, trường hợp rỗng, hết hạn mức, tin vừa bị ẩn | Chỉ mở tin còn hợp lệ. Lỗi gợi ý không cản luồng tìm kiếm thông thường |

Đây là kế hoạch nghiệm thu. Báo cáo không gán kết quả đạt cho các kịch bản chưa được chạy.

## 7. Giới hạn hiện tại của MVP và hướng phát triển

| Vấn đề | Giới hạn có căn cứ trong kho mã | Hướng xử lý đề xuất |
|---|---|---|
| Khả năng tái tạo môi trường | Migration chính phụ thuộc bảng và chính sách nền. SQL Staging và tài liệu cục bộ không chứng minh trạng thái Production. Không thấy bộ kiểm thử trong `app/src/test` hoặc `app/src/androidTest` được Git theo dõi | Ưu tiên chuẩn hóa lược đồ nền, đối chiếu lịch sử, bổ sung kiểm thử quyền và kiểm thử hai phiên trên môi trường cô lập |
| Thời hạn và xung đột | Hạn 48 giờ của yêu cầu thuê, hạn 72 giờ của đề nghị hủy và hạn 48 giờ đánh giá phục vụ ba mục đích khác nhau. Chưa thấy cấu hình lịch chạy đầy đủ bảo đảm chuyển trạng thái khi mọi thiết bị ngoại tuyến | Đặc tả rõ cách xử lý sau hạn, kiểm thử theo đồng hồ máy chủ và xem xét tác vụ nền có tính lặp an toàn |
| Xóa dữ liệu chat | Nhánh `DELETE` của `update_box_chat_inbox` lưu mốc `deleted_through` theo người dùng. Có SQL `delete_own_box_chat_message` nhưng chưa thấy endpoint đó trong danh sách gọi của `ChatApi`. Không thể suy ra xóa toàn bộ hội thoại | Làm rõ nhãn giao diện, quy định lưu giữ và quyền xóa khi có giao dịch hoặc chứng cứ |
| Báo cáo hoạt động | `admin_activity_log.sql` kết hợp `created_at`, `updated_at` và `admin_audit`. Với lần cập nhật không lưu người sửa, giao diện có thể hiện “Không xác định”. Truy vấn không dựng lại được mọi lần chuyển trạng thái, người dùng đã xóa hay bản ghi đã bị xóa vật lý | Nếu cần truy vết đầy đủ, thiết kế nhật ký sự kiện ghi nối tiếp có tác nhân, thời điểm, đối tượng, trạng thái trước/sau, chính sách tối thiểu hóa dữ liệu và thời hạn lưu |
| Quyền điều tiết tin | Web chỉ cho khôi phục khi tìm thấy dấu vết Admin ẩn đúng phiên bản và chủ đồ. Lệnh ẩn dùng trạng thái `HIDDEN` chung. Chưa đủ cơ sở kết luận có khóa kiểm duyệt vĩnh viễn trên mọi đường ghi của chủ đồ | Kiểm thử đồng thời giữa hai máy khách, xác định nhu cầu tách trạng thái kiểm duyệt khỏi lựa chọn hiển thị |
| Phân xử | Khi mở tranh chấp, trạng thái cũ có thể bị ghi đè bởi `DISPUTED`. Mã từ chối trên web không luôn tái dựng được nguyên nhân `HOLD` trước đó. Mở lại vụ thứ hai bị chặn | Chốt điều kiện tiếp tục thuê và khiếu nại lại. Lưu rõ căn cứ tạm giữ nếu mở rộng nghiệp vụ |
| Xác thực và quyền | Web dùng RPC danh sách sản phẩm để kiểm tra Admin khi phục hồi, phụ thuộc quyền và chi phí đọc cả danh sách. Bộ đếm gửi lại nằm trong bộ nhớ. Cấu hình Android và web không có cùng miền độ dài OTP | Cân nhắc điểm kiểm tra quyền tối thiểu. Duy trì giới hạn tần suất ở máy chủ và kiểm tra đồng bộ cấu hình khi phát hành |
| Ảnh, đồng bộ và thông báo | Kiểm tra chữ ký tệp không phải giải mã ảnh toàn phần. `MainActivity` nối và ngắt luồng thông báo theo `onStart/onStop`. Chưa có bằng chứng bảo đảm thông báo mới tới khi tiến trình bị dừng | Đánh giá xử lý ảnh sâu hơn, dọn tệp mồ côi và phương án thông báo nền nếu có yêu cầu |
| AI và quy mô | Gợi ý dựa trên truy vấn tin công bố có giới hạn quét. Thao tác kiểm tra lịch trên Android không thay cho quyết định của RPC. Web tải danh sách rồi lọc, chia trang trong trình duyệt | Đo chi phí, bổ sung phân trang phía máy chủ và kiểm tra lại lịch sát thời điểm đặt |
| Thanh toán | Xác nhận thủ công không chứng minh ngân hàng đã chuyển tiền. Ảnh biên nhận không tự tạo bản ghi xác nhận | Duy trì đối soát theo người nhận và kiểm tra toàn vẹn sổ. Chỉ xem xét tích hợp thanh toán khi phạm vi thay đổi |

**Ranh giới bằng chứng.** Báo cáo dựa vào nội dung văn bản trong workspace. Bốn PDF cục bộ dưới `docs/reference/` và `docs/reports/` không được đọc làm nguồn, gồm `ShareBox.pdf`, `ShareBox_Decision_Notes_2026-11-30.pdf`, `ShareBox_Bao_Cao_Ban_Giao_Cuoi_Cung.pdf` và `ShareBox_Bao_Cao_Tien_Do_2026-12-04.pdf`. Tài nguyên PNG/WebP và `gradle-wrapper.jar` được kiểm kê theo đường dẫn, không đánh giá nội dung nhị phân. Thư mục sinh tự động, cache IDE/CLI, giá trị bí mật và hạ tầng từ xa nằm ngoài phạm vi xác minh. [Quy tắc bỏ qua Git](.gitignore) loại `docs/`, vì vậy mẫu xác nhận cục bộ ở `docs/auth-callback/` không đi theo bản clone thông thường.

## 8. Gợi ý câu hỏi phản biện và điểm nhấn khi bảo vệ đồ án

### 8.1. Vì sao hai giao diện có thể dùng chung một hệ thống dữ liệu?

Cả hai dựa vào Supabase Auth và lớp dữ liệu PostgreSQL. Android dùng Retrofit/OkHttp, web dùng SDK Auth và HTTP. Các quyết định nhạy cảm được kiểm tra lại tại hàm hoặc chính sách máy chủ. Có thể minh họa bằng phán quyết trên web gọi lại `resolve_dispute_by_admin`, cùng hợp đồng nghiệp vụ với Android.

### 8.2. Nếu hai người cùng chọn một khoảng thuê thì lịch trên màn hình có đủ không?

Không. Lịch là ảnh chụp tại thời điểm đọc. Mã máy chủ khóa các bản ghi theo thứ tự, xét lại quyền, trạng thái, khoảng giữ chỗ và ràng buộc chống trùng. Một kiểm thử hai phiên với cùng sản phẩm là bằng chứng cần bổ sung để chứng minh hành vi thực tế khi cạnh tranh.

### 8.3. Vì sao có thể mở chat trước khi có giao dịch?

`conversations.transaction_id` có thể chưa có giá trị. Người thuê gửi yêu cầu từ hội thoại hiện hữu. `request_box_chat_rent` kiểm tra liên kết cũ, chụp giá và điều khoản, tạo giao dịch, nối lại hội thoại và ghi tin hệ thống. Nhờ đó việc trao đổi không tự phát sinh nghĩa vụ thuê.

### 8.4. Vì sao không cộng toàn bộ tiền nhận vào doanh thu?

Tiền thuê và tiền cọc có bản chất khác nhau. `get_my_finance_summary` tách thu nhập thuê, hoàn phí, cọc đang giữ và các khoản đang chờ. Khoản hoàn cọc còn chờ xác nhận vẫn ảnh hưởng số dư giữ hộ trong sổ theo logic SQL.

### 8.5. Người dùng có thể tự cấp quyền bằng cách sửa giao diện web không?

Giao diện có thể bị thay đổi. RPC kiểm tra ID từ phiên với hồ sơ quản trị, quyền cập nhật hồ sơ được giới hạn và SQL có trigger bảo vệ cờ quản trị. Khi trình diễn, nên cho thấy máy chủ từ chối tài khoản thường, đồng thời giải thích vì sao cần kiểm tra quyền thực thi thực tế sau triển khai.

### 8.6. Gemini có thể tự đặt ra sản phẩm hoặc giá thuê không?

Thiết kế tách nhận diện yêu cầu và chọn bản ghi. Hàm gợi ý dùng tiêu chí để tìm trong dữ liệu `PUBLISHED`, dựng kết quả từ các dòng truy vấn và trả tối đa ba thẻ. Ứng dụng mở lại chi tiết theo ID. Rủi ro còn lại là hiểu sai yêu cầu, dữ liệu thay đổi hoặc giới hạn quét.

### 8.7. Điểm trung bình có bị sai khi chỉ hiển thị năm đánh giá không?

SQL phiên bản cuối dùng hàm cửa sổ trên toàn bộ nhận xét thỏa điều kiện trước khi giới hạn kết quả. Điểm sản phẩm từ người thuê dành cho chủ đồ khác với thống kê cá nhân trên `profiles`. Có thể minh họa bằng truy vấn thử có hơn năm nhận xét trong môi trường cô lập.

### 8.8. Nhật ký hiện có đủ cho kiểm toán toàn bộ lịch sử không?

Chưa đủ. Phần lớn sự kiện được dựng từ dữ liệu hiện còn, còn `admin_audit` chỉ phản ánh những thao tác có ghi nhật ký. Màn hình phục vụ giám sát gần đây. Kiểm toán đầy đủ cần cơ chế lưu biến động độc lập, có phân quyền và quy định lưu giữ.

**Điểm nhấn khi trình bày.** Nên đi theo một tình huống xuyên suốt từ chọn tin, mở hội thoại, yêu cầu thuê, xác nhận tiền và trả đồ đến đánh giá. Tại mỗi bước, chỉ rõ thành phần nào hiển thị, thành phần nào quyết định và dữ liệu nào làm căn cứ. Với tranh chấp, trình bày nhánh ngoại lệ riêng, tránh mô tả thao tác quản trị như một bước bắt buộc của giao dịch thông thường.
