package com.itxia.common;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
class ApiErrors {
    private static final Logger LOG = LoggerFactory.getLogger(ApiErrors.class);

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Result<Void>> status(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode())
                .body(Result.error("HTTP_" + error.getStatusCode().value(), error.getReason()));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<Result<Void>> tooLarge() {
        return ResponseEntity.status(413).body(Result.error("UPLOAD_TOO_LARGE", "截图不能超过 5 MB"));
    }

    @ExceptionHandler({MissingServletRequestPartException.class, MethodArgumentNotValidException.class,
            HttpMessageNotReadableException.class, HandlerMethodValidationException.class,
            MethodArgumentTypeMismatchException.class, IllegalArgumentException.class})
    ResponseEntity<Result<Void>> invalid() {
        return ResponseEntity.badRequest().body(Result.error("INVALID_REQUEST", "请求参数无效"));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<Result<Void>> conflict() {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Result.error("CONFLICT", "数据已存在或仍被其他记录引用"));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<Result<Void>> missing() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Result.error("NOT_FOUND", "接口或资源不存在"));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Result<Void>> unexpected(Exception failure, HttpServletRequest request) {
        LOG.error("未处理的服务端异常，path={}", request.getRequestURI(), failure);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Result.error("INTERNAL_ERROR", "服务暂时不可用，请稍后重试"));
    }
}
