package controller;

import com.chattoexplore.web.auth.AccountService;
import com.chattoexplore.web.auth.AuthResult;
import com.chattoexplore.web.auth.AuthServlets;
import java.io.IOException;
import javax.servlet.ServletException;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

/**
 * Login Servlet - xử lý đăng nhập
 */
@WebServlet("/login")
public class LoginServlet extends HttpServlet {

    private AccountService accounts;

    @Override
    public void init() throws ServletException {
        accounts = AuthServlets.accounts(getServletContext());
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        // Chuyển hướng đến trang login
        request.getRequestDispatcher("/login.jsp").forward(request, response);
    }

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        AuthResult result = accounts.login(request.getParameter("username"), request.getParameter("password"));
        if (result.success()) {
            AuthServlets.startSession(request, result);
        }
        AuthServlets.write(response, result);
    }
}
