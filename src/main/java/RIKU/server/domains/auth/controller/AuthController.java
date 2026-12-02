package RIKU.server.domains.auth.controller;

import RIKU.server.domains.auth.dto.request.LoginUserRequest;
import RIKU.server.domains.auth.dto.response.LoginUserResponse;
import RIKU.server.domains.auth.dto.response.UpdateUserRoleResponse;
import RIKU.server.domains.user.entity.UserRole;
import RIKU.server.domains.auth.service.AuthService;
import RIKU.server.global.response.BaseResponse;
import RIKU.server.global.response.BaseResponseStatus;
import RIKU.server.domains.user.exception.UserException;
import RIKU.server.global.validation.FieldValidationException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.BindingResult;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;


@RestController
@RequiredArgsConstructor
@RequestMapping("/user")
@Tag(name = "Auth", description = "인가 인증 관련 API")
public class AuthController {
    private final AuthService authService;
    private final RIKU.server.domains.auth.service.PublicAccountBudget budget;
    private final RIKU.server.security.JwtTokenProvider tokens;

    public record RefreshRequest(@jakarta.validation.constraints.NotBlank String refreshToken) {}

    @PostMapping("/reissue")
    public BaseResponse<LoginUserResponse> reissue(@jakarta.validation.Valid @RequestBody RefreshRequest request) {
        return new BaseResponse<>(tokens.exchange(request.refreshToken(), false));
    }

    @PostMapping("/logout")
    public BaseResponse<Boolean> logout(@jakarta.validation.Valid @RequestBody RefreshRequest request) {
        tokens.exchange(request.refreshToken(), true);
        return new BaseResponse<>(true);
    }


    @Operation(summary = "로그인", description = """
            
            유저 로그인을 진행합니다.
            
            """)
    @PostMapping("/login")
    public BaseResponse<LoginUserResponse> login(@Validated @RequestBody LoginUserRequest request, BindingResult bindingResult) {
        if(bindingResult.hasFieldErrors()) throw new FieldValidationException(bindingResult);

        budget.check("login", request.getStudentId());
        LoginUserResponse response = authService.login(request);

        return new BaseResponse<>(response);
    }

    @Operation(summary = "학번 중복 확인", description = """
            
            회원가입 시, 유저가 입력한 학번을 중복 확인 합니다.
            
            """)
    @GetMapping("/check-id")
    public BaseResponse<Boolean> checkStudentIdDuplicate(@RequestParam String studentId) {
        budget.check("lookup", studentId);
        boolean isDuplicate = authService.checkStudentIdDuplicate(studentId);
        return new BaseResponse<>(isDuplicate);
    }
}
