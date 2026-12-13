package com.canteen.util;

import com.canteen.dao.UserDao;
import com.canteen.model.Role;
import com.canteen.service.AuthService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

/**
 * Creates the first ADMIN account when the database has none. The values come from
 * canteen.bootstrap.admin.name, .email and .password, so a new deployment can log in
 * once without a shipped default password. With no values set, it only logs a warning.
 */
@Component
public class AdminBootstrap implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final UserDao userDao;
    private final AuthService authService;
    private final String name;
    private final String email;
    private final String password;

    public AdminBootstrap(UserDao userDao, AuthService authService,
                          @Value("${canteen.bootstrap.admin.name:Canteen Admin}") String name,
                          @Value("${canteen.bootstrap.admin.email:}") String email,
                          @Value("${canteen.bootstrap.admin.password:}") String password) {
        this.userDao = userDao;
        this.authService = authService;
        this.name = name;
        this.email = email;
        this.password = password;
    }

    @Override
    public void run(String... args) throws Exception {
        if (userDao.existsByRole(Role.ADMIN)) {
            return;
        }
        if (email.isBlank() || password.isBlank()) {
            log.warn("No ADMIN account exists. Start once with "
                    + "--canteen.bootstrap.admin.email=... --canteen.bootstrap.admin.password=... "
                    + "to create the first admin.");
            return;
        }
        if (password.length() < 6) {
            log.warn("No ADMIN account created: canteen.bootstrap.admin.password needs at least 6 characters.");
            return;
        }
        authService.seedUserIfMissing(name.trim(), email.trim(), password, Role.ADMIN, null);
        log.info("Created the first ADMIN account: {}", email.trim().toLowerCase());
    }
}
