package com.canteen.dto;

/**
 * Request payload for a password change. An admin sets only the new
 * password; a user who changes their own password also gives the old one
 * in {@code currentPassword}.
 */
public class PasswordChangeRequest {
    private String password;
    private String currentPassword;

    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }

    public String getCurrentPassword() { return currentPassword; }
    public void setCurrentPassword(String currentPassword) { this.currentPassword = currentPassword; }
}
