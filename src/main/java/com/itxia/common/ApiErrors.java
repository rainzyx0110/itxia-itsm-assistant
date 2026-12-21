package com.itxia.common;

import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

@RestControllerAdvice
class ApiErrors {
    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Result<Void>> status(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode())
                .body(Result.error("HTTP_" + error.getStatusCode().value(), error.getReason()));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<Result<Void>> tooLarge() {
        return ResponseEntity.status(413).body(Result.error("UPLOAD_TOO_LARGE", "截图不能超过 5 MB"));
    }

    @ExceptionHandler({MissingServletRequestPartException.class, MethodArgumentNotValidException.class, HttpMessageNotReadableException.class,
            HandlerMethodValidationException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<Result<Void>> invalid() {
        return ResponseEntity.badRequest().body(Result.error("INVALID_REQUEST", "请求参数无效"));
    }
}
