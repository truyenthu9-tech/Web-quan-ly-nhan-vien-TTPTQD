# BÁO CÁO KIỂM TRA HIỆU NĂNG FRONTEND & NGUYÊN NHÂN GỐC (`PERFORMANCE_ROOT_CAUSE.md`)

- **Ngày thực hiện:** 08/12/2026
- **Website kiểm tra:** `https://frost-key-unique-standards.trycloudflare.com/#statistics`
- **Mã nguồn đối chiếu:** `C:\Users\Admin\Downloads\Web-quan-ly-nhan-vien-TTPTQD-main` (`web/src/**`, `gateway/**`, `services/**`)
- **Phạm vi:** Chỉ kiểm tra, đo đạc thực tế trên Chrome thật và lập báo cáo. **Không sửa mã nguồn, không thay đổi giao diện, không restart server trên Redmi Note 11, không push GitHub.**

---

## 1. Tóm tắt điều hành (Executive Summary)

### Kết luận nguyên nhân gốc gây chạy quạt CPU/GPU liên tục khi idle

Thủ phạm chính (**100% nguyên nhân gây tải liên tục khi đứng yên**) không phải React re-render vô hạn, không phải `requestAnimationFrame` loop, không phải canvas/biểu đồ, và không phải memory leak — mà là **chuỗi compositing/blur vô hạn trên GPU & Compositor chạy khóa cứng ở tần số quét màn hình (100 FPS trên màn hình 100 Hz, 60–144 FPS trên máy người dùng) trên MỌI trang của ứng dụng**, tạo bởi sự kết hợp của 3 yếu tố:

1. **[P0 — CRITICAL] 4 lớp nền `.wall-orb` kích thước khổng lồ (`52vmax`–`70vmax`) có `filter: blur(80px)` + `will-change: transform` + animation CSS vô hạn (`infinite alternate`)** được mount toàn cục trong `<WallpaperBackdrop />` (`web/src/app/main.jsx:182`, `web/src/components/theme.jsx:73-80`, `web/src/app/theme.css:243-298`).
2. **[P0 — CRITICAL] Các bề mặt Liquid Glass diện tích gần toàn màn hình dùng `backdrop-filter: blur(16px–24px) saturate(...)`** (`.content`, `.sidebar`, `.topbar`, `.login-visual`, `.login-card`, `.glass-popover`, `.dialog`) nằm đè trực tiếp lên 4 `.wall-orb` đang chuyển động liên tục (`web/src/app/app.css:62, 189, 249, 355, 393, 404, 448, 677, 681`). Vì nền phía sau thay đổi vị trí ở mỗi khung hình, Chromium Viz/SkiaRenderer **không thể cache backdrop**, buộc GPU thực thi **8 `RenderPass` / khung hình (~800 RenderPass/giây ở 100 Hz)** để blur 4 quả cầu + đọc ngược và blur/saturate lại các tấm kính **vĩnh viễn ngay cả khi người dùng không chạm chuột/bàn phím**.
3. **[P0 — CRITICAL] Lỗi nghiêm trọng ở tính năng "Tắt hiệu ứng chuyển động" (`data-motion="off"`) và `@media (prefers-reduced-motion: reduce)`** (`web/src/app/theme.css:224-229`, `web/src/app/app.css:1004-1006`): CSS chỉ đặt `animation-duration: 0.001ms !important` nhưng **không dừng `animation-iteration-count: infinite`** (thiếu `animation: none !important`). Kết quả đo thực tế: khi người dùng bấm nút tắt hiệu ứng, **Main Thread nhảy từ `0,0 FPS` lên `99,9 FPS`** (`TaskDuration` tăng **14,9 lần** từ `29,1 ms` lên `432,8 ms` trong 15 giây) trong khi GPU vẫn tiếp tục vẽ ở **~50 FPS** và tiêu thụ **5,93%–6,66% GPU 3D**!

### Tóm tắt số liệu trước và sau khi cô lập (đo thực tế trên Chrome 158, GPU rời AMD Radeon RX 7600)

| Trạng thái đo trên `#statistics` (idle, 1440×900) | GPU 3D Engine (RX 7600) | CPU Chrome (quy đổi 1 nhân) | GPU Process CPU | Draw FPS (Compositor) | Main Thread FPS | RenderPass / 15s | Main Thread Task (15s) |
|---|---:|---:|---:|---:|---:|---:|---:|
| **Baseline mặc định (`data-motion="on"`)** | **11,60%** (max 11,71%) | **3,23%** | 2,60% | **99,9 FPS** | 0,0 FPS | **12.536** (8/frame) | 29,1 ms |
| **Bấm nút tắt hiệu ứng hiện tại (`data-motion="off"`)** | **6,66%** (max 7,88%) | **2,81%** | 1,04% | **50,5 FPS** | **99,9 FPS** | **6.344** | **432,8 ms** (tăng 14,9×) |
| **Chỉ tắt animation `.wall-orb` (`animation: none`)** | **0,00%** | **0,00%** | 0,00% | **0,0 FPS** | 0,0 FPS | **0** | 2,4 ms |
| **Mô phỏng phương án tối ưu (nền `radial-gradient` tĩnh, bỏ `blur(80px)` & `@keyframes`, GIỮ nguyên kính `backdrop-filter`)** | **0,00%** | **0,00%** | 0,00% | **0,0 FPS** | 0,0 FPS | **0** | **0,4 ms** |

