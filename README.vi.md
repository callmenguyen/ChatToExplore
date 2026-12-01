<div align="center">
  <img alt="ChatToExplore: dòng thời gian và khung trò chuyện" src="preview_images/preview.png" width="80%">
  <h3>Dòng thời gian của mọi vua, chúa Việt Nam và các danh nhân, kèm chatbot trả lời dựa trên dữ liệu.</h3>
  <p><a href="README.md">English</a></p>
</div>

**ChatToExplore** cho thấy các nhân vật lịch sử Việt Nam sống *vào lúc nào* so với nhau, và ai đang trị vì khi đó.
Dòng thời gian gồm **147 nguyên thủ và 496 danh nhân**, lấy từ Wikipedia tiếng Việt, Wikidata và Wikimedia Commons,
được nạp sẵn khi triển khai. Ai cũng có thể xem dòng thời gian, tìm người theo tên (gõ không dấu cũng được) và mở hồ sơ đầy đủ của từng người. Người đã đăng nhập
có thể hỏi chatbot. Chatbot trả lời từ dữ liệu của dự án trước, chỉ tìm trên Google khi thật sự cần, và cuộn trang tới
người đang được nhắc đến.

Tài liệu kỹ thuật đầy đủ (kiến trúc, giao thức, đánh đổi, kiểm thử) nằm ở [README tiếng Anh](README.md). Trang này
tóm tắt những điểm chính.

## Chính sách dữ liệu

- **Mọi vua, chúa (nguyên thủ) đều có mặt, bất kể công hay tội.** Danh sách nguyên thủ
  (`data/sources/nguyen_thu.csv`) được giữ đầy đủ có chủ đích: các vua Hùng trong truyền thuyết, người tiếm ngôi, người
  trị vì ngắn ngày đứng cạnh các hoàng đế lừng danh. Có mặt trong danh sách là do từng giữ ngôi, không phải một sự đánh giá.
- **Thẻ nguyên thủ và thẻ danh nhân khác nhau, không chỉ ở màu sắc.** Cả hai chỉ có ảnh tròn và tên; thẻ nguyên
  thủ to hơn, viền vàng đồng, ảnh có vòng đỏ sơn mài, đặt tại năm lên ngôi và có một timeline phụ kéo tới năm hết
  trị vì. Thẻ danh nhân đặt tại năm sinh; ai sinh trong một triều thì được đính vào timeline phụ của triều đó.
  Khoảng cách giữa các thẻ tỉ lệ với số năm giữa chúng.
- **Năm ước tính chỉ dùng để xếp chỗ.** Khi chỉ biết năm mất hoặc thế kỷ, crawler ước tính năm sinh để đặt thẻ lên
  dòng thời gian. Ứng dụng không bao giờ hiển thị số đó như sự thật; khung chi tiết ghi rõ đó là ước tính. Người không
  có năm đủ tin cậy nằm trong danh sách "Chưa rõ thời điểm".
- **Truyền thuyết được đánh dấu** bằng nhãn "Truyền thuyết".
- **Dữ liệu dùng chung và chỉ đọc.** Việc thêm hoặc sửa danh nhân đang bị khoá: nút hiện ở trạng thái vô hiệu
  ("Tính năng đang tạm khóa"), mọi endpoint ghi trả `403 feature_locked`. Chatbot từ chối các yêu cầu này bằng một câu
  cố định và không có công cụ nào ghi dữ liệu.

## Chạy nhanh

Cần Docker có Compose v2. Không cần file `.env`.

```bash
docker compose up --build -d --wait
open http://localhost:8080/
```

- **Lần đầu:**
  - `secret-registry-init` tự sinh mật khẩu MySQL/Redis và lưu mã hoá trong volume.
  - embedding-service tải model bge-m3 (~2 GB, lưu trong volume `hf-cache`).
  - Seeder dùng lại vector tính sẵn trong `data/figure-embeddings.json`, nên chỉ mất vài giây.
