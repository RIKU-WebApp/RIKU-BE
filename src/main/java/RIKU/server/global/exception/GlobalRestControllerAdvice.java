package RIKU.server.global.exception;

import RIKU.server.global.response.BaseResponseStatus;
import RIKU.server.global.exception.CustomJwtException;
import RIKU.server.global.exception.CustomException;
import RIKU.server.global.response.BaseResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

@Slf4j
@RestControllerAdvice
public class GlobalRestControllerAdvice {
    @ExceptionHandler(org.springframework.web.server.ResponseStatusException.class)
    public ResponseEntity<?> handleStatus(org.springframework.web.server.ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode()).body(java.util.Map.of(
                "isSuccess", false, "responseMessage", java.util.Objects.toString(error.getReason(), "요청을 처리할 수 없습니다.")));
    }

    @ExceptionHandler(CustomException.class)
    public ResponseEntity<BaseResponse<Object>> handleCustomException(CustomException e) {
        HttpStatus http = switch (e.getStatus()) {
            case UNAUTHORIZED_USER, UNAUTHORIZED_POST_ACCESS, UNAUTHORIZED_POST_TYPE, INACTIVE_USER, ACCESS_DENIED -> HttpStatus.FORBIDDEN;
            case INVALID_USER_LOGIN -> HttpStatus.UNAUTHORIZED;
            case POST_NOT_FOUND, USER_NOT_FOUND, COMMENT_NOT_FOUND, FLASH_POST_NOT_FOUND, REGULAR_POST_NOT_FOUND,
                    TRAINING_POST_NOT_FOUND, EVENT_POST_NOT_FOUND, PACER_NOT_FOUND -> HttpStatus.NOT_FOUND;
            case INVALID_POST_STATUS, ALREADY_CLOSED_POST, ALREADY_ATTENDED, ALREADY_ATTENDED_TODAY, DUPLICATE_POST, DUPLICATED_STUDENTID,
                    DUPLICATED_PHONE, ALREADY_ASSIGNED_PACER, ALREADY_PARTICIPATED, ROLE_ALREADY_ASSIGNED -> HttpStatus.CONFLICT;
            case FILE_SIZE_EXCEEDED, REQUEST_SIZE_EXCEEDED -> HttpStatus.PAYLOAD_TOO_LARGE;
            case MULTIPARTFILE_CONVERT_FAIL_IN_MEMORY, ATTACHMENT_UPLOAD_FAILED, POST_IMAGE_UPLOAD_FAILED, PROFILE_IMAGE_UPLOAD_FAILED, POST_CREATION_FAILED -> HttpStatus.INTERNAL_SERVER_ERROR;
            default -> HttpStatus.BAD_REQUEST;
        };
        return ResponseEntity.status(http).body(new BaseResponse<>(e.getStatus()));
    }

    @org.springframework.web.bind.annotation.ResponseStatus(HttpStatus.PAYLOAD_TOO_LARGE)
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public BaseResponse<Object> handleMaxUploadSizeExceededException(MaxUploadSizeExceededException e) {
        log.error("[MaxUploadSizeExceededException] 요청 크기 초과: {}", e.getMessage());
        return new BaseResponse<>(BaseResponseStatus.REQUEST_SIZE_EXCEEDED);
    }

    @ExceptionHandler(CustomJwtException.class)
    public ResponseEntity<BaseResponse<Object>> handleCustomJwtException(CustomJwtException e) {
        log.warn("[CustomJwtException] {}", e.getStatus().getResponseMessage());
        return ResponseEntity
                .status(HttpStatus.UNAUTHORIZED)  // 항상 401
                .body(new BaseResponse<>(e.getStatus()));
    }
}
