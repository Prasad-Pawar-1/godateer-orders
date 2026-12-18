package com.godateer.godateer_orders;

import java.util.List;

import liquibase.exception.LiquibaseException;
import liquibase.integration.spring.SpringLiquibase;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@EnabledIfEnvironmentVariable(named = "MIGRATION_TEST_DB_URL",
        matches = "jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/godateer_migration_test_[a-f0-9]{32}")
class LiquibaseBaselineTests {
    private final DriverManagerDataSource dataSource = new DriverManagerDataSource(
            System.getenv("MIGRATION_TEST_DB_URL"), System.getenv("REGISTRATION_TEST_DB_USER"),
            System.getenv().getOrDefault("REGISTRATION_TEST_DB_PASSWORD", ""));
    private final JdbcClient jdbc = JdbcClient.create(dataSource);

    @Test
    void refusesPartialAndDriftedSchemasThenBaselinesWithoutChangingData() throws Exception {
        Flyway.configure().dataSource(dataSource).defaultSchema("public").target("1").load().migrate();
        assertThatThrownBy(this::update).isInstanceOf(LiquibaseException.class)
                .hasStackTraceContaining("Flyway history exists but the V1/V2 tables are incomplete");
        assertThat(schemaChanges()).isEmpty();

        Flyway.configure().dataSource(dataSource).defaultSchema("public").load().migrate();
        long accountId = jdbc.sql("""
                INSERT INTO public.customer_accounts (name, email, normalized_email, password_hash, role)
                VALUES ('Legacy Customer', 'Legacy@example.test', 'legacy@example.test', 'fixture-hash', 'CUSTOMER')
                RETURNING id
                """).query(Long.class).single();
        jdbc.sql("""
                INSERT INTO public.email_verification_tokens (account_id, token_hash, expires_at)
                VALUES (:id, decode(repeat('ab', 32), 'hex'), TIMESTAMPTZ '2030-01-01 12:00:00+00')
                """).param("id", accountId).update();
        var before = jdbc.sql("""
                SELECT account.*, token.token_hash, token.expires_at
                FROM public.customer_accounts account JOIN public.email_verification_tokens token
                     ON account.id = token.account_id
                WHERE account.id = :id
                """).param("id", accountId);
        var legacyRow = before.query().singleRow();

        jdbc.sql("ALTER TABLE public.customer_accounts DROP CONSTRAINT uq_customer_accounts_normalized_email").update();
        assertThatThrownBy(this::update).isInstanceOf(LiquibaseException.class)
                .hasStackTraceContaining("V1/V2 primary, unique, foreign or check constraints differ");
        assertThat(schemaChanges()).isEmpty();
        jdbc.sql("""
                ALTER TABLE public.customer_accounts ADD CONSTRAINT uq_customer_accounts_normalized_email
                UNIQUE (normalized_email)
                """).update();

        update();
        assertThat(schemaChanges()).containsExactly("MARK_RAN", "MARK_RAN");
        assertThat(before.query().singleRow()).usingRecursiveComparison().isEqualTo(legacyRow);
        assertThat(jdbc.sql("SELECT count(*) FROM public.flyway_schema_history").query(Long.class).single())
                .isEqualTo(2);
        long nextId = jdbc.sql("""
                INSERT INTO public.customer_accounts (name, email, normalized_email, password_hash, role)
                VALUES ('New Customer', 'new@example.test', 'new@example.test', 'fixture-hash', 'CUSTOMER')
                RETURNING id
                """).query(Long.class).single();
        assertThat(nextId).isGreaterThan(accountId);

        update();
        assertThat(schemaChanges()).containsExactly("MARK_RAN", "MARK_RAN");
    }

    private List<String> schemaChanges() {
        return jdbc.sql("""
                SELECT exectype FROM public.databasechangelog WHERE id IN
                    ('create-customer-accounts', 'create-email-verification-tokens') ORDER BY orderexecuted
                """).query(String.class).list();
    }

    private void update() throws LiquibaseException {
        var liquibase = new SpringLiquibase();
        liquibase.setDataSource(dataSource);
        liquibase.setDefaultSchema("public");
        liquibase.setResourceLoader(new DefaultResourceLoader());
        liquibase.setChangeLog("classpath:/db/changelog/db.changelog-master.xml");
        liquibase.afterPropertiesSet();
    }
}
