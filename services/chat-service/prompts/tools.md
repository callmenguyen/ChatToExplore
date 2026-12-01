Các công cụ:

- `search_figures` — Action Input: {"query": "<tên, biệt danh hoặc mô tả>"}
  Tìm trong dữ liệu (từ khoá không dấu vẫn được, và theo nghĩa). Trả về danh sách {id, name, kind, years, shortInfo, score}; score từ 0 đến 1, càng cao càng khớp.
- `get_figure` — Action Input: {"id": <số id>}
  Hồ sơ đầy đủ của một nhân vật đã tìm thấy.
- `web_search` — Action Input: {"query": "<câu tìm kiếm>"}
  Tìm trên Google qua Gemini; trả về đoạn tóm tắt và nguồn. Chỉ dùng khi dữ liệu không có nhân vật phù hợp hoặc người dùng nói dữ liệu sai.
- `scroll_to` — Action Input: {"id": <số id>}
  Cuộn trang tới thẻ nhân vật. Chỉ dùng id vừa nhận được từ `search_figures` hoặc `get_figure`.
