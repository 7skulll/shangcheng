package com.shangcheng.mall.notification.service;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.function.BooleanSupplier;

import com.zaxxer.hikari.HikariDataSource;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.stereotype.Component;

@Component
class NotificationDeliveryLock {

    private static final Logger log = LoggerFactory.getLogger(NotificationDeliveryLock.class);
    private static final String LOCK_NAME = "SHA2(CONCAT(DATABASE(), ':notification:', ?), 256)";

    private final HikariDataSource sessions;

    NotificationDeliveryLock(DataSourceProperties properties) {
        // Keep sessions waiting for a notification lock out of the business transaction pool.
        sessions = properties.initializeDataSourceBuilder().type(HikariDataSource.class).build();
        sessions.setPoolName("notification-locks");
        sessions.setMinimumIdle(0);
        sessions.setMaximumPoolSize(4);
        sessions.setConnectionTimeout(5_000);
    }

    boolean withRequestLock(String requestNo, BooleanSupplier delivery) {
        try (Connection session = sessions.getConnection()) {
            boolean acquired;
            try {
                acquired = execute(session, "SELECT GET_LOCK(" + LOCK_NAME + ", 5)", requestNo);
            } catch (SQLException ex) {
                // The server may have acquired the lock before the client lost the response.
                sessions.evictConnection(session);
                throw ex;
            }
            if (!acquired) {
                throw new IllegalStateException("Could not lock notification " + requestNo);
            }
            try {
                return delivery.getAsBoolean();
            } finally {
                try {
                    if (!execute(session, "SELECT RELEASE_LOCK(" + LOCK_NAME + ")", requestNo)) {
                        sessions.evictConnection(session);
                        log.warn("Notification lock was lost for {}", requestNo);
                    }
                } catch (SQLException ex) {
                    sessions.evictConnection(session);
                    log.warn("Could not release notification lock for {}", requestNo, ex);
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Notification lock session failed for " + requestNo, ex);
        }
    }

    private static boolean execute(Connection session, String sql, String requestNo) throws SQLException {
        try (var statement = session.prepareStatement(sql)) {
            statement.setString(1, requestNo);
            try (var result = statement.executeQuery()) {
                return result.next() && result.getInt(1) == 1;
            }
        }
    }

    @PreDestroy
    void close() {
        sessions.close();
    }
}
