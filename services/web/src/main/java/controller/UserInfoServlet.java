package controller;

import com.chattoexplore.web.auth.AccountService;
import com.chattoexplore.web.auth.AuthResult;
import com.chattoexplore.web.auth.AuthServlets;

import model.bo.UserInfoBO;
import model.bean.User;

import javax.servlet.ServletException;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;
import java.io.IOException;
import java.io.PrintWriter;

@WebServlet("/user-info")
public class UserInfoServlet extends HttpServlet {

    private UserInfoBO userInfoBO;

    private AccountService accounts;

    public UserInfoServlet() {
        this.userInfoBO = new UserInfoBO();
    }

    @Override
    public void init() throws ServletException {
        accounts = AuthServlets.accounts(getServletContext());
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) throws ServletException, IOException {
        HttpSession session = request.getSession(false);
        if (session == null || session.getAttribute("username") == null) {
            response.sendRedirect("login.jsp");
            return;
        }

        String username = (String) session.getAttribute("username");
        User u = userInfoBO.getUser(username);
        request.setAttribute("user", u);
        request.getRequestDispatcher("/user-info.jsp").forward(request, response);
    }

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response) throws ServletException, IOException {
        HttpSession session = request.getSession(false);
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        PrintWriter out = response.getWriter();

        if (session == null || session.getAttribute("username") == null) {
            out.print("{\"success\": false, \"message\": \"Vui lòng đăng nhập\"}");
            out.flush();
            return;
        }

        String username = (String) session.getAttribute("username");
        String action = request.getParameter("action");

        if ("updateInfo".equals(action)) {
            AuthResult result = accounts.updateFullName(username, request.getParameter("fullName"));
            if (result.success()) {
                session.setAttribute("fullName", result.fullName());
            }
            AuthServlets.write(response, result);
            return;
        } else if ("changePassword".equals(action)) {
            AuthServlets.write(response, accounts.changePassword(username,
                    request.getParameter("currentPassword"), request.getParameter("newPassword")));
            return;
        }

        out.print("{\"success\": false, \"message\": \"Hành động không hợp lệ\"}");
        out.flush();
    }
}
 