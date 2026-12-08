package com.safewalk.moderation;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 신고 저장 뒤 별도 스레드 1개에서 사전 검수를 돌려 report_moderation에 기록한다.
 *
 * <ul>
 *   <li>꺼져 있으면(safewalk.moderation.enabled=false) 아무것도 하지 않는다: 외부 호출 0, DB 쓰기 0.</li>
 *   <li>정규식으로 개인정보를 먼저 찾아 가리고, LLM에는 가린 본문만 보낸다. 좌표는 보내지 않는다.</li>
 *   <li>LLM 실패·타임아웃·응답 오류는 FAILED로 남기고, 신고 저장 응답에는 영향을 주지 않는다.</li>
 *   <li>신고 status는 절대 바꾸지 않는다. 검토자가 참고할 값만 쌓는다.</li>
 *   <li>신고 본문·프롬프트·모델 응답 원문은 로그에 남기지 않는다.</li>
 * </ul>
 */
@Service
public class ReportModerationService {

    private static final Logger log = LoggerFactory.getLogger(ReportModerationService.class);

    private final ReportModerator moderator;
    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final Executor executor;
    private final ThreadPoolExecutor ownedPool;

    @Autowired
    public ReportModerationService(ReportModerator moderator, NamedParameterJdbcTemplate jdbcTemplate,
                                   ModerationProperties properties) {
        this(moderator, jdbcTemplate, moderator.enabled() ? newPool(properties.queueCapacity()) : null);
    }

    private ReportModerationService(ReportModerator moderator, NamedParameterJdbcTemplate jdbcTemplate,
                                    ThreadPoolExecutor pool) {
        this.moderator = moderator;
        this.jdbcTemplate = jdbcTemplate;
        this.ownedPool = pool;
        this.executor = pool != null ? pool : Runnable::run;
    }

    /** 테스트용: 실행기를 직접 넣는다 */
    ReportModerationService(ReportModerator moderator, NamedParameterJdbcTemplate jdbcTemplate, Executor executor) {
        this.moderator = moderator;
        this.jdbcTemplate = jdbcTemplate;
        this.executor = executor;
        this.ownedPool = null;
    }

