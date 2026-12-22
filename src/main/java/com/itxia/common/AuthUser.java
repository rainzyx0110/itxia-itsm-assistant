package com.itxia.common;

public record AuthUser(long id, String username, String realName, String role) {
    public boolean is(String expected) {
        return expected.equals(role);
    }
}
