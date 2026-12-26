package edu.fakulteti.projekti09.serveri;

import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;

import static edu.fakulteti.projekti09.protokolli.Protocol.*;
import static edu.fakulteti.projekti09.serveri.JdbcStore.*;

final class AuthService {
    record Identity(long id, Role role, byte[] passwordHash) {
        boolean matches(Role currentRole, byte[] hash) {
            return role == currentRole && hash != null && MessageDigest.isEqual(passwordHash, hash);
        }
    }
    record Login(User user, Identity identity) {}
    private record Account(User user, PasswordHasher.Hash hash) {}

    private final JdbcStore store;
    private final PasswordHasher passwords;

    AuthService(JdbcStore store, PasswordHasher passwords) {
        this.store = store;
        this.passwords = passwords;
    }

    Login login(Credentials credentials) throws SQLException {
        String username = credentials.username();
        String password = credentials.password();
        if (username == null || username.length() > 64 || password == null || password.length() > 128) {
            throw new AppException(Code.AUTH_FAILED);
        }
        Login login = store.transaction(c -> {
            var account = one(c, """
                SELECT id, username, full_name, role, active, password_salt, password_hash, password_iterations
                FROM users WHERE username = ? FOR SHARE
                """, AuthService::account, username);
            if (!passwords.verify(password, account == null ? null : account.hash())
                    || account == null || !account.user().active()) {
                audit(c, null, "LOGIN_REJECTED", "USER", null);
                return null;
            }
            User user = account.user();
            audit(c, user.id(), "LOGIN_ACCEPTED", "USER", user.id());
            return new Login(user, new Identity(user.id(), user.role(), account.hash().value()));
        });
        if (login == null) throw new AppException(Code.AUTH_FAILED);
        return login;
    }

    User requireUser(Connection c, Identity identity) throws SQLException {
        if (identity == null) throw new AppException(Code.SESSION_EXPIRED);
        User user = one(c, """
            SELECT id, username, full_name, role, active, password_hash FROM users WHERE id = ? FOR SHARE
            """, row -> {
                User candidate = user(row);
                return candidate.active() && identity.matches(candidate.role(), row.getBytes("password_hash"))
                    ? candidate : null;
            }, identity.id());
        if (user == null) throw new AppException(Code.SESSION_EXPIRED);
        return user;
    }

    long bootstrap(String username, String name, String password) throws SQLException {
        String handle = Validation.username(username);
        String fullName = Validation.text(name, 160, true);
        var hash = passwords.create(Validation.password(password));
        return store.transaction(c -> {
            Account existing = one(c, """
                SELECT id, username, full_name, role, active, password_salt, password_hash, password_iterations
                FROM users WHERE username = ? FOR UPDATE
                """, AuthService::account, handle);
            long id;
            if (existing == null) {
                id = insert(c, """
                    INSERT INTO users (username, full_name, role, active, password_salt, password_hash, password_iterations)
                    VALUES (?, ?, 'ADMIN', TRUE, ?, ?, ?)
                    """, handle, fullName, hash.salt(), hash.value(), hash.iterations());
            } else {
                if (existing.user().role() != Role.ADMIN || existing.user().active() || existing.hash() != null) {
                    throw new AppException(Code.CONFLICT, "Emri i zgjedhur është në përdorim.");
                }
                id = existing.user().id();
                update(c, """
                    UPDATE users SET full_name = ?, active = TRUE, password_salt = ?, password_hash = ?,
                        password_iterations = ? WHERE id = ?
                    """, fullName, hash.salt(), hash.value(), hash.iterations(), id);
            }
            audit(c, id, "ADMIN_INITIALIZED", "USER", id);
            return id;
        });
    }

    static User user(ResultSet row) throws SQLException {
        return new User(row.getLong("id"), row.getString("username"), row.getString("full_name"),
            Role.valueOf(row.getString("role")), row.getBoolean("active"));
    }

    private static Account account(ResultSet row) throws SQLException {
        byte[] hash = row.getBytes("password_hash");
        return new Account(user(row), hash == null ? null : new PasswordHasher.Hash(
            row.getBytes("password_salt"), hash, row.getInt("password_iterations")));
    }

    static void requireRole(User user, Role role) {
        if (user.role() != role) throw new AppException(Code.FORBIDDEN);
    }
}
