<div align="center">
  <picture>
    <img alt="ChatToExplore Preview" src="preview_images/preview.png" width="80%">
  </picture>
</div>

<div align="center">
  <h3>Trò chuyện với Chatbot để biết thêm về các nhân vật lịch sử Việt Nam.</h3>
</div>

<div align="center">
  <a href="https://github.com/antialberteinstein/ChatToExplore/stargazers" target="_blank"><img src="https://img.shields.io/github/stars/antialberteinstein/ChatToExplore?style=social" alt="GitHub stars"></a>
  <a href="https://github.com/antialberteinstein/ChatToExplore/network/members" target="_blank"><img src="https://img.shields.io/github/forks/antialberteinstein/ChatToExplore?style=social" alt="GitHub forks"></a>
  <img src="https://img.shields.io/badge/Java-21-blue" alt="Java 21">
  <img src="https://img.shields.io/badge/Python-3.10%2B-yellow" alt="Python 3.10+">
  <img src="https://img.shields.io/badge/Tomcat-9.x-orange" alt="Tomcat 9">
  <img src="https://img.shields.io/badge/MySQL-8.0%2B-lightgrey" alt="MySQL">
</div>

**ChatToExplore** là một dự án phần mềm tích hợp đa ngôn ngữ (Java, Python) cung cấp giao diện một timeline lưu trữ các anh hùng trong lịch sử Việt Nam, cho phép người dùng có thể giao tiếp với một Agent Chatbot để tìm hiểu thông tin về các anh hùng và tự động thêm các nhân vật lịch sử vào timeline. Dự án được thiết kế theo mô hình MVC và triển khai trên nền tảng Web.

---

> [!NOTE]  
> Hệ thống cần Model LLM (ví dụ: `gemma-3-4b-it-Q4_0.gguf`) để đảm bảo khả năng tương tác tự nhiên. Trọng lượng model khoảng 1-2GB (bản Q4) và yêu cầu tải thủ công.

## 🌟 Tại sao chọn ChatToExplore?

ChatToExplore hỗ trợ người dùng có một không gian trực quan và sinh động để học tập lịch sử, thông qua một Flow Agent tích hợp cùng lúc nhiều công cụ mạnh mẽ:

Sử dụng ChatToExplore để:
- **Khám phá lịch sử tự nhiên**. Trò chuyện với trợ lý AI am hiểu lịch sử, kết hợp năng lực suy luận của LLM và khả năng Web Search (dựa vào API của Google GenAI) để liên tục cập nhật kiến thức ngoài luồng sinh học.
- **Luồng xử lý thông minh (Agent Workflow)**. Ứng dụng mô hình AI chủ động (Agentic) với Few-shot prompting, giúp Bot quyết định khi nào cần tìm kiếm, khi nào cần cấu trúc văn bản thành object và tự động tạo mới Figure trên form Timeline.
- **Trực quan & Thu hút**. Quan sát các sự kiện và nhân vật lịch sử thông qua UI thiết kế dạng Timeline rõ ràng, dễ nhìn, dễ tiếp cận.
- **Kiến trúc bền vững & Dễ mở rộng**. Thiết kế dưới dạng Micro-executor độc lập phân vùng rãnh rẽ: Chat Executor (Java/Llama.cpp), Search Executor (Python) và Web Application Interface (Java Servlet/JSP). Mang lại khả năng tháo lắp linh động với mọi platform.

## 🧩 Hệ sinh thái & Công nghệ

ChatToExplore vận hành dựa trên sự kết hợp chặt chẽ giữa 3 bộ phận:

- **Chat Executor** *(viết bằng Java)* – Quản lý tiến trình trò chuyện, sử dụng thư viện Llama Java binding để mapping mô hình GGUF. Nó làm nhiệm vụ sinh (generate) text, lập luận (reasoning) và phân rẽ hướng người dùng nhằm gọi các tools tương ứng.
- **Search Executor** *(viết bằng Python)* – Được xem như cánh tay nối dài ra Internet, module xử lý NLP và trích xuất ngữ cảnh hữu ích thông qua Google GenAI trước khi trả về.
- **Web Interface** *(JSP/Servlet, MySQL, Tomcat)* – Trái tim của ứng dụng Web (MVC). Xử lý định tuyến Timeline, authentication tài khoản, đồng thời là Client giao tiếp với Chat Executor.

## 📦 Cài đặt & Khởi chạy

### 1. Chuẩn bị môi trường