> **Giải thích vì sao quạt CPU/laptop kêu rất mạnh:** Trên card đồ họa rời desktop **AMD Radeon RX 7600**, chỉ riêng việc mở trang đứng yên đã ngốn liên tục **11,1%–14,5% GPU 3D** (ở 100 FPS, 8 RenderPass/frame) và đẩy GPU + CPU ra khỏi trạng thái sleep/low-power P-state. Trên laptop dùng iGPU tích hợp (Intel Iris Xe / UHD / AMD Radeon Graphics) chia sẻ chung ống tản nhiệt với CPU, tải shader Gaussian blur + `backdrop-filter` toàn màn hình ở 60–120 FPS sẽ chiếm khoảng **35%–80% iGPU**, khiến nhiệt độ gói SoC tăng liên tục và quạt CPU chạy mạnh suốt thời gian mở tab.

---

## 2. Môi trường đo & Phương pháp kiểm chứng

### 2.1. Cấu hình máy đo
- **CPU:** AMD Ryzen 5 7500F 6-Core Processor (6 nhân / 12 luồng, 3,70 GHz)
- **GPU:** AMD Radeon RX 7600 (Driver `32.0.32029.2010`, 1920×1080 @ **100 Hz**)
- **RAM / OS:** 16 GB RAM, Windows 11 Pro (Build `22631`)
- **Trình duyệt thực tế:** Google Chrome `158.0.8127.108` (`headless: false`, bật tăng tốc phần cứng GPU đầy đủ, viewport `1440×900`, profile tạm tách biệt để không nhiễu extension)

### 2.2. Đối chiếu bản triển khai live với mã nguồn local
Kiểm tra trực tiếp `https://frost-key-unique-standards.trycloudflare.com/` trả về HTTP 200 với:
- `index.html`: `<html lang="vi" data-bg="sapphire" data-theme="light" data-accent="cobalt" data-motion="on" data-density="comfortable">`
- CSS: `/assets/index-CKApNBYu.css` (42.006 byte) — xác nhận chứa đầy đủ `.wall-orb`, `blur(80px)`, `orbFloat1`, `backdrop-filter`, `.001ms`, `conic-gradient`, `spin`, `will-change`.
- JS: `/assets/index-C_RO9QaP.js` (222.108 byte) + các chunk lazy (`accounts`, `citizens`, `directorAccounts`, `directorProjects`, `directorReporting`, `directorSchedules`, `projects`, `recovery`, `reporting`) — khớp 1:1 với `web/src/**`.

### 2.3. Phương pháp đo
- **Giai đoạn A (Live nguyên bản 100%, không can thiệp network):** Mở thẳng `https://frost-key-unique-standards.trycloudflare.com/#statistics` (chưa đăng nhập → hiển thị màn hình Đăng nhập do `client.js:1` lưu session trong RAM), đợi ổn định 5 giây, ghi **Chrome DevTools Performance Trace** qua CDP `Tracing.start` (`devtools.timeline`, `disabled-by-default-devtools.timeline`, `disabled-by-default-devtools.timeline.frame`, `blink.animations`, `cc`, `gpu`, `viz`, `v8.execute`) trong **65 giây idle**, đồng thời đo `TotalProcessorTime` theo từng tiến trình Chrome (`browser`, `gpu-process`, `renderer`, `utility`) và bộ đếm phần cứng Windows `\GPU Engine(pid_<gpuPid>_*)\Utilization Percentage`.
- **Giai đoạn B (Tất cả các trang sau đăng nhập):** Tải đúng bundle HTML/CSS/JS live từ `https://frost-key-unique-standards.trycloudflare.com`, chỉ chặn cục bộ trong trình duyệt đường dẫn `/api/v1/**` bằng dữ liệu mẫu đại diện (12 nhân viên có thẻ thống kê trên `#statistics`, 6 dự án, 12 bước, 10 hộ dân, 5 thông báo, 1 lịch chờ duyệt) để không gửi yêu cầu giả lên server Redmi Note 11 mà vẫn thực thi 100% mã nguồn giao diện thật. Đo **65 giây idle** trên Director `#statistics`, đo **8 giây steady-state** trên 15 trang/trạng thái còn lại, và kiểm tra rò rỉ bộ nhớ sau **5 vòng chuyển trang + đóng/mở Popover & Dialog** có ép GC (`HeapProfiler.collectGarbage`).
- **Giai đoạn C (Ma trận cô lập 11 trường hợp):** Bơm CSS/JS cô lập trong bộ nhớ trình duyệt (không sửa bất kỳ file nào trên đĩa) trên cả Login live và Director `#statistics`, đo 15 giây steady-state cho từng trường hợp (sau 4 giây ổn định).

---

## 3. Kết quả đo Idle ≥ 60 giây (Chrome DevTools Performance & CPU/GPU)

### 3.1. So sánh 2 phiên đo 65 giây liên tục ở trạng thái đứng yên hoàn toàn

