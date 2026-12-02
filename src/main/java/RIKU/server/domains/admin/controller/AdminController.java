package RIKU.server.domains.admin.controller;

import RIKU.server.domains.admin.dto.request.AuthorizePacerRequest;
import RIKU.server.domains.admin.dto.request.UpdateUsersRequest;
import RIKU.server.domains.admin.dto.response.ReadPacersResponse;
import RIKU.server.domains.admin.dto.response.ReadUsersResponse;
import RIKU.server.domains.admin.dto.response.SearchAdminUsersResponse;
import RIKU.server.security.AuthMember;
import RIKU.server.domains.admin.service.AdminService;
import RIKU.server.domains.admin.renewal.SemesterRenewalService;
import RIKU.server.domains.user.entity.UserRole;
import RIKU.server.global.response.BaseResponse;
import RIKU.server.global.validation.FieldValidationException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.BindingResult;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@Slf4j
@RequiredArgsConstructor
@RequestMapping("")
@Tag(name = "Admin", description = "운영진 관련 API")
public class AdminController {

    private final AdminService adminService;
    private final SemesterRenewalService semesterRenewals;

    @Operation(summary = "학기 연장이 확정된 회원 조회")
    @GetMapping("/admin/renewals/{term}")
    public BaseResponse<List<String>> confirmedStudents(@AuthenticationPrincipal AuthMember admin, @PathVariable String term) {
        return new BaseResponse<>(semesterRenewals.confirmedStudents(admin, term));
    }

    @DeleteMapping("/admin/renewals/{term}/{studentId}")
    public BaseResponse<Boolean> revokeRenewal(@AuthenticationPrincipal AuthMember admin,
                                                @PathVariable String term, @PathVariable String studentId) {
        semesterRenewals.revoke(admin, term, studentId);
        return new BaseResponse<>(true);
    }

    @Operation(summary = "회원 학기 연장 확정")
    @PutMapping("/admin/renewals/{term}/{studentId}")
    public BaseResponse<UserRole> confirmRenewal(@AuthenticationPrincipal AuthMember admin, @PathVariable String term,
                                                @PathVariable String studentId) {
        return new BaseResponse<>(semesterRenewals.confirm(admin, term, studentId));
    }

    @Operation(summary = "운영진 페이지 부원 조회", description = """
            
            운영진 페이지에 부원들을 전체 조회합니다. (운영진 권한)
            
            """)
    @GetMapping("/admin")
    public BaseResponse<List<ReadUsersResponse>> getUsers(@AuthenticationPrincipal AuthMember authMember) {
        List<ReadUsersResponse> response = adminService.getUsers(authMember);
        return new BaseResponse<>(response);
    }

    @Operation(summary = "운영진 이름 검색 부원 조회", description = """
            
            운영진 페이지에서 이름으로 부원을 검색합니다. (운영진 권한)
            
            """)
    @GetMapping("/admin/user/search")
    public BaseResponse<List<SearchAdminUsersResponse>> searchUsersByName(
            @AuthenticationPrincipal AuthMember authMember,
            @RequestParam String name) {
        List<SearchAdminUsersResponse> response = adminService.searchUsersByName(authMember, name);
        return new BaseResponse<>(response);
    }

    @Operation(summary = "운영진 페이지 부원 정보 수정", description = """
            
            운영진 페이지에서 부원들의 등급과 페이서 여부를 변경합니다. (운영진 권한)
            
            """)
    @PatchMapping("/admin")
    public BaseResponse<Map<String, Object>> updateUsers(
            @AuthenticationPrincipal AuthMember authMember,
            @Validated @RequestBody List<UpdateUsersRequest> request,
            BindingResult bindingResult) {

        if (bindingResult.hasFieldErrors()) throw new FieldValidationException(bindingResult);

        adminService.updateUsers(authMember, request);

        Map<String, Object> response = new HashMap<>();
        response.put("message", "유저 정보 변경이 완료되었습니다.");
        return new BaseResponse<>(response);
    }

    @Operation(summary = "페이서 조회", description = """
            
            정규런 생성 시에 페이서 조회를 합니다.(운영진 권한)
            
            """)
    @GetMapping("/pacers")
    public BaseResponse<List<ReadPacersResponse>> getPacers(@AuthenticationPrincipal AuthMember authMember) {
        List<ReadPacersResponse> response = adminService.getPacers(authMember);
        return new BaseResponse<>(response);
    }

    @Operation(summary = "페이서 업데이트", description = """
            
            운영진이 유저의 페이서 여부를 업데이트 합니다.(운영진 권한)
            
            """)
    @PatchMapping("/pacer")
    public BaseResponse<Map<String, Object>> authorizePacer(
            @AuthenticationPrincipal AuthMember authMember,
            @RequestBody @Validated List<AuthorizePacerRequest> request,
            BindingResult bindingResult) {

        if (bindingResult.hasFieldErrors()) throw new FieldValidationException(bindingResult);

        adminService.authorizePacer(authMember, request);

        Map<String, Object> response = new HashMap<>();
        response.put("message", "페이서 변경이 완료되었습니다.");
        return new BaseResponse<>(response);
    }

    @Operation(summary = "유저 임시 비밀번호 발급", description = """
            
            운영진이 유저의 임시 비밀번호를 발급합니다.(운영진 권한)
            
            """)
    @PostMapping("/admin/user/{userId}/reset-password")
    public BaseResponse<Map<String, String>> resetUserPassword(
            @AuthenticationPrincipal AuthMember authMember,
            @PathVariable Long userId) {
        String tempPassword = adminService.resetUserPassword(authMember, userId);

        Map<String, String> response = new HashMap<>();
        response.put("password", tempPassword);
        return new BaseResponse<>(response);
    }
}
