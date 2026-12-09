package com.canteen.util;

import com.canteen.model.Role;
import com.canteen.service.AuthService;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

/**
 * Seeds default demo accounts (admin, staff, student) on startup if not already present.
 */
@Component
public class DemoDataInitializer implements CommandLineRunner {

    private final AuthService authService;

    public DemoDataInitializer(AuthService authService) {
        this.authService = authService;
    }

    @Override
    public void run(String... args) throws Exception {
        authService.seedUserIfMissing("Canteen Admin", "admin@canteen.local", "admin123", Role.ADMIN, "9000000001");
        authService.seedUserIfMissing("Canteen Staff", "staff@canteen.local", "staff123", Role.STAFF, "9000000002");
        authService.seedUserIfMissing("Demo Student", "student@canteen.local", "student123", Role.STUDENT, "9000000003");
    }
}