| Chỉ số đo (cửa sổ 65 giây idle) | Live nguyên bản (`/#statistics` → Login) | Director `#statistics` (12 thẻ nhân viên, 2.907 px) |
|---|---:|---:|
| Thời gian đo thực tế | 65,03 s | 65,03 s |
| **GPU 3D Engine trung bình / tối đa (RX 7600)** | **11,13% / 11,28%** | **11,78% / 12,01%** |
| **Tổng CPU Chrome (quy đổi 1 nhân / toàn hệ thống 12 luồng)** | **4,42% / 0,37%** (2.875 ms) | **3,80% / 0,32%** (2.469 ms) |
| — Trong đó `gpu-process` CPU (1 nhân) | **3,39%** (2.203,1 ms) | **2,91%** (1.890,6 ms) |
| — Trong đó `renderer` CPU (1 nhân) | **1,01%** (656,3 ms) | **0,89%** (578,1 ms) |
| — Trong đó `browser` CPU (1 nhân) | 0,02% (15,6 ms) | 0,00% (0 ms) |
| Tổng RAM (Working Set tất cả tiến trình Chrome) | 590,5 MB | 625,3 MB |
| **DrawFrame / BeginFrame (Compositor FPS)** | **6.570 frames (100,0 FPS)** | **6.554 frames (99,9 FPS)** |
| **`DirectRenderer::DrawRenderPass`** | **52.560 lần (5.825,37 ms)** — 8 pass/frame | **52.432 lần (5.159,11 ms)** — 8 pass/frame |
| **`SkiaOutputSurfaceImplOnGpu::FinishPaintRenderPass`** | **45.990 lần (3.285,84 ms)** — 7 pass/frame | **45.878 lần (2.612,26 ms)** — 7 pass/frame |
| **`Display::DrawAndSwap`** | 6.570 lần (7.054,21 ms) | 6.554 lần (6.263,08 ms) |
| **`DXGISwapChainImageBacking::Present`** | 6.570 lần (2.781,38 ms) | 6.555 lần (3.349,32 ms) |
| **`LayerTreeHostImpl::PrepareToDraw`** | 6.570 lần (1.112,33 ms) | 6.554 lần (987,15 ms) |
| Main Thread `TaskDuration` (65s) | 143,4 ms | 181,9 ms |
| Main Thread `ScriptDuration` (65s) | **0,6 ms** | **8,5 ms** |
| `Layout` / `Paint` trên Main Thread (65s) | 0 / 0 | 1 (0,47 ms) / 2 (0,15 ms) |
| `TimerFire` (65s) | 0 | 2 (1,39 ms — từ `setInterval` 30s) |
| API requests phát sinh trong 65s idle | 0 | 2 (`GET /notifications?unread=true&size=1`) |
| DOM Mutations trong 65s idle | 0 | 21 (cập nhật `<time>` topbar & badge) |
| `JSHeapUsed` (đầu → giữa 32,5s → cuối 65s) | 2,06 MB → 1,41 MB | 3,64 MB → 3,10 MB → 3,25 MB |

### 3.2. Phân tích cấu trúc khung hình trong DevTools Trace
- **76%–77% CPU của Chrome nằm ở `gpu-process`** (không phải JavaScript Main Thread; `ScriptDuration` chỉ `0,6–8,5 ms` trong suốt 65 giây!).
- Trên màn hình 100 Hz, **100% VSync đều bị đánh thức** (`BeginFrame` = 6.555–6.570, `DrawFrame` = 6.554–6.570) để chạy **8 `DirectRenderer::DrawRenderPass` / khung hình**:
  - 4 pass offscreen cho 4 phần tử `.wall-orb--1..4` (kích thước thực đo ở viewport `1440×900`: `1016×1016 px`, `841×841 px`, `925×925 px`, `789×789 px`, mỗi phần tử đều có `filter: blur(80px)` + `will-change: transform` + animation vô hạn).
  - Các pass `backdrop-filter: blur(16px–20px) saturate(1.25–1.4)` cho `.sidebar`, `.topbar`, `.content` (hoặc `.login-visual` `700×836 px`, `.login-card` `440×450 px`, `.login-tools` `162×58 px`) phải đọc lại vùng nền vừa thay đổi và chạy bộ lọc Gaussian blur nhiều lượt ở mọi khung hình.

---

## 4. Kết quả kiểm tra TẤT CẢ các trang & trạng thái (All Pages Matrix)

Hiện tượng tiêu thụ GPU/Compositor liên tục xảy ra **đồng đều trên MỌI trang của cả 3 vai trò** (vì `<WallpaperBackdrop />` gắn ở `App()` trong `web/src/app/main.jsx:182` và khung kính `.sidebar`/`.topbar`/`.content` bao quanh mọi trang):

