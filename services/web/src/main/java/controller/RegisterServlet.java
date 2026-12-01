package controller;

import com.chattoexplore.web.auth.AccountService;
import com.chattoexplore.web.auth.AuthServlets;
import java.io.IOException;
import javax.servlet.ServletException;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

/**
 * Register Servlet - xử lý đăng ký
 */
@WebServlet("/register")
public class RegisterServlet extends HttpServlet {

    private AccountService accounts;

    @Override
    public void init() throws ServletException {
        accounts = AuthServlets.accounts(getServletContext());
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        // Chuyển hướng đến trang register
        request.getRequestDispatcher("/register.jsp").forward(request, response);
    }

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        AuthServlets.write(response, accounts.register(request.getParameter("username"),
                request.getParameter("password"), request.getParameter("fullName")));
    }
}
