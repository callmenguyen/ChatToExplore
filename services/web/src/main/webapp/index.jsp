<%@ page language="java" contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="http://java.sun.com/jsp/jstl/core" %>
<%-- Timeline shell (Timeline.md §2, ADR 0010): public; behavior lives in static/js (ES modules). --%>
<!DOCTYPE html>
<html lang="vi">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <title>ChatToExplore — Dòng thời gian lịch sử Việt Nam</title>
    <link rel="preload" href="static/fonts/noto-serif-vietnamese-400-normal.woff2" as="font" type="font/woff2" crossorigin>
    <link rel="preload" href="static/fonts/be-vietnam-pro-vietnamese-400-normal.woff2" as="font" type="font/woff2" crossorigin>
    <link rel="stylesheet" href="static/css/tokens.css">
    <link rel="stylesheet" href="static/css/fonts.css">
    <link rel="stylesheet" href="static/css/app.css">
    <script type="module" src="static/js/main.js"></script>
    <script type="module" src="static/js/chat.js"></script>
</head>
<body data-context-path="${pageContext.request.contextPath}" data-chunk-size="${applicationScope.timelineChunkSize}"
      data-logged-in="${not empty sessionScope.username}">
    <header class="topnav">
        <button type="button" class="btn sidebar-toggle" id="sidebar-toggle" aria-controls="sidebar" aria-expanded="false">
            Chưa rõ thời điểm
        </button>
        <p class="topnav__brand">ChatToExplore</p>
        <div class="search">
            <button type="button" class="btn search__toggle" id="search-toggle" aria-expanded="false"
                    aria-controls="search-panel" aria-keyshortcuts="/">
                <svg class="search__icon" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                    <circle cx="10.5" cy="10.5" r="6.5" /><path d="M15.5 15.5 21 21" />
                </svg>
                <span class="search__label">Tìm kiếm</span>
                <kbd class="search__key" aria-hidden="true">/</kbd>
            </button>
            <div class="search__panel" id="search-panel" hidden>
                <label class="visually-hidden" for="search-input">Tìm vua, chúa hoặc danh nhân theo tên</label>
                <input class="search__input" id="search-input" type="search" role="combobox" aria-expanded="false"
                       aria-controls="search-results" aria-autocomplete="list" autocomplete="off" spellcheck="false"
                       maxlength="${applicationScope.searchMaxQueryChars}" placeholder="Tên vua, chúa, danh nhân">
                <ul class="search__results" id="search-results" role="listbox" aria-label="Kết quả tìm kiếm" hidden></ul>
                <p class="search__status" id="search-status" role="status" hidden></p>
            </div>
        </div>
        <span class="locked" title="Tính năng đang tạm khóa">
            <button type="button" class="btn" disabled aria-describedby="locked-note">Thêm danh nhân</button>
        </span>
        <c:choose>
            <c:when test="${not empty sessionScope.username}">
                <span class="topnav__user"><c:out value="${sessionScope.fullName}" /></span>
                <a class="topnav__link" href="user-info">Tài khoản</a>
                <a class="topnav__link" href="logout.jsp">Đăng xuất</a>
            </c:when>
            <c:otherwise>
                <a class="btn btn--primary" href="login.jsp">Đăng nhập</a>
            </c:otherwise>
        </c:choose>
    </header>

    <div class="layout">
        <aside class="sidebar" id="sidebar" aria-label="Chưa rõ thời điểm">
            <button type="button" class="btn sidebar__close" id="sidebar-close">Đóng</button>
            <button type="button" class="unknown-root" id="unknown-root" aria-expanded="true" aria-controls="unknown-list"
                    aria-describedby="unknown-note">
                <span class="unknown-root__chevron" aria-hidden="true"></span>
                <span class="unknown-root__name">Chưa rõ thời điểm</span>
                <span class="unknown-root__count"><span id="unknown-count">…</span><span class="visually-hidden"> người</span></span>
            </button>
            <p class="visually-hidden" id="unknown-note">Những người chưa có năm đủ tin cậy để đặt lên dòng thời gian.</p>
            <ul class="unknown-tree" id="unknown-list"></ul>
        </aside>

        <main class="timeline" id="timeline">
            <div class="timeline__inner">
                <div class="timeline__intro">
                    <h1>Các vua, chúa và danh nhân Việt Nam theo dòng thời gian</h1>
                    <p>Sắp xếp theo năm lên ngôi (với vua, chúa) hoặc năm sinh (với danh nhân). Chọn một thẻ để xem chi tiết.</p>
                </div>
                <div class="reading-chip" id="reading-chip" aria-hidden="true">
                    <div class="reading-chip__box"><span class="reading-chip__year"></span><span class="reading-chip__ruler"></span></div>
                </div>
                <ol class="track" id="track" aria-label="Dòng thời gian"></ol>
                <div id="timeline-status" aria-live="polite"></div>
                <div class="sentinel" id="sentinel" aria-hidden="true"></div>
            </div>
        </main>

        <aside class="detail" id="detail" aria-labelledby="detail-name" hidden>
            <div class="detail__bar">
                <span class="locked" title="Tính năng đang tạm khóa">
                    <button type="button" class="btn" disabled aria-describedby="locked-note">Sửa</button>
                </span>
                <button type="button" class="btn detail__close" id="detail-close" aria-label="Đóng thông tin chi tiết">×</button>
            </div>
            <div class="detail__body" id="detail-body" tabindex="-1" aria-live="polite"></div>
        </aside>
    </div>
    <p class="visually-hidden" id="locked-note">Tính năng đang tạm khóa</p>

    <%-- Chat (ChatAgent §2): the WebSocket opens only for a logged-in user (CH-01) --%>
    <button type="button" class="btn btn--primary chat-launcher" id="chat-launcher" aria-controls="chat-panel" aria-expanded="false">
        Hỏi về lịch sử
    </button>
    <section class="chat" id="chat-panel" aria-labelledby="chat-title" hidden>
        <header class="chat__head">
            <h2 class="chat__title" id="chat-title">Hỏi về lịch sử</h2>
            <button type="button" class="chat__close" id="chat-close" aria-label="Đóng khung trò chuyện">×</button>
        </header>
        <c:choose>
            <c:when test="${not empty sessionScope.username}">
                <ol class="chat__log" id="chat-log" aria-label="Cuộc trò chuyện"></ol>
                <p class="chat__status" id="chat-status" role="status"></p>
                <button type="button" class="btn chat__retry" id="chat-retry" hidden>Mất kết nối. Kết nối lại</button>
                <form class="chat__form" id="chat-form">
                    <label class="visually-hidden" for="chat-input">Câu hỏi</label>
                    <textarea class="chat__input" id="chat-input" rows="2" maxlength="${applicationScope.chatMaxQuestionChars}"
                              placeholder="Nhập câu hỏi…" disabled></textarea>
                    <button type="submit" class="btn btn--primary" disabled>Gửi</button>
                </form>
            </c:when>
            <c:otherwise>
                <div class="chat__login">
                    <p>Đăng nhập để trò chuyện</p>
                    <a class="btn btn--primary" href="login.jsp">Đăng nhập</a>
                    <a class="topnav__link" href="login.jsp#register">Đăng ký</a>
                </div>
            </c:otherwise>
        </c:choose>
    </section>
</body>
</html>
