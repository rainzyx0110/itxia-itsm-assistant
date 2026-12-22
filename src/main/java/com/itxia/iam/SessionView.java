package com.itxia.iam;

public record SessionView(long userId, String username, String realName, String role, String accessToken,
                          int expiresIn) {
}
