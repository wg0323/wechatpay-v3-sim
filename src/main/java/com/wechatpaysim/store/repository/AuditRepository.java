package com.wechatpaysim.store.repository;

import com.wechatpaysim.domain.entity.AuditEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
@RequiredArgsConstructor
public class AuditRepository {

    private final JdbcTemplate jdbcTemplate;

    public void insert(AuditEvent event) {
        jdbcTemplate.update("INSERT INTO audit_event (id, project_id, operation, target, detail, create_time) "
                        + "VALUES (?, ?, ?, ?, ?, ?)",
                event.getId(), event.getProjectId(), event.getOperation(), event.getTarget(),
                event.getDetail(), event.getCreateTime());
    }

    public List<AuditEvent> findByProjectId(String projectId) {
        return jdbcTemplate.query("SELECT id, project_id, operation, target, detail, create_time FROM audit_event "
                        + "WHERE project_id = ? ORDER BY create_time DESC",
                (rs, rowNum) -> {
                    AuditEvent event = new AuditEvent();
                    event.setId(rs.getString("id"));
                    event.setProjectId(rs.getString("project_id"));
                    event.setOperation(rs.getString("operation"));
                    event.setTarget(rs.getString("target"));
                    event.setDetail(rs.getString("detail"));
                    event.setCreateTime(rs.getLong("create_time"));
                    return event;
                }, projectId);
    }
}