- **Cài đặt Python dependencies** (dùng [uv](https://docs.astral.sh/uv/), tại thư mục gốc):
  ```bash
  uv sync --frozen --all-packages
  ```
- **Cấu hình**: giá trị không bí mật nằm trong `config.json`; mọi bí mật nằm trong **secret-registry-service**, không còn file `.env` ([ADR 0018](docs/decisions/0018-secret-registry-service.md)). Chi tiết và danh sách khoá: [`docs/configuration.md`](docs/configuration.md). Thiếu khoá nào thì service dừng ngay khi khởi động và in tên khoá.
- **Cơ sở dữ liệu (MySQL 8.4)**: schema do Flyway quản lý (`db/migrations/`); web không tự tạo bảng.
- **LLM**: chatbot gọi server OpenAI-compatible của chủ dự án; đặt `LLM_BASE_URL` và `LLM_API_KEY` bằng `scripts/registry.sh set …` ([ADR 0005](docs/decisions/0005-llm-access-and-react.md)).

### 2. Chạy bằng Docker Compose (khuyến nghị)

```bash
docker compose up --build -d --wait   # secret-registry → mysql → migrate → embedding-service → seeder → web
open http://localhost:8080/
scripts/registry.sh set LLM_BASE_URL  # khi cần chat: đặt URL/khoá LLM, khoá Gemini (nhập ẩn, không cần restart)
scripts/registry.sh show              # xem khoá nào đã có giá trị (bí mật chỉ hiện "set")
```
- Không cần chuẩn bị `.env`: lần `up` đầu tiên, `secret-registry-init` tự sinh mật khẩu MySQL/Redis và lưu mã hoá trong volume. URL và khoá LLM/Gemini không có giá trị mặc định; service nào cần mà chưa có sẽ dừng và in rõ tên khoá cùng lệnh `scripts/registry.sh set …`.
- Lần đầu: embedding-service tải model bge-m3 (~2 GB, lưu trong volume `hf-cache`). Seeder dùng lại vector đã tính sẵn trong `data/figure-embeddings.json` ([ADR 0017](docs/decisions/0017-precomputed-embeddings.md)), nên chỉ mất vài giây; chỉ nhân vật mới hoặc đã sửa mới phải tính bằng bge-m3. Các lần sau seeder thấy dataset không đổi và thoát ngay.
- Đổi dataset (`data/figures.json`): seed lại, rồi `docker compose run --rm -v "$PWD/data:/out" seeder export-embeddings --out /out/figure-embeddings.json` và commit file vector mới.
- Chỉ `web` mở cổng (8080); các service khác chỉ nằm trong mạng nội bộ của Compose.
- Xoá dữ liệu để seed lại từ đầu: `docker compose down -v` (xoá cả MySQL, cache model **và toàn bộ bí mật**; lần `up` sau sinh mật khẩu mới).

### 3. Chạy từng phần khi phát triển

Do hệ thống hoạt động đa Executor, bạn cần thiết lập chạy lần lượt các quy trình sau mỗi khi start:

**Bước 1: Khởi chạy Search (Python)** — đọc `GEMINI_API_KEY` từ secret-registry-service mỗi request
```bash
CONFIG_FILE=$PWD/config.json uv run --package search-service search-service
```

**Bước 2: Khởi chạy Chat (Java)** — cần MySQL đã seed, embedding-service, search-service và secret-registry-service (đọc `LLM_BASE_URL`/`LLM_API_KEY`)
```bash
mvn -B -q -pl services/chat-service -am package -DskipTests
CONFIG_FILE=$PWD/config.json DB_CHAT_RO_PASSWORD=… java -cp "services/chat-service/target/chat-service.jar:services/chat-service/target/lib/*" com.chattoexplore.chat.Main
```

**Bước 3: Khởi chạy Web Server**
Trở lại thư mục root của dự án, sử dụng Maven Cargo Plugin nhúng Tomcat 9:
```bash
export DB_APP_RW_PASSWORD=… REDIS_PASSWORD=…   # chạy ngoài Docker: tự đặt bí mật cho shell này
export CONFIG_FILE="$PWD/config.json"
mvn -B install -DskipTests && mvn -pl services/web initialize cargo:run
```
*(Lệnh `initialize` sẽ giúp tạo tự động các thư mục ảnh tĩnh bị thiếu)*.

## 🤝 Đóng góp
Nhat Nguyen - antialberteinstein.
