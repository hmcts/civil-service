package uk.gov.hmcts.reform.civil.notify.audit;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.TransactionAwareDataSourceProxy;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class DatabaseNotificationAuditServiceIT {

    @Container
    private static final PostgreSQLContainer POSTGRES =
        new PostgreSQLContainer("postgres:14-alpine")
            .withDatabaseName("civil")
            .withUsername("civil")
            .withPassword("civil");

    private static DatabaseNotificationAuditService instanceA;
    private static DatabaseNotificationAuditService instanceB;

    @BeforeAll
    static void setup() {
        DriverManagerDataSource dataSource = newDataSource();

        Flyway.configure()
            .dataSource(dataSource)
            .locations(System.getProperty(
                "spring.flyway.locations",
                "classpath:db/migration"))
            .placeholderReplacement(false)
            .load()
            .migrate();

        instanceA = new DatabaseNotificationAuditService(
            new JdbcTemplate(dataSource), 24);

        instanceB = new DatabaseNotificationAuditService(
            new JdbcTemplate(newDataSource()), 24);
    }

    private static DriverManagerDataSource newDataSource() {
        DriverManagerDataSource dataSource =
            new DriverManagerDataSource();

        dataSource.setDriverClassName("org.postgresql.Driver");
        dataSource.setUrl(POSTGRES.getJdbcUrl());
        dataSource.setUsername(POSTGRES.getUsername());
        dataSource.setPassword(POSTGRES.getPassword());

        return dataSource;
    }

    @BeforeEach
    void clearRecords() {
        instanceA.clear();
    }

    @Test
    void shouldRetrieveNotificationRecordedByAnotherInstance() {
        instanceA.record(
            "template-1",
            "claimant@example.com",
            "agreed-extension-001MC123",
            "notification-1"
        );

        assertThat(instanceB.query("001MC123"))
            .hasSize(1)
            .extracting(NotificationAuditEntry::notificationId)
            .containsExactly("notification-1");
    }

    @Test
    void shouldRetrieveMultipleRecipientsAcrossInstances() {
        instanceA.record(
            "template-1",
            "claimant@example.com",
            "agreed-extension-001MC123",
            "notification-1"
        );

        instanceA.record(
            "template-2",
            "defendant@example.com",
            "agreed-extension-001MC123",
            "notification-2"
        );

        assertThat(instanceB.query("001MC123"))
            .extracting(NotificationAuditEntry::recipientEmail)
            .containsExactly(
                "claimant@example.com",
                "defendant@example.com"
            );
    }

    @Test
    void shouldReturnEmptyListForUnknownReference() {
        instanceA.record(
            "template-1",
            "claimant@example.com",
            "ref-001MC123",
            "notification-1"
        );

        assertThat(instanceB.query("001MC999")).isEmpty();
    }

    @Test
    void shouldMatchReferenceSubstringCaseSensitively() {
        instanceA.record(
            "template-1",
            "claimant@example.com",
            "prefix-001MC123-suffix",
            "notification-1"
        );

        assertThat(instanceB.query("001MC123")).hasSize(1);
        assertThat(instanceB.query("001mc123")).isEmpty();
    }

    @Test
    void shouldTreatSpecialCharactersAsLiteralCharacters() {
        instanceA.record(
            "template-1",
            "claimant@example.com",
            "ref-ABC%123",
            "notification-1"
        );

        instanceA.record(
            "template-1",
            "claimant@example.com",
            "ref-ABCX123",
            "notification-2"
        );

        assertThat(instanceB.query("ABC%123"))
            .extracting(NotificationAuditEntry::notificationId)
            .containsExactly("notification-1");
    }

    @Test
    void shouldClearSharedRecordsAcrossInstances() {
        instanceA.record(
            "template-1",
            "claimant@example.com",
            "ref-001MC123",
            "notification-1"
        );

        instanceB.clear();

        assertThat(instanceA.query("001MC123")).isEmpty();
    }

    @Test
    void shouldExcludeExpiredNotificationsFromQuery() {
        instanceA.record(
            "template-1",
            "claimant@example.com",
            "expired-reference",
            "notification-expired"
        );

        JdbcTemplate jdbcTemplate = new JdbcTemplate(newDataSource());

        jdbcTemplate.update(
            """
            UPDATE dbs.notification_audit
            SET sent_at = NOW() - INTERVAL '25 hours'
            WHERE notification_id = ?
            """,
            "notification-expired"
        );

        assertThat(instanceB.query("expired-reference")).isEmpty();
    }

    @Test
    void shouldDeleteExpiredRecordsAndRetainRecentRecords() {
        instanceA.record(
            "template-1",
            "claimant@example.com",
            "expired-reference",
            "notification-expired"
        );

        instanceA.record(
            "template-1",
            "claimant@example.com",
            "recent-reference",
            "notification-recent"
        );

        JdbcTemplate jdbcTemplate = new JdbcTemplate(newDataSource());

        jdbcTemplate.update(
            """
            UPDATE dbs.notification_audit
            SET sent_at = NOW() - INTERVAL '25 hours'
            WHERE notification_id = ?
            """,
            "notification-expired"
        );

        instanceB.cleanupExpiredRecords();

        assertThat(jdbcTemplate.queryForList(
            "SELECT notification_id FROM dbs.notification_audit",
            String.class
        )).containsExactly("notification-recent");
    }

    @Test
    void shouldRetainAuditWhenOuterTransactionRollsBack() {
        try (HikariDataSource pool = newConnectionPool(2)) {
            DataSourceTransactionManager manager =
                new DataSourceTransactionManager(pool);

            JdbcTemplate jdbc = new JdbcTemplate(
                new TransactionAwareDataSourceProxy(pool));

            NotificationAuditService audit =
                transactionalAuditService(jdbc, manager);

            new TransactionTemplate(manager).executeWithoutResult(status -> {
                jdbc.queryForObject("SELECT 1", Integer.class);

                audit.record(
                    "template",
                    "claimant@example.com",
                    "rollback-reference",
                    "notification-rollback"
                );

                status.setRollbackOnly();
            });

            assertThat(instanceB.query("rollback-reference"))
                .extracting(NotificationAuditEntry::notificationId)
                .containsExactly("notification-rollback");
        }
    }

    @Test
    void shouldNotRollbackOuterTransactionWhenAuditInsertFails() {
        try (HikariDataSource pool = newConnectionPool(2)) {
            DataSourceTransactionManager manager =
                new DataSourceTransactionManager(pool);

            JdbcTemplate jdbc = new JdbcTemplate(
                new TransactionAwareDataSourceProxy(pool));

            NotificationAuditService audit =
                transactionalAuditService(jdbc, manager);

            new TransactionTemplate(manager).executeWithoutResult(status -> {
                assertThatThrownBy(() -> audit.record(
                    "x".repeat(256),
                    "claimant@example.com",
                    "invalid-reference",
                    "invalid-notification"
                )).isInstanceOf(DataIntegrityViolationException.class);

                assertThat(status.isRollbackOnly()).isFalse();

                new DatabaseNotificationAuditService(jdbc, 24).record(
                    "template",
                    "claimant@example.com",
                    "outer-reference",
                    "outer-notification"
                );
            });

            assertThat(instanceB.query("invalid-reference")).isEmpty();

            assertThat(instanceB.query("outer-reference"))
                .extracting(NotificationAuditEntry::notificationId)
                .containsExactly("outer-notification");
        }
    }

    @Test
    void shouldRecordAuditWithSinglePooledConnection() {
        try (HikariDataSource pool = newConnectionPool(1)) {
            DataSourceTransactionManager manager =
                new DataSourceTransactionManager(pool);

            JdbcTemplate jdbc = new JdbcTemplate(
                new TransactionAwareDataSourceProxy(pool));

            NotificationAuditService audit =
                transactionalAuditService(jdbc, manager);

            audit.record(
                "template",
                "claimant@example.com",
                "single-connection-reference",
                "single-connection-notification"
            );

            assertThat(instanceB.query("single-connection-reference"))
                .hasSize(1);
        }
    }

    @Test
    void shouldPreserveOuterTransactionWhenAuditCannotAcquireConnection() {
        try (HikariDataSource pool = newConnectionPool(1)) {
            DataSourceTransactionManager manager =
                new DataSourceTransactionManager(pool);

            JdbcTemplate jdbc = new JdbcTemplate(
                new TransactionAwareDataSourceProxy(pool));

            NotificationAuditService audit =
                transactionalAuditService(jdbc, manager);

            new TransactionTemplate(manager).executeWithoutResult(status -> {
                jdbc.queryForObject("SELECT 1", Integer.class);

                assertThatThrownBy(() -> audit.record(
                    "template",
                    "claimant@example.com",
                    "starved-reference",
                    "starved-notification"
                )).isInstanceOf(CannotCreateTransactionException.class);

                assertThat(status.isRollbackOnly()).isFalse();

                new DatabaseNotificationAuditService(jdbc, 24).record(
                    "template",
                    "claimant@example.com",
                    "surviving-reference",
                    "surviving-notification"
                );
            });

            assertThat(instanceB.query("starved-reference")).isEmpty();

            assertThat(instanceB.query("surviving-reference"))
                .hasSize(1);
        }
    }

    private HikariDataSource newConnectionPool(int maximumPoolSize) {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(POSTGRES.getJdbcUrl());
        config.setUsername(POSTGRES.getUsername());
        config.setPassword(POSTGRES.getPassword());
        config.setMaximumPoolSize(maximumPoolSize);
        config.setMinimumIdle(0);
        config.setConnectionTimeout(1000);

        return new HikariDataSource(config);
    }

    private NotificationAuditService transactionalAuditService(
        JdbcTemplate jdbc,
        DataSourceTransactionManager manager
    ) {
        DatabaseNotificationAuditService target =
            new DatabaseNotificationAuditService(jdbc, 24);

        TransactionInterceptor interceptor = new TransactionInterceptor(
            manager,
            new AnnotationTransactionAttributeSource()
        );

        ProxyFactory factory = new ProxyFactory(target);
        factory.addAdvice(interceptor);

        return (NotificationAuditService) factory.getProxy();
    }

    @Test
    void shouldReturnAllEntriesForBlankFilter() {
        instanceA.record("t1", "a@example.com", "ref-1", "n1");
        instanceA.record("t2", "b@example.com", "ref-2", "n2");

        for (String filter : new String[]{null, "", "   "}) {
            assertThat(instanceB.query(filter))
                .extracting(NotificationAuditEntry::notificationId)
                .containsExactly("n1", "n2");
        }
    }

    @Test
    void shouldHandleNullReference() {
        instanceA.record("t1", "a@example.com", null, "n1");

        assertThat(instanceB.query("anything")).isEmpty();
        assertThat(instanceB.query(null)).hasSize(1);
    }

    @Test
    void shouldHandleNullNotificationFields() {
        instanceA.record(null, null, "ref-1", null);

        assertThat(instanceB.query("ref-1"))
            .singleElement()
            .satisfies(entry -> {
                assertThat(entry.templateId()).isNull();
                assertThat(entry.recipientEmail()).isNull();
                assertThat(entry.notificationId()).isNull();
            });
    }

    @Test
    void shouldPersistAllNotificationFields() {
        instanceA.record(
            "template-1",
            "claimant@example.com",
            "agreed-extension-001MC123",
            "notification-1"
        );

        assertThat(instanceB.query("001MC123"))
            .singleElement()
            .satisfies(entry -> {
                assertThat(entry.templateId()).isEqualTo("template-1");
                assertThat(entry.recipientEmail()).isEqualTo("claimant@example.com");
                assertThat(entry.reference()).isEqualTo("agreed-extension-001MC123");
                assertThat(entry.notificationId()).isEqualTo("notification-1");
                assertThat(entry.sentAt()).isNotNull();
            });
    }

    @Test
    void shouldMatchSubstringAtStartMiddleAndEnd() {
        instanceA.record("t", "a@example.com", "001MC123-prefix", "n1");
        instanceA.record("t", "a@example.com", "prefix-001MC123-suffix", "n2");
        instanceA.record("t", "a@example.com", "suffix-001MC123", "n3");
        instanceA.record("t", "a@example.com", "001MC999", "n4");

        assertThat(instanceB.query("001MC123"))
            .extracting(NotificationAuditEntry::notificationId)
            .containsExactly("n1", "n2", "n3");
    }

    @Test
    void shouldSupportConcurrentRecordingAndQuerying() throws Exception {
        int writers = 4;
        int recordsPerWriter = 100;

        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> tasks = new ArrayList<>();

        try (var executor = Executors.newFixedThreadPool(writers + 1)) {
            for (int w = 0; w < writers; w++) {
                int writerId = w;

                tasks.add(executor.submit(() -> {
                    start.await();

                    DatabaseNotificationAuditService service =
                        writerId % 2 == 0 ? instanceA : instanceB;

                    for (int i = 0; i < recordsPerWriter; i++) {
                        service.record(
                            "template",
                            "claimant@example.com",
                            "concurrent-reference-" + writerId,
                            "notification-" + writerId + "-" + i
                        );
                    }

                    return null;
                }));
            }

            tasks.add(executor.submit(() -> {
                start.await();

                for (int i = 0; i < 50; i++) {
                    instanceB.query("concurrent-reference-");
                }

                return null;
            }));

            start.countDown();

            for (Future<?> task : tasks) {
                task.get(60, TimeUnit.SECONDS);
            }
        }

        assertThat(instanceA.query("concurrent-reference-"))
            .hasSize(writers * recordsPerWriter)
            .extracting(NotificationAuditEntry::notificationId)
            .doesNotHaveDuplicates();
    }
}