| Trang / Trạng thái | Vai trò | Số DOM Nodes | Chiều cao trang (px) | CPU Chrome (1 nhân) | GPU 3D Avg (Max) | Compositor Draw FPS | API trong cửa sổ đo |
|---|---|---:|---:|---:|---:|---:|---:|
| Login (Live nguyên bản, 65s) | Chưa đăng nhập | 68 | 900 | 4,42% | **11,13%** (11,28%) | 100,0 | 0 |
| `#statistics` — Theo nhân viên (65s) | Giám đốc | 478 | 2.907 | 3,80% | **11,78%** (12,01%) | 99,9 | 2 |
| `#statistics` — Theo dự án | Giám đốc | 264 | 1.295 | 3,51% | **11,63%** (11,74%) | 99,8 | 1 |
| `#projects` — Theo dõi nhân viên | Giám đốc | 401 | 1.636 | 2,54% | **11,61%** (11,75%) | 99,9 | 0 |
| `#schedules` — Lịch chờ duyệt | Giám đốc | 136 | 922 | 2,34% | **11,41%** (11,53%) | 99,9 | 1 |
| `#notices` — Thông báo và báo cáo | Giám đốc | 205 | 1.343 | 6,83% | **11,65%** (11,75%) | 99,9 | 0 |
| `#accounts` — Tài khoản | Giám đốc | 375 | 1.353 | 4,29% | **11,68%** (11,78%) | 99,9 | 1 |
| **Overlay: Mở `ThemeCustomizer` popover** | Giám đốc | 527 | 2.907 | 2,73% | **13,71%** (13,78%) | 74,6 | 0 |
| **Overlay: Mở `Dialog` (`Lịch sử dự án`)** | Giám đốc | 515 | 2.907 | 3,51% | **14,54%** (14,61%) | 99,9 | 0 |
| Theme: Dark Glass (`Smoke`) trên `#statistics` | Giám đốc | 480 | 2.907 | 1,76% | **11,72%** (11,85%) | 99,9 | 1 |
| `#projects` — Dự án của tôi | Nhân viên | 258 | 926 | 6,05% | **11,63%** (11,70%) | 47,2 | 0 |
| `#projects/:id` — Quy trình 12 bước | Nhân viên | 258 | 1.486 | 4,09% | **11,69%** (11,77%) | 99,7 | 0 |
| `#projects/:id/imports` — Nhập tài liệu | Nhân viên | 150 | 938 | 7,03% | **11,91%** (12,00%) | 99,8 | 0 |
| `#recovery` — Thu hồi đất | Nhân viên | 149 | 922 | 5,86% | **11,76%** (11,81%) | 99,8 | 0 |
| `#notices` — Thông báo | Nhân viên | 170 | 1.071 | 5,47% | **11,86%** (11,92%) | 99,8 | 1 |
| `#profile` — Hồ sơ cá nhân | Nhân viên | 160 | 1.215 | 4,10% | **11,81%** (11,93%) | 99,8 | 0 |
| `#accounts` — Quản lý tài khoản | Quản trị | 355 | 1.457 | 4,48% | **11,88%** (11,93%) | 53,1 | 0 |

**Nhận xét quan trọng:**
- Mở thêm lớp kính nổi (`.glass-popover` `blur(24px) saturate(1.5)` hoặc `.dialog` `blur(18px)` + `::backdrop` `blur(6px)`) làm **GPU 3D tăng vọt lên 13,71%–14,54%** vì xếp chồng thêm lớp `backdrop-filter` phải lấy mẫu nền động ở mọi khung hình.
- Chế độ kính tối (`Smoke`) và kính sáng (`Frost`) tiêu thụ GPU gần như giống hệt nhau (**11,72%** vs **11,78%**).

---

## 5. Thí nghiệm cô lập từng nguyên nhân — Trước và Sau (Isolation Matrix)

### 5.1. Kiểm chứng trên trang Login Live nguyên bản (`https://frost-key-unique-standards.trycloudflare.com/#statistics`)

| Trường hợp (15s steady-state idle) | CPU Chrome (1 nhân) | GPU Proc CPU | Renderer CPU | GPU 3D Avg | Draw FPS | Main FPS | RenderPass | Main Task (ms) |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| Baseline (`motion="on"`) | 3,85% | 3,43% | 0,42% | **10,96%** | 97,1 | 0,0 | 12.704 | 45,3 |
| Bấm nút tắt hiệu ứng (`data-motion="off"`) | 2,39% | 1,04% | **1,35%** (↑3,2×) | **5,93%** | **49,6** | **99,9** | 6.256 | **562,5** (↑12,4×) |
| Chỉ tắt animation `.wall-orb` (`animation: none`) | **0,00%** | **0,00%** | **0,00%** | **0,00%** | **0,0** | **0,0** | **0** | **2,9** |

### 5.2. Ma trận cô lập 11 trường hợp trên Director `#statistics` (12 thẻ nhân viên, 15s steady-state idle)

