package com.wechatpaysim.store.repository;

import com.wechatpaysim.domain.entity.NotifyAttempt;
import com.wechatpaysim.domain.entity.NotifyTask;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class NotifyRepository {

    private static final String TASK_COLUMNS = "id, notification_id, project_id, mch_id, biz_type, out_trade_no, "
            + "out_refund_no, notify_url, event_type, resource_status, status, tamper, max_attempts, attempts, "
            + "next_run_at, rule_snapshot, duplicate_of, create_time, update_time";

    private static final RowMapper<NotifyTask> TASK_MAPPER = (rs, rowNum) -> {
        NotifyTask task = new NotifyTask();
        task.setId(rs.getString("id"));
        task.setNotificationId(rs.getString("notification_id"));
        task.setProjectId(rs.getString("project_id"));
        task.setMchId(rs.getString("mch_id"));
        task.setBizType(rs.getString("biz_type"));
        task.setOutTradeNo(rs.getString("out_trade_no"));
        task.setOutRefundNo(rs.getString("out_refund_no"));
        task.setNotifyUrl(rs.getString("notify_url"));
        task.setEventType(rs.getString("event_type"));
        task.setResourceStatus(rs.getString("resource_status"));
        task.setStatus(rs.getString("status"));
        task.setTamper(rs.getString("tamper"));
        task.setMaxAttempts(rs.getInt("max_attempts"));
        task.setAttempts(rs.getInt("attempts"));
        task.setNextRunAt(rs.getLong("next_run_at"));
        task.setRuleSnapshot(rs.getString("rule_snapshot"));
        task.setDuplicateOf(rs.getString("duplicate_of"));
        task.setCreateTime(rs.getLong("create_time"));
        task.setUpdateTime(rs.getLong("update_time"));
        return task;
    };

    private static final RowMapper<NotifyAttempt> ATTEMPT_MAPPER = (rs, rowNum) -> {
        NotifyAttempt attempt = new NotifyAttempt();
        attempt.setId(rs.getString("id"));
        attempt.setTaskId(rs.getString("task_id"));
        attempt.setProjectId(rs.getString("project_id"));
        attempt.setAttemptNo(rs.getInt("attempt_no"));
        attempt.setUrl(rs.getString("url"));
        attempt.setRequestHeaders(rs.getString("request_headers"));
        attempt.setRequestBody(rs.getString("request_body"));
        int httpStatus = rs.getInt("http_status");
        attempt.setHttpStatus(rs.wasNull() ? null : httpStatus);
        attempt.setResponseBody(rs.getString("response_body"));
        attempt.setDurationMs(rs.getLong("duration_ms"));
        attempt.setErrorMessage(rs.getString("error_message"));
        attempt.setCreateTime(rs.getLong("create_time"));
        return attempt;
    };

    private final JdbcTemplate jdbcTemplate;

    public void insertTask(NotifyTask task) {
        jdbcTemplate.update("INSERT INTO notify_task (id, notification_id, project_id, mch_id, biz_type, "
                        + "out_trade_no, out_refund_no, notify_url, event_type, resource_status, status, tamper, "
                        + "max_attempts, attempts, next_run_at, rule_snapshot, duplicate_of, create_time, update_time) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                task.getId(), task.getNotificationId(), task.getProjectId(), task.getMchId(), task.getBizType(),
                task.getOutTradeNo(), task.getOutRefundNo(), task.getNotifyUrl(), task.getEventType(),
                task.getResourceStatus(), task.getStatus(), task.getTamper(), task.getMaxAttempts(),
                task.getAttempts(), task.getNextRunAt(), task.getRuleSnapshot(), task.getDuplicateOf(),
                task.getCreateTime(), task.getUpdateTime());
    }

    public Optional<NotifyTask> findTaskById(String taskId) {
        List<NotifyTask> list = jdbcTemplate.query(
                "SELECT " + TASK_COLUMNS + " FROM notify_task WHERE id = ?", TASK_MAPPER, taskId);
        return list.stream().findFirst();
    }

    public List<NotifyTask> findDueTasks(long now, int limit) {
        return jdbcTemplate.query("SELECT " + TASK_COLUMNS + " FROM notify_task "
                        + "WHERE status = 'PENDING' AND next_run_at <= ? ORDER BY next_run_at LIMIT ?",
                TASK_MAPPER, now, limit);
    }

    public boolean claimTask(String taskId, long now) {
        int rows = jdbcTemplate.update(
                "UPDATE notify_task SET status = 'SENDING', update_time = ? WHERE id = ? AND status = 'PENDING'",
                now, taskId);
        return rows == 1;
    }

    public void updateTaskState(String taskId, String status, int attempts, long nextRunAt, long updateTime) {
        jdbcTemplate.update("UPDATE notify_task SET status = ?, attempts = ?, next_run_at = ?, update_time = ? "
                + "WHERE id = ?", status, attempts, nextRunAt, updateTime, taskId);
    }

    public void resetSendingTasks(long updateTime) {
        jdbcTemplate.update("UPDATE notify_task SET status = 'PENDING', update_time = ? WHERE status = 'SENDING'",
                updateTime);
    }

    public void insertAttempt(NotifyAttempt attempt) {
        jdbcTemplate.update("INSERT INTO notify_attempt (id, task_id, project_id, attempt_no, url, request_headers, "
                        + "request_body, http_status, response_body, duration_ms, error_message, create_time) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                attempt.getId(), attempt.getTaskId(), attempt.getProjectId(), attempt.getAttemptNo(),
                attempt.getUrl(), attempt.getRequestHeaders(), attempt.getRequestBody(), attempt.getHttpStatus(),
                attempt.getResponseBody(), attempt.getDurationMs(), attempt.getErrorMessage(),
                attempt.getCreateTime());
    }

    public List<NotifyTask> findTasksByProjectAndTrade(String projectId, String outTradeNo) {
        return jdbcTemplate.query("SELECT " + TASK_COLUMNS + " FROM notify_task "
                        + "WHERE project_id = ? AND out_trade_no = ? ORDER BY create_time, id",
                TASK_MAPPER, projectId, outTradeNo);
    }

    public List<NotifyAttempt> findAttemptsByProjectAndTrade(String projectId, String outTradeNo) {
        return jdbcTemplate.query("SELECT a.id, a.task_id, a.project_id, a.attempt_no, a.url, a.request_headers, "
                        + "a.request_body, a.http_status, a.response_body, a.duration_ms, a.error_message, "
                        + "a.create_time FROM notify_attempt a JOIN notify_task t ON a.task_id = t.id "
                        + "WHERE a.project_id = ? AND t.out_trade_no = ? ORDER BY a.create_time, a.attempt_no",
                ATTEMPT_MAPPER, projectId, outTradeNo);
    }

    public boolean existsDuplicateTask(String duplicateOf) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM notify_task WHERE duplicate_of = ?", Integer.class, duplicateOf);
        return count != null && count > 0;
    }

    public void deleteByProjectId(String projectId) {
        jdbcTemplate.update("DELETE FROM notify_attempt WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM notify_task WHERE project_id = ?", projectId);
    }
}
