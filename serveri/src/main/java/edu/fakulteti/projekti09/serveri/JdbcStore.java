package edu.fakulteti.projekti09.serveri;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

final class JdbcStore {
    @FunctionalInterface interface Work<T> { T run(Connection connection) throws SQLException; }
    @FunctionalInterface interface Row<T> { T map(ResultSet row) throws SQLException; }

    private final String url;
    private final Properties properties = new Properties();

    JdbcStore(String url, String user, String password) {
        if (!url.startsWith("jdbc:mysql:")) throw new IllegalArgumentException("Kërkohet një URL JDBC për MySQL.");
        this.url = url;
        properties.setProperty("user", user);
        properties.setProperty("password", password);
        properties.setProperty("connectTimeout", "5000");
        properties.setProperty("socketTimeout", "12000");
        properties.setProperty("connectionTimeZone", "UTC");
    }

    Connection openConnection() throws SQLException { return DriverManager.getConnection(url, properties); }

    <T> T transaction(Work<T> work) throws SQLException {
        for (int attempt = 1; ; attempt++) {
            try (Connection connection = openConnection()) {
                connection.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
                connection.setAutoCommit(false);
                T result;
                try {
                    result = work.run(connection);
                    connection.commit();
                } catch (SQLException | RuntimeException ex) {
                    try { connection.rollback(); } catch (SQLException failure) { ex.addSuppressed(failure); }
                    throw ex;
                }
                return result;
            } catch (SQLException ex) {
                // InnoDB e ka kthyer mbrapsht të gjithë transaksionin kur jep kodin 1213.
                if (ex.getErrorCode() != 1213 || attempt >= 3) throw ex;
            }
        }
    }

    static <T> List<T> list(Connection c, String sql, Row<T> mapper, Object... parameters) throws SQLException {
        try (var statement = c.prepareStatement(sql)) {
            bind(statement, parameters);
            try (var rows = statement.executeQuery()) {
                var result = new ArrayList<T>();
                while (rows.next()) result.add(mapper.map(rows));
                return result;
            }
        }
    }

    static <T> T one(Connection c, String sql, Row<T> mapper, Object... parameters) throws SQLException {
        try (var statement = c.prepareStatement(sql)) {
            bind(statement, parameters);
            try (var rows = statement.executeQuery()) {
                return rows.next() ? mapper.map(rows) : null;
            }
        }
    }

    static int update(Connection c, String sql, Object... parameters) throws SQLException {
        try (var statement = c.prepareStatement(sql)) {
            bind(statement, parameters);
            return statement.executeUpdate();
        }
    }

    static long insert(Connection c, String sql, Object... parameters) throws SQLException {
        try (var statement = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            bind(statement, parameters);
            statement.executeUpdate();
            try (var keys = statement.getGeneratedKeys()) {
                if (keys.next()) return keys.getLong(1);
            }
            throw new SQLException("MySQL nuk ktheu identifikuesin e rreshtit.");
        }
    }

    static void audit(Connection c, Long actor, String action, String entity, Long id) throws SQLException {
        update(c, "INSERT INTO audit_log (actor_id, action, entity_type, entity_id) VALUES (?, ?, ?, ?)",
            actor, action, entity, id);
    }

    static long epoch(ResultSet row, String column) throws SQLException {
        LocalDateTime date = row.getObject(column, LocalDateTime.class);
        return date == null ? 0 : date.toInstant(ZoneOffset.UTC).toEpochMilli();
    }

    private static void bind(PreparedStatement statement, Object[] parameters) throws SQLException {
        for (int i = 0; i < parameters.length; i++) {
            Object value = parameters[i];
            statement.setObject(i + 1, value instanceof Enum<?> option ? option.name() : value);
        }
    }
}
