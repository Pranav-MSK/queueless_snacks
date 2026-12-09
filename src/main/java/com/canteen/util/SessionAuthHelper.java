package com.canteen.util;

import com.canteen.model.Role;
import com.canteen.model.User;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Component;

import java.util.Arrays;

/**
 * Manages server-side HTTP session state and role-based access checks.
 */
@Component
public class SessionAuthHelper {

    public static final String SESSION_USER_ID = "USER_ID";
    public static final String SESSION_USER_ROLE = "USER_ROLE";

    public void setAuthenticatedUser(HttpSession session, User user) {
        session.setAttribute(SESSION_USER_ID, user.getUserId());
        session.setAttribute(SESSION_USER_ROLE, user.getRole().name());
    }

    public int requireUserId(HttpSession session) {
        if (session == null) {
            throw ApiException.unauthorized("Authentication required");
        }
        Object userId = session.getAttribute(SESSION_USER_ID);
        if (!(userId instanceof Integer id)) {
            throw ApiException.unauthorized("Authentication required");
        }
        return id;
    }

    public Role requireRole(HttpSession session, Role... allowedRoles) {
        requireUserId(session);
        Object roleObj = session.getAttribute(SESSION_USER_ROLE);
        if (!(roleObj instanceof String roleName)) {
            throw ApiException.unauthorized("Authentication required");
        }
        Role currentRole = Role.valueOf(roleName);
        boolean allowed = Arrays.stream(allowedRoles).anyMatch(r -> r == currentRole);
        if (!allowed) {
            throw ApiException.forbidden("You do not have permission to perform this action");
        }
        return currentRole;
    }
}
