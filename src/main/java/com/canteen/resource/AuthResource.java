package com.canteen.resource;

import com.canteen.dto.LoginRequest;
import com.canteen.dto.MessageResponse;
import com.canteen.dto.RegisterRequest;
import com.canteen.dto.UserResponse;
import com.canteen.model.User;
import com.canteen.service.AuthService;
import com.canteen.util.SessionAuthHelper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.sql.SQLException;

/**
 * REST endpoints for registration, login, logout, and current-user inspection.
 */
@RestController
@RequestMapping("/api/auth")
public class AuthResource {

    private final AuthService authService;
    private final SessionAuthHelper sessionAuthHelper;

    public AuthResource(AuthService authService, SessionAuthHelper sessionAuthHelper) {
        this.authService = authService;
        this.sessionAuthHelper = sessionAuthHelper;
    }

    @PostMapping("/register")
    public ResponseEntity<UserResponse> register(@RequestBody RegisterRequest request) throws SQLException {
        User created = authService.registerStudent(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(UserResponse.fromUser(created));
    }

    @PostMapping("/login")
    public ResponseEntity<UserResponse> login(@RequestBody LoginRequest request, HttpServletRequest httpRequest)
            throws SQLException {
        User user = authService.authenticate(request);
        HttpSession session = httpRequest.getSession(true);
        sessionAuthHelper.setAuthenticatedUser(session, user);
        return ResponseEntity.ok(UserResponse.fromUser(user));
    }

    @PostMapping("/logout")
    public ResponseEntity<MessageResponse> logout(HttpServletRequest httpRequest) {
        HttpSession session = httpRequest.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        return ResponseEntity.ok(new MessageResponse("Logged out successfully"));
    }

    @GetMapping("/me")
    public ResponseEntity<UserResponse> me(HttpServletRequest httpRequest) throws SQLException {
        int userId = sessionAuthHelper.requireUserId(httpRequest.getSession(false));
        User user = authService.getById(userId);
        return ResponseEntity.ok(UserResponse.fromUser(user));
    }
}
