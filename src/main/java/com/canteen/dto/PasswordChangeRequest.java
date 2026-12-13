package com.canteen.dto;

/**
 * Request payload for an admin who sets a new account password.
 */
public class PasswordChangeRequest {
    private String password;

    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
}
