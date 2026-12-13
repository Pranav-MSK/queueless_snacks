package com.canteen.service;

import com.canteen.dao.UserDao;
import com.canteen.dto.LoginRequest;
import com.canteen.dto.RegisterRequest;
import com.canteen.model.Role;
import com.canteen.model.User;
import com.canteen.util.ApiException;
import com.canteen.util.LoginAttemptLimiter;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import java.sql.SQLException;
import java.util.regex.Pattern;

/**
 * Business logic for user registration, authentication, and current-user lookup.
 */
@Service
public class AuthService {

    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private final UserDao userDao;
    private final LoginAttemptLimiter loginAttemptLimiter;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public AuthService(UserDao userDao, LoginAttemptLimiter loginAttemptLimiter) {
        this.userDao = userDao;
        this.loginAttemptLimiter = loginAttemptLimiter;
    }

    public User registerStudent(RegisterRequest req) throws SQLException {
        if (req == null) {
            throw ApiException.badRequest("Registration payload is required");
        }
        String name = req.getName() != null ? req.getName().trim() : "";
        String email = req.getEmail() != null ? req.getEmail().trim().toLowerCase() : "";
        String password = req.getPassword() != null ? req.getPassword() : "";
        String phone = req.getPhone() != null ? req.getPhone().trim() : null;

        if (name.isEmpty()) {
            throw ApiException.badRequest("Name is required");
        }
        if (!EMAIL_PATTERN.matcher(email).matches()) {
            throw ApiException.badRequest("A valid email address is required");
        }
        if (password.length() < 6) {
            throw ApiException.badRequest("Password must be at least 6 characters");
        }
        if (userDao.existsByEmail(email)) {
            throw ApiException.conflict("Email is already registered");
        }

        User user = new User();
        user.setName(name);
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setRole(Role.STUDENT);
        user.setPhone(phone != null && !phone.isEmpty() ? phone : null);

        return userDao.create(user);
    }

    public User authenticate(LoginRequest req) throws SQLException {
        if (req == null || req.getEmail() == null || req.getPassword() == null) {
            throw ApiException.badRequest("Email and password are required");
        }
        String email = req.getEmail().trim().toLowerCase();
        String password = req.getPassword();

        loginAttemptLimiter.checkAllowed(email);

        User user = userDao.findByEmail(email).orElse(null);
        if (user == null || !passwordEncoder.matches(password, user.getPasswordHash())) {
            loginAttemptLimiter.recordFailure(email);
            throw ApiException.unauthorized("Invalid email or password");
        }
        loginAttemptLimiter.recordSuccess(email);
        return user;
    }

    public User getById(int userId) throws SQLException {
        return userDao.findById(userId)
                .orElseThrow(() -> ApiException.unauthorized("User account no longer exists"));
    }

    public void seedUserIfMissing(String name, String email, String rawPassword, Role role, String phone)
            throws SQLException {
        String normalizedEmail = email.trim().toLowerCase();
        if (userDao.existsByEmail(normalizedEmail)) {
            return;
        }
        User user = new User();
        user.setName(name);
        user.setEmail(normalizedEmail);
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        user.setRole(role);
        user.setPhone(phone);
        userDao.create(user);
    }
}
