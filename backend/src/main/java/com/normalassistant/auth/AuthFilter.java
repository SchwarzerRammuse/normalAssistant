package com.normalassistant.auth;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.normalassistant.web.dto.ApiErrorResponse;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

/**
 * /api/** 登录鉴权过滤器：
 * - /api/health、/api/auth/login、/api/auth/register 放行；
 * - 其余接口要求 Authorization: Bearer <token>；
 * - /api/manage/** 额外要求 admin 角色。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class AuthFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";

    private final AuthTokenService tokenService;
    private final AuthService authService;
    private final JsonMapper jsonMapper;

    public AuthFilter(AuthTokenService tokenService, AuthService authService, JsonMapper jsonMapper) {
        this.tokenService = tokenService;
        this.authService = authService;
        this.jsonMapper = jsonMapper;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        String path = request.getRequestURI();
        if (!path.startsWith("/api/")
                || "OPTIONS".equalsIgnoreCase(request.getMethod())
                || "/api/health".equals(path)
                || "/api/auth/login".equals(path)
                || "/api/auth/register".equals(path)) {
            filterChain.doFilter(request, response);
            return;
        }

        String authorization = request.getHeader("Authorization");
        if (authorization == null || !authorization.startsWith(BEARER_PREFIX)) {
            writeError(response, 401, "UNAUTHORIZED", "请先登录");
            return;
        }
        String token = authorization.substring(BEARER_PREFIX.length()).trim();
        Optional<Long> userId = tokenService.parseUserId(token);
        if (userId.isEmpty()) {
            writeError(response, 401, "UNAUTHORIZED", "登录已失效，请重新登录");
            return;
        }

        CurrentUser currentUser;
        try {
            currentUser = authService.currentUser(userId.get());
        } catch (AuthException ex) {
            writeError(response, ex.kind().httpStatus(), ex.kind().code(), ex.getMessage());
            return;
        }

        if (path.startsWith("/api/manage/") && !currentUser.isAdmin()) {
            writeError(response, 403, "FORBIDDEN", "需要管理员权限");
            return;
        }

        request.setAttribute(CurrentUser.REQUEST_ATTRIBUTE, currentUser);
        filterChain.doFilter(request, response);
    }

    private void writeError(HttpServletResponse response, int status, String code, String message)
            throws IOException {
        response.setStatus(status);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(jsonMapper.writeValueAsString(new ApiErrorResponse(code, message)));
    }
}
