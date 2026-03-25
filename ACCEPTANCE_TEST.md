# Checklist nghiệm thu MVP (LAN, đồng bộ play-out)

## Mục tiêu
- Máy A phát audio theo nguồn hợp lệ.
- Nhiều máy B trong cùng LAN “bắt” và phát gần như đồng thời (đồng bộ theo clock sync).
- Theo dõi dưới điều kiện jitter nhẹ, có hạn chế underflow/drop.

## Chuẩn bị
1. Trên Máy A, đảm bảo có file `sample.wav` trong `android/app/src/main/assets/`:
   - WAV PCM 16-bit, 1 kênh (mono).
   - Dữ liệu mẫu nên có sampleRate chia hết cho 50 để khớp frame 20ms (mặc định code dùng `frameSamples = sampleRate / 50`).
2. Cùng một `roomId` trên mọi thiết bị.
3. Mở log để quan sát:
   - Flutter UI đã hiển thị các dòng từ `EventChannel` (thông báo clock sync, audio start, dưới/rơi frame).
   - Đồng thời dùng `logcat` để lấy log `ShareSoundNativeEngine`, `LowLatencyPlayout`, `TcpSignalingServer`, `NsdRoomDiscoverer`.

## Bước chạy thử
1. Khởi động Máy A:
   - Chọn vai trò “Máy A (Phát)”.
   - Kiểm tra log:
     - `Đang quảng bá NSD ...`
     - `Signaling server đã chạy ...`
2. Khởi động Máy B:
   - Chọn vai trò “Máy B (Nhận)” trên 2-3 thiết bị.
   - Kiểm tra log:
     - `Đã tìm thấy Máy A ...`
     - `DataChannel đã mở tại Máy B ...`
3. Xác nhận clock sync chạy:
   - Quan sát log:
     - `sync_req tx ...`
     - `ClockSync peerId=... seq=... offsetMs=... rttMs=...`
4. Xác nhận audio bắt đầu:
   - Trên Máy A: `audio_frame tx seq=...`
   - Trên Máy B: `AudioStart ...` và `audio_frame rx ...` (theo chu kỳ).
   - Nếu có vấn đề, kiểm tra các log lỗi trong UI và logcat.

## Cách đo đồng bộ play-out (đề xuất)
1. Với mỗi máy B, lấy các giá trị:
   - `offsetMs` từ `ClockSync peerId=...`
   - `playStartNs` từ `AudioStart peerId=...`
2. Tính “thời điểm play theo local” theo mô hình code:
   - `targetLocalStartNs = playStartNs - offsetNanos + playoutDelayNs`
   - `playoutDelayNs` hiện đang được clamp từ `rtt/4` trong khoảng `[20ms..80ms]`.
3. So sánh `targetLocalStartNs` giữa các máy B.
   - Kỳ vọng: độ lệch giữa các máy B nằm trong khoảng mục tiêu MVP (ví dụ 50-100ms).

## Cách đo underflow/drop
1. Theo dõi log từ `LowLatencyPlayoutScheduler`:
   - `Underflow peerId=... underflowCount=...`
   - `Drop(peerId=...) dropCount=...`
2. Ghi nhận tỷ lệ:
   - Underflow/drop càng thấp càng tốt trong suốt thời gian phát.

## Tune playoutDelay
Nếu underflow nhiều hoặc đồng bộ kém:
1. Điều chỉnh công thức trong `ShareSoundNativeEngine` khi xử lý `audio_start`:
   - Hiện tại: `playoutDelayNs = ((rtt / 4).coerceIn(20_000_000L, 80_000_000L))`
2. Gợi ý:
   - Underflow cao: tăng min/max (ví dụ từ 20..80 lên 30..120ms).
   - Drop cao (jitter buffer quá lớn): giảm min/max hoặc giảm divisor (rtt/4 -> rtt/6).

## Tiêu chí chấp nhận (gợi ý)
- Trong LAN, với 1 Máy A và N>=3 Máy B:
  - Chênh lệch target play-start giữa các Máy B đạt ngưỡng MVP (ví dụ <= 100ms).
  - Underflow/drop không vượt mức chấp nhận (ví dụ < 1% khung phát trong 10-30 giây đầu).

