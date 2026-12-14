package com.farmconnect.realtime;

import java.security.Principal;
import java.util.UUID;

public record WsPrincipal(UUID userId, String email) implements Principal {
    @Override
    public String getName() {
        return userId.toString();
    }
}
