package ru.mirea.production.user.service;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import org.springframework.security.crypto.password.PasswordEncoder;

/** Explicit first-admin provisioning; never resets or promotes existing accounts. */
public class AdminBootstrap {
    private final DataSource db;
    private final PasswordEncoder encoder;
    private final boolean enabled;
    private final String username,password,fullName;
    public AdminBootstrap(DataSource db,PasswordEncoder encoder,boolean enabled,String username,String password,String fullName) {
        this.db=db;this.encoder=encoder;this.enabled=enabled;this.username=username;this.password=password;this.fullName=fullName;
    }
    public void initialize() throws Exception {
        if (!enabled) return;
        try (var c=db.getConnection()) {
            c.setAutoCommit(false);
            try {
                try(var lock=c.prepareStatement("SELECT pg_advisory_xact_lock(2281201)")) { lock.execute(); }
                try(var q=c.prepareStatement("SELECT 1 FROM app_user WHERE role='ADMIN' AND active=true LIMIT 1");var r=q.executeQuery()) {
                    if(r.next()) { c.commit(); return; }
                }
                if(username.isBlank() || username.length()>100 || username.chars().anyMatch(Character::isWhitespace)
                        || fullName.isBlank() || fullName.length()>200 || password.isBlank() || password.length()<8
                        || password.getBytes(StandardCharsets.UTF_8).length>72)
                    throw new IllegalStateException("Invalid first-admin configuration; check JAVA_ADMIN_* settings");
                try(var q=c.prepareStatement("SELECT 1 FROM app_user WHERE username=?")) {
                    q.setString(1,username);
                    try(var r=q.executeQuery()) { if(r.next()) throw new IllegalStateException("First-admin username already exists; choose a different username"); }
                }
                try(var q=c.prepareStatement("INSERT INTO app_user(full_name,username,password_hash,role) VALUES (?,?,?,'ADMIN')")) {
                    q.setString(1,fullName.strip());q.setString(2,username);q.setString(3,encoder.encode(password));q.executeUpdate();
                }
                c.commit();
            } catch(Exception e) { c.rollback(); throw e; }
        }
    }
}
