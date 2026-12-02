package RIKU.server.security;

import RIKU.server.global.response.BaseResponse;
import RIKU.server.global.exception.CustomJwtException;
import RIKU.server.domains.user.exception.UserException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

import static org.springframework.http.HttpHeaders.AUTHORIZATION;

@lombok.RequiredArgsConstructor
@Slf4j
public class JwtAuthenticationFilter extends OncePerRequestFilter {
    private final JwtTokenProvider jwtTokenProvider;
    private final com.github.benmanes.caffeine.cache.Cache<String, java.util.concurrent.atomic.AtomicInteger> budget =
            com.github.benmanes.caffeine.cache.Caffeine.newBuilder().maximumSize(20_000)
                    .expireAfterWrite(java.time.Duration.ofMinutes(1)).build();

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain) throws ServletException, IOException {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        boolean publicAuth = ("POST".equals(request.getMethod()) && java.util.Set.of("/user/login", "/user/signup",
                "/user/reissue", "/user/logout", "/user/password-inquiries").contains(path))
                || ("GET".equals(request.getMethod()) && path.equals("/user/check-id"));
        if (publicAuth) {
            String key = request.getRemoteAddr() + "/" + path;
            if (budget.get(key, ignored -> new java.util.concurrent.atomic.AtomicInteger()).incrementAndGet() > 60) {
                response.setHeader("Retry-After", "60");
                response.sendError(429);
                return;
            }
            filterChain.doFilter(request, response);
            return;
        }
        String token = resolveToken(request);

        log.debug("Request URI: " + request.getRequestURI());


        /**
         * @Breif 토큰 검증 후 Spring Security Context에 인증 정보 담음
         * @Condition 토큰 값이 존재하고, 검증 되었으면 실행
         */
        try {
            if (token != null && jwtTokenProvider.validateToken(token)) {
                Authentication authentication = jwtTokenProvider.getAuthentication(token);
                SecurityContextHolder.getContext().setAuthentication(authentication);
            }
            filterChain.doFilter(request,response);

        } catch (CustomJwtException | UserException ex) {
            // 토큰 만료, 서명 오류 등 커스텀 JWT 예외에 대한 직접 처리
            log.warn("[JwtAuthenticationFilter] JWT 예외 발생: {}",
                    ex instanceof CustomJwtException
                    ? ((CustomJwtException) ex).getStatus().getResponseMessage()
                    : ((UserException) ex).getStatus().getResponseMessage());

            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED); // 401
            response.setContentType("application/json;charset=UTF-8");

            BaseResponse<Object> errorResponse = new BaseResponse<>(
                    ex instanceof CustomJwtException
                    ? ((CustomJwtException) ex).getStatus()
                    : ((UserException) ex).getStatus()
            );
            String json = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(errorResponse);
            response.getWriter().write(json);
        }
    }

    /**
     * @Brief 토큰 파싱하여 Bearer 타입인지 확인하고 그 부분 잘라내서 반환
     * @return 토큰 값(Bearer 제외)
     */
    private String resolveToken(HttpServletRequest request) {
        String authorization = request.getHeader(AUTHORIZATION);
        if (StringUtils.hasText(authorization) && authorization.startsWith(jwtTokenProvider.BEARER)) {
            return authorization.substring(jwtTokenProvider.BEARER.length());
        }

        return null;
    }

    /**
     * @Brief 토큰 검증하고 인가 처리
     * @param token
     */
    private void tokenValidateAndAuthorization(String token) {

        if (jwtTokenProvider.validateToken(token)) {
            setAuthentication(jwtTokenProvider.getAuthentication(token));
        }

    }

    private void setAuthentication(Authentication authentication) {
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }

}
