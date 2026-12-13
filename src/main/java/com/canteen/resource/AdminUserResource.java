package com.canteen.resource;

import com.canteen.dto.CreateStaffRequest;
import com.canteen.dto.PasswordChangeRequest;
import com.canteen.dto.UserResponse;
import com.canteen.model.Role;
import com.canteen.model.User;
import com.canteen.service.AuthService;
import com.canteen.util.SessionAuthHelper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.sql.SQLException;
import java.util.List;

/**
 * ADMIN-only account management. An admin lists accounts, makes staff accounts,
 * and sets a new password on a staff account. Every method checks the role first.
 */
@RestController
@RequestMapping("/api/admin/users")
public class AdminUserResource {

    private final AuthService authService;
    private final SessionAuthHelper sessionAuthHelper;

    public AdminUserResource(AuthService authService, SessionAuthHelper sessionAuthHelper) {
        this.authService = authService;
        this.sessionAuthHelper = sessionAuthHelper;
    }

    @GetMapping
    public ResponseEntity<List<UserResponse>> listUsers(HttpServletRequest httpRequest) throws SQLException {
        sessionAuthHelper.requireRole(httpRequest.getSession(false), Role.ADMIN);
        List<UserResponse> users = authService.listUsers().stream().map(UserResponse::fromUser).toList();
        return ResponseEntity.ok(users);
    }

    @PostMapping
    public ResponseEntity<UserResponse> createStaff(@RequestBody CreateStaffRequest request,
                                                    HttpServletRequest httpRequest) throws SQLException {
        sessionAuthHelper.requireRole(httpRequest.getSession(false), Role.ADMIN);
        User created = authService.createStaff(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(UserResponse.fromUser(created));
    }

    @PutMapping("/{userId}/password")
    public ResponseEntity<UserResponse> changePassword(@PathVariable int userId,
                                                       @RequestBody PasswordChangeRequest request,
                                                       HttpServletRequest httpRequest) throws SQLException {
        sessionAuthHelper.requireRole(httpRequest.getSession(false), Role.ADMIN);
        User updated = authService.changePassword(userId, request);
        return ResponseEntity.ok(UserResponse.fromUser(updated));
    }
}
