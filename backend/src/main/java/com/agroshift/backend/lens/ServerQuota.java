package com.agroshift.backend.lens;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** One aggregate counter per feature. PostgreSQL serializes competing updates across instances. */
@Component
final class ServerQuota {
    private static final String COUNT = """
            INSERT INTO agroshift_usage AS usage (feature, window_start, calls)
            VALUES (?, date_trunc('hour', CURRENT_TIMESTAMP), 1)
            ON CONFLICT (feature) DO UPDATE SET
                window_start = excluded.window_start,
                calls = CASE WHEN usage.window_start = excluded.window_start THEN usage.calls + 1 ELSE 1 END
            WHERE usage.window_start <> excluded.window_start OR usage.calls < ?
            """;
    private final String url;

    ServerQuota(@Value("${NEON_JDBC_URL:}") String url) {
        this.url = url.strip();
        if (this.url.isEmpty()) {
            return;
        }
        if (!this.url.startsWith("jdbc:postgresql://")) {
            throw new IllegalStateException("NEON_JDBC_URL needs the Neon JDBC connection string");
        }
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS agroshift_usage (
                        feature text PRIMARY KEY, window_start timestamptz NOT NULL, calls integer NOT NULL
                    )
                    """);
        } catch (SQLException unavailable) {
            throw new IllegalStateException("Could not initialize Neon usage counters. Check the JDBC secret.");
        }
    }

    private Connection connect() throws SQLException {
        String secure = url.replaceAll("([?&])sslmode=[^&]*", "$1sslmode=verify-full");
        if (!secure.contains("sslmode=")) {
            secure += (secure.contains("?") ? "&" : "?") + "sslmode=verify-full";
        }
        return DriverManager.getConnection(secure + "&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory"
                + "&connectTimeout=10&socketTimeout=15");
    }

    void acquire(String feature, int limit) {
        if (url.isEmpty()) {
            return;
        }
        try (Connection connection = connect(); var statement = connection.prepareStatement(COUNT)) {
            statement.setString(1, feature);
            statement.setInt(2, limit);
            if (statement.executeUpdate() == 0) {
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Hourly server limit reached");
            }
        } catch (SQLException unavailable) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Usage database unavailable");
        }
    }
}
