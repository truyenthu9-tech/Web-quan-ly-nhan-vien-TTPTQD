# Báo cáo Task Scheduling Engine (`scheduler.py`)

## 1. Phân tích bài toán

Bài toán yêu cầu lập lịch thực hiện $N$ nhiệm vụ (tasks) trên $M$ worker không đồng nhất về quyền hạn và thời điểm sẵn sàng ban đầu nhằm **tối thiểu hóa makespan** ($C_{\max} = \max_i e_i$):

- **Ràng buộc thứ tự (Precedence / DAG):** Mỗi nhiệm vụ $i$ chỉ được bắt đầu sau khi toàn bộ các nhiệm vụ phụ thuộc $p \in P_i$ đã hoàn thành ($s_i \ge \max_{p \in P_i} e_p$).
- **Ràng buộc năng lực & không xen kẽ (Non-preemptive & Resource eligibility):** Mỗi nhiệm vụ $i$ chỉ chạy trên tập worker cho phép $W_i$, với thời gian thực hiện cố định $d_i > 0$ không ngắt quãng ($e_i = s_i + d_i$). Mỗi worker $w$ có thời điểm bắt đầu sớm nhất $r_w \ge 0$ và tại một thời điểm chỉ xử lý tối đa một nhiệm vụ.
- **Tính chất NP-hard:** Ngay cả khi không có phụ thuộc (tương đương $P \parallel C_{\max}$ với tập máy giới hạn), bài toán đã là NP-hard. Với quy mô yêu cầu ($N \le 10, M \le 3$), các thuật toán tham lam (như Earliest Finish Time hay Longest Processing Time) không đảm bảo tối ưu toàn cục, do đó cần thuật toán tìm kiếm chính xác.
- **Kiểm tra đầu vào (Validation):** Phải từ chối (`ValueError`) các trường hợp ID trùng, `duration` không phải số nguyên dương, `bool` thay cho `int`, dependency không tồn tại, chu trình phụ thuộc, `allowed_workers` rỗng hoặc chứa worker không tồn tại, và thời điểm bắt đầu worker âm hoặc không phải số nguyên. Không được làm biến đổi dữ liệu đầu vào.

## 2. Thuật toán đã lựa chọn và lý do

Hệ thống sử dụng **Branch and Bound trên không gian lịch trình chủ động chuẩn tắc (Canonical Active-Schedule Branch and Bound)**:

1. **Khởi tạo cận trên (Upper Bound) bằng Heuristic:** Chạy thuật toán tham lam ưu tiên thời điểm bắt đầu sớm nhất và critical-path tail dài nhất để có ngay một lịch hợp lệ ban đầu (`best_makespan`), giúp cắt tỉa mạnh ngay từ các nhánh đầu tiên.
2. **Duyệt nhánh theo thứ tự thời gian chuẩn tắc (Canonical Chronological Branching):** Ở mỗi bước, chỉ chọn cặp `(task, worker)` hợp lệ có `(start, task_idx) > (last_start, last_task_idx)`, trong đó `start = max(worker_free[worker], max_pred_end)`.
3. **Hai cận dưới (Admissible Lower Bounds) để cắt tỉa:**
   - **Cận dưới đường găng (Critical Path LB):** Lan truyền thời điểm bắt đầu sớm nhất (`est`) theo thứ tự topo cho các task chưa lập lịch để tính $\max_{u \notin S} (\text{est}_u + d_u)$.
   - **Cận dưới tải công việc (Water-Filling Capacity LB):** Phân bổ tổng thời lượng còn lại $\sum_{u \notin S} d_u$ lên các worker còn khả năng thực hiện ít nhất một task chưa lập lịch, tính mức hoàn thành tối thiểu $\max_k \lceil (\sum_{j=1}^k f_{(j)} + D_{\text{rem}}) / k \rceil$.
4. **Sắp xếp nhánh:** Ưu tiên nhánh có `start` nhỏ hơn và `tail` lớn hơn để nhanh chóng hội tụ tới nghiệm tối ưu.

**Lý do lựa chọn:** Chỉ dùng thư viện chuẩn Python, đơn giản, không phụ thuộc solver ngoài, loại bỏ hoàn toàn trùng lặp hoán vị nhờ thứ tự chuẩn tắc, và giải chính xác trong vài mili-giây cho $N \le 10, M \le 3$.

## 3. Chứng minh tính tối ưu của thuật toán

