package com.canteen.dto;

import com.canteen.model.Role;
import com.canteen.model.User;

import java.time.Instant;

/**
 * Safe user representation returned by API endpoints (never exposes passwordHash).
 */
public class UserResponse {
    private int userId;
    private String name;
    private String email;
    private Role role;
    private String phone;
    private Instant createdAt;

    public static UserResponse fromUser(User user) {
        UserResponse resp = new UserResponse();
        resp.setUserId(user.getUserId());
        resp.setName(user.getName());
        resp.setEmail(user.getEmail());
        resp.setRole(user.getRole());
        resp.setPhone(user.getPhone());
        resp.setCreatedAt(user.getCreatedAt());
        return resp;
    }

    public int getUserId() { return userId; }
    public void setUserId(int userId) { this.userId = userId; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public Role getRole() { return role; }
    public void setRole(Role role) { this.role = role; }

    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