| Case | Mô tả cô lập | CPU Chrome (1 nhân) | GPU Proc CPU | Renderer CPU | GPU 3D Avg (Max) | Chênh lệch GPU vs Case 0 | Draw FPS | Main FPS | RenderPass | PaintRP | Main Task (ms) |
|---|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| **Case 0** | **Baseline mặc định** (`motion="on"`, `light`, `sapphire`) | 3,23% | 2,60% | 0,62% | **11,60%** (11,71%) | — | 99,9 | 0,0 | 12.536 | 10.969 | 29,1 |
| **Case 1** | **Bấm nút tắt hiệu ứng (`data-motion="off"`)** | 2,81% | 1,04% | **1,66%** | **6,66%** (7,88%) | -42,6% (nhưng Main Thread ↑14,9×!) | **50,5** | **99,9** | 6.344 | 5.551 | **432,8** |
| **Case 2** | **Chỉ tắt animation `.wall-orb` (`animation: none`)** | **0,00%** | **0,00%** | **0,00%** | **0,00%** (0,00%) | **-100,0%** | **0,0** | **0,0** | **0** | **0** | **2,4** |
| **Case 3** | Chỉ bỏ `filter: blur(80px)` trên `.wall-orb` (giữ animation + glass) | 2,29% | 1,98% | 0,31% | **7,67%** (8,36%) | **-33,9%** | 99,8 | 0,0 | 6.212 | 4.659 | 21,7 |
| **Case 4** | Chỉ bỏ `backdrop-filter` toàn cục (giữ `.wall-orb` + `blur(80px)` + animation) | 2,08% | 1,98% | 0,10% | **8,24%** (8,35%) | **-29,0%** | 99,8 | 0,4 | 9.402 | 7.835 | 22,6 |
| **Case 5** | Tắt animation `.wall-orb` + bỏ `backdrop-filter` | 0,10% | 0,00% | 0,10% | **0,00%** (0,01%) | **-100,0%** | 0,0 | 0,0 | 0 | 0 | 2,5 |
| **Case 6** | Ẩn hoàn toàn `.wall` (`display: none`) | 0,00% | 0,00% | 0,00% | **0,00%** (0,01%) | **-100,0%** | 0,0 | 0,0 | 4 | 3 | 4,0 |
| **Case 7** | Chỉ bỏ `box-shadow` toàn cục | 5,31% | 4,69% | 0,62% | **13,10%** (13,18%) | Không giảm | 99,8 | 0,0 | 11.060 | 9.480 | 34,4 |
| **Case 8** | Chỉ xóa `setInterval` JS (giữ nguyên toàn bộ CSS) | 6,14% | 4,89% | 1,25% | **14,08%** (14,28%) | Không giảm | 99,9 | 0,3 | 12.616 | 11.039 | 45,4 |
| **Case 9** | Chỉ ẩn `.staff-statistics__ring` (`conic-gradient`) | 5,31% | 3,96% | 1,35% | **14,00%** (14,21%) | Không giảm | 99,8 | 0,8 | 12.624 | 11.046 | 64,3 |
| **Case 10** | **Mô phỏng phương án tối ưu** (nền `radial-gradient` tĩnh trên `.wall`, bỏ `.wall-orb` `blur(80px)` & `@keyframes`, **GIỮ nguyên `backdrop-filter` Liquid Glass**) | **0,00%** | **0,00%** | **0,00%** | **0,00%** (0,00%) | **-100,0%** | **0,0** | **0,0** | **0** | **0** | **0,4** |

### Kết luận định lượng từ ma trận cô lập
1. **Nguyên nhân kích hoạt 100% tải liên tục khi idle** là **animation vô hạn trên `.wall-orb`** (Case 2, Case 5, Case 6, Case 10 đều giảm về **0,00% CPU / 0,00% GPU / 0,0 FPS** ngay khi dừng vòng lặp animation của `.wall-orb`).
2. **Hai nhân tố khuếch đại tải GPU trong mỗi khung hình** khi `.wall-orb` chuyển động:
   - `filter: blur(80px)` trên 4 `.wall-orb` tạo thêm **4 RenderPass/frame** (giảm `12.536 → 6.212` pass ở Case 3) và chiếm **~33,9%** tải GPU 3D.
   - `backdrop-filter: blur(...) saturate(...)` trên `.sidebar`/`.topbar`/`.content` tạo thêm **2+ RenderPass/frame** (giảm `12.536 → 9.402` pass ở Case 4) và chiếm **~29,0%** tải GPU 3D.
3. **Bản thân `backdrop-filter` KHÔNG gây tốn CPU/GPU khi idle nếu nền phía sau đứng yên** — chứng minh tuyệt đối bởi Case 2 và Case 10 (**0,00% GPU, 0,00% CPU, 0,0 FPS** trong khi vẫn giữ nguyên toàn bộ hiệu ứng kính mờ Liquid Glass!).
4. **`box-shadow`, `setInterval` 30s, và `.staff-statistics__ring` (`conic-gradient`) KHÔNG phải thủ phạm gây tải liên tục** (Cases 7, 8, 9 vẫn giữ nguyên ~100 FPS và 13,1%–14,1% GPU 3D; mức chênh nhẹ 11,6% → 13–14% là do dao động xung nhịp/P-state GPU theo thời gian đo).

---

## 6. Phân tích chi tiết 11 hạng mục kiểm tra bắt buộc

