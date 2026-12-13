package com.canteen.service;

import com.canteen.dao.UserDao;
import com.canteen.dto.CreateStaffRequest;
import com.canteen.dto.LoginRequest;
import com.canteen.dto.PasswordChangeRequest;
import com.canteen.dto.RegisterRequest;
import com.canteen.model.Role;
import com.canteen.model.User;
import com.canteen.util.ApiException;
import com.canteen.util.LoginAttemptLimiter;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import java.sql.SQLException;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Business logic for user registration, authentication, and account management.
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
        return createUser(req.getName(), req.getEmail(), req.getPassword(), req.getPhone(), Role.STUDENT);
    }

    /** ADMIN only: makes one STAFF account with a first password. */
    public User createStaff(CreateStaffRequest req) throws SQLException {
        if (req == null) {
            throw ApiException.badRequest("Staff payload is required");
        }
        return createUser(req.getName(), req.getEmail(), req.getPassword(), req.getPhone(), Role.STAFF);
    }

    /**
     * A logged-in user changes their own password after giving the old one.
     * The password version rises, so every other open session of this user
     * stops at once; the caller refreshes this session right after.
     */
    public User changeOwnPassword(int userId, PasswordChangeRequest req) throws SQLException {
        if (req == null || req.getPassword() == null) {
            throw ApiException.badRequest("New password is required");
        }
        if (req.getCurrentPassword() == null || req.getCurrentPassword().isEmpty()) {
            throw ApiException.badRequest("Current password is required");
        }
        validatePassword(req.getPassword());
        User user = userDao.findById(userId)
                .orElseThrow(() -> ApiException.unauthorized("Authentication required"));
        if (!passwordEncoder.matches(req.getCurrentPassword(), user.getPasswordHash())) {
            throw ApiException.unauthorized("Current password is wrong");
        }
        if (!userDao.updatePasswordHash(userId, passwordEncoder.encode(req.getPassword()))) {
            throw ApiException.unauthorized("User account no longer exists");
        }
        return userDao.findById(userId).orElse(user);
    }

    /** ADMIN only: sets a new password on one non-ADMIN account. */
    public User changePassword(int userId, PasswordChangeRequest req) throws SQLException {
        if (req == null || req.getPassword() == null) {
            throw ApiException.badRequest("Password is required");
        }
        String password = req.getPassword();
        validatePassword(password);

        User user = userDao.findById(userId)
                .orElseThrow(() -> ApiException.notFound("User not found"));
        if (user.getRole() == Role.ADMIN) {
            throw ApiException.forbidden("An admin password cannot be changed here");
        }
        if (!userDao.updatePasswordHash(userId, passwordEncoder.encode(password))) {
            throw ApiException.notFound("User not found");
        }
        return userDao.findById(userId).orElse(user);
    }

    /** ADMIN only: every account, so the admin can pick a staff account. */
    public List<User> listUsers() throws SQLException {
        return userDao.findAll();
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

    private User createUser(String rawName, String rawEmail, String rawPassword, String rawPhone, Role role)
            throws SQLException {
        String name = rawName != null ? rawName.trim() : "";
        String email = rawEmail != null ? rawEmail.trim().toLowerCase() : "";
        String password = rawPassword != null ? rawPassword : "";
        String phone = rawPhone != null ? rawPhone.trim() : null;

        if (name.isEmpty()) {
            throw ApiException.badRequest("Name is required");
        }
        if (!EMAIL_PATTERN.matcher(email).matches()) {
            throw ApiException.badRequest("A valid email address is required");
        }
        validatePassword(password);
        if (userDao.existsByEmail(email)) {
            throw ApiException.conflict("Email is already registered");
        }

        User user = new User();
        user.setName(name);
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setRole(role);
        user.setPhone(phone != null && !phone.isEmpty() ? phone : null);

        return userDao.create(user);
    }

    private void validatePassword(String password) {
        if (password.length() < 6) {
            throw ApiException.badRequest("Password must be at least 6 characters");
        }
    }
}
