package edu.fakulteti.projekti09.serveri;

import java.sql.Connection;
import java.sql.SQLException;

import static edu.fakulteti.projekti09.protokolli.Protocol.*;
import static edu.fakulteti.projekti09.serveri.JdbcStore.*;

final class UserService {
    private final PasswordHasher passwords;

    UserService(PasswordHasher passwords) { this.passwords = passwords; }

    Users listUsers(Connection c, User actor, Page page) throws SQLException {
        AuthService.requireRole(actor, Role.ADMIN);
        var rows = list(c, """
            SELECT id, username, full_name, role, active FROM users
            ORDER BY username, id LIMIT ? OFFSET ?
            """, AuthService::user, PAGE_SIZE + 1, Validation.offset(page.offset()));
        return new Users(rows.stream().limit(PAGE_SIZE).toArray(User[]::new), rows.size() > PAGE_SIZE);
    }

    Id saveUser(Connection c, User actor, UserEdit edit) throws SQLException {
        AuthService.requireRole(actor, Role.ADMIN);
        String name = Validation.text(edit.fullName(), 160, true);
        Role role = Validation.required(edit.role());
        String password = Validation.required(edit.password());
        var hash = password.isEmpty() ? null : passwords.create(Validation.password(password));
        long id = edit.id();

        if (id == 0) {
            if (edit.active() && hash == null) throw Validation.invalid("Cakto fjalëkalimin për llogarinë aktive.");
            try {
                id = insert(c, """
                    INSERT INTO users (username, full_name, role, active, password_salt, password_hash, password_iterations)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """, Validation.username(edit.username()), name, role, edit.active(),
                    hash == null ? null : hash.salt(), hash == null ? null : hash.value(),
                    hash == null ? null : hash.iterations());
            } catch (SQLException ex) {
                if (ex.getErrorCode() == 1062) throw new AppException(Code.CONFLICT, "Ky emër përdoruesi ekziston.");
                throw ex;
            }
        } else {
            Boolean hasPassword = one(c, "SELECT password_hash IS NOT NULL FROM users WHERE id = ? FOR UPDATE",
                row -> row.getBoolean(1), Validation.id(id));
            if (hasPassword == null) throw new AppException(Code.NOT_FOUND);
            if (edit.active() && !hasPassword && hash == null) {
                throw Validation.invalid("Cakto fjalëkalimin për ta aktivizuar llogarinë.");
            }
            if (hash == null) {
                update(c, "UPDATE users SET full_name = ?, role = ?, active = ? WHERE id = ?",
                    name, role, edit.active(), id);
            } else {
                update(c, """
                    UPDATE users SET full_name = ?, role = ?, active = ?, password_salt = ?, password_hash = ?,
                        password_iterations = ? WHERE id = ?
                    """, name, role, edit.active(), hash.salt(), hash.value(), hash.iterations(), id);
            }
        }
        audit(c, actor.id(), edit.id() == 0 ? "USER_CREATED" : "USER_UPDATED", "USER", id);
        return new Id(id);
    }
}