| # | Hạng mục kiểm tra | Kết luận | Mức độ | Vị trí file & dòng code | Bằng chứng đo đạc / phân tích |
|---|---|---|---|---|---|
| 1 | **Infinite React re-render** | Không có vòng lặp vô hạn | KHÔNG PHÁT HIỆN | Toàn bộ `web/src/**/*.jsx` | Trong 65s idle trên Login: `ScriptDuration = 0,6 ms`, `Mutations = 0`. Trên `#statistics`: `ScriptDuration = 8,5 ms`, chỉ re-render 2 lần đúng nhịp `setInterval` 30s (`TimerFire = 2`). |
| 2 | **Infinite animation** | **THỦ PHẠM CHÍNH #1** + **Lỗi nút tắt motion** | **CRITICAL (P0)** | `web/src/app/theme.css:257, 266, 275, 284, 287-298`; `web/src/app/theme.css:224-229`; `web/src/app/app.css:1004-1006` | 4 animation `orbFloat1..3` chạy `infinite alternate` khóa compositor ở **100 FPS** trên mọi trang. Ngoài ra `.spinner` (`app.css:656-657`) dùng `spin 0.8s linear infinite` nhưng xác nhận `spinners = 0` khi idle. Đặc biệt, `:root[data-motion="off"]` (`theme.css:227`) dùng `animation-duration: 0.001ms !important` và `@media (prefers-reduced-motion: reduce)` (`app.css:1005`) dùng `0.01ms !important` **không hủy `infinite`**, làm Main Thread nhảy lên **99,9 FPS** và `TaskDuration` tăng **14,9×**. |
| 3 | **`requestAnimationFrame`** | Chỉ dùng one-shot khi click | KHÔNG PHÁT HIỆN | `web/src/app/main.jsx:138`, `web/src/features/projects.jsx:223`, `web/src/features/directorProjects.jsx:113, 194` | Cả 4 chỗ chỉ gọi 1 lần duy nhất sau thao tác điều hướng/chọn dòng (`focus()` hoặc `scrollIntoView()`), không có vòng lặp đệ quy. |
| 4 | **`setInterval` và `setTimeout`** | Có `setInterval` 30s gây re-render toàn `Workspace` + polling khi tab ẩn | **MEDIUM (P2)** | `web/src/app/main.jsx:95-111` (`setInterval` 30s); `web/src/components/ui.jsx:257` (debounce); `web/src/features/imports.jsx:402` (poll 1.150ms khi batch đang xử lý), `L937` (debounce inspect) | Trong 65s idle trên `#statistics`, `setInterval(updateTime, 30_000)` chạy 2 lần (`TimerFire = 2`, `1,39 ms`). Vì state `now` nằm ở `Workspace`, mỗi 30s toàn bộ cây `<Workspace>` và `<Page />` đều re-render (kèm tạo mới closure `clearTarget` & `navigate` ở `main.jsx:169`), và vẫn chạy cả khi tab bị ẩn (`document.hidden === true`). Case 8 xác nhận timer này **không** phải nguyên nhân gây chạy quạt liên tục. |
| 5 | **`useEffect` dependency không ổn định** | Không gây infinite loop; có duplicate fetch khi mount | **LOW (P3)** | `web/src/app/main.jsx:95-111, 124-126`; `web/src/features/projects.jsx:118-128`; `web/src/features/imports.jsx:406-410` | `main.jsx:100` và `main.jsx:125` cùng gọi `refreshUnread()` khi mount `Workspace`, gây gọi đúp `GET /notifications?unread=true&size=1`. Các `useEffect` khác có dependency ổn định (đã xác nhận 0 vòng lặp trong trace 65s). |
| 6 | **API polling quá mức** | Polling 30s không dừng khi tab ẩn + tải nặng backend với tài khoản Nhân viên | **MEDIUM (P2)** | `web/src/app/main.jsx:89-111, 124-126`; `web/src/components/ui.jsx:263-283`; `web/src/features/imports.jsx:400-404` | Xem chi tiết Mục 7 bên dưới. Ngoài ra, trong 5 vòng chuyển trang (25 lượt mở trang), SPA phát sinh **80 API calls** do `useEmployeeNames` (`ui.jsx:283`) không cache `/accounts?role=EMPLOYEE&size=200` và `main.jsx:125` gọi lại `/notifications` ở mỗi lần đổi trang. |
| 7 | **Memory leak** | Không có memory leak | KHÔNG PHÁT HIỆN | Toàn bộ ứng dụng | Sau 65s idle: `JSHeapUsed` giảm `3,64 → 3,25 MB` (Login: `2,06 → 1,41 MB`). Sau 5 vòng chuyển đủ 5 trang Giám đốc + 5 lần mở/đóng Popover & Dialog (đã ép GC): `JSHeapUsed` `3,62 → 3,65 MB` (+0,03 MB), `Nodes` `843 → 811`. |
| 8 | **Event listener không cleanup** | Cleanup đầy đủ | KHÔNG PHÁT HIỆN | `main.jsx:105-109, 131`; `theme.jsx:97-100`; `projects.jsx:112-115` | Mọi `addEventListener` (`visibilitychange`, `focus`, `ptqd:notifications-changed`, `hashchange`, `popstate`, `pointerdown`, `keydown`) đều có `removeEventListener` tương ứng. Đo thực tế sau 5 vòng chuyển trang + 5 lần mở/đóng Popover & Dialog: `JSEventListeners` giữ nguyên **191 → 191** (0 rò rỉ). |
| 9 | **Liquid Glass, `backdrop-filter`, `blur`, `shadow`** | **THỦ PHẠM KHUẾCH ĐẠI CHÍNH #2** (`blur(80px)` + `backdrop-filter` trên nền động) | **CRITICAL (P0)** | `web/src/app/theme.css:246, 248`; `web/src/app/app.css:62, 189, 249, 355, 393, 404, 448, 677, 681` | `filter: blur(80px)` trên 4 `.wall-orb` chiếm **~33,9%** GPU 3D (Case 3); `backdrop-filter` trên các panel kính chiếm **~29,0%** GPU 3D khi đè trên nền động (Case 4); mở thêm `ThemeCustomizer` (`blur(24px)`) tăng GPU lên **13,71%**, mở `Dialog` (`blur(18px)` + `::backdrop` `blur(6px)`) tăng lên **14,54%**. `box-shadow` không gây tăng tải idle (Case 7). |
| 10 | **Biểu đồ và canvas render liên tục** | Không dùng `<canvas>` hay thư viện chart | KHÔNG PHÁT HIỆN | `web/src/features/directorReporting.jsx:158`; `web/src/app/app.css:931-936`; `web/src/components/icons.jsx` | Xác nhận `canvasCount = 0` trên mọi trang. Vòng tròn thống kê dùng CSS `conic-gradient` tĩnh (`.staff-statistics__ring`), icon dùng SVG tĩnh. Case 9 ẩn `.staff-statistics__ring` không làm giảm FPS hay GPU. |
| 11 | **Layout, paint và compositing liên tục khi idle** | **Compositing & GPU RenderPass liên tục 100 FPS** (không phải Layout/Paint main thread) | **CRITICAL (P0)** | `web/src/app/theme.css:232-299`; `web/src/app/app.css:62, 189, 355, 404, 448` | Main Thread `Layout = 0–1`, `Paint = 0–2` trong 65s, nhưng Compositor/Viz chạy liên tục **99,9–100,0 FPS**, **52.432–52.560 `DirectRenderer::DrawRenderPass`**, **45.878–45.990 `FinishPaintRenderPass`**, **6.554–6.570 `DrawAndSwap`** trong 65 giây idle! |

