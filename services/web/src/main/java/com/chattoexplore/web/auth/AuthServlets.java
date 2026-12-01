package com.chattoexplore.web.auth;

import java.io.IOException;
import javax.servlet.ServletContext;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;

/** Shared plumbing for the login/register servlets. */
public final class AuthServlets {

    public static final String ACCOUNTS_ATTRIBUTE = AccountService.class.getName();

    private AuthServlets() {
    }

    public static AccountService accounts(ServletContext context) throws ServletException {
        AccountService accounts = (AccountService) context.getAttribute(ACCOUNTS_ATTRIBUTE);
        if (accounts == null) {
            throw new ServletException("AccountService missing: StartupListener did not run");
        }
        return accounts;
    }

    /** New session id on login (no session fixation); only the username and display name are kept. */
    public static void startSession(HttpServletRequest request, AuthResult result) {
        HttpSession old = request.getSession(false);
        if (old != null) {
            old.invalidate();
        }
        HttpSession session = request.getSession(true);
        session.setAttribute("username", result.username());
        session.setAttribute("fullName", result.fullName());
    }

    public static void write(HttpServletResponse response, AuthResult result) throws IOException {
        AuthJson.write(response, result);
    }
}
