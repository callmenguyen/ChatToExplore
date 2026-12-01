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
</head>
<body data-context-path="${pageContext.request.contextPath}" data-chunk-size="${applicationScope.timelineChunkSize}">
    <header class="topnav">
        <button type="button" class="btn sidebar-toggle" id="sidebar-toggle" aria-controls="sidebar" aria-expanded="false">
            Chưa rõ thời điểm
        </button>
        <p class="topnav__brand">ChatToExplore</p>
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
        <aside class="sidebar" id="sidebar" aria-labelledby="sidebar-title">
            <div class="sidebar__head">
                <h2 class="sidebar__title" id="sidebar-title">Chưa rõ thời điểm <span class="visually-hidden">— số người:</span> (<span id="unknown-count">…</span>)</h2>
                <button type="button" class="btn sidebar__close" id="sidebar-close">Đóng</button>
            </div>
            <p class="sidebar__note">Những người chưa có năm đủ tin cậy để đặt lên dòng thời gian.</p>
            <ul class="unknown-list" id="unknown-list"></ul>
        </aside>

        <main class="timeline" id="timeline">
            <div class="timeline__inner">
                <div class="timeline__intro">
                    <h1>Các vua, chúa và danh nhân Việt Nam theo dòng thời gian</h1>
                    <p>Sắp xếp theo năm lên ngôi (với vua, chúa) hoặc năm sinh (với danh nhân). Chọn một thẻ để xem chi tiết.</p>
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
</body>
</html>