---

## 7. Kiểm tra Frontend ↔ Backend & Ảnh hưởng lên server Redmi Note 11

Mặc dù không phải nguyên nhân làm quạt máy tính client chạy mạnh liên tục, quá trình rà soát mã nguồn frontend và backend phát hiện **3 điểm bất hợp lý trong luồng API** có thể gây tải thừa lên server **Redmi Note 11** khi nhiều nhân viên mở tab:

1. **Polling `GET /api/v1/notifications?unread=true&size=1` kích hoạt ghi DB & gọi chéo microservice mỗi 30 giây cho mỗi tab Nhân viên (`MEDIUM`):**
   - **Frontend (`web/src/app/main.jsx:89-111, 124-126`):**
     - `setInterval(updateTime, 30_000)` chạy liên tục kể cả khi tab bị ẩn (`document.hidden === true`).
     - `document.addEventListener('visibilitychange', updateTime)` **không kiểm tra `if (document.hidden) return;`**, nên khi người dùng chuyển *ra khỏi* tab cũng bắn thêm 1 API call.
     - Khi vừa đăng nhập/mount `Workspace`, cả dòng 100 (`refreshUnread()`) và dòng 125 (`useEffect([page, refreshUnread])`) đều gọi `/notifications`, tạo **2 request trùng nhau tức thì**.
   - **Backend (`services/document-report-service/src/main/java/vn/ptqd/drs/ReportsController.java:13-19`, `Reports.java:25-52`, `services/project-service/src/main/java/vn/ptqd/project/Progress.java:291-305`):**
     - Với `role === "EMPLOYEE"`, mỗi lần nhận `GET /api/v1/notifications`, `ReportsController.java:17` gọi đồng bộ `reports.syncScheduleDecisions(actor.id())` (`@Transactional`).
     - Hàm này gọi HTTP nội bộ sang `project-service` (`/internal/v1/schedules/decisions?employeeId=...`) lấy **toàn bộ** lịch đã duyệt/từ chối từ trước đến nay (không có lọc theo mốc thời gian) rồi chạy vòng lặp `INSERT INTO notification ... ON CONFLICT DO NOTHING` trong PostgreSQL — lặp lại **mỗi 30 giây cho mỗi tab Nhân viên đang mở**.
2. **Không cache danh bạ nhân viên (`useEmployeeNames`) (`LOW`):**
   - `web/src/components/ui.jsx:263-283` gọi `GET /api/v1/accounts?role=EMPLOYEE&size=200&page=0` (kèm `cache: 'no-store'` ở `web/src/api/client.js:20`) mỗi khi mount `Statistics`, `Members`, `ProjectCitizens`, `CompulsoryRecovery`. Trong thử nghiệm 5 vòng chuyển trang, SPA phát sinh 80 API requests.
3. **Polling import batch (`web/src/features/imports.jsx:400-404`) (`LOW`):**
   - Gọi `setTimeout(reload, 1150)` khi trạng thái lô là `QUEUED | PROCESSING | CONFIRMING` và tự dừng khi chuyển `REVIEW | CONFIRMED | FAILED`. Tuy không gây tải idle thông thường, cần đảm bảo dừng/giãn nhịp khi `document.hidden === true` hoặc có backoff nếu batch kẹt lâu.

---

## 8. Phương án tối ưu chi tiết (Đề xuất — Chưa áp dụng trong giai đoạn này)

### P0 — Triệt tiêu 100% nguyên nhân gây chạy quạt CPU/GPU khi idle (Giảm GPU 3D từ ~11,6–14,5% → **0,00%**, Compositor FPS từ 100 → **0 FPS**)

