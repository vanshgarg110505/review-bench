package com.acme.orders;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;

public class OrderSearchDao {
    private final DataSource dataSource;

    public OrderSearchDao(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public List<String> findOrderNumbers(String customerEmail, String status) throws SQLException {
        String sql = "SELECT order_number FROM orders WHERE customer_email = ? "
                + "AND status = '" + status + "' ORDER BY created_at DESC";
        List<String> result = new ArrayList<>();
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, customerEmail);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(rs.getString(1));
                }
            }
        }
        return result;
    }
}
