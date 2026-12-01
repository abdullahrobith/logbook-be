package com.logbook;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.logbook.support.CsrfTestConfig;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(CsrfTestConfig.class)
@Transactional
class ProjectManagementIntegrationTest {

    private static final String PASSWORD = "Logbook@2026";
    private static final long EXISTING_PROJECT_ID = 1L;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private EntityManager entityManager;

    @Test
    void adminCanCreateProjectWithNewClientAndAssignTalent() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        MockHttpSession adminSession = loginAsNewUser(
                "admin.proyek." + suffix + "@contoh.id", "Admin Proyek", true, null);
        long talentId = insertUser(
                "talent.proyek." + suffix + "@contoh.id", "Talent Proyek", false, null);
        String projectName = "Proyek Baru " + suffix;
        String clientName = "Client Baru " + suffix;

        MvcResult result = mockMvc.perform(post("/api/project-management/projects")
                        .session(adminSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "%s",
                                  "clientName": "%s",
                                  "color": "#1565C0",
                                  "talentIds": [%d]
                                }
                                """.formatted(projectName, clientName, talentId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.projectName").value(projectName))
                .andExpect(jsonPath("$.clientName").value(clientName))
                .andExpect(jsonPath("$.color").value("#1565C0"))
                .andExpect(jsonPath("$.talents[0].userId").value(talentId))
                .andReturn();

        JsonNode body = new ObjectMapper().readTree(result.getResponse().getContentAsString());
        long projectId = body.get("projectId").asLong();

        assertEquals(1, countMembers(projectId, talentId));

        Long clientId = jdbcTemplate.queryForObject(
                "SELECT client_id FROM projects WHERE id = ?", Long.class, projectId);
        assertEquals(clientName, jdbcTemplate.queryForObject(
                "SELECT name FROM clients WHERE id = ?", String.class, clientId));

        mockMvc.perform(get("/api/project-management/clients").session(adminSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].clientName", hasItem(clientName)));

        MockHttpSession talentSession = loginExisting(
                "talent.proyek." + suffix + "@contoh.id");
        mockMvc.perform(get("/api/projects").session(talentSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].project_id", hasItem((int) projectId)));
    }

    @Test
    void adminCanAssignExistingProjectToTalent() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        MockHttpSession adminSession = loginAsNewUser(
                "admin.tugasan." + suffix + "@contoh.id", "Admin Tugasan", true, null);
        String talentEmail = "talent.tugasan." + suffix + "@contoh.id";
        long talentId = insertUser(talentEmail, "Talent Tugasan", false, null);

        mockMvc.perform(post("/api/project-management/projects/{projectId}/assign",
                        EXISTING_PROJECT_ID)
                        .session(adminSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"talentIds": [%d]}
                                """.formatted(talentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.projectId").value(EXISTING_PROJECT_ID));

        assertEquals(1, countMembers(EXISTING_PROJECT_ID, talentId));
    }

    @Test
    void adminCanDeleteProjectWithoutTasks() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        MockHttpSession adminSession = loginAsNewUser(
                "admin.hapus." + suffix + "@contoh.id", "Admin Hapus", true, null);
        long talentId = insertUser(
                "talent.hapus." + suffix + "@contoh.id", "Talent Hapus", false, null);

        MvcResult result = mockMvc.perform(post("/api/project-management/projects")
                        .session(adminSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Proyek Hapus %s",
                                  "clientName": "Client Hapus %s",
                                  "color": "#1565C0",
                                  "talentIds": [%d]
                                }
                                """.formatted(suffix, suffix, talentId)))
                .andExpect(status().isCreated())
                .andReturn();
        long projectId = new ObjectMapper().readTree(result.getResponse().getContentAsString())
                .get("projectId").asLong();

        mockMvc.perform(delete("/api/project-management/projects/{projectId}", projectId)
                        .session(adminSession))
                .andExpect(status().isNoContent());

        assertEquals(Boolean.FALSE, jdbcTemplate.queryForObject(
                "SELECT is_active FROM projects WHERE id = ?", Boolean.class, projectId));
        assertEquals(0, jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*) FROM project_members
                WHERE project_id = ? AND left_at IS NULL
                """,
                Integer.class,
                projectId
        ));
    }

    @Test
    void adminCanDeleteProjectWithTasksWithoutChangingTasks() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        MockHttpSession adminSession = loginAsNewUser(
                "admin.hapus.task." + suffix + "@contoh.id", "Admin Hapus Task", true, null);

        int taskCountBefore = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM log_tasks WHERE project_id = ?",
                Integer.class,
                EXISTING_PROJECT_ID
        );
        String summaryBefore = jdbcTemplate.queryForObject(
                """
                SELECT summary FROM log_tasks
                WHERE project_id = ? ORDER BY id LIMIT 1
                """,
                String.class,
                EXISTING_PROJECT_ID
        );
        String projectNameBefore = jdbcTemplate.queryForObject(
                "SELECT name FROM projects WHERE id = ?",
                String.class,
                EXISTING_PROJECT_ID
        );

        mockMvc.perform(delete("/api/project-management/projects/{projectId}",
                        EXISTING_PROJECT_ID)
                        .session(adminSession))
                .andExpect(status().isNoContent());

        assertEquals(Boolean.FALSE, jdbcTemplate.queryForObject(
                "SELECT is_active FROM projects WHERE id = ?", Boolean.class, EXISTING_PROJECT_ID));
        assertEquals(projectNameBefore, jdbcTemplate.queryForObject(
                "SELECT name FROM projects WHERE id = ?", String.class, EXISTING_PROJECT_ID));
        assertEquals(taskCountBefore, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM log_tasks WHERE project_id = ?",
                Integer.class,
                EXISTING_PROJECT_ID
        ));
        assertEquals(summaryBefore, jdbcTemplate.queryForObject(
                """
                SELECT summary FROM log_tasks
                WHERE project_id = ? ORDER BY id LIMIT 1
                """,
                String.class,
                EXISTING_PROJECT_ID
        ));
    }

    @Test
    void supervisorCannotDeleteProjectEvenWithOwnTalents() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String supervisorEmail = "atasan.hapus." + suffix + "@contoh.id";
        insertUser(supervisorEmail, "Atasan Hapus", false, null);
        long teamTalentId = insertUser(
                "tim.hapus." + suffix + "@contoh.id", "Talent Tim Hapus", false, supervisorEmail);
        MockHttpSession supervisorSession = loginExisting(supervisorEmail);

        MvcResult result = mockMvc.perform(post("/api/project-management/projects")
                        .session(supervisorSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Proyek Tim %s",
                                  "clientName": "Client Tim %s",
                                  "color": "#1565C0",
                                  "talentIds": [%d]
                                }
                                """.formatted(suffix, suffix, teamTalentId)))
                .andExpect(status().isCreated())
                .andReturn();
        long projectId = new ObjectMapper().readTree(result.getResponse().getContentAsString())
                .get("projectId").asLong();

        mockMvc.perform(delete("/api/project-management/projects/{projectId}", projectId)
                        .session(supervisorSession))
                .andExpect(status().isForbidden());

        assertEquals(Boolean.TRUE, jdbcTemplate.queryForObject(
                "SELECT is_active FROM projects WHERE id = ?", Boolean.class, projectId));
    }

    @Test
    void supervisorCannotDeleteProjectWithTalentOutsideTeam() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        MockHttpSession adminSession = loginAsNewUser(
                "admin.hapus.luar." + suffix + "@contoh.id", "Admin Hapus Luar", true, null);
        String supervisorEmail = "atasan.hapus.luar." + suffix + "@contoh.id";
        insertUser(supervisorEmail, "Atasan Hapus Luar", false, null);
        long teamTalentId = insertUser(
                "tim.hapus.luar." + suffix + "@contoh.id", "Talent Tim", false, supervisorEmail);
        long outsiderId = insertUser(
                "luar.hapus." + suffix + "@contoh.id", "Talent Luar", false, null);

        MvcResult result = mockMvc.perform(post("/api/project-management/projects")
                        .session(adminSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Proyek Campuran %s",
                                  "clientName": "Client Campuran %s",
                                  "color": "#1565C0",
                                  "talentIds": [%d, %d]
                                }
                                """.formatted(suffix, suffix, teamTalentId, outsiderId)))
                .andExpect(status().isCreated())
                .andReturn();
        long projectId = new ObjectMapper().readTree(result.getResponse().getContentAsString())
                .get("projectId").asLong();
        MockHttpSession supervisorSession = loginExisting(supervisorEmail);

        mockMvc.perform(delete("/api/project-management/projects/{projectId}", projectId)
                        .session(supervisorSession))
                .andExpect(status().isForbidden());

        assertEquals(Boolean.TRUE, jdbcTemplate.queryForObject(
                "SELECT is_active FROM projects WHERE id = ?", Boolean.class, projectId));
    }

    @Test
    void adminCanUnassignTalentFromProjectButKeepProjectActive() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        MockHttpSession adminSession = loginAsNewUser(
                "admin.lepas." + suffix + "@contoh.id", "Admin Lepas", true, null);
        long talentAId = insertUser(
                "talent.a.lepas." + suffix + "@contoh.id", "Talent A", false, null);
        long talentBId = insertUser(
                "talent.b.lepas." + suffix + "@contoh.id", "Talent B", false, null);

        MvcResult result = mockMvc.perform(post("/api/project-management/projects")
                        .session(adminSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Proyek Lepas %s",
                                  "clientName": "Client Lepas %s",
                                  "color": "#1565C0",
                                  "talentIds": [%d, %d]
                                }
                                """.formatted(suffix, suffix, talentAId, talentBId)))
                .andExpect(status().isCreated())
                .andReturn();
        long projectId = new ObjectMapper().readTree(result.getResponse().getContentAsString())
                .get("projectId").asLong();

        mockMvc.perform(delete("/api/project-management/projects/{projectId}/talents/{talentId}",
                        projectId, talentAId)
                        .session(adminSession))
                .andExpect(status().isNoContent());

        assertEquals(0, countMembers(projectId, talentAId));
        assertEquals(1, countMembers(projectId, talentBId));
        assertEquals(Boolean.TRUE, jdbcTemplate.queryForObject(
                "SELECT is_active FROM projects WHERE id = ?", Boolean.class, projectId));
    }

    @Test
    void unassignTalentWithoutMembershipIsRejected() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        MockHttpSession adminSession = loginAsNewUser(
                "admin.lepas.gagal." + suffix + "@contoh.id", "Admin Lepas Gagal", true, null);
        long assignedTalentId = insertUser(
                "talent.lepas.ada." + suffix + "@contoh.id", "Talent Ada", false, null);
        long unassignedTalentId = insertUser(
                "talent.lepas.tiada." + suffix + "@contoh.id", "Talent Tiada", false, null);

        MvcResult result = mockMvc.perform(post("/api/project-management/projects")
                        .session(adminSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Proyek Lepas Gagal %s",
                                  "clientName": "Client Lepas Gagal %s",
                                  "color": "#1565C0",
                                  "talentIds": [%d]
                                }
                                """.formatted(suffix, suffix, assignedTalentId)))
                .andExpect(status().isCreated())
                .andReturn();
        long projectId = new ObjectMapper().readTree(result.getResponse().getContentAsString())
                .get("projectId").asLong();

        mockMvc.perform(delete("/api/project-management/projects/{projectId}/talents/{talentId}",
                        projectId, unassignedTalentId)
                        .session(adminSession))
                .andExpect(status().isNotFound());

        assertEquals(1, countMembers(projectId, assignedTalentId));
    }

    @Test
    void supervisorCanUnassignOwnTalentFromProject() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String supervisorEmail = "atasan.lepas." + suffix + "@contoh.id";
        insertUser(supervisorEmail, "Atasan Lepas", false, null);
        long teamTalentId = insertUser(
                "tim.lepas." + suffix + "@contoh.id", "Talent Tim Lepas", false, supervisorEmail);
        MockHttpSession supervisorSession = loginExisting(supervisorEmail);

        MvcResult result = mockMvc.perform(post("/api/project-management/projects")
                        .session(supervisorSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Proyek Tim Lepas %s",
                                  "clientName": "Client Tim Lepas %s",
                                  "color": "#1565C0",
                                  "talentIds": [%d]
                                }
                                """.formatted(suffix, suffix, teamTalentId)))
                .andExpect(status().isCreated())
                .andReturn();
        long projectId = new ObjectMapper().readTree(result.getResponse().getContentAsString())
                .get("projectId").asLong();

        mockMvc.perform(delete("/api/project-management/projects/{projectId}/talents/{talentId}",
                        projectId, teamTalentId)
                        .session(supervisorSession))
                .andExpect(status().isNoContent());

        assertEquals(0, countMembers(projectId, teamTalentId));
        assertEquals(Boolean.TRUE, jdbcTemplate.queryForObject(
                "SELECT is_active FROM projects WHERE id = ?", Boolean.class, projectId));
    }

    @Test
    void supervisorCannotUnassignTalentOutsideTeam() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        MockHttpSession adminSession = loginAsNewUser(
                "admin.lepas.luar." + suffix + "@contoh.id", "Admin Lepas Luar", true, null);
        String supervisorEmail = "atasan.lepas.luar." + suffix + "@contoh.id";
        insertUser(supervisorEmail, "Atasan Lepas Luar", false, null);
        long teamTalentId = insertUser(
                "tim.lepas.luar." + suffix + "@contoh.id", "Talent Tim", false, supervisorEmail);
        long outsiderId = insertUser(
                "luar.lepas." + suffix + "@contoh.id", "Talent Luar", false, null);

        MvcResult result = mockMvc.perform(post("/api/project-management/projects")
                        .session(adminSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Proyek Campuran Lepas %s",
                                  "clientName": "Client Campuran Lepas %s",
                                  "color": "#1565C0",
                                  "talentIds": [%d, %d]
                                }
                                """.formatted(suffix, suffix, teamTalentId, outsiderId)))
                .andExpect(status().isCreated())
                .andReturn();
        long projectId = new ObjectMapper().readTree(result.getResponse().getContentAsString())
                .get("projectId").asLong();
        MockHttpSession supervisorSession = loginExisting(supervisorEmail);

        mockMvc.perform(delete("/api/project-management/projects/{projectId}/talents/{talentId}",
                        projectId, outsiderId)
                        .session(supervisorSession))
                .andExpect(status().isForbidden());

        assertEquals(1, countMembers(projectId, outsiderId));
        assertEquals(1, countMembers(projectId, teamTalentId));
    }

    @Test
    void adminSupervisorCannotUnassignOutsideTeamInAtasanScope() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String adminEmail = "admin.atasan.lepas." + suffix + "@contoh.id";
        MockHttpSession adminSession = loginAsNewUser(
                adminEmail, "Admin Atasan Lepas", true, null);
        long teamTalentId = insertUser(
                "tim.admin.atasan." + suffix + "@contoh.id", "Talent Tim", false, adminEmail);
        long outsiderId = insertUser(
                "luar.admin.atasan." + suffix + "@contoh.id", "Talent Luar", false, null);

        MvcResult result = mockMvc.perform(post("/api/project-management/projects")
                        .session(adminSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Proyek Admin Atasan %s",
                                  "clientName": "Client Admin Atasan %s",
                                  "color": "#1565C0",
                                  "talentIds": [%d, %d]
                                }
                                """.formatted(suffix, suffix, teamTalentId, outsiderId)))
                .andExpect(status().isCreated())
                .andReturn();
        long projectId = new ObjectMapper().readTree(result.getResponse().getContentAsString())
                .get("projectId").asLong();

        mockMvc.perform(delete("/api/project-management/projects/{projectId}/talents/{talentId}",
                        projectId, outsiderId)
                        .queryParam("audience", "atasan")
                        .session(adminSession))
                .andExpect(status().isForbidden());

        assertEquals(1, countMembers(projectId, outsiderId));
        assertEquals(1, countMembers(projectId, teamTalentId));
    }

    @Test
    void supervisorCanOnlyAssignTalentInTheirTeam() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String supervisorEmail = "atasan.proyek." + suffix + "@contoh.id";
        String teamEmail = "tim.proyek." + suffix + "@contoh.id";
        String outsiderEmail = "luar.proyek." + suffix + "@contoh.id";

        insertUser(supervisorEmail, "Atasan Proyek", false, null);
        long teamTalentId = insertUser(teamEmail, "Talent Tim", false, supervisorEmail);
        long outsiderId = insertUser(outsiderEmail, "Talent Luar", false, null);
        MockHttpSession supervisorSession = loginExisting(supervisorEmail);

        mockMvc.perform(post("/api/project-management/projects/{projectId}/assign",
                        EXISTING_PROJECT_ID)
                        .session(supervisorSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"talentIds": [%d]}
                                """.formatted(outsiderId)))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/project-management/projects/{projectId}/assign",
                        EXISTING_PROJECT_ID)
                        .session(supervisorSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"talentIds": [%d]}
                                """.formatted(teamTalentId)))
                .andExpect(status().isOk());

        assertEquals(1, countMembers(EXISTING_PROJECT_ID, teamTalentId));
        assertEquals(0, countMembers(EXISTING_PROJECT_ID, outsiderId));

        mockMvc.perform(get("/api/project-management/talents").session(supervisorSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].email", hasItem(teamEmail)))
                .andExpect(jsonPath("$[*].email", not(hasItem(outsiderEmail))));
    }

    @Test
    void talentCannotManageProjects() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        MockHttpSession talentSession = loginAsNewUser(
                "talent.biasa." + suffix + "@contoh.id", "Talent Biasa", false, null);
        long talentId = userIdOf("talent.biasa." + suffix + "@contoh.id");

        mockMvc.perform(post("/api/project-management/projects")
                        .session(talentSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Proyek Terlarang",
                                  "clientName": "Client Terlarang",
                                  "color": "#1565C0",
                                  "talentIds": [%d]
                                }
                                """.formatted(talentId)))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/project-management/projects").session(talentSession))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/project-management/clients").session(talentSession))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/project-management/projects/{projectId}",
                        EXISTING_PROJECT_ID)
                        .session(talentSession))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/project-management/projects/{projectId}/talents/{talentId}",
                        EXISTING_PROJECT_ID, talentId)
                        .session(talentSession))
                .andExpect(status().isForbidden());
    }

    private int countMembers(long projectId, long userId) {
        return jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*) FROM project_members
                WHERE project_id = ? AND user_id = ? AND left_at IS NULL
                """,
                Integer.class,
                projectId,
                userId
        );
    }

    private long userIdOf(String email) {
        Long id = jdbcTemplate.queryForObject(
                "SELECT id FROM users WHERE lower(email) = lower(?)", Long.class, email);
        if (id == null) {
            throw new AssertionError("Pengguna tidak ditemukan: " + email);
        }
        return id;
    }

    private long insertUser(String email, String fullName, boolean admin, String emailAtasan) {
        jdbcTemplate.update(
                """
                INSERT INTO users (email, full_name, is_admin, is_active, email_atasan)
                VALUES (?, ?, ?, true, ?)
                """,
                email,
                fullName,
                admin,
                emailAtasan
        );
        return userIdOf(email);
    }

    private MockHttpSession loginAsNewUser(
            String email,
            String fullName,
            boolean admin,
            String emailAtasan
    ) throws Exception {
        insertUser(email, fullName, admin, emailAtasan);
        return loginExisting(email);
    }

    private MockHttpSession loginExisting(String email) throws Exception {
        jdbcTemplate.update(
                """
                UPDATE users
                SET password_hash = ?, must_change_password = false
                WHERE lower(email) = lower(?)
                """,
                passwordEncoder.encode(PASSWORD),
                email
        );
        entityManager.clear();

        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "%s"}
                                """.formatted(email, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn();

        return (MockHttpSession) result.getRequest().getSession(false);
    }
}
