package com.chattoexplore.web.figures;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import javax.servlet.ServletException;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

/** Thin HTTP adapter for {@link FiguresApi}; public, read-only (Timeline §5, FigureDetail §5); writes are locked (FD-10). */
@WebServlet("/api/*")
public class FiguresServlet extends HttpServlet {

    public static final String API_ATTRIBUTE = FiguresApi.class.getName();

    private FiguresApi api;

    @Override
    public void init() throws ServletException {
        api = (FiguresApi) getServletContext().getAttribute(API_ATTRIBUTE);
        if (api == null) {
            throw new ServletException("FiguresApi missing: StartupListener did not run");
        }
    }

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        Map<String, String> query = new HashMap<>();
        for (String name : new String[] {"after", "limit", "q"}) {
            String value = req.getParameter(name);
            if (value != null) query.put(name, value);
        }
        ApiResponse r = api.handle(req.getPathInfo(), query);
        resp.setStatus(r.status());
        resp.setContentType("application/json");
        resp.setCharacterEncoding("UTF-8");
        resp.setHeader("Cache-Control", "no-cache");
        resp.getWriter().write(r.json());
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        LockedFigureWritesServlet.refuse(resp);
    }

    @Override
    protected void doPut(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        LockedFigureWritesServlet.refuse(resp);
    }

    @Override
    protected void doDelete(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        LockedFigureWritesServlet.refuse(resp);
    }
}
