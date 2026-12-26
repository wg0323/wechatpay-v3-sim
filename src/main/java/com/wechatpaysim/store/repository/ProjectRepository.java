package com.wechatpaysim.store.repository;

import com.wechatpaysim.domain.entity.Project;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class ProjectRepository {

    private static final RowMapper<Project> ROW_MAPPER = (rs, rowNum) -> {
        Project project = new Project();
        project.setId(rs.getString("id"));
        project.setProjectKey(rs.getString("project_key"));
        project.setProjectTokenHash(rs.getString("project_token_hash"));
        project.setCreateTime(rs.getLong("create_time"));
        project.setUpdateTime(rs.getLong("update_time"));
        return project;
    };

    private final JdbcTemplate jdbcTemplate;

    public void insert(Project project) {
        jdbcTemplate.update("INSERT INTO project (id, project_key, project_token_hash, create_time, update_time) "
                        + "VALUES (?, ?, ?, ?, ?)",
                project.getId(), project.getProjectKey(), project.getProjectTokenHash(),
                project.getCreateTime(), project.getUpdateTime());
    }

    public Optional<Project> findByKey(String projectKey) {
        List<Project> list = jdbcTemplate.query(
                "SELECT id, project_key, project_token_hash, create_time, update_time FROM project WHERE project_key = ?",
                ROW_MAPPER, projectKey);
        return list.stream().findFirst();
    }

    public Optional<Project> findById(String id) {
        List<Project> list = jdbcTemplate.query(
                "SELECT id, project_key, project_token_hash, create_time, update_time FROM project WHERE id = ?",
                ROW_MAPPER, id);
        return list.stream().findFirst();
    }

    public void updateTokenHash(String id, String tokenHash, long updateTime) {
        jdbcTemplate.update("UPDATE project SET project_token_hash = ?, update_time = ? WHERE id = ?",
                tokenHash, updateTime, id);
    }

    public int count() {
        Integer count = jdbcTemplate.queryForObject("SELECT count(*) FROM project", Integer.class);
        return count == null ? 0 : count;
    }
}
