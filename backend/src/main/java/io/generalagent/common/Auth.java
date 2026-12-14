package io.generalagent.common;

import java.security.Principal;
import org.springframework.http.HttpStatus;

public final class Auth {
    private Auth() {}

    public static long userId(Principal principal) {
        if (principal == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "请先登录");
        }
        try {
            long id = Long.parseLong(principal.getName());
            if (id > 0 && Long.toString(id).equals(principal.getName())) return id;
        } catch (NumberFormatException ignored) {
            // Reject a host login that hasn't been mapped to a stable agent account.
        }
        throw new ApiException(HttpStatus.FORBIDDEN, "ACCOUNT_MAPPING_REQUIRED", "请先关联智能体账户");
    }
}
