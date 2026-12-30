package com.competitionpartner.common;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;

public final class ApiErrors {
    private ApiErrors() {}
    public record Body(String code, String message, Map<String,String> fieldErrors, String requestId) {}
    public static Body body(String code, String message, Map<String,String> fields, HttpServletRequest request) {
        return new Body(code, message, fields, String.valueOf(request.getAttribute("requestId")));
    }
    // Only server-owned codes and messages enter this filter-level response.
    public static void write(HttpServletRequest request, HttpServletResponse response, int status, String code, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"code\":\"" + code + "\",\"message\":\"" + message + "\",\"fieldErrors\":{},\"requestId\":\"" + request.getAttribute("requestId") + "\"}");
    }
}
