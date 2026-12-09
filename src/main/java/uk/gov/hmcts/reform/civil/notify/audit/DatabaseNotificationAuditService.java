package uk.gov.hmcts.reform.civil.notify.audit;

import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Slf4j
@Service
@ConditionalOnExpression("${testing.support.enabled:false}")
public class DatabaseNotificationAuditService implements NotificationAuditService {

    private static final String SELECT_SQL = """
        SELECT template_id, recipient_email, reference,
               notification_id, sent_at
        FROM dbs.notification_audit
        WHERE sent_at >= ?
        """;

    private static final RowMapper<NotificationAuditEntry> ROW_MAPPER =
        (rs, rowNum) -> new NotificationAuditEntry(
            rs.getString("template_id"),
            rs.getString("recipient_email"),
            rs.getString("reference"),
            rs.getString("notification_id"),
            rs.getTimestamp("sent_at").toInstant()
        );

    private final JdbcTemplate jdbcTemplate;
    private final long retentionHours;

    public DatabaseNotificationAuditService(
        JdbcTemplate jdbcTemplate,
        @Value("${testing.support.notifications.retention-hours:24}")
        long retentionHours
    ) {
        if (retentionHours <= 0) {
            throw new IllegalArgumentException(
                "Notification audit retention must be positive");
        }
        this.jdbcTemplate = jdbcTemplate;
        this.retentionHours = retentionHours;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(String templateId, String recipientEmail,
                       String reference, String notificationId) {
        jdbcTemplate.update(
            """
            INSERT INTO dbs.notification_audit
                (template_id, recipient_email, reference,
                 notification_id, sent_at)
            VALUES (?, ?, ?, ?, ?)
            """,
            templateId,
            recipientEmail,
            reference,
            notificationId,
            Timestamp.from(Instant.now())
        );
    }

    @Override
    public List<NotificationAuditEntry> query(String referenceContains) {
        Timestamp cutoff = retentionCutoff();

        if (referenceContains == null || referenceContains.isBlank()) {
            return List.copyOf(jdbcTemplate.query(
                SELECT_SQL + " ORDER BY id",
                ROW_MAPPER,
                cutoff
            ));
        }

        return List.copyOf(jdbcTemplate.query(
            SELECT_SQL + " AND strpos(reference, ?) > 0 ORDER BY id",
            ROW_MAPPER,
            cutoff,
            referenceContains
        ));
    }

    @Override
    public void clear() {
        jdbcTemplate.update("DELETE FROM dbs.notification_audit");
    }

    @Scheduled(cron = "${testing.support.notifications.cleanup-cron:0 */15 * * * *}")
    @SchedulerLock(
        name = "NotificationAuditService_cleanup",
        lockAtMostFor = "${scheduler.lockAtMostFor}",
        lockAtLeastFor = "${scheduler.lockAtLeastFor}"
    )
    public void cleanupExpiredRecords() {
        int deleted = jdbcTemplate.update(
            "DELETE FROM dbs.notification_audit WHERE sent_at < ?",
            retentionCutoff()
        );

        if (deleted > 0) {
            log.info("Removed {} expired notification audit records", deleted);
        }
    }

    private Timestamp retentionCutoff() {
        return Timestamp.from(
            Instant.now().minus(retentionHours, ChronoUnit.HOURS)
        );
    }
}
