package com.itxia.common;

public record Result<T>(String code, String message, T data) {
    public static <T> Result<T> ok(T data) {
        return new Result<>("OK", "", data);
    }

    public static Result<Void> error(String code, String message) {
        return new Result<>(code, message, null);
    }
}
