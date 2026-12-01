package com.chattoexplore.web.figures;

import java.io.IOException;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

/**
 * Figures are shared read-only data; adding/editing is locked, not deleted (FigureDetail §4, FD-10).
 * The legacy create/update/updateImage/delete ({@code /figure}) and upload ({@code /upload-image}) paths answer
 * 403 {@code feature_locked} for every method and every user, without touching the database.
 */
@WebServlet({"/figure", "/upload-image"})
public class LockedFigureWritesServlet extends HttpServlet {

    static final String BODY = "{\"error\":\"feature_locked\",\"message\":\"Tính năng đang tạm khóa\"}";

    static void refuse(HttpServletResponse resp) throws IOException {
        resp.setStatus(HttpServletResponse.SC_FORBIDDEN);
        resp.setContentType("application/json");
        resp.setCharacterEncoding("UTF-8");
        resp.getWriter().write(BODY);
    }

    @Override
    protected void service(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        refuse(resp);
    }
}
