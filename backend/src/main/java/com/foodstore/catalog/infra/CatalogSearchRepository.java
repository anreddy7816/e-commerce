package com.foodstore.catalog.infra;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Storefront listing/search in SQL: PostgreSQL full-text search with trigram fallback for typos,
 * price/stock filters and stable sorting. Stock comes from the {@code sellable_stock} view, which is the
 * inventory module's published read contract.
 */
@Repository
public class CatalogSearchRepository {

    public enum Sort { RELEVANCE, PRICE_ASC, PRICE_DESC, NEWEST, RATING }

    public record Criteria(String q, Collection<UUID> categoryIds, BigDecimal minPrice, BigDecimal maxPrice,
                           boolean inStockOnly, String vegMark, Sort sort, int page, int size) {
    }

    public record Row(UUID id, String slug, String name, String shortDescription, String vegMark,
                      BigDecimal priceFrom, BigDecimal mrpFrom, boolean inStock, BigDecimal avgRating,
                      int reviewCount, String imageKey, int variantCount) {
    }

    public record Result(List<Row> rows, long total) {
    }

    private final NamedParameterJdbcTemplate jdbc;

    public CatalogSearchRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Result search(Criteria c) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        StringBuilder where = new StringBuilder("p.status = 'ACTIVE'");
        boolean hasQuery = c.q() != null && !c.q().isBlank();
        if (hasQuery) {
            params.addValue("q", c.q().strip());
            where.append(" AND (p.search_vector @@ websearch_to_tsquery('english', :q)"
                    + " OR word_similarity(:q, p.name) > 0.4)");
        }
        if (c.categoryIds() != null && !c.categoryIds().isEmpty()) {
            params.addValue("categoryIds", c.categoryIds());
            where.append(" AND p.category_id IN (:categoryIds)");
        }
        if (c.vegMark() != null) {
            params.addValue("vegMark", c.vegMark());
            where.append(" AND p.veg_mark = :vegMark");
        }

        List<String> having = new ArrayList<>();
        if (c.minPrice() != null) {
            params.addValue("minPrice", c.minPrice());
            having.add("min(v.price) >= :minPrice");
        }
        if (c.maxPrice() != null) {
            params.addValue("maxPrice", c.maxPrice());
            having.add("min(v.price) <= :maxPrice");
        }
        if (c.inStockOnly()) {
            having.add("bool_or(coalesce(s.qty_available, 0) > 0)");
        }

        String base = """
                SELECT p.id, p.slug, p.name, p.short_description, p.veg_mark, p.avg_rating, p.review_count,
                       p.created_at, p.featured,
                       min(v.price) AS price_from,
                       (array_agg(v.mrp ORDER BY v.price, v.sort_order))[1] AS mrp_from,
                       bool_or(coalesce(s.qty_available, 0) > 0) AS in_stock,
                       count(v.id) AS variant_count,
                       %s AS search_rank
                FROM products p
                JOIN product_variants v ON v.product_id = p.id AND v.status = 'ACTIVE'
                LEFT JOIN sellable_stock s ON s.variant_id = v.id
                WHERE %s
                GROUP BY p.id
                %s
                """.formatted(
                hasQuery ? "max(ts_rank(p.search_vector, websearch_to_tsquery('english', :q)) "
                        + "+ word_similarity(:q, p.name))" : "0",
                where,
                having.isEmpty() ? "" : "HAVING " + String.join(" AND ", having));

        Long total = jdbc.queryForObject("SELECT count(*) FROM (" + base + ") t", params, Long.class);

        params.addValue("limit", c.size());
        params.addValue("offset", (long) c.page() * c.size());
        String sql = "SELECT t.*, (SELECT i.thumb_key FROM product_images i WHERE i.product_id = t.id "
                + "ORDER BY i.sort_order, i.created_at LIMIT 1) AS image_key FROM (" + base + ") t "
                + "ORDER BY " + orderBy(c.sort(), hasQuery) + " LIMIT :limit OFFSET :offset";

        List<Row> rows = jdbc.query(sql, params, (rs, i) -> new Row(
                rs.getObject("id", UUID.class),
                rs.getString("slug"),
                rs.getString("name"),
                rs.getString("short_description"),
                rs.getString("veg_mark"),
                rs.getBigDecimal("price_from"),
                rs.getBigDecimal("mrp_from"),
                rs.getBoolean("in_stock"),
                rs.getBigDecimal("avg_rating"),
                rs.getInt("review_count"),
                rs.getString("image_key"),
                rs.getInt("variant_count")));
        return new Result(rows, total == null ? 0 : total);
    }

    /** Sellable units per variant, from the inventory module's {@code sellable_stock} view. */
    public Map<UUID, Integer> availability(Collection<UUID> variantIds) {
        Map<UUID, Integer> result = new HashMap<>();
        if (variantIds.isEmpty()) {
            return result;
        }
        jdbc.query("SELECT variant_id, qty_available FROM sellable_stock WHERE variant_id IN (:ids)",
                new MapSqlParameterSource("ids", variantIds),
                rs -> {
                    result.put(rs.getObject("variant_id", UUID.class), rs.getInt("qty_available"));
                });
        return result;
    }

    private static String orderBy(Sort sort, boolean hasQuery) {
        // in-stock products first, then the requested order; id as final tie-breaker for stable paging
        String inStockFirst = "t.in_stock DESC, ";
        return switch (sort == null ? Sort.RELEVANCE : sort) {
            case PRICE_ASC -> inStockFirst + "t.price_from ASC, t.id";
            case PRICE_DESC -> inStockFirst + "t.price_from DESC, t.id";
            case NEWEST -> "t.created_at DESC, t.id";
            case RATING -> inStockFirst + "t.avg_rating DESC NULLS LAST, t.review_count DESC, t.id";
            case RELEVANCE -> hasQuery
                    ? inStockFirst + "t.search_rank DESC, t.id"
                    : inStockFirst + "t.featured DESC, t.created_at DESC, t.id";
        };
    }
}