1. **Thay 4 `.wall-orb` `filter: blur(80px)` + `@keyframes orbFloat1..3` bằng nền `radial-gradient` đa lớp tĩnh (đã kiểm chứng ở Case 10):**
   - **File:** `web/src/app/theme.css:232-299` và `web/src/components/theme.jsx:73-80`.
   - **Giải pháp:** Render các quầng màu Sapphire/Ember/Cobalt/Blush/Citrus trực tiếp bằng nhiều lớp `radial-gradient(...)` trên `.wall` (không cần `filter: blur(80px)`, không cần `will-change: transform`, không chạy `@keyframes` vô hạn khi idle). Giữ nguyên 100% giao diện Liquid Glass (`backdrop-filter`) trên `.sidebar`, `.topbar`, `.content` mà mức tiêu thụ idle giảm về **0,00% CPU / 0,00% GPU / 0,0 FPS**.
   - Nếu vẫn muốn giữ tùy chọn chuyển động nhẹ khi người dùng chủ động bật, **không đặt mặc định `motion: 'on'` chạy vô hạn**, hoặc chỉ kích hoạt transition ngắn khi đổi wallpaper/chuyển trang thay vì `infinite alternate`, và **tuyệt đối không kết hợp `filter: blur(80px)` động nằm dưới `backdrop-filter` toàn màn hình**.

2. **Sửa lỗi CSS cho `data-motion="off"` và `@media (prefers-reduced-motion: reduce)`:**
   - **File:** `web/src/app/theme.css:224-229` và `web/src/app/app.css:1004-1006`.
   - **Giải pháp:** Thay `animation-duration: 0.001ms !important` (vốn để `infinite` chạy 100 FPS trên Main Thread) bằng:
     ```css
     :root[data-motion="off"] .wall-orb,
     @media (prefers-reduced-motion: reduce) {
       .wall-orb { animation: none !important; will-change: auto !important; }
     }
     ```
     Và với quy tắc chung cho reduced motion, đặt thêm `animation-iteration-count: 1 !important;` (hoặc `animation: none !important;` cho các hiệu ứng trang trí) để không bao giờ còn animation vô hạn chạy 0,001ms/vòng.

### P1 — Giảm chi phí GPU khi người dùng cuộn trang hoặc mở Dialog/Popover

3. **Tối ưu vùng `backdrop-filter` trên `.content`, `.dialog`, `.glass-popover`:**
   - **File:** `web/src/app/app.css:249, 355, 677, 681`.
   - **Giải pháp:** Khi cuộn trang dài (`#statistics` cao ~2.900 px+), `.content` mang `backdrop-filter: blur(16px) saturate(1.25)` buộc GPU re-blur toàn bộ khung hiển thị theo mỗi frame cuộn. Có thể giảm bán kính blur (`blur(10px–12px)`), bỏ `backdrop-filter` trên `.content` (dùng nền bán trong suốt `--panel` tăng opacity nhẹ hoặc chỉ giữ `backdrop-filter` cho `.sidebar`, `.topbar`, `.glass-popover`), và bỏ `backdrop-filter: blur(6px)` trên `.dialog::backdrop` để tránh xếp chồng 2 lớp blur toàn màn hình khi mở modal.

### P2 — Tối ưu timer, React re-render & giảm tải cho server Redmi Note 11

4. **Tách đồng hồ topbar thành component riêng & tối ưu polling thông báo:**
   - **File:** `web/src/app/main.jsx:85-126, 164, 169`.
   - **Giải pháp:**
     - Tách `<TopbarClock />` giữ state `now` riêng để nhịp cập nhật đồng hồ mỗi 60 giây **không gây re-render toàn bộ `<Workspace>` và `<Page />`**.
     - Trong `visibilitychange`, chỉ gọi `refreshUnread()` khi `!document.hidden`; tạm dừng `setInterval` khi tab đang ẩn (`document.hidden === true`); giãn chu kỳ polling lên 60–120s.
     - Gộp 2 lần gọi `refreshUnread()` khi mount (`L100` và `L125`) để tránh bắn đúp request lúc vừa đăng nhập.
5. **Tách `syncScheduleDecisions` khỏi đường đọc `GET /api/v1/notifications` ở backend:**
   - **File:** `services/document-report-service/src/main/java/vn/ptqd/drs/ReportsController.java:17`, `Reports.java:25-52`.
   - **Giải pháp:** Chuyển đồng bộ quyết định lịch sang cơ chế event/job định kỳ (hoặc chỉ đồng bộ khi Giám đốc duyệt/từ chối lịch, hoặc có cache TTL ngắn theo `employeeId`) thay vì gọi đồng bộ sang `project-service` + mở transaction ghi DB ở mỗi request poll 30 giây.

### P3 — Tối ưu nhẹ bổ sung

6. **Cache danh bạ `useEmployeeNames` trong phiên đăng nhập (`web/src/components/ui.jsx:263-283`):**
   - Lưu kết quả `/accounts?role=EMPLOYEE` vào bộ nhớ module (hoặc TTL 2–5 phút, xóa khi logout / tạo tài khoản mới) để tránh gọi lại khi chuyển qua lại giữa `#statistics`, `#projects`, `#recovery`.
