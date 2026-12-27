package com.farmconnect.user;

import com.fasterxml.jackson.annotation.JsonCreator;

import java.util.Locale;

public enum UserRole {
    ADMIN,
    FARMER,
    CONSUMER,
    DELIVERY_PARTNER;

    @JsonCreator
    public static UserRole fromValue(String role) {
        if (role == null) {
            return null;
        }
        if ("DRIVER".equalsIgnoreCase(role)) {
            return DELIVERY_PARTNER;
        }
        return UserRole.valueOf(role.toUpperCase(Locale.ROOT));
    }
}
