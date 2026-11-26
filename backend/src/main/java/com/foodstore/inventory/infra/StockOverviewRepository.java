package com.foodstore.inventory.infra;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** Per-variant stock summary for the admin inventory screen and low-stock alerts. */
@Repository
public class StockOverviewRepository {

    public record Row(UUID variantId, String sku, String variantName, UUID productId, String productName,
                      String productStatus, String variantStatus, int lowStockThreshold, int onHand, int reserved,
                      int sellable, int shortDated, int quarantined, LocalDate nextBestBefore, boolean lowStock) {
    }

    public record Result(List<Row> rows, long total) {
    }

    private final NamedParameterJdbcTemplate jdbc;

    public StockOverviewRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * @param sellableFrom earliest best-before date that may still be sold (today + minimum shelf life)
     * @param lowStockOnly only active variants of active products with sellable ≤ threshold
     */
    public Result find(String q, boolean lowStockOnly, LocalDate today, LocalDate sellableFrom, int page, int size) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("today", today)
                .addValue("sellableFrom", sellableFrom);
        StringBuilder where = new StringBuilder("p.status <> 'ARCHIVED'");
        if (q != null && !q.isBlank()) {
            params.addValue("q", "%" + q.strip().toLowerCase() + "%");
            where.append(" AND (lower(v.sku) LIKE :q OR lower(p.name) LIKE :q OR lower(v.name) LIKE :q)");
        }
        String having = lowStockOnly
                ? "HAVING v.status = 'ACTIVE' AND p.status = 'ACTIVE' AND coalesce(s.qty_available, 0) <= v.low_stock_threshold"
                : "";
        String base = """
                SELECT v.id AS variant_id, v.sku, v.name AS variant_name, p.id AS product_id, p.name AS product_name,
                       p.status AS product_status, v.status AS variant_status, v.low_stock_threshold,
                       coalesce(sum(b.qty_on_hand) FILTER (WHERE b.status IN ('ACTIVE', 'QUARANTINED')), 0) AS on_hand,
                       coalesce(sum(b.qty_reserved), 0) AS reserved,
                       coalesce(s.qty_available, 0) AS sellable,
                       coalesce(sum(b.qty_on_hand - b.qty_reserved) FILTER (WHERE b.status = 'ACTIVE'
                                AND b.best_before >= :today AND b.best_before < :sellableFrom), 0) AS short_dated,
                       coalesce(sum(b.qty_on_hand) FILTER (WHERE b.status = 'QUARANTINED'), 0) AS quarantined,
                       min(b.best_before) FILTER (WHERE b.status = 'ACTIVE' AND b.qty_on_hand > 0) AS next_best_before
                FROM product_variants v
                JOIN products p ON p.id = v.product_id
                LEFT JOIN inventory_batches b ON b.variant_id = v.id
                LEFT JOIN sellable_stock s ON s.variant_id = v.id
                WHERE %s
                GROUP BY v.id, p.id, s.qty_available
                %s
                """.formatted(where, having);
        Long total = jdbc.queryForObject("SELECT count(*) FROM (" + base + ") t", params, Long.class);
        params.addValue("limit", size).addValue("offset", (long) page * size);
        List<Row> rows = jdbc.query("SELECT * FROM (" + base + ") t ORDER BY "
                        + (lowStockOnly ? "t.sellable ASC, t.product_name, t.sku" : "t.product_name, t.sku")
                        + " LIMIT :limit OFFSET :offset", params,
                (rs, i) -> {
                    int sellable = rs.getInt("sellable");
                    int threshold = rs.getInt("low_stock_threshold");
                    return new Row(rs.getObject("variant_id", UUID.class), rs.getString("sku"),
                            rs.getString("variant_name"), rs.getObject("product_id", UUID.class),
                            rs.getString("product_name"), rs.getString("product_status"),
                            rs.getString("variant_status"), threshold, rs.getInt("on_hand"), rs.getInt("reserved"),
                            sellable, rs.getInt("short_dated"), rs.getInt("quarantined"),
                            rs.getObject("next_best_before", LocalDate.class), sellable <= threshold);
                });
        return new Result(rows, total == null ? 0 : total);
    }
}
