package com.chattoexplore.web.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.servlet.http.HttpServletResponse;

/** Writes the JSON the auth pages expect ({@code success}, {@code message}, user fields on success). */
final class AuthJson {

    private static final ObjectMapper JSON = new ObjectMapper();

    private AuthJson() {
    }

    static void write(HttpServletResponse response, AuthResult result) throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", result.success());
        body.put("message", result.message());
        if (result.success()) {
            body.put("username", result.username());
            body.put("fullName", result.fullName());
        }
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        JSON.writeValue(response.getWriter(), body);
    }
}
