package RIKU.server.domains.auth.service;

import RIKU.server.domains.auth.dto.request.LoginUserRequest;
import RIKU.server.domains.auth.dto.response.LoginUserResponse;
import RIKU.server.domains.auth.dto.response.UpdateUserRoleResponse;
import RIKU.server.domains.user.entity.User;
import RIKU.server.domains.user.entity.UserRole;
import RIKU.server.domains.user.repository.UserRepository;
import RIKU.server.security.AuthMember;
import RIKU.server.security.JwtInfo;
import RIKU.server.security.JwtTokenProvider;
import RIKU.server.global.response.BaseResponseStatus;
import RIKU.server.domains.user.exception.UserException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.authentication.builders.AuthenticationManagerBuilder;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class AuthService {

    private final JwtTokenProvider jwtTokenProvider;
    private final AuthenticationManagerBuilder authenticationManagerBuilder;
    private final UserRepository userRepository;
    private final org.springframework.security.crypto.password.PasswordEncoder encoder;

    @Transactional
    public LoginUserResponse login(LoginUserRequest request) {
        User account = userRepository.findForRenewal(request.getStudentId())
                .orElseThrow(() -> new UserException(BaseResponseStatus.INVALID_USER_LOGIN));
        //Spring Security 사용자 인증
        Authentication authenticationToken = new UsernamePasswordAuthenticationToken(request.getStudentId(), request.getPassword());
        Authentication authentication;
        try {
            authentication = authenticationManagerBuilder.getObject().authenticate(authenticationToken);
        } catch (org.springframework.security.core.AuthenticationException invalidCredentials) {
            throw new UserException(BaseResponseStatus.INVALID_USER_LOGIN);
        }

        if (account.getTemporaryPasswordExpiresAt() != null) {
            if (!account.getTemporaryPasswordExpiresAt().isAfter(java.time.Instant.now())) {
                throw new UserException(BaseResponseStatus.INVALID_USER_LOGIN);
            }
            if (request.getNewPassword() == null) {
                throw new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.PRECONDITION_REQUIRED, "새 비밀번호를 설정해주세요.");
            }
            if (request.getPassword().equals(request.getNewPassword())) {
                throw new UserException(BaseResponseStatus.INVALID_FIELD);
            }
            account.updatePassword(encoder.encode(request.getNewPassword()));
        }
        // 새로운 JWT 토큰 발급
        JwtInfo jwtInfo = jwtTokenProvider.createToken(authentication);

        // 사용자 정보 반환
        AuthMember principal = (AuthMember) authentication.getPrincipal();
        return LoginUserResponse.of(principal.getId(), principal.getUsername(), jwtInfo);

    }

    public boolean checkStudentIdDuplicate(String studentId) {
        return userRepository.existsByStudentId(studentId);
    }
}
