package com.wechatpaysim.store.repository;

import com.wechatpaysim.domain.entity.SimRule;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class RuleRepository {

    private static final RowMapper<SimRule> ROW_MAPPER = (rs, rowNum) -> {
        SimRule rule = new SimRule();
        rule.setId(rs.getString("id"));
        rule.setProjectId(rs.getString("project_id"));
        rule.setMchId(rs.getString("mch_id"));
        rule.setPrefix(rs.getString("prefix"));
        rule.setConfigJson(rs.getString("config_json"));
        rule.setCreateTime(rs.getLong("create_time"));
        rule.setUpdateTime(rs.getLong("update_time"));
        return rule;
    };

    private final JdbcTemplate jdbcTemplate;

    public Optional<SimRule> find(String projectId, String mchId, String prefix) {
        List<SimRule> list = jdbcTemplate.query("SELECT id, project_id, mch_id, prefix, config_json, create_time, "
                        + "update_time FROM rule WHERE project_id = ? AND mch_id = ? AND prefix = ?",
                ROW_MAPPER, projectId, mchId, prefix);
        return list.stream().findFirst();
    }

    public List<SimRule> findByProjectAndMerchant(String projectId, String mchId) {
        return jdbcTemplate.query("SELECT id, project_id, mch_id, prefix, config_json, create_time, update_time "
                + "FROM rule WHERE project_id = ? AND mch_id = ? ORDER BY length(prefix) DESC",
                ROW_MAPPER, projectId, mchId);
    }

    public void upsert(String id, String projectId, String mchId, String prefix, String configJson,
                       long createTime, long updateTime) {
        jdbcTemplate.update("INSERT INTO rule (id, project_id, mch_id, prefix, config_json, create_time, update_time) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?) "
                        + "ON CONFLICT(project_id, mch_id, prefix) DO UPDATE SET "
                        + "config_json = excluded.config_json, update_time = excluded.update_time",
                id, projectId, mchId, prefix, configJson, createTime, updateTime);
    }

    public int delete(String projectId, String mchId, String prefix) {
        return jdbcTemplate.update("DELETE FROM rule WHERE project_id = ? AND mch_id = ? AND prefix = ?",
                projectId, mchId, prefix);
    }

    public int deleteByMerchant(String projectId, String mchId) {
        return jdbcTemplate.update("DELETE FROM rule WHERE project_id = ? AND mch_id = ?", projectId, mchId);
    }

    public void deleteByProjectId(String projectId) {
        jdbcTemplate.update("DELETE FROM rule WHERE project_id = ?", projectId);
    }
}