    /** 스레드 1개, 대기열 크기 고정. 데몬 스레드라 종료를 막지 않는다 */
    private static ThreadPoolExecutor newPool(int queueCapacity) {
        return new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(Math.max(1, queueCapacity)),
                task -> {
                    Thread t = new Thread(task, "report-moderation");
                    t.setDaemon(true);
                    return t;
                },
                new ThreadPoolExecutor.AbortPolicy());
    }

    @PreDestroy
    void shutdown() {
        if (ownedPool != null) {
            ownedPool.shutdownNow();
        }
    }

    public boolean enabled() {
        return moderator.enabled();
    }

    /**
     * 신고 저장 직후 부른다. 저장이 트랜잭션 안이면 커밋된 뒤에 검수를 맡긴다(롤백되면 검수하지 않는다).
     * 어떤 예외도 밖으로 내보내지 않는다.
     */
    public void requestModeration(long reportId, String content) {
        if (!moderator.enabled()) {
            return;
        }
        try {
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        submit(reportId, content);
                    }
                });
            } else {
                submit(reportId, content);
            }
        } catch (RuntimeException e) {
            log.warn("신고 {} 검수 예약 실패: {}", reportId, e.getClass().getSimpleName());
        }
    }

    private void submit(long reportId, String content) {
        try {
            executor.execute(() -> moderate(reportId, content));
        } catch (RejectedExecutionException e) {
            log.warn("신고 {} 검수 대기열이 가득 차 건너뜀", reportId);
            PiiScanner.Result pii = PiiScanner.scan(content);
            safely(reportId, "SKIPPED 기록", () -> insert(reportId, "SKIPPED", pii, InjectionDetector.suspected(content)));
        }
    }

    /** 검수 한 건. 실행기 스레드에서 돈다. 어떤 예외도 밖으로 내보내지 않는다 */
    void moderate(long reportId, String content) {
        PiiScanner.Result pii = PiiScanner.scan(content);
        boolean injection = InjectionDetector.suspected(content);
        if (!safely(reportId, "PENDING 기록", () -> insert(reportId, "PENDING", pii, injection))) {
            return;
        }

        long startedAt = System.nanoTime();
        ModerationResult result;
        try {
            result = moderator.moderate(pii.masked());
        } catch (RuntimeException e) {
            int latencyMs = elapsedMs(startedAt);
            // ModerationException 메시지에는 원문이 없다. 그 밖의 예외는 메시지에 무엇이 들었을지 몰라 종류만 남긴다
            log.warn("신고 {} 검수 실패 ({}ms): {}", reportId, latencyMs,
                    e instanceof ModerationException ? e.getMessage() : e.getClass().getSimpleName());
            safely(reportId, "FAILED 기록", () -> markFailed(reportId, latencyMs));
            return;
        }
        int latencyMs = elapsedMs(startedAt);
        safely(reportId, "DONE 기록", () -> markDone(reportId, result, pii, latencyMs));
        log.info("신고 {} 검수 완료 ({}ms)", reportId, latencyMs);
    }

    private void insert(long reportId, String status, PiiScanner.Result pii, boolean injection) {
        String sql = """
                INSERT INTO report_moderation (report_id, status, pii_found, pii_types, injection_suspected, model)
                VALUES (:reportId, :status, :piiFound, string_to_array(:piiTypes, ','), :injection, :model)
                ON CONFLICT (report_id) DO NOTHING
                """;
        jdbcTemplate.update(sql, new MapSqlParameterSource()
                .addValue("reportId", reportId)
                .addValue("status", status)
                .addValue("piiFound", pii.found())
                .addValue("piiTypes", joinTypes(new ArrayList<>(pii.types())))
                .addValue("injection", injection)
                .addValue("model", moderator.model()));
    }

    private void markDone(long reportId, ModerationResult r, PiiScanner.Result pii, int latencyMs) {
        Set<String> types = new LinkedHashSet<>(pii.types());
        types.addAll(r.piiTypes());
        String sql = """
                UPDATE report_moderation
                SET status = 'DONE', category = :category, severity = :severity,
                    pii_found = :piiFound, pii_types = string_to_array(:piiTypes, ','),
                    abusive = :abusive, spam_likely = :spamLikely, reason = :reason, latency_ms = :latencyMs
                WHERE report_id = :reportId
                """;
        jdbcTemplate.update(sql, new MapSqlParameterSource()
                .addValue("reportId", reportId)
                .addValue("category", r.category())
                .addValue("severity", r.severity())
                .addValue("piiFound", pii.found() || r.piiFound())
                .addValue("piiTypes", joinTypes(new ArrayList<>(types)))
                .addValue("abusive", r.abusive())
                .addValue("spamLikely", r.spamLikely())
                .addValue("reason", r.reason())
                .addValue("latencyMs", latencyMs));
    }

    private void markFailed(long reportId, int latencyMs) {
        jdbcTemplate.update("UPDATE report_moderation SET status = 'FAILED', latency_ms = :latencyMs WHERE report_id = :reportId",
                new MapSqlParameterSource().addValue("reportId", reportId).addValue("latencyMs", latencyMs));
    }

    /** string_to_array(:x, ',')로 넘기므로 값 안의 쉼표는 지운다. 빈 문자열은 빈 배열('{}')이 된다 */
    static String joinTypes(List<String> types) {
        return String.join(",", types.stream().map(t -> t.replace(",", " ").strip()).filter(t -> !t.isEmpty()).toList());
    }

    private static boolean safely(long reportId, String step, Runnable action) {
        try {
            action.run();
            return true;
        } catch (RuntimeException e) {
            log.warn("신고 {} 검수 {} 실패: {}", reportId, step, e.getClass().getSimpleName());
            return false;
        }
    }

    private static int elapsedMs(long startNanos) {
        return (int) ((System.nanoTime() - startNanos) / 1_000_000);
    }
}
