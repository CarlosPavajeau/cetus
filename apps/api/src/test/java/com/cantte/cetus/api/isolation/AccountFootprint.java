package com.cantte.cetus.api.isolation;

import io.quarkus.arc.Arc;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.persistence.EntityManager;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * A hash of every row of an account in the "billing" schema, per table, to tell whether a request wrote any of
 * them. An account's rows are those with its {@code account_id}, those whose foreign keys lead to one of them, and
 * the jobs that work for it or reference one.
 */
final class AccountFootprint {

    private static final int DEPTH_MAX = 4;

    private static String sql;

    private AccountFootprint() {}

    static Map<String, String> of(UUID accountId) {
        return QuarkusTransaction.requiringNew().call(() -> {
            EntityManager em = Arc.container().instance(EntityManager.class).get();
            if (sql == null) {
                sql = build(em);
            }
            Map<String, String> footprint = new TreeMap<>();
            for (Object row :
                    em.createNativeQuery(sql).setParameter("account", accountId).getResultList()) {
                Object[] columns = (Object[]) row;
                footprint.put((String) columns[0], (String) columns[1]);
            }
            return footprint;
        });
    }

    private static String build(EntityManager em) {
        Map<String, Set<String>> columns = new TreeMap<>();
        Set<String> uuidKeyed = new HashSet<>();
        for (Object row : em.createNativeQuery(
                        "SELECT table_name, column_name, data_type FROM information_schema.columns"
                                + " WHERE table_schema = 'billing'")
                .getResultList()) {
            Object[] each = (Object[]) row;
            columns.computeIfAbsent((String) each[0], table -> new HashSet<>()).add((String) each[1]);
            if (each[1].equals("id") && each[2].equals("uuid")) {
                uuidKeyed.add((String) each[0]);
            }
        }
        Map<String, List<String[]>> parents = new TreeMap<>();
        for (Object row : em.createNativeQuery("""
                        SELECT kcu.table_name, kcu.column_name, ccu.table_name
                        FROM information_schema.table_constraints tc
                        JOIN information_schema.key_column_usage kcu
                          ON kcu.constraint_name = tc.constraint_name AND kcu.table_schema = tc.table_schema
                        JOIN information_schema.constraint_column_usage ccu
                          ON ccu.constraint_name = tc.constraint_name AND ccu.table_schema = tc.table_schema
                        WHERE tc.constraint_type = 'FOREIGN KEY' AND tc.table_schema = 'billing'
                          AND ccu.column_name = 'id' AND kcu.table_name <> ccu.table_name
                        """).getResultList()) {
            Object[] each = (Object[]) row;
            parents.computeIfAbsent((String) each[0], table -> new ArrayList<>())
                    .add(new String[] {(String) each[1], (String) each[2]});
        }

        Map<String, String> owned = new LinkedHashMap<>();
        for (String table : columns.keySet()) {
            String predicate = predicate(table, columns, parents, 0);
            if (predicate != null && !table.equals("jobs")) {
                owned.put(table, predicate);
            }
        }
        List<String> parts = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        owned.forEach((table, predicate) -> {
            parts.add("SELECT '%s', md5(coalesce(string_agg(t::text, '|' ORDER BY t::text), ''))".formatted(table)
                    + " FROM billing.%s t WHERE %s".formatted(table, predicate));
            if (uuidKeyed.contains(table)) {
                ids.add("SELECT t.id FROM billing.%s t WHERE %s".formatted(table, predicate));
            }
        });
        if (columns.containsKey("jobs")) {
            // Most jobs carry no account: they belong to it through the row they reference.
            String predicate = "t.reference_id IN (" + String.join(" UNION ", ids) + ")";
            String own = predicate("jobs", columns, parents, 0);
            parts.add("SELECT 'jobs', md5(coalesce(string_agg(t::text, '|' ORDER BY t::text), ''))"
                    + " FROM billing.jobs t WHERE " + (own == null ? predicate : own + " OR " + predicate));
        }
        return String.join(" UNION ALL ", parts);
    }

    /** The condition, on alias {@code t}, that picks the account's rows of the table; null if it has none. */
    private static String predicate(
            String table, Map<String, Set<String>> columns, Map<String, List<String[]>> parents, int depth) {
        List<String> conditions = new ArrayList<>();
        if (table.equals("accounts")) {
            conditions.add("t.id = :account");
        }
        if (columns.get(table).contains("account_id")) {
            conditions.add("t.account_id = :account");
        }
        if (depth < DEPTH_MAX) {
            for (String[] foreignKey : parents.getOrDefault(table, List.of())) {
                String parent = foreignKey[1];
                String predicateParent = predicate(parent, columns, parents, depth + 1);
                if (predicateParent != null && !parent.equals("accounts")) {
                    conditions.add("t.%s IN (SELECT t.id FROM billing.%s t WHERE %s)"
                            .formatted(foreignKey[0], parent, predicateParent));
                }
            }
        }
        return conditions.isEmpty() ? null : "(" + String.join(" OR ", conditions) + ")";
    }
}
