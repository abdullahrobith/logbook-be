package com.logbook.project;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.SimpleJdbcInsert;
import org.springframework.stereotype.Repository;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Akses tulis/baca master proyek untuk halaman kelola proyek admin/atasan. */
@Repository
public class ProjectManagementRepository {

    private final JdbcTemplate jdbcTemplate;

    public ProjectManagementRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Optional<Long> findActiveClientIdByName(String clientName) {
        return jdbcTemplate.query(
                """
                SELECT id FROM clients
                WHERE is_active = true AND lower(name) = lower(?)
                ORDER BY id
                LIMIT 1
                """,
                rs -> rs.next() ? Optional.of(rs.getLong(1)) : Optional.empty(),
                clientName
        );
    }

    public long createClient(String name, String color) {
        Map<String, Object> params = Map.of(
                "name", name,
                "color", color,
                "is_internal", false,
                "is_active", true
        );
        Number id = new SimpleJdbcInsert(jdbcTemplate)
                .withTableName("clients")
                .usingGeneratedKeyColumns("id")
                .executeAndReturnKey(params);
        return id.longValue();
    }

    public long createProject(Long clientId, String name) {
        Map<String, Object> params = new HashMap<>();
        params.put("client_id", clientId);
        params.put("name", name);
        params.put("is_active", true);
        Number id = new SimpleJdbcInsert(jdbcTemplate)
                .withTableName("projects")
                .usingGeneratedKeyColumns("id")
                .executeAndReturnKey(params);
        return id.longValue();
    }

    public boolean existsActiveProject(Long projectId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM projects WHERE id = ? AND is_active = true",
                Integer.class,
                projectId
        );
        return count != null && count > 0;
    }

    public List<ClientRow> findActiveClients() {
        return jdbcTemplate.query(
                """
                SELECT id, name, color FROM clients
                WHERE is_active = true
                ORDER BY name, id
                """,
                (rs, rowNum) -> new ClientRow(
                        rs.getLong(1),
                        rs.getString(2),
                        rs.getString(3)
                )
        );
    }

    public List<ProjectRow> findActiveProjects() {
        return jdbcTemplate.query(
                """
                SELECT p.id, p.name, c.name, c.color
                FROM projects p
                JOIN clients c ON c.id = p.client_id
                WHERE p.is_active = true AND c.is_active = true
                ORDER BY p.name, p.id
                """,
                (rs, rowNum) -> new ProjectRow(
                        rs.getLong(1),
                        rs.getString(2),
                        rs.getString(3),
                        rs.getString(4)
                )
        );
    }

    public List<MemberRow> findActiveMembers() {
        return jdbcTemplate.query(
                """
                SELECT pm.project_id, u.id, u.full_name, u.email, u.email_atasan
                FROM project_members pm
                JOIN users u ON u.id = pm.user_id
                WHERE pm.left_at IS NULL AND u.is_active = true
                ORDER BY u.full_name, u.id
                """,
                (rs, rowNum) -> new MemberRow(
                        rs.getLong(1),
                        rs.getLong(2),
                        rs.getString(3),
                        rs.getString(4),
                        rs.getString(5)
                )
        );
    }

    public void deactivateProject(long projectId) {
        jdbcTemplate.update(
                "UPDATE projects SET is_active = false WHERE id = ?",
                projectId
        );
        jdbcTemplate.update(
                """
                UPDATE project_members SET left_at = CURRENT_DATE
                WHERE project_id = ? AND left_at IS NULL
                """,
                projectId
        );
    }

    public void assign(Long projectId, Long userId) {
        jdbcTemplate.update(
                """
                INSERT INTO project_members (project_id, user_id, joined_at, left_at)
                VALUES (?, ?, CURRENT_DATE, NULL)
                ON CONFLICT (project_id, user_id)
                DO UPDATE SET left_at = NULL
                """,
                projectId,
                userId
        );
    }

    public boolean hasActiveMembership(long projectId, long userId) {
        Integer count = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*) FROM project_members
                WHERE project_id = ? AND user_id = ? AND left_at IS NULL
                """,
                Integer.class,
                projectId,
                userId
        );
        return count != null && count > 0;
    }

    public void unassign(long projectId, long userId) {
        jdbcTemplate.update(
                """
                UPDATE project_members SET left_at = CURRENT_DATE
                WHERE project_id = ? AND user_id = ? AND left_at IS NULL
                """,
                projectId,
                userId
        );
    }

    public record ClientRow(long clientId, String clientName, String color) {}

    public record ProjectRow(long projectId, String projectName, String clientName, String color) {}

    public record MemberRow(
            long projectId,
            long userId,
            String fullName,
            String email,
            String emailAtasan
    ) {}
}