1. **Tính đầy đủ của lịch trình dịch trái (Left-Shifted / Active Schedules):** Với mọi lịch hợp lệ bất kỳ, nếu ta liên tục giảm thời điểm bắt đầu của từng nhiệm vụ về $\max(\text{prev\_end\_on\_}w_i, \max_{p \in P_i} e_p, r_{w_i})$ mà giữ nguyên phân công worker và thứ tự trên từng worker, thời điểm kết thúc của mọi nhiệm vụ đều không tăng. Do đó luôn tồn tại ít nhất một lịch tối ưu là lịch dịch trái.
2. **Biểu diễn duy nhất theo thứ tự `(start, task_idx)`:** Trong bất kỳ lịch dịch trái nào, vì $d_i > 0$:
   - Mọi tiền nhiệm $p$ của $i$ đều có $s_p < e_p \le s_i$, nên khi sắp xếp các nhiệm vụ theo `(s_i, i)` tăng dần, mọi tiền nhiệm của $i$ chắc chắn đã được lập lịch trước $i$.
   - Mọi nhiệm vụ trước đó trên cùng worker $w_i$ đều có $s_{\text{prev}} < e_{\text{prev}} \le s_i$, nên biến `worker_free[w_i]` luôn phản ánh chính xác thời điểm rảnh hiện tại mà không cần chèn ngược vào khoảng trống trước đó.
   Vì vậy, ràng buộc `(s, i) > (last_start, last_task_idx)` bảo đảm không bỏ sót bất kỳ lịch dịch trái nào.
3. **Tính chấp nhận được (Admissibility) của cận dưới:** Cả Critical Path LB (bỏ qua tranh chấp worker giữa các task chưa chạy) và Water-Filling LB (nới lỏng phụ thuộc và tính liên tục của task) đều là phép nới lỏng hợp lệ nên luôn $\le$ makespan tối ưu thực tế từ trạng thái hiện tại. Do đó việc cắt tỉa khi `lb >= best_makespan` không bao giờ loại bỏ nghiệm tối ưu thực sự.

## 4. Độ phức tạp thời gian và bộ nhớ

- **Thời gian:** Trong trường hợp xấu nhất không cắt tỉa, không gian trạng thái bị chặn trên bởi số hoán vị và phân công worker $O(N! \cdot M^N)$ (thực tế nhỏ hơn nhiều nhờ ràng buộc DAG và thứ tự chuẩn tắc `(start, task_idx)`). Tại mỗi nút, tính cận dưới mất $O(N + E + M \log M)$. Với $N \le 10, M \le 3$, kết hợp cận trên tốt và 2 cận dưới, thời gian thực thi thực tế đạt mức mili-giây.
- **Bộ nhớ:** $O(N + E + M)$ cho đồ thị, mảng trạng thái và ngăn xếp đệ quy có độ sâu tối đa $N$.

## 5. Lịch thực hiện tối ưu của dữ liệu mẫu

Kết quả chạy thực tế từ `scheduler.solve` trên bộ dữ liệu mẫu (`W1: 0, W2: 1`):

- **Makespan tối ưu:** `12`
- **Lịch trình chi tiết:**

| Task | Worker | Start | End |
|---|---|---:|---:|
| B | W1 | 0 | 2 |
| A | W2 | 1 | 4 |
| F | W1 | 2 | 4 |
| D | W2 | 4 | 6 |
| C | W1 | 4 | 8 |
| E | W1 | 8 | 11 |
| G | W1 | 11 | 12 |

## 6. Kết quả kiểm thử thực tế

Chạy lệnh `python -m unittest -v` trên [test_scheduler.py](file:///c:/Users/foryt/Downloads/QL%20NHAN%20VIOEN/Web-quan-ly-nha-vien/test_scheduler.py) với 14 trường hợp kiểm thử độc lập (bao gồm kiểm tra tính hợp lệ toàn diện, tối ưu trên dữ liệu mẫu, 10 tasks / 3 workers, DAG nhiều cấp, worker lệch thời điểm bắt đầu, ca tham lam không tối ưu, bất biến đầu vào, danh sách rỗng và đầy đủ các ca ngoại lệ `ValueError`):

- **Kết quả:** `Ran 14 tests in 0.003s — OK` (14/14 đạt, không có test bị bỏ qua hoặc lỗi).

## 7. Các hạn chế còn tồn tại

- **Khả năng mở rộng với $N$ lớn:** Do thuật toán tìm nghiệm chính xác cho bài toán NP-hard, thời gian chạy sẽ tăng nhanh nếu $N$ vượt quá khoảng 15–20 nhiệm vụ với đồ thị phụ thuộc thưa và nhiều worker tương đương. Khi cần mở rộng quy mô lớn hơn, cần bổ sung giới hạn thời gian (anytime fallback về nghiệm tốt nhất hiện có), memoization trạng thái `(scheduled_mask, worker_free)`, hoặc kỹ thuật phá đối xứng giữa các worker giống hệt nhau.
- **Không xử lý thời gian thực (float):** Hiện tại hệ thống chỉ chấp nhận `duration` và thời điểm bắt đầu worker là số nguyên (`int`, loại trừ `bool`) theo đúng đặc tả bài toán.
