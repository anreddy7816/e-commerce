package com.foodstore.auth.application;

import com.foodstore.auth.domain.User;
import com.foodstore.auth.infra.RoleRepository;
import com.foodstore.auth.infra.UserRepository;
import com.foodstore.common.audit.AuditService;
import com.foodstore.common.security.RoleCode;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * One-off creation of the first administrator — there is no default admin password anywhere.
 * <pre>
 *   BOOTSTRAP_ADMIN_EMAIL=owner@example.in BOOTSTRAP_ADMIN_PASSWORD='…' BOOTSTRAP_ADMIN_NAME='Owner' \
 *   java -jar app.jar --bootstrap-admin
 * </pre>
 * Refuses to run if an administrator already exists. The application exits when done.
 */
@Component
public class AdminBootstrapRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrapRunner.class);

    private final UserRepository users;
    private final RoleRepository roles;
    private final PasswordEncoder passwordEncoder;
    private final AuditService audit;
    private final TransactionTemplate tx;
    private final Environment env;
    private final ConfigurableApplicationContext context;

    public AdminBootstrapRunner(UserRepository users, RoleRepository roles, PasswordEncoder passwordEncoder,
                                AuditService audit, TransactionTemplate tx, Environment env,
                                ConfigurableApplicationContext context) {
        this.users = users;
        this.roles = roles;
        this.passwordEncoder = passwordEncoder;
        this.audit = audit;
        this.tx = tx;
        this.env = env;
        this.context = context;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!args.containsOption("bootstrap-admin")) {
            return;
        }
        int exitCode;
        try {
            exitCode = createAdmin(env.getProperty("BOOTSTRAP_ADMIN_EMAIL"), env.getProperty("BOOTSTRAP_ADMIN_PASSWORD"),
                    env.getProperty("BOOTSTRAP_ADMIN_NAME", "Store Owner"));
        } catch (RuntimeException e) {
            log.error("Admin bootstrap failed: {}", e.getMessage());
            exitCode = 1;
        }
        int code = exitCode;
        System.exit(SpringApplication.exit(context, () -> code));
    }

    /** Returns a process exit code: 0 on success, 1 on refusal. */
    int createAdmin(String rawEmail, String password, String name) {
        if (rawEmail == null || rawEmail.isBlank() || password == null) {
            log.error("Set BOOTSTRAP_ADMIN_EMAIL and BOOTSTRAP_ADMIN_PASSWORD");
            return 1;
        }
        PasswordPolicy.check(password, rawEmail);
        if (password.length() < 12) {
            log.error("Admin password must be at least 12 characters");
            return 1;
        }
        String email = rawEmail.strip().toLowerCase(Locale.ROOT);
        return tx.execute(status -> {
            if (users.anyAdminExists()) {
                log.error("An administrator already exists; bootstrap refused. Use the admin portal to add staff.");
                return 1;
            }
            if (users.existsByEmail(email)) {
                log.error("A user with this email already exists");
                return 1;
            }
            User admin = new User(name, email, null);
            admin.setPasswordHash(passwordEncoder.encode(password));
            admin.addRole(roles.findByCode(RoleCode.ADMIN).orElseThrow());
            users.save(admin);
            audit.recordAs(null, "SYSTEM", "ADMIN_BOOTSTRAPPED", "USER", admin.getId(), null,
                    Map.of("email", email, "roles", admin.roleCodes()));
            log.info("Administrator {} created", admin.getId());
            return 0;
        });
    }
}
