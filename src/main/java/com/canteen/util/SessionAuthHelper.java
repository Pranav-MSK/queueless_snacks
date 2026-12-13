package com.canteen.util;

import com.canteen.model.Role;
import com.canteen.dao.UserDao;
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
    public static final String SESSION_PASSWORD_VERSION = "PASSWORD_VERSION";

    private final UserDao userDao;

    public SessionAuthHelper(UserDao userDao) {
        this.userDao = userDao;
    }

    public void setAuthenticatedUser(HttpSession session, User user) {
        session.setAttribute(SESSION_USER_ID, user.getUserId());
        session.setAttribute(SESSION_USER_ROLE, user.getRole().name());
        session.setAttribute(SESSION_PASSWORD_VERSION, user.getPasswordVersion());
    }

    /** Refreshes the stored version after this session changes its own password. */
    public void setPasswordVersion(HttpSession session, int version) {
        if (session != null) {
            session.setAttribute(SESSION_PASSWORD_VERSION, version);
        }
    }

    /**
     * Stops a session that was open before a password change. A session with
     * no stored version counts as old and stops too.
     */
    private void requireCurrentPasswordVersion(HttpSession session) {
        Object stored = session.getAttribute(SESSION_PASSWORD_VERSION);
        int storedVersion = stored instanceof Integer v ? v : -1;
        int userId = sessionUserId(session);
        try {
            int current = userDao.findById(userId)
                    .map(User::getPasswordVersion)
                    .orElseThrow(() -> ApiException.unauthorized("Authentication required"));
            if (storedVersion != current) {
                session.invalidate();
                throw ApiException.unauthorized("Authentication required");
            }
        } catch (ApiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw ApiException.unauthorized("Authentication required");
        }
    }

    private static int sessionUserId(HttpSession session) {
        Object userId = session.getAttribute(SESSION_USER_ID);
        if (!(userId instanceof Integer id)) {
            throw ApiException.unauthorized("Authentication required");
        }
        return id;
    }

    public int requireUserId(HttpSession session) {
        if (session == null) {
            throw ApiException.unauthorized("Authentication required");
        }
        int id = sessionUserId(session);
        requireCurrentPasswordVersion(session);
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
