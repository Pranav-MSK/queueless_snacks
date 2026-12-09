package com.canteen.util;

import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;

/**
 * Provides JDBC connections from the configured Spring Boot DataSource (HikariCP + MariaDB).
 */
@Component
public class DbConnectionUtil {

    private final DataSource dataSource;

    public DbConnectionUtil(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public Connection getConnection() throws SQLException {
        return dataSource.getConnection();
    }
}
