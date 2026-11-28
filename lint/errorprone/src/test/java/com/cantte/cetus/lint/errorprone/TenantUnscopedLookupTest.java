package com.cantte.cetus.lint.errorprone;

import com.google.errorprone.CompilationTestHelper;
import org.junit.jupiter.api.Test;

class TenantUnscopedLookupTest {

    private final CompilationTestHelper compilation = CompilationTestHelper.newInstance(
                    TenantUnscopedLookup.class, getClass())
            .setArgs("-XepOpt:TenantUnscopedLookup:CrossTenantPackages=com.example.admin")
            .addSourceLines(
                    "TenantScoped.java",
                    "package com.cantte.cetus.persistence;",
                    "public @interface TenantScoped { String via() default \"\"; }")
            .addSourceLines(
                    "PanacheEntityBase.java",
                    "package io.quarkus.hibernate.orm.panache;",
                    "public abstract class PanacheEntityBase {",
                    "  public static <T> T findById(Object id) { return null; }",
                    "  public static <T> java.util.Optional<T> findByIdOptional(Object id) { return null; }",
                    "  public static <T> java.util.List<T> listAll() { return null; }",
                    "  public static long count() { return 0; }",
                    "  public static long count(String query, Object... params) { return 0; }",
                    "  public static <T> java.util.List<T> list(String query, Object... params) { return null; }",
                    "}")
            .addSourceLines(
                    "EntityManager.java",
                    "package jakarta.persistence;",
                    "public interface EntityManager { <T> T find(Class<T> type, Object id); }")
            .addSourceLines(
                    "Entities.java",
                    "package com.example.entity;",
                    "import com.cantte.cetus.persistence.TenantScoped;",
                    "import io.quarkus.hibernate.orm.panache.PanacheEntityBase;",
                    "public class Entities {",
                    "  @TenantScoped public static class Document extends PanacheEntityBase {}",
                    "  @TenantScoped(via = \"document\") public static class Delivery extends PanacheEntityBase {}",
                    "  public static class Plan extends PanacheEntityBase {}",
                    "}");

    @Test
    void flagsLookupsWithoutTheAccount() {
        compilation
                .addSourceLines(
                        "Resource.java",
                        "package com.example.console;",
                        "import com.example.entity.Entities.Delivery;",
                        "import com.example.entity.Entities.Document;",
                        "import jakarta.persistence.EntityManager;",
                        "class Resource {",
                        "  void load(Object id, EntityManager em) {",
                        "    // BUG: Diagnostic contains: use its findForAccount(accountId, id)",
                        "    Document.findById(id);",
                        "    // BUG: Diagnostic contains: TenantUnscopedLookup",
                        "    Document.<Document>findByIdOptional(id);",
                        "    // BUG: Diagnostic contains: TenantUnscopedLookup",
                        "    Document.listAll();",
                        "    // BUG: Diagnostic contains: TenantUnscopedLookup",
                        "    Document.count();",
                        "    // BUG: Diagnostic contains: load it through its document",
                        "    Delivery.findById(id);",
                        "    // BUG: Diagnostic contains: TenantUnscopedLookup",
                        "    em.find(Document.class, id);",
                        "  }",
                        "}")
                .doTest();
    }

    @Test
    void leavesScopedQueriesGlobalEntitiesAndCrossTenantPackagesAlone() {
        compilation
                .addSourceLines(
                        "Resource.java",
                        "package com.example.console;",
                        "import com.example.entity.Entities.Document;",
                        "import com.example.entity.Entities.Plan;",
                        "import jakarta.persistence.EntityManager;",
                        "class Resource {",
                        "  void load(Object id, Object account, EntityManager em) {",
                        "    Document.list(\"id = ?1 and accountId = ?2\", id, account);",
                        "    Document.count(\"accountId\", account);",
                        "    Plan.findById(id);",
                        "    Plan.listAll();",
                        "    em.find(Plan.class, id);",
                        "  }",
                        "}")
                .addSourceLines(
                        "AdminResource.java",
                        "package com.example.admin.accounts;",
                        "import com.example.entity.Entities.Document;",
                        "class AdminResource {",
                        "  Object load(Object id) { return Document.findById(id); }",
                        "}")
                .doTest();
    }
}