- **Chat cần LLM của bạn:** một server OpenAI-compatible (ví dụ chạy trên Colab) và khoá Gemini cho tìm kiếm web. Không
  khoá nào có giá trị mặc định. Đặt một lần, có hiệu lực ngay, không cần restart:
  ```bash
  scripts/registry.sh set LLM_BASE_URL     # ví dụ https://<server-của-bạn>/v1 (bí mật được nhập ẩn)
  scripts/registry.sh set LLM_API_KEY
  scripts/registry.sh set GEMINI_API_KEY
  scripts/registry.sh show                 # khoá nào đã đặt; không bao giờ in giá trị bí mật
  ```
  Khi chưa đặt, dòng thời gian vẫn chạy bình thường, còn chat trả lời "Chatbot tạm thời không khả dụng". Log của
  chat-service ghi rõ tên khoá còn thiếu.
- Chỉ `web` mở cổng 8080; các service khác chỉ nằm trong mạng nội bộ của Compose.
- `docker compose down -v` xoá MySQL, cache model **và toàn bộ bí mật**; lần `up` sau sẽ sinh mật khẩu mới. Muốn giữ
  bí mật thì sao lưu hai volume `secret-registry-data` và `secret-registry-key`.

## Kiến trúc (tóm tắt)

| Service | Công nghệ | Vai trò |
|---|---|---|
| `web` | Servlet/JSP, Tomcat 9, Java 21 | Trang web, API đọc (cuộn vô hạn theo keyset), tài khoản, relay chat qua WebSocket, lịch sử chat |
| `chat-service` | Java 21 | Agent ReAct dạng text; một hàng đợi, **một worker** (mỗi lúc chỉ một lời gọi LLM, có chủ đích) |
| `search-service` | Python | Tìm web bằng Gemini + Google Search, trả kèm nguồn |
| `embedding-service` | Python | Vector bge-m3 1024 chiều |
| `seeder` | Python | Nạp `data/figures.json` (bỏ qua nếu dữ liệu không đổi), lưu vector |
| `secret-registry-service` | Go | Nơi duy nhất giữ bí mật; mỗi khoá chỉ cấp cho các service được phép đọc |
| MySQL 8.4, Redis 7 | | Dữ liệu; cache theo `dataset_version` |

- Các service nói chuyện với nhau qua **CTE1**: TCP nhị phân có khung, header 27 byte cộng payload MessagePack chuẩn
  hoá. Có codec Java, Python, Go, cả ba khớp cùng một bộ test vector ([docs/protocol.md](docs/protocol.md)).
- `search_figures` kết hợp FULLTEXT của MySQL (không phân biệt dấu) với vector bge-m3, gộp kết quả bằng RRF.
- `web_search` chỉ được phép khi dữ liệu của ta không có kết quả khớp tốt, hoặc khi người dùng nói dữ liệu sai.
- Câu trả lời được làm sạch bằng DOMPurify; chỉ lượt thành công mới được lưu vào lịch sử.

## Nguồn dữ liệu và giấy phép

- **Danh sách nguồn:** `data/sources/nguyen_thu.csv` và `data/sources/danh_nhan.csv`, biên soạn trong repo này, mỗi
  dòng trỏ tới bài Wikipedia tiếng Việt. Chỗ CSV và Wikidata lệch nhau được liệt kê trong `data/crawl-report.md`; phần
  sửa tay nằm trong `data/overrides.json`.
- **Văn bản:** thông tin ngắn và nội dung chi tiết lấy từ [Wikipedia tiếng Việt](https://vi.wikipedia.org/), theo giấy
  phép [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/). Mỗi bản ghi giữ link Wikipedia và khung chi tiết
  có link tới bài gốc. Dùng lại `data/figures.json` phải tuân theo cùng giấy phép.
- **Dữ liệu có cấu trúc:** năm, tên khác, nơi sinh lấy từ [Wikidata](https://www.wikidata.org/)
  ([CC0](https://creativecommons.org/publicdomain/zero/1.0/)).
- **Ảnh:** từ [Wikimedia Commons](https://commons.wikimedia.org/). Mỗi ảnh hiện kèm tác giả, giấy phép và link tới
  trang file ("Ảnh: <tác giả>, <giấy phép>, Wikimedia Commons"), đúng như giấy phép của từng file yêu cầu.
- **Font:** Noto Serif và Be Vietnam Pro (SIL Open Font License), tự host kèm file giấy phép.
- **Mã nguồn:** repo chưa có file giấy phép.

## Tác giả

Nhat Nguyen - antialberteinstein.
