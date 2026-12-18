# ShareBox · Xử lý tranh chấp

## Chạy trên máy quản trị

1. Từ thư mục chứa `app/` và `admin-web/`, dùng Node.js 22 trở lên. Không cần cài thư viện.
2. Dùng `supabase.publishableKey` trong `local.properties` hoặc biến môi trường `SUPABASE_PUBLISHABLE_KEY` của dự án `eonfzgegfdlppsifiqge`. Chỉ dùng khóa công khai dạng `sb_publishable_…`.
3. Chạy `node admin-web/server.mjs`, mở http://127.0.0.1:4173 và đăng nhập bằng email, mật khẩu Supabase của quản trị viên đã xác minh. Máy chủ chỉ lắng nghe trên loopback. Phiên nằm trong bộ nhớ của tab. Đăng xuất khi xong.
4. Tổng quan đếm các hồ sơ mở và đang xem xét. Bấm thẻ trạng thái để lọc. Dùng **Làm mới** để lấy dữ liệu mới nhất. Chọn một hàng để xem hồ sơ, phóng to ảnh hoặc tải PDF. Số điện thoại và ảnh sản phẩm phụ thuộc quyền đọc hiện tại.

## Trước khi bật xử lý

- Nếu PostgREST báo thiếu RPC danh sách web, giao diện dùng `admin_list_disputes` ở chế độ chỉ đọc. Khi đó chưa có ảnh thu nhỏ, lịch sử bổ sung hoặc quyền đọc PDF mới.
- Rà soát thủ công [admin_setup.sql](admin_setup.sql) với migration `20261215014209_admin_dispute_arbitration.sql` và các quyền hiện hành. Script tạo hai RPC web, hàm kiểm tra PDF và một chính sách đọc PDF thuộc hồ sơ. Máy chủ không chạy SQL. Sau khi được phê duyệt riêng, người quản trị cơ sở dữ liệu mới chạy toàn bộ script trong SQL Editor đúng dự án, chờ PostgREST cập nhật rồi làm mới.
- Kiểm tra độc lập trên môi trường thử được phép trước khi triển khai. Tài khoản thường phải bị từ chối, quản trị viên liên quan giao dịch không được tự phân xử, dữ liệu thay đổi giữa hai lần đọc phải chặn quyết định cũ. Kiểm tra quyền tệp của đúng hồ sơ, lịch sử trong `admin_audit` và thông báo của RPC phân xử hiện có.

## Quy tắc cần duyệt

- Mỗi lần xử lý cần ghi chú và xác nhận. Đang xem xét giữ nguyên đóng băng. Giải quyết gọi `resolve_dispute_by_admin`, hoàn tất giao dịch và chia cọc. Hoàn tiền thực tế vẫn cần người nhận xác nhận.
- Đề xuất từ chối chỉ áp dụng khi hai bên đã bàn giao, chưa cùng xác nhận trả đồ, lịch thuê còn hiệu lực và không có nghĩa vụ bị đóng băng. Giao dịch tranh chấp sẽ tiếp tục thuê hoặc chuyển quá hạn, không chia cọc. Luồng mở tranh chấp hiện chặn tạo vụ thứ hai cho cùng giao dịch.
- Luồng mở tranh chấp ghi đè trạng thái trước đó bằng `DISPUTED`. Không thể suy ra chắc chắn từng có `HOLD` hay không chỉ từ trạng thái này. Không duyệt bật từ chối nếu chưa xác nhận điều kiện cho phép tiếp tục thuê. Khi có lỗi mạng lúc lưu, đọc lại hồ sơ và lịch sử trước khi thử lại.
