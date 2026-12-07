package com.acme.orders;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;

public class OrderListDao {
    private final DataSource dataSource;

    public OrderListDao(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public List<Long> listIds(long customerId) throws SQLException {
        String sql = "SELECT id FROM orders WHERE customer_id = ? ORDER BY id";
        List<Long> ids = new ArrayList<>();
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, customerId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ids.add(rs.getLong(1));
                }
            }
        }
        return ids;
    }
}
