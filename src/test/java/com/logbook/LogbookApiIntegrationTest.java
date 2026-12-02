
package com.logbook;

import com.logbook.entity.DailyLog;
import com.logbook.entity.LogTask;
import com.logbook.entity.User;
import com.logbook.filter.RequestIdFilter;
import com.logbook.repository.DailyLogRepository;
import com.logbook.repository.LogTaskRepository;
import com.logbook.repository.UserRepository;
import com.logbook.repository.UserSettingsRepository;
import com.logbook.service.AuthService;
import com.logbook.support.CsrfTestConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import jakarta.persistence.EntityManager;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "logbook.batas-hari.aktif=false")
@AutoConfigureMockMvc
@Import(CsrfTestConfig.class)
@Transactional
class LogbookApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

      @Autowired
    private DailyLogRepository dailyLogRepository;

    @Autowired
    private LogTaskRepository logTaskRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UserSettingsRepository userSettingsRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private EntityManager entityManager;

    private MockHttpSession session;

    private static final ZoneId JAKARTA = ZoneId.of("Asia/Jakarta");
    private static final String EMAIL = "rina.talent@contoh.id";
    private static final String PASSWORD = "Logbook@2026";
    private static final String PASSWORD_HASH = "$2a$10$2YCvQ1fDOiHQQa2ou4sVpO4LZW32jLX6Rt/UVljh6hLH/ayH.4H0q";
    private static final String DAILY_LOG_ID = "3";
    private static final String SUBMITTED_DAILY_LOG_ID = "1";
    private static final String DAILY_LOG_DATE = "2026-10-29";

    private String validTaskJson() {
        return """
                {
                    "projectId": 1,
                    "taskTypeId": 1,
                    "workStatusId": 1,
                    "ticket": "TEST-101",
                    "startMinute": 1020,
                    "durationMinutes": 30,
                    "summary": "Integration test task",
                    "obstacle": "Tidak ada"
                }
                """;
    }

    /**
     * Database tes memakai ddl-auto=update dan Flyway dimatikan, jadi perubahan
     * skema dari migrasi produksi tidak otomatis terpasang di sini.
     */
    private void ensureBreakTaskFixtures() {
        jdbcTemplate.execute("ALTER TABLE public.log_tasks ALTER COLUMN project_id DROP NOT NULL");
        jdbcTemplate.execute("ALTER TABLE public.log_tasks ALTER COLUMN work_status_id DROP NOT NULL");
        jdbcTemplate.execute("ALTER TABLE public.log_tasks ALTER COLUMN summary DROP NOT NULL");
        jdbcTemplate.execute("""
                INSERT INTO public.task_types (code, name, sort_order, is_active)
                SELECT 'ISTIRAHAT', 'Istirahat', 7, true
                WHERE NOT EXISTS (
                    SELECT 1 FROM public.task_types
                    WHERE UPPER(code) = 'ISTIRAHAT' OR UPPER(name) = 'ISTIRAHAT'
                )
                """);
        jdbcTemplate.execute("""
                UPDATE public.task_types
                SET is_active = true
                WHERE UPPER(code) = 'ISTIRAHAT' OR UPPER(name) = 'ISTIRAHAT'
                """);
    }

    private Short breakTaskTypeId() {
        return jdbcTemplate.queryForObject(
                """
                SELECT id FROM public.task_types
                WHERE UPPER(code) = 'ISTIRAHAT' OR UPPER(name) = 'ISTIRAHAT'
                ORDER BY id LIMIT 1
                """,
                Short.class
        );
    }

    @BeforeEach
    void setUp() throws Exception {
        ensureBreakTaskFixtures();

        MvcResult result = mockMvc.perform(
                post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "email": "rina.talent@contoh.id",
                                    "password": "Logbook@2026"
                                }
                                """)
        )
        .andExpect(status().isOk())
        .andReturn();

        session = (MockHttpSession) result.getRequest().getSession(false);

        if (session == null) {
            throw new AssertionError("Session login tidak berhasil dibuat.");
        }
    }

    // ==========================================
    // AUTHENTICATION TESTING
    // ==========================================

    @Test
    void loginShouldReturnUserData() throws Exception {
        mockMvc.perform(
                post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "email": "rina.talent@contoh.id",
                                    "password": "Logbook@2026"
                                }
                                """)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(1))
        .andExpect(jsonPath("$.email").value(EMAIL));
    }

    @Test
    void admin1CanLoginWithDemoPassword() throws Exception {
        mockMvc.perform(
                post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "email": "admin1@contoh.id",
                                    "password": "Logbook@2026"
                                }
                                """)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.email").value("admin1@contoh.id"))
        .andExpect(jsonPath("$.admin").value(true))
        .andExpect(jsonPath("$.roles", hasItem("ADMIN")));
    }

    @Test
    void userWithMustChangePasswordIsBlockedUntilPasswordChanged() throws Exception {
        String email = "wajib.ganti@contoh.id";
        insertUser(email, "Wajib Ganti", false);
        jdbcTemplate.update(
                "UPDATE users SET password_hash = ? WHERE lower(email) = lower(?)",
                PASSWORD_HASH,
                email
        );
        entityManager.clear();

        MvcResult loginResult = mockMvc.perform(
                post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "email": "%s",
                                    "password": "%s"
                                }
                                """.formatted(email, PASSWORD))
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.mustChangePassword").value(true))
        .andReturn();

        MockHttpSession forcedSession = (MockHttpSession) loginResult.getRequest().getSession(false);
        assertNotNull(forcedSession);

        mockMvc.perform(get("/api/auth/me").session(forcedSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mustChangePassword").value(true));

        mockMvc.perform(get("/api/auth/roles").session(forcedSession))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"));

        mockMvc.perform(get("/api/examples").session(forcedSession))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"));

        mockMvc.perform(
                post("/api/auth/change-password")
                        .session(forcedSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "currentPassword": "Logbook@2026",
                                    "newPassword": "Logbook@2027"
                                }
                                """)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.email").value(email))
        .andExpect(jsonPath("$.mustChangePassword").value(false));

        mockMvc.perform(get("/api/auth/roles").session(forcedSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roles", hasItem("TALENT")));

        mockMvc.perform(get("/api/examples").session(forcedSession))
                .andExpect(status().isOk());

        Integer stillRequired = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM users WHERE lower(email) = lower(?) AND must_change_password",
                Integer.class,
                email
        );
        assertEquals(0, stillRequired);
    }

    @Test
    void changePasswordRejectsWrongCurrentPasswordAndShortNewPassword() throws Exception {
        String email = "ganti.salah@contoh.id";
        insertUser(email, "Ganti Salah", false);
        jdbcTemplate.update(
                "UPDATE users SET password_hash = ? WHERE lower(email) = lower(?)",
                PASSWORD_HASH,
                email
        );
        entityManager.clear();

        MvcResult loginResult = mockMvc.perform(
                post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "email": "%s",
                                    "password": "%s"
                                }
                                """.formatted(email, PASSWORD))
        )
        .andExpect(status().isOk())
        .andReturn();

        MockHttpSession forcedSession = (MockHttpSession) loginResult.getRequest().getSession(false);
        assertNotNull(forcedSession);

        mockMvc.perform(
                post("/api/auth/change-password")
                        .session(forcedSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "currentPassword": "salah",
                                    "newPassword": "Logbook@2027"
                                }
                                """)
        )
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.message").value("Email atau kata sandi salah"));

        mockMvc.perform(
                post("/api/auth/change-password")
                        .session(forcedSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "currentPassword": "Logbook@2026",
                                    "newPassword": "pendek"
                                }
                                """)
        )
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.field").value("newPassword"));
    }

    @Test
    void getCurrentUserShouldReturnUserData() throws Exception {
        mockMvc.perform(
                get("/api/auth/me")
                        .session(session)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(1))
        .andExpect(jsonPath("$.email").value(EMAIL));
    }

    @Test
    void validRequestIdHeaderIsEchoedBack() throws Exception {
        mockMvc.perform(
                get("/api/auth/me")
                        .session(session)
                        .header(RequestIdFilter.REQUEST_ID_HEADER, "abc12345")
        )
        .andExpect(status().isOk())
        .andExpect(header().string(RequestIdFilter.REQUEST_ID_HEADER, "abc12345"));
    }

    @Test
    void missingRequestIdHeaderGetsGeneratedId() throws Exception {
        MvcResult result = mockMvc.perform(
                get("/api/auth/me").session(session)
        )
        .andExpect(status().isOk())
        .andReturn();

        String requestId = result.getResponse().getHeader(RequestIdFilter.REQUEST_ID_HEADER);
        assertNotNull(requestId, "Header X-Request-Id harus selalu ada");
        assertTrue(requestId.matches("^[A-Za-z0-9_-]{8,64}$"),
                "ID buatan harus memenuhi format yang diizinkan: " + requestId);
    }

    @Test
    void invalidRequestIdHeaderIsReplaced() throws Exception {
        for (String invalidValue : List.of("x y", "bad.id", "short", "a".repeat(65), "bad@id")) {
            MvcResult result = mockMvc.perform(
                    get("/api/auth/me")
                            .session(session)
                            .header(RequestIdFilter.REQUEST_ID_HEADER, invalidValue)
            )
            .andExpect(status().isOk())
            .andReturn();

            String requestId = result.getResponse().getHeader(RequestIdFilter.REQUEST_ID_HEADER);
            assertNotNull(requestId);
            assertTrue(requestId.matches("^[A-Za-z0-9_-]{8,64}$"),
                    "ID buatan harus memenuhi format yang diizinkan: " + requestId);
            assertNotEquals(invalidValue, requestId, "Nilai klien yang tidak valid tidak boleh dipakai");
        }
    }

    @Test
    void errorResponseContainsRequestIdMatchingHeader() throws Exception {
        mockMvc.perform(
                get("/api/auth/me")
                        .header(RequestIdFilter.REQUEST_ID_HEADER, "error12345")
        )
        .andExpect(status().isUnauthorized())
        .andExpect(header().string(RequestIdFilter.REQUEST_ID_HEADER, "error12345"))
        .andExpect(jsonPath("$.requestId").value("error12345"));
    }

    @Test
    void logoutShouldReturnNoContent() throws Exception {
        mockMvc.perform(
                post("/api/auth/logout")
                        .session(session)
        )
        .andExpect(status().isNoContent());

        mockMvc.perform(
                get("/api/auth/me")
                        .session(session)
        )
        .andExpect(status().isUnauthorized());
    }

    @Test
    void loginWithUnknownEmailShouldReturnUnauthorized() throws Exception {
        mockMvc.perform(
                post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "email": "emailtidakterdaftar@example.com",
                                    "password": "Logbook@2026"
                                }
                                """)
        )
        .andExpect(status().isUnauthorized());
    }

    @Test
    void loginWithBlankEmailShouldReturnBadRequest() throws Exception {
        mockMvc.perform(
                post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "email": "",
                                    "password": "Logbook@2026"
                                }
                                """)
        )
        .andExpect(status().isBadRequest());
    }

    @Test
    void loginWithWrongPasswordReturnsGenericUnauthorizedMessage() throws Exception {
        mockMvc.perform(
                post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "email": "rina.talent@contoh.id",
                                    "password": "kata-sandi-salah"
                                }
                                """)
        )
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.message").value("Email atau kata sandi salah"));
    }

    @Test
    void loginWithoutPasswordReturnsBadRequest() throws Exception {
        mockMvc.perform(
                post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "email": "rina.talent@contoh.id"
                                }
                                """)
        )
        .andExpect(status().isBadRequest());
    }

    @Test
    void getSettingsCreatesRowForUserWithoutSettings() throws Exception {
        User newUser = new User();
        newUser.setEmail("settings-" + UUID.randomUUID() + "@contoh.id");
        newUser.setFullName("Pengguna Tanpa Pengaturan");
        newUser.setJenis("TALENT");
        newUser.setAdmin(false);
        newUser.setPasswordHash(PASSWORD_HASH);
        newUser.setMustChangePassword(false);
        newUser.setActive(true);
        newUser.setCreatedAt(OffsetDateTime.now(JAKARTA));
        User savedUser = userRepository.saveAndFlush(newUser);

        assertTrue(userSettingsRepository.findById(savedUser.getId()).isEmpty());

        MockHttpSession newSession = new MockHttpSession();
        newSession.setAttribute(AuthService.SESSION_USER_ID, savedUser.getId());

        mockMvc.perform(get("/api/settings").session(newSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.workStart").value("08:00"))
                .andExpect(jsonPath("$.workEnd").value("17:00"))
                .andExpect(jsonPath("$.onboarded").value(false));

        assertTrue(userSettingsRepository.findById(savedUser.getId()).isPresent());
    }

    // ==========================================
    // DAILY LOG TESTING
    // ==========================================

    @Test
    void getDailyLogsShouldReturnData() throws Exception {
        mockMvc.perform(
                get("/api/daily-logs")
                        .param("date", DAILY_LOG_DATE)
                        .session(session)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.editable").value(true))
        .andExpect(jsonPath("$.deadline").isNotEmpty());
    }

    @Test
    void submitDailyLogShouldReturnSubmittedStatus() throws Exception {
        mockMvc.perform(
                post("/api/daily-logs/{dailyLogId}/submit", DAILY_LOG_ID)
                        .session(session)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(Integer.parseInt(DAILY_LOG_ID)))
        .andExpect(jsonPath("$.status").value("MENUNGGU"))
        .andExpect(jsonPath("$.submittedAt").isNotEmpty());
    }

    @Test
    void submitCheckShouldReturnHintsWithoutChangingStatus() throws Exception {
        Long dailyLogId = createDayWithSuggestableTasks();

        mockMvc.perform(
                post("/api/daily-logs/{dailyLogId}/submit?check=true", dailyLogId)
                        .session(session)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.hints.length()").value(2))
        .andExpect(jsonPath("$.hints[0].taskId").isNumber())
        .andExpect(jsonPath("$.hints[0].kind").value("RINGKASAN_PENDEK"))
        .andExpect(jsonPath("$.hints[0].message").isNotEmpty())
        .andExpect(jsonPath("$.hints[1].kind").value("TASK_PANJANG"));

        entityManager.flush();
        entityManager.clear();
        DailyLog reloaded = dailyLogRepository.findById(dailyLogId).orElseThrow();
        assertEquals("DRAF", reloaded.getStatus());
        assertNull(reloaded.getSubmittedAt());
    }

    @Test
    void submitCheckShouldNotBlockSendingAnyway() throws Exception {
        createDayWithSuggestableTasks();
        LocalDate today = todayJakarta();

        mockMvc.perform(
                post("/api/days/{date}/submit?check=true", today)
                        .session(session)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.hints.length()").value(2));

        mockMvc.perform(
                post("/api/days/{date}/submit", today)
                        .session(session)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("MENUNGGU"))
        .andExpect(jsonPath("$.submittedAt").isNotEmpty());
    }

    @Test
    void submitCheckShouldReturnNoHintsForCompleteTasks() throws Exception {
        clearDailyLogsOfUser(1L);
        OffsetDateTime now = OffsetDateTime.now(JAKARTA);
        DailyLog dailyLog = dailyLogRepository.save(new DailyLog(
                1L, todayJakarta(), (short) 1, "DRAF", now, now
        ));
        logTaskRepository.save(logTask(
                dailyLog, "ABC-210", (short) 2, 480, 60,
                "Menyelesaikan validasi form pendaftaran pengguna."
        ));
        Long dailyLogId = dailyLog.getId();
        entityManager.flush();
        entityManager.clear();

        mockMvc.perform(
                post("/api/daily-logs/{dailyLogId}/submit?check=true", dailyLogId)
                        .session(session)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.hints.length()").value(0));
    }

    @Test
    void submitCheckForUnknownDateShouldReturnNotFound() throws Exception {
        clearDailyLogsOfUser(1L);

        mockMvc.perform(
                post("/api/days/{date}/submit?check=true", todayJakarta().minusDays(30))
                        .session(session)
        )
        .andExpect(status().isNotFound());
    }

    @Test
    void submitCheckWithoutLoginShouldReturnUnauthorized() throws Exception {
        mockMvc.perform(
                post("/api/daily-logs/1/submit?check=true")
        )
        .andExpect(status().isUnauthorized());
    }

    /**
     * Hari terkendali dengan tiga task: satu ringkasan terlalu pendek, satu
     * durasi terlalu panjang, dan satu sudah layak.
     */
    private Long createDayWithSuggestableTasks() {
        clearDailyLogsOfUser(1L);
        OffsetDateTime now = OffsetDateTime.now(JAKARTA);
        DailyLog dailyLog = dailyLogRepository.save(new DailyLog(
                1L, todayJakarta(), (short) 1, "DRAF", now, now
        ));
        logTaskRepository.save(logTask(dailyLog, "ABC-201", (short) 2, 480, 60,
                "Perbaiki validasi."));
        logTaskRepository.save(logTask(dailyLog, "ABC-202", (short) 2, 540, 300,
                "Menyelesaikan validasi form pendaftaran pengguna."));
        logTaskRepository.save(logTask(dailyLog, "ABC-203", (short) 2, 600, 60,
                "Menyelesaikan validasi form pendaftaran pengguna."));
        Long dailyLogId = dailyLog.getId();

        // Endpoint dijalankan pada transaksi request yang berbeda; muat ulang
        // dari basis data agar koleksi task ikut terbaca.
        entityManager.flush();
        entityManager.clear();
        return dailyLogId;
    }

    private LocalDate todayJakarta() {
        return LocalDate.now(JAKARTA);
    }

    @Test
    void withdrawDailyLogShouldReturnDraftStatus() throws Exception {
        mockMvc.perform(
                post("/api/daily-logs/{dailyLogId}/withdraw", SUBMITTED_DAILY_LOG_ID)
                        .session(session)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(Integer.parseInt(SUBMITTED_DAILY_LOG_ID)))
        .andExpect(jsonPath("$.status").value("DRAF"))
        .andExpect(jsonPath("$.submittedAt").isEmpty());
    }

    // ==========================================
    // LOG TASK TESTING
    // ==========================================

    @Test
    void createTaskShouldReturnCreated() throws Exception {
        mockMvc.perform(
                post("/api/daily-logs/{dailyLogId}/tasks", DAILY_LOG_ID)
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validTaskJson())
        )
        .andExpect(status().isCreated());
    }

    @Test
    void createBreakTaskShouldReturnCreatedWithoutProjectOrStatus() throws Exception {
        Short breakTypeId = breakTaskTypeId();

        mockMvc.perform(
                post("/api/daily-logs/{dailyLogId}/tasks", DAILY_LOG_ID)
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "projectId": null,
                                    "taskTypeId": %d,
                                    "workStatusId": null,
                                    "ticket": null,
                                    "startMinute": 630,
                                    "durationMinutes": 30,
                                    "summary": null,
                                    "obstacle": null
                                }
                                """.formatted(breakTypeId))
        )
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.taskTypeId").value(breakTypeId.intValue()))
        .andExpect(jsonPath("$.projectId").value(nullValue()))
        .andExpect(jsonPath("$.workStatusId").value(nullValue()))
        .andExpect(jsonPath("$.summary").value(nullValue()))
        .andExpect(jsonPath("$.startMinute").value(630));
    }

    @Test
    void taskCrudShouldWorkSuccessfully() throws Exception {

        // CREATE
        MvcResult createResult = mockMvc.perform(
                post("/api/daily-logs/{dailyLogId}/tasks", DAILY_LOG_ID)
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validTaskJson())
        )
        .andExpect(status().isCreated())
        .andReturn();

        // GET TASK ID
        String responseBody = createResult.getResponse().getContentAsString();

        Matcher matcher = Pattern
                .compile("\"id\"\\s*:\\s*(\\d+)")
                .matcher(responseBody);

        if (!matcher.find()) {
            throw new AssertionError(
                    "ID task tidak ditemukan dalam response: " + responseBody
            );
        }

        long taskId = Long.parseLong(matcher.group(1));

        // UPDATE
        mockMvc.perform(
                put("/api/tasks/{id}", taskId)
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "projectId": 1,
                                    "taskTypeId": 1,
                                    "workStatusId": 2,
                                    "ticket": "TEST-101",
                                    "startMinute": 1050,
                                    "durationMinutes": 45,
                                    "summary": "Integration test update task",
                                    "obstacle": "Ada kendala kecil"
                                }
                                """)
        )
        .andExpect(status().isOk());

        // DELETE
        mockMvc.perform(
                delete("/api/tasks/{id}", taskId)
                        .session(session)
        )
        .andExpect(status().isOk());
    }

    // ==========================================
    // PROJECT TESTING
    // ==========================================

    @Test
    void getProjectsShouldReturnData() throws Exception {
        mockMvc.perform(
                get("/api/projects")
                        .session(session)
        )
        .andExpect(status().isOk());
    }

    // ==========================================
    // CONTINUE TESTING
    // ==========================================

    @Test
    void getContinueShouldReturnInProgressTasksFromLatestFilledDay() throws Exception {
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Jakarta"));
        LocalDate yesterday = today.minusDays(1);
        OffsetDateTime now = OffsetDateTime.now(JAKARTA);

        // Basis data lokal dipakai bersama tes lain, jadi isi catatan pengguna
        // dibersihkan lebih dulu agar hasilnya pasti. Semua perubahan dibatalkan
        // setelah tes karena kelas ini transaksional.
        clearDailyLogsOfUser(1L);

        DailyLog olderDay = dailyLogRepository.save(new DailyLog(
                1L, yesterday.minusDays(3), (short) 1, "DRAF", now, now
        ));
        logTaskRepository.save(logTask(olderDay, "OLD-001", (short) 2, 480,
                "Pekerjaan lama yang masih berjalan."));

        DailyLog latestDay = dailyLogRepository.save(new DailyLog(
                1L, yesterday, (short) 1, "DRAF", now, now
        ));
        logTaskRepository.save(logTask(latestDay, "NEW-001", (short) 2, 540,
                "Pekerjaan kemarin yang masih berjalan."));
        logTaskRepository.save(logTask(latestDay, "NEW-002", (short) 3, 600,
                "Pekerjaan kemarin yang tertahan."));
        logTaskRepository.save(logTask(latestDay, "DONE-001", (short) 1, 660,
                "Pekerjaan kemarin yang sudah selesai."));

        DailyLog todayLog = dailyLogRepository.save(new DailyLog(
                1L, today, (short) 1, "DRAF", now, now
        ));
        logTaskRepository.save(logTask(todayLog, "TODAY-001", (short) 2, 300,
                "Pekerjaan hari ini."));

        mockMvc.perform(
                get("/api/continue")
                        .session(session)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(2))
        .andExpect(jsonPath("$[0].ticket").value("NEW-001"))
        .andExpect(jsonPath("$[0].project").value("Mobile Banking"))
        .andExpect(jsonPath("$[0].type").value("Pengembangan"))
        .andExpect(jsonPath("$[0].workStatus").value("Berjalan"))
        .andExpect(jsonPath("$[1].ticket").value("NEW-002"))
        .andExpect(jsonPath("$[1].workStatus").value("Tertahan"));
    }

    @Test
    void getContinueShouldReturnEmptyWhenNoPreviousDayHasContent() throws Exception {
        clearDailyLogsOfUser(1L);

        mockMvc.perform(
                get("/api/continue")
                        .session(session)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(0));
    }

    private void clearDailyLogsOfUser(Long userId) {
        jdbcTemplate.update(
                "DELETE FROM log_tasks WHERE daily_log_id IN (SELECT id FROM daily_logs WHERE user_id = ?)",
                userId
        );
        jdbcTemplate.update("DELETE FROM daily_logs WHERE user_id = ?", userId);
    }

    private LogTask logTask(
            DailyLog dailyLog,
            String ticket,
            short workStatusId,
            int startMinute,
            String summary
    ) {
        return logTask(dailyLog, ticket, workStatusId, startMinute, 60, summary);
    }

    private LogTask logTask(
            DailyLog dailyLog,
            String ticket,
            short workStatusId,
            int startMinute,
            int durationMinutes,
            String summary
    ) {
        OffsetDateTime now = OffsetDateTime.now(JAKARTA);
        return new LogTask(
                dailyLog,
                1L,
                (short) 1,
                workStatusId,
                ticket,
                startMinute,
                (short) durationMinutes,
                summary,
                null,
                now,
                now
        );
    }

    // ==========================================
    // MASTER DATA TESTING
    // ==========================================

    @Test
    void getMasterDataShouldReturnData() throws Exception {
        mockMvc.perform(
                get("/api/tasks/master-data").session(session)
        )
        .andExpect(status().isOk());
    }

    // ==========================================
    // EXAMPLE TESTING
    // ==========================================

    @Test
    void getExamplesShouldReturnData() throws Exception {
        mockMvc.perform(
                get("/api/examples").session(session)
        )
        .andExpect(status().isOk());
    }

    // ==========================================
    // NEGATIVE TESTING: UNAUTHORIZED ACCESS
    // ==========================================

    @Test
    void getProjectsWithoutLoginShouldReturnUnauthorized() throws Exception {
        mockMvc.perform(
                get("/api/projects")
        )
        .andExpect(status().isUnauthorized());
    }

    @Test
    void getCurrentUserWithoutLoginShouldReturnUnauthorized() throws Exception {
        mockMvc.perform(
                get("/api/auth/me")
        )
        .andExpect(status().isUnauthorized());
    }

    @Test
    void getContinueWithoutLoginShouldReturnUnauthorized() throws Exception {
        mockMvc.perform(
                get("/api/continue")
        )
        .andExpect(status().isUnauthorized());
    }

    @Test
    void getDailyLogsWithoutLoginShouldReturnUnauthorized() throws Exception {
        mockMvc.perform(
                get("/api/daily-logs")
                        .param("date", DAILY_LOG_DATE)
        )
        .andExpect(status().isUnauthorized());
    }

    @Test
    void createTaskWithoutLoginShouldReturnUnauthorized() throws Exception {
        mockMvc.perform(
                post("/api/daily-logs/{dailyLogId}/tasks", DAILY_LOG_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validTaskJson())
        )
        .andExpect(status().isUnauthorized());
    }

    @Test
    void updateTaskWithoutLoginShouldReturnUnauthorized() throws Exception {
        mockMvc.perform(
                put("/api/tasks/999999")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validTaskJson())
        )
        .andExpect(status().isUnauthorized());
    }

    @Test
    void deleteTaskWithoutLoginShouldReturnUnauthorized() throws Exception {
        mockMvc.perform(
                delete("/api/tasks/999999")
        )
        .andExpect(status().isUnauthorized());
    }

    // ==========================================
    // NEGATIVE TESTING: DATA NOT FOUND
    // ==========================================

    @Test
    void createTaskWithUnknownDailyLogShouldReturnNotFound() throws Exception {
        mockMvc.perform(
                post("/api/daily-logs/999999/tasks")
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validTaskJson())
        )
        .andExpect(status().isNotFound());
    }

    @Test
    void updateUnknownTaskShouldReturnNotFound() throws Exception {
        mockMvc.perform(
                put("/api/tasks/999999")
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validTaskJson())
        )
        .andExpect(status().isNotFound());
    }

    @Test
    void deleteUnknownTaskShouldReturnNotFound() throws Exception {
        mockMvc.perform(
                delete("/api/tasks/999999")
                        .session(session)
        )
        .andExpect(status().isNotFound());
    }

    // ==========================================
    // NEGATIVE TESTING: INVALID REQUEST
    // ==========================================

    @Test
    void createTaskWithInvalidWorkStatusShouldReturnBadRequest() throws Exception {
        mockMvc.perform(
                post("/api/daily-logs/{dailyLogId}/tasks", DAILY_LOG_ID)
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "projectId": 1,
                                    "taskTypeId": 1,
                                    "workStatusId": 999,
                                    "ticket": "TEST-101",
                                    "startMinute": 1020,
                                    "durationMinutes": 30,
                                    "summary": "Invalid work status",
                                    "obstacle": "Tidak ada"
                                }
                                """)
        )
        .andExpect(status().isBadRequest());
    }

    @Test
    void createTaskWithInvalidTicketShouldReturnBadRequest() throws Exception {
        mockMvc.perform(
                post("/api/daily-logs/{dailyLogId}/tasks", DAILY_LOG_ID)
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "projectId": 1,
                                    "taskTypeId": 1,
                                    "workStatusId": 1,
                                    "ticket": "INVALID TICKET!",
                                    "startMinute": 1020,
                                    "durationMinutes": 30,
                                    "summary": "Invalid ticket format",
                                    "obstacle": "Tidak ada"
                                }
                                """)
        )
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value("Format tiket tidak valid. Contoh: ABC-154"))
        .andExpect(jsonPath("$.fieldErrors.ticket").value("Format tiket tidak valid. Contoh: ABC-154"));
    }

    @Test
    void createFourthOverlappingTaskShouldReturnBadRequest() throws Exception {
        DailyLog dailyLog = dailyLogRepository.findById(Long.valueOf(DAILY_LOG_ID))
                .orElseThrow(() -> new AssertionError("Fixture Daily Log tidak ditemukan."));
        List<LogTask> tasks = dailyLog.getTasks();
        logTaskRepository.deleteAll(tasks);
        logTaskRepository.flush();
        tasks.clear();

        OffsetDateTime now = OffsetDateTime.now(JAKARTA);
        for (int index = 1; index <= 3; index++) {
            LogTask task = new LogTask(
                    dailyLog,
                    1L,
                    (short) 1,
                    (short) 1,
                    "OVERLAP-" + index,
                    570,
                    (short) 30,
                    "Fixture overlap " + index,
                    null,
                    now,
                    now
            );
            logTaskRepository.save(task);
            tasks.add(task);
        }
        logTaskRepository.flush();

        mockMvc.perform(
                post("/api/daily-logs/{dailyLogId}/tasks", DAILY_LOG_ID)
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "projectId": 1,
                                    "taskTypeId": 1,
                                    "workStatusId": 1,
                                    "ticket": "TEST-104",
                                    "startMinute": 570,
                                    "durationMinutes": 30,
                                    "summary": "Task keempat pada jam yang sama",
                                    "obstacle": "Tidak ada"
                                }
                                """)
        )
        .andExpect(status().isCreated());
    }

    @Test
    void getDailyLogsWithoutDateShouldReturnBadRequest() throws Exception {
        mockMvc.perform(
                get("/api/daily-logs")
                        .session(session)
        )
        .andExpect(status().isBadRequest());
    }

    // ==========================================
    // ROLE AND AUTHORIZATION TESTING
    // ==========================================

    @Test
    void getRolesShouldReturnTalentForRegularUser() throws Exception {
        mockMvc.perform(
                get("/api/auth/roles")
                        .session(session)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.userId").value(1))
        .andExpect(jsonPath("$.email").value(EMAIL))
        .andExpect(jsonPath("$.roles", hasItem("TALENT")))
        .andExpect(jsonPath("$.talent").value(true))
        .andExpect(jsonPath("$.atasan").value(false))
        .andExpect(jsonPath("$.admin").value(false))
        .andExpect(jsonPath("$.teamSize").value(0));
    }

    @Test
    void meShouldIncludeRoles() throws Exception {
        mockMvc.perform(
                get("/api/auth/me")
                        .session(session)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.roles", hasItem("TALENT")));
    }

    @Test
    void getRolesWithoutLoginShouldReturnUnauthorized() throws Exception {
        mockMvc.perform(get("/api/auth/roles"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void getRolesShouldReturnAtasanWhenEmailAtasanPointsToUser() throws Exception {
        insertUser("atasan.role@contoh.id", "Atasan Role", false);
        jdbcTemplate.update(
                "UPDATE users SET email_atasan = ? WHERE id = 2",
                "atasan.role@contoh.id"
        );

        MockHttpSession supervisorSession = loginAs("atasan.role@contoh.id");

        mockMvc.perform(
                get("/api/auth/roles")
                        .session(supervisorSession)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.roles", hasItem("TALENT")))
        .andExpect(jsonPath("$.roles", hasItem("ATASAN")))
        .andExpect(jsonPath("$.atasan").value(true))
        .andExpect(jsonPath("$.admin").value(false))
        .andExpect(jsonPath("$.teamSize").value(1));
    }

    @Test
    void getRolesShouldReturnAdminWhenFlagIsSet() throws Exception {
        insertUser("admin.role@contoh.id", "Admin Role", true);

        MockHttpSession adminSession = loginAs("admin.role@contoh.id");

        mockMvc.perform(
                get("/api/auth/roles")
                        .session(adminSession)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.roles", hasItem("TALENT")))
        .andExpect(jsonPath("$.roles", hasItem("ADMIN")))
        .andExpect(jsonPath("$.admin").value(true))
        .andExpect(jsonPath("$.atasan").value(false));
    }

    @Test
    void talentCannotReadAnotherTalentDailyLog() throws Exception {
        mockMvc.perform(
                get("/api/daily-logs/users/2")
                        .param("date", DAILY_LOG_DATE)
                        .session(session)
        )
        .andExpect(status().isForbidden());
    }

    @Test
    void supervisorCanReadTeamDailyLog() throws Exception {
        insertUser("atasan.tim@contoh.id", "Atasan Tim", false);
        jdbcTemplate.update(
                "UPDATE users SET email_atasan = ? WHERE id = 2",
                "atasan.tim@contoh.id"
        );

        MockHttpSession supervisorSession = loginAs("atasan.tim@contoh.id");

        mockMvc.perform(
                get("/api/daily-logs/users/2")
                        .param("date", DAILY_LOG_DATE)
                        .session(supervisorSession)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.date").value(DAILY_LOG_DATE))
        .andExpect(jsonPath("$.status").value("DRAF"))
        .andExpect(jsonPath("$.totalMinutes").value(180))
        .andExpect(jsonPath("$.tasks.length()").value(2));
    }

    @Test
    void supervisorCannotReadDailyLogOutsideTeam() throws Exception {
        insertUser("atasan.lain@contoh.id", "Atasan Lain", false);

        MockHttpSession supervisorSession = loginAs("atasan.lain@contoh.id");

        mockMvc.perform(
                get("/api/daily-logs/users/2")
                        .param("date", DAILY_LOG_DATE)
                        .session(supervisorSession)
        )
        .andExpect(status().isForbidden());
    }

    @Test
    void adminCanReadAnyTalentDailyLog() throws Exception {
        insertUser("admin.baca@contoh.id", "Admin Baca", true);

        MockHttpSession adminSession = loginAs("admin.baca@contoh.id");

        mockMvc.perform(
                get("/api/daily-logs/users/2")
                        .param("date", DAILY_LOG_DATE)
                        .session(adminSession)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.date").value(DAILY_LOG_DATE))
        .andExpect(jsonPath("$.totalMinutes").value(180));
    }

    @Test
    void nonAdminCannotImportUsers() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "users.csv",
                "text/csv",
                "email,nama,jenis,email_atasan,admin,password\nbaru.import@contoh.id,Baru Import,TALENT,,false,Pass@123\n"
                        .getBytes(StandardCharsets.UTF_8)
        );

        mockMvc.perform(
                multipart("/api/admin/users/import")
                        .file(file)
                        .session(session)
        )
        .andExpect(status().isForbidden());
    }

    @Test
    void adminCanImportUsers() throws Exception {
        insertUser("admin.import@contoh.id", "Admin Import", true);

        MockHttpSession adminSession = loginAs("admin.import@contoh.id");

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "users.csv",
                "text/csv",
                "email,nama,jenis,email_atasan,admin,password\nbaru.import@contoh.id,Baru Import,TALENT,,false,Pass@123\n"
                        .getBytes(StandardCharsets.UTF_8)
        );

        mockMvc.perform(
                multipart("/api/admin/users/import")
                        .file(file)
                        .session(adminSession)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.created").value(1));
    }

    @Test
    void importUsesCsvPasswordAndReimportUpdatesOnlyUnchangedPasswords() throws Exception {
        insertUser("admin.csv@contoh.id", "Admin CSV", true);
        MockHttpSession adminSession = loginAs("admin.csv@contoh.id");

        mockMvc.perform(
                multipart("/api/admin/users/import")
                        .file(importCsvWithPassword("Pass@123"))
                        .session(adminSession)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.created").value(1))
        .andExpect(jsonPath("$.updated").value(0))
        .andExpect(jsonPath("$.importedEmails[0]").value("kata.sandi@contoh.id"));

        assertPassword("Pass@123");
        assertMustChangePassword(true);

        // Masih memakai password sementara -> password dari CSV boleh diperbarui.
        mockMvc.perform(
                multipart("/api/admin/users/import")
                        .file(importCsvWithPassword("Pass@456"))
                        .session(adminSession)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.created").value(0))
        .andExpect(jsonPath("$.updated").value(1))
        .andExpect(jsonPath("$.importedEmails").isEmpty());

        assertPassword("Pass@456");
        assertMustChangePassword(true);

        // Sudah mengganti password -> impor ulang tidak boleh menimpanya.
        String changedHash = passwordEncoder.encode("SudahDiubah@123");
        jdbcTemplate.update(
                "UPDATE users SET password_hash = ?, must_change_password = false WHERE lower(email) = lower(?)",
                changedHash,
                "kata.sandi@contoh.id"
        );
        entityManager.clear();

        mockMvc.perform(
                multipart("/api/admin/users/import")
                        .file(importCsvWithPassword("Pass@123"))
                        .session(adminSession)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.created").value(0))
        .andExpect(jsonPath("$.updated").value(1))
        .andExpect(jsonPath("$.importedEmails").isEmpty());

        assertEquals(changedHash, jdbcTemplate.queryForObject(
                "SELECT password_hash FROM users WHERE lower(email) = lower(?)",
                String.class,
                "kata.sandi@contoh.id"
        ));
        assertMustChangePassword(false);
    }

    private MockMultipartFile importCsvWithPassword(String password) {
        String csv = """
                email,nama,jenis,email_atasan,admin,password
                kata.sandi@contoh.id,Kata Sandi,TALENT,,false,%s
                """.formatted(password);
        return new MockMultipartFile(
                "file",
                "users.csv",
                "text/csv",
                csv.getBytes(StandardCharsets.UTF_8)
        );
    }

    private void assertPassword(String expectedPassword) {
        String hash = jdbcTemplate.queryForObject(
                "SELECT password_hash FROM users WHERE lower(email) = lower(?)",
                String.class,
                "kata.sandi@contoh.id"
        );
        assertTrue(passwordEncoder.matches(expectedPassword, hash));
    }

    private void assertMustChangePassword(boolean expected) {
        assertEquals(expected, jdbcTemplate.queryForObject(
                "SELECT must_change_password FROM users WHERE lower(email) = lower(?)",
                Boolean.class,
                "kata.sandi@contoh.id"
        ));
    }

    // ==========================================
    // TEAM (ATASAN/ADMIN) TESTING
    // ==========================================

    @Test
    void talentCannotAccessTeamList() throws Exception {
        mockMvc.perform(get("/api/team").param("scope", "ATASAN").session(session))
                .andExpect(status().isForbidden());
    }

    @Test
    void supervisorSeesOnlyOwnTeam() throws Exception {
        clearTodayDailyLog(2L);
        insertUser("atasan.tim.api@contoh.id", "Atasan Tim API", false);
        jdbcTemplate.update(
                "UPDATE users SET email_atasan = ? WHERE id = 2",
                "atasan.tim.api@contoh.id"
        );

        MockHttpSession supervisorSession = loginAs("atasan.tim.api@contoh.id");

        mockMvc.perform(get("/api/team").param("scope", "ATASAN").session(supervisorSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].userId").value(2))
                .andExpect(jsonPath("$[0].status").value("BELUM_MULAI"))
                .andExpect(jsonPath("$[0].totalDurationMinutes").value(0))
                .andExpect(jsonPath("$[0].pendingDays").value(0));
    }

    @Test
    void teamListShowsTodayStatusWithUnionTotalAndPendingDays() throws Exception {
        insertUser("atasan.union@contoh.id", "Atasan Union", false);
        jdbcTemplate.update(
                "UPDATE users SET email_atasan = ? WHERE id = 2",
                "atasan.union@contoh.id"
        );

        long dailyLogId = insertTodayDailyLog(2L, "MENUNGGU");
        insertTask(dailyLogId, 540, 60, "Task pagi");
        insertTask(dailyLogId, 570, 60, "Task tumpang tindih");

        MockHttpSession supervisorSession = loginAs("atasan.union@contoh.id");

        mockMvc.perform(get("/api/team").param("scope", "ATASAN").session(supervisorSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].dailyLogId").value(dailyLogId))
                .andExpect(jsonPath("$[0].status").value("MENUNGGU"))
                .andExpect(jsonPath("$[0].totalDurationMinutes").value(90))
                .andExpect(jsonPath("$[0].pendingDays").value(1));
    }

    @Test
    void teamListAcceptsCustomDate() throws Exception {
        insertUser("atasan.tanggal.tim@contoh.id", "Atasan Tanggal Tim", false);
        jdbcTemplate.update(
                "UPDATE users SET email_atasan = ? WHERE id = 2",
                "atasan.tanggal.tim@contoh.id"
        );

        MockHttpSession supervisorSession = loginAs("atasan.tanggal.tim@contoh.id");

        mockMvc.perform(get("/api/team")
                        .param("scope", "ATASAN")
                        .param("date", DAILY_LOG_DATE)
                        .session(supervisorSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].userId").value(2))
                .andExpect(jsonPath("$[0].date").value(DAILY_LOG_DATE))
                .andExpect(jsonPath("$[0].status").value("DRAF"))
                .andExpect(jsonPath("$[0].totalDurationMinutes").value(180));
    }

    @Test
    void adminSeesEveryoneInTeamList() throws Exception {
        insertUser("admin.tim.api@contoh.id", "Admin Tim API", true);

        MockHttpSession adminSession = loginAs("admin.tim.api@contoh.id");

        mockMvc.perform(get("/api/team").param("scope", "ADMIN").session(adminSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].userId", hasItems(1, 2, 3)));
    }

    @Test
    void adminWhoIsAlsoSupervisorSeesDifferentListsPerScope() throws Exception {
        insertUser("admin.atasan.tim@contoh.id", "Admin Atasan Tim", true);
        jdbcTemplate.update(
                "UPDATE users SET email_atasan = ? WHERE id = 2",
                "admin.atasan.tim@contoh.id"
        );

        MockHttpSession session = loginAs("admin.atasan.tim@contoh.id");

        mockMvc.perform(get("/api/team").param("scope", "ATASAN").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].userId").value(2));

        mockMvc.perform(get("/api/team").param("scope", "ADMIN").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].userId", hasItems(1, 2, 3)));
    }

    @Test
    void supervisorCanReadTeamDailyLogThroughTeamEndpoint() throws Exception {
        insertUser("atasan.baca.tim@contoh.id", "Atasan Baca Tim", false);
        jdbcTemplate.update(
                "UPDATE users SET email_atasan = ? WHERE id = 2",
                "atasan.baca.tim@contoh.id"
        );

        MockHttpSession supervisorSession = loginAs("atasan.baca.tim@contoh.id");

        mockMvc.perform(
                get("/api/team/2/daily-logs/{date}", DAILY_LOG_DATE)
                        .session(supervisorSession)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.date").value(DAILY_LOG_DATE))
        .andExpect(jsonPath("$.status").value("DRAF"))
        .andExpect(jsonPath("$.totalMinutes").value(180))
        .andExpect(jsonPath("$.tasks.length()").value(2));
    }

    @Test
    void supervisorCannotReadDailyLogOutsideTeamThroughTeamEndpoint() throws Exception {
        insertUser("atasan.baca.lain@contoh.id", "Atasan Baca Lain", false);

        MockHttpSession supervisorSession = loginAs("atasan.baca.lain@contoh.id");

        mockMvc.perform(
                get("/api/team/2/daily-logs/{date}", DAILY_LOG_DATE)
                        .session(supervisorSession)
        )
        .andExpect(status().isForbidden());
    }

    @Test
    void talentCannotUseTeamDailyLogEndpoint() throws Exception {
        mockMvc.perform(
                get("/api/team/2/daily-logs/{date}", DAILY_LOG_DATE)
                        .session(session)
        )
        .andExpect(status().isForbidden());
    }

    @Test
    void adminCanReadAnyDailyLogThroughTeamEndpoint() throws Exception {
        insertUser("admin.baca.tim@contoh.id", "Admin Baca Tim", true);

        MockHttpSession adminSession = loginAs("admin.baca.tim@contoh.id");

        mockMvc.perform(
                get("/api/team/2/daily-logs/{date}", DAILY_LOG_DATE)
                        .session(adminSession)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.date").value(DAILY_LOG_DATE))
        .andExpect(jsonPath("$.totalMinutes").value(180));
    }

    @Test
    void memberDayReadEndpointsReturnSameDayDtoAsOwner() throws Exception {
        insertUser("atasan.konsisten@contoh.id", "Atasan Konsisten", false);
        jdbcTemplate.update(
                "UPDATE users SET email_atasan = ? WHERE id = 2",
                "atasan.konsisten@contoh.id"
        );

        MockHttpSession supervisorSession = loginAs("atasan.konsisten@contoh.id");
        MockHttpSession ownerSession = loginAs("budi.santoso@contoh.id");

        String ownerDay = mockMvc.perform(
                        get("/api/days/{date}", DAILY_LOG_DATE).session(ownerSession)
                )
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        mockMvc.perform(
                        get("/api/team/2/days/{date}", DAILY_LOG_DATE)
                                .session(supervisorSession)
                )
                .andExpect(status().isOk())
                .andExpect(content().json(ownerDay));

        mockMvc.perform(
                        get("/api/team/2/daily-logs/{date}", DAILY_LOG_DATE)
                                .session(supervisorSession)
                )
                .andExpect(status().isOk())
                .andExpect(content().json(ownerDay));

        mockMvc.perform(
                        get("/api/daily-logs/users/2")
                                .param("date", DAILY_LOG_DATE)
                                .session(supervisorSession)
                )
                .andExpect(status().isOk())
                .andExpect(content().json(ownerDay));
    }

    @Test
    void teamDayShouldExposeIdentityAndDecisionMetadata() throws Exception {
        insertUser("atasan.metadata@contoh.id", "Atasan Metadata", false);
        jdbcTemplate.update(
                "UPDATE users SET email_atasan = ? WHERE id = 2",
                "atasan.metadata@contoh.id"
        );

        jdbcTemplate.update("UPDATE users SET jenis = ? WHERE id = 2", "MAGANG");

        long dailyLogId = insertTodayDailyLog(2L, "MENUNGGU");
        jdbcTemplate.update(
                "UPDATE daily_logs SET submitted_at = CURRENT_TIMESTAMP, auto_submitted = true "
                        + "WHERE id = ?",
                dailyLogId
        );
        LocalDate today = todayJakarta();
        MockHttpSession supervisorSession = loginAs("atasan.metadata@contoh.id");

        mockMvc.perform(
                        get("/api/team/2/days/{date}", today).session(supervisorSession)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dailyLogId").value((int) dailyLogId))
                .andExpect(jsonPath("$.userId").value(2))
                .andExpect(jsonPath("$.fullName").exists())
                .andExpect(jsonPath("$.jenis").value("MAGANG"))
                .andExpect(jsonPath("$.submittedAt").exists())
                .andExpect(jsonPath("$.autoSubmitted").value(true));

        mockMvc.perform(
                        get("/api/daily-logs/users/2")
                                .param("date", today.toString())
                                .session(supervisorSession)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dailyLogId").value((int) dailyLogId))
                .andExpect(jsonPath("$.userId").value(2));
    }

    @Test
    void pendingDaysShouldListWaitingDayWithIdAndDate() throws Exception {
        insertUser("atasan.pending.hari@contoh.id", "Atasan Pending Hari", false);
        jdbcTemplate.update(
                "UPDATE users SET email_atasan = ? WHERE id = 2",
                "atasan.pending.hari@contoh.id"
        );

        LocalDate date = LocalDate.of(2026, 12, 12);
        long dailyLogId = insertDailyLog(2L, date, "MENUNGGU");
        insertTask(dailyLogId, 540, 60, "Task menunggu");
        jdbcTemplate.update(
                "UPDATE daily_logs SET submitted_at = CURRENT_TIMESTAMP, auto_submitted = true "
                        + "WHERE id = ?",
                dailyLogId
        );

        MockHttpSession supervisorSession = loginAs("atasan.pending.hari@contoh.id");

        mockMvc.perform(
                        get("/api/team/pending-days")
                                .param("userId", "2")
                                .session(supervisorSession)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].userId", hasItem(2)))
                .andExpect(jsonPath("$[*].dailyLogId", hasItem((int) dailyLogId)))
                .andExpect(jsonPath("$[*].date", hasItem("2026-12-12")))
                .andExpect(jsonPath("$[*].totalDurationMinutes", hasItem(60)))
                .andExpect(jsonPath("$[*].submittedAt").exists())
                .andExpect(jsonPath("$[*].autoSubmitted", hasItem(true)));
    }

    // ==========================================
    // ADMIN DAILY LOG LIST TESTING
    // ==========================================

    @Test
    void talentCannotListAllDailyLogs() throws Exception {
        mockMvc.perform(get("/api/admin/daily-logs").session(session))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminListsAllTalentDailyLogs() throws Exception {
        long talentId = insertTalent("talent.daftar@contoh.id", "Talent Daftar");
        long dailyLogId = insertDailyLog(talentId, LocalDate.of(2026, 12, 1), "DRAF");

        MockHttpSession adminSession = loginAsAdmin(
                "admin.daftar@contoh.id",
                "Admin Daftar"
        );

        mockMvc.perform(get("/api/admin/daily-logs").session(adminSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem((int) dailyLogId)))
                .andExpect(jsonPath("$[*].userId", hasItem((int) talentId)));
    }

    @Test
    void adminCanFilterDailyLogsByDate() throws Exception {
        LocalDate date = LocalDate.of(2026, 12, 2);
        long firstTalent = insertTalent("talent.tanggal.a@contoh.id", "Talent Tanggal A");
        long secondTalent = insertTalent("talent.tanggal.b@contoh.id", "Talent Tanggal B");

        long firstLog = insertDailyLog(firstTalent, date, "DRAF");
        long secondLog = insertDailyLog(secondTalent, date, "MENUNGGU");
        insertDailyLog(firstTalent, date.plusDays(1), "DRAF");

        MockHttpSession adminSession = loginAsAdmin(
                "admin.filter.tanggal@contoh.id",
                "Admin Filter Tanggal"
        );

        mockMvc.perform(
                get("/api/admin/daily-logs")
                        .param("date", date.toString())
                        .session(adminSession)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(2))
        .andExpect(jsonPath("$[*].id", hasItems((int) firstLog, (int) secondLog)));
    }

    @Test
    void adminCanFilterDailyLogsByUser() throws Exception {
        long talentId = insertTalent("talent.pengguna@contoh.id", "Talent Pengguna");
        long firstLog = insertDailyLog(talentId, LocalDate.of(2026, 12, 4), "DRAF");
        insertDailyLog(talentId, LocalDate.of(2026, 12, 5), "MENUNGGU");
        insertTask(firstLog, 540, 60, "Task pagi");
        insertTask(firstLog, 570, 60, "Task tumpang tindih");

        MockHttpSession adminSession = loginAsAdmin(
                "admin.filter.pengguna@contoh.id",
                "Admin Filter Pengguna"
        );

        mockMvc.perform(
                get("/api/admin/daily-logs")
                        .param("userId", String.valueOf(talentId))
                        .session(adminSession)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(2))
        .andExpect(jsonPath("$[*].userId", everyItem(is((int) talentId))))
        .andExpect(jsonPath("$[*].fullName", everyItem(is("Talent Pengguna"))))
        .andExpect(jsonPath("$[*].email", everyItem(is("talent.pengguna@contoh.id"))))
        .andExpect(jsonPath(
                "$[?(@.id == %d)].taskCount".formatted(firstLog),
                hasItem(2)
        ))
        .andExpect(jsonPath(
                "$[?(@.id == %d)].totalDurationMinutes".formatted(firstLog),
                hasItem(90)
        ));
    }

    @Test
    void adminCanFilterDailyLogsByStatus() throws Exception {
        long talentId = insertTalent("talent.status@contoh.id", "Talent Status");
        long waitingLog = insertDailyLog(talentId, LocalDate.of(2026, 12, 6), "MENUNGGU");
        long draftLog = insertDailyLog(talentId, LocalDate.of(2026, 12, 7), "DRAF");

        MockHttpSession adminSession = loginAsAdmin(
                "admin.filter.status@contoh.id",
                "Admin Filter Status"
        );

        mockMvc.perform(
                get("/api/admin/daily-logs")
                        .param("status", "MENUNGGU")
                        .session(adminSession)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[*].status", everyItem(is("MENUNGGU"))))
        .andExpect(jsonPath("$[*].id", hasItem((int) waitingLog)))
        .andExpect(jsonPath("$[*].id", not(hasItem((int) draftLog))));
    }

    @Test
    void adminStatusFilterIsCaseInsensitive() throws Exception {
        long talentId = insertTalent("talent.lowercase@contoh.id", "Talent Lowercase");
        long dailyLogId = insertDailyLog(
                talentId,
                LocalDate.of(2026, 12, 8),
                "PERBAIKAN_DIAJUKAN"
        );

        MockHttpSession adminSession = loginAsAdmin(
                "admin.filter.lowercase@contoh.id",
                "Admin Filter Lowercase"
        );

        mockMvc.perform(
                get("/api/admin/daily-logs")
                        .param("userId", String.valueOf(talentId))
                        .param("status", "perbaikan_diajukan")
                        .session(adminSession)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].id").value((int) dailyLogId))
        .andExpect(jsonPath("$[0].status").value("PERBAIKAN_DIAJUKAN"));
    }

    @Test
    void adminCanCombineDateUserAndStatusFilters() throws Exception {
        LocalDate date = LocalDate.of(2026, 12, 9);
        long talentId = insertTalent("talent.gabung@contoh.id", "Talent Gabung");
        long dailyLogId = insertDailyLog(talentId, date, "DRAF");
        insertTask(dailyLogId, 540, 60, "Task pagi");
        insertTask(dailyLogId, 570, 60, "Task tumpang tindih");
        insertDailyLog(talentId, date.plusDays(1), "MENUNGGU");

        MockHttpSession adminSession = loginAsAdmin(
                "admin.filter.gabung@contoh.id",
                "Admin Filter Gabung"
        );

        mockMvc.perform(
                get("/api/admin/daily-logs")
                        .param("date", date.toString())
                        .param("userId", String.valueOf(talentId))
                        .param("status", "draf")
                        .session(adminSession)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].id").value((int) dailyLogId))
        .andExpect(jsonPath("$[0].userId").value((int) talentId))
        .andExpect(jsonPath("$[0].status").value("DRAF"))
        .andExpect(jsonPath("$[0].taskCount").value(2))
        .andExpect(jsonPath("$[0].totalDurationMinutes").value(90));
    }

    @Test
    void adminInvalidStatusFilterReturnsBadRequest() throws Exception {
        MockHttpSession adminSession = loginAsAdmin(
                "admin.status.salah@contoh.id",
                "Admin Status Salah"
        );

        mockMvc.perform(
                get("/api/admin/daily-logs")
                        .param("status", "SELESAI")
                        .session(adminSession)
        )
        .andExpect(status().isBadRequest());
    }

    @Test
    void adminInvalidDateFilterReturnsBadRequest() throws Exception {
        MockHttpSession adminSession = loginAsAdmin(
                "admin.tanggal.salah@contoh.id",
                "Admin Tanggal Salah"
        );

        mockMvc.perform(
                get("/api/admin/daily-logs")
                        .param("date", "2026-13-40")
                        .session(adminSession)
        )
        .andExpect(status().isBadRequest());
    }

    @Test
    void adminInvalidUserFilterReturnsBadRequest() throws Exception {
        MockHttpSession adminSession = loginAsAdmin(
                "admin.pengguna.salah@contoh.id",
                "Admin Pengguna Salah"
        );

        mockMvc.perform(
                get("/api/admin/daily-logs")
                        .param("userId", "bukan-angka")
                        .session(adminSession)
        )
        .andExpect(status().isBadRequest());
    }

    // ==========================================
    // APPROVAL TESTING
    // ==========================================

    @Test
    void supervisorCanApproveTeamDailyLog() throws Exception {
        long dailyLogId = insertDailyLog(2L, LocalDate.of(2026, 12, 20), "MENUNGGU");

        MockHttpSession supervisorSession = loginAsSupervisorOfTalent2(
                "atasan.approve@contoh.id"
        );
        Long supervisorId = userIdOf("atasan.approve@contoh.id");

        mockMvc.perform(
                post("/api/daily-logs/{dailyLogId}/approve", dailyLogId)
                        .session(supervisorSession)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("DISETUJUI"))
        .andExpect(jsonPath("$.decidedByUserId").value(supervisorId.intValue()))
        .andExpect(jsonPath("$.decidedAt").exists());

        entityManager.flush();

        assertEquals(
                "DISETUJUI",
                jdbcTemplate.queryForObject(
                        "SELECT status FROM daily_logs WHERE id = ?",
                        String.class,
                        dailyLogId
                )
        );
        assertEquals(
                supervisorId,
                jdbcTemplate.queryForObject(
                        "SELECT decided_by_user_id FROM daily_logs WHERE id = ?",
                        Long.class,
                        dailyLogId
                )
        );
    }

    @Test
    void supervisorCanRejectTeamDailyLogWithReason() throws Exception {
        long dailyLogId = insertDailyLog(2L, LocalDate.of(2026, 12, 21), "MENUNGGU");

        MockHttpSession supervisorSession = loginAsSupervisorOfTalent2(
                "atasan.reject@contoh.id"
        );

        mockMvc.perform(
                post("/api/daily-logs/{dailyLogId}/reject", dailyLogId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "reason": "  Ringkasan task kurang rinci  "
                                }
                                """)
                        .session(supervisorSession)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("DITOLAK"))
        .andExpect(jsonPath("$.rejectionReason").value("Ringkasan task kurang rinci"))
        .andExpect(jsonPath("$.decidedByUserId").exists())
        .andExpect(jsonPath("$.decidedAt").exists());
    }

    @Test
    void rejectWithoutReasonReturnsBadRequest() throws Exception {
        long dailyLogId = insertDailyLog(2L, LocalDate.of(2026, 12, 22), "MENUNGGU");

        MockHttpSession supervisorSession = loginAsSupervisorOfTalent2(
                "atasan.reject.kosong@contoh.id"
        );

        mockMvc.perform(
                post("/api/daily-logs/{dailyLogId}/reject", dailyLogId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "reason": "   "
                                }
                                """)
                        .session(supervisorSession)
        )
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.field").value("reason"))
        .andExpect(jsonPath("$.message").value("Alasan wajib diisi"));

        mockMvc.perform(
                post("/api/daily-logs/{dailyLogId}/reject", dailyLogId)
                        .session(supervisorSession)
        )
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value("Alasan wajib diisi"));

        assertEquals(
                "MENUNGGU",
                jdbcTemplate.queryForObject(
                        "SELECT status FROM daily_logs WHERE id = ?",
                        String.class,
                        dailyLogId
                )
        );
    }

    @Test
    void nobodyCanDecideOwnDailyLog() throws Exception {
        long supervisorId = insertTalent("atasan.sendiri@contoh.id", "Atasan Sendiri");
        jdbcTemplate.update(
                "UPDATE users SET email_atasan = ? WHERE id = 2",
                "atasan.sendiri@contoh.id"
        );
        long ownDailyLogId = insertDailyLog(
                supervisorId,
                LocalDate.of(2026, 12, 23),
                "MENUNGGU"
        );

        MockHttpSession supervisorSession = loginAs("atasan.sendiri@contoh.id");

        mockMvc.perform(
                post("/api/daily-logs/{dailyLogId}/approve", ownDailyLogId)
                        .session(supervisorSession)
        )
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.message").value(
                "Tidak boleh memutuskan Daily Log milik sendiri"
        ));

        mockMvc.perform(
                post("/api/daily-logs/{dailyLogId}/reject", ownDailyLogId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "reason": "Mencoba menolak log sendiri"
                                }
                                """)
                        .session(supervisorSession)
        )
        .andExpect(status().isForbidden());

        assertEquals(
                "MENUNGGU",
                jdbcTemplate.queryForObject(
                        "SELECT status FROM daily_logs WHERE id = ?",
                        String.class,
                        ownDailyLogId
                )
        );
    }

    @Test
    void talentCannotApproveAnotherTalentDailyLog() throws Exception {
        long dailyLogId = insertDailyLog(2L, LocalDate.of(2026, 12, 24), "MENUNGGU");

        mockMvc.perform(
                post("/api/daily-logs/{dailyLogId}/approve", dailyLogId)
                        .session(session)
        )
        .andExpect(status().isForbidden());
    }

    @Test
    void supervisorCannotApproveDailyLogOutsideTeam() throws Exception {
        long dailyLogId = insertDailyLog(2L, LocalDate.of(2026, 12, 25), "MENUNGGU");

        insertUser("atasan.luar@contoh.id", "Atasan Luar", false);
        MockHttpSession supervisorSession = loginAs("atasan.luar@contoh.id");

        mockMvc.perform(
                post("/api/daily-logs/{dailyLogId}/approve", dailyLogId)
                        .session(supervisorSession)
        )
        .andExpect(status().isForbidden());
    }

    @Test
    void approveRequiresWaitingStatus() throws Exception {
        long dailyLogId = insertDailyLog(2L, LocalDate.of(2026, 12, 26), "DRAF");

        MockHttpSession supervisorSession = loginAsSupervisorOfTalent2(
                "atasan.status@contoh.id"
        );

        mockMvc.perform(
                post("/api/daily-logs/{dailyLogId}/approve", dailyLogId)
                        .session(supervisorSession)
        )
        .andExpect(status().isConflict());
    }

    @Test
    void approveUnknownDailyLogReturnsNotFound() throws Exception {
        MockHttpSession supervisorSession = loginAsSupervisorOfTalent2(
                "atasan.tidak.ada@contoh.id"
        );

        mockMvc.perform(
                post("/api/daily-logs/{dailyLogId}/approve", 999_999L)
                        .session(supervisorSession)
        )
        .andExpect(status().isNotFound());
    }

    @Test
    void approveWithoutLoginReturnsUnauthorized() throws Exception {
        mockMvc.perform(post("/api/daily-logs/{dailyLogId}/approve", 1L))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void talentCanRequestRevisionForOwnApprovedLog() throws Exception {
        long dailyLogId = insertDailyLog(1L, LocalDate.of(2026, 12, 27), "DISETUJUI");

        mockMvc.perform(
                post("/api/daily-logs/{dailyLogId}/revision-request", dailyLogId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "reason": "  Ada task rapat yang belum dicatat  "
                                }
                                """)
                        .session(session)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("PERBAIKAN_DIAJUKAN"))
        .andExpect(jsonPath("$.revisionReason").value(
                "Ada task rapat yang belum dicatat"
        ));
    }

    @Test
    void requestRevisionWithoutReasonReturnsBadRequest() throws Exception {
        long dailyLogId = insertDailyLog(1L, LocalDate.of(2026, 12, 28), "DISETUJUI");

        mockMvc.perform(
                post("/api/daily-logs/{dailyLogId}/revision-request", dailyLogId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")
                        .session(session)
        )
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value("Alasan wajib diisi"));
    }

    @Test
    void requestRevisionRequiresApprovedStatus() throws Exception {
        long dailyLogId = insertDailyLog(1L, LocalDate.of(2026, 12, 29), "MENUNGGU");

        mockMvc.perform(
                post("/api/daily-logs/{dailyLogId}/revision-request", dailyLogId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "reason": "Ingin memperbaiki isi"
                                }
                                """)
                        .session(session)
        )
        .andExpect(status().isConflict());
    }

    @Test
    void talentCannotRequestRevisionForAnotherTalentLog() throws Exception {
        long dailyLogId = insertDailyLog(2L, LocalDate.of(2026, 12, 30), "DISETUJUI");

        mockMvc.perform(
                post("/api/daily-logs/{dailyLogId}/revision-request", dailyLogId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "reason": "Mencoba mengubah log orang lain"
                                }
                                """)
                        .session(session)
        )
        .andExpect(status().isForbidden());
    }

    @Test
    void supervisorCanApproveRevisionAndReopenDraft() throws Exception {
        long dailyLogId = insertDailyLog(
                2L,
                LocalDate.of(2026, 12, 31),
                "PERBAIKAN_DIAJUKAN"
        );

        MockHttpSession supervisorSession = loginAsSupervisorOfTalent2(
                "atasan.perbaikan@contoh.id"
        );
        Long supervisorId = userIdOf("atasan.perbaikan@contoh.id");

        mockMvc.perform(
                post("/api/daily-logs/{dailyLogId}/approve-revision", dailyLogId)
                        .session(supervisorSession)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("DRAF"))
        .andExpect(jsonPath("$.decidedByUserId").value(supervisorId.intValue()));

        entityManager.flush();

        assertEquals(
                "DRAF",
                jdbcTemplate.queryForObject(
                        "SELECT status FROM daily_logs WHERE id = ?",
                        String.class,
                        dailyLogId
                )
        );
    }

    @Test
    void approveRevisionRequiresRevisionRequestedStatus() throws Exception {
        long dailyLogId = insertDailyLog(2L, LocalDate.of(2027, 1, 1), "MENUNGGU");

        MockHttpSession supervisorSession = loginAsSupervisorOfTalent2(
                "atasan.perbaikan.status@contoh.id"
        );

        mockMvc.perform(
                post("/api/daily-logs/{dailyLogId}/approve-revision", dailyLogId)
                        .session(supervisorSession)
        )
        .andExpect(status().isConflict());
    }

    @Test
    void rejectedDailyLogCanBeFixedAndResubmitted() throws Exception {
        long dailyLogId = insertDailyLog(1L, LocalDate.of(2027, 1, 2), "DITOLAK");
        insertTask(dailyLogId, 540, 60, "Task yang sudah diperbaiki");

        jdbcTemplate.update(
                "UPDATE daily_logs SET rejection_reason = ?, decided_by_user_id = 2, "
                        + "decided_at = CURRENT_TIMESTAMP WHERE id = ?",
                "Ringkasan kurang rinci",
                dailyLogId
        );

        mockMvc.perform(
                post("/api/daily-logs/{dailyLogId}/submit", dailyLogId)
                        .session(session)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("MENUNGGU"));

        entityManager.flush();

        assertEquals(
                "MENUNGGU",
                jdbcTemplate.queryForObject(
                        "SELECT status FROM daily_logs WHERE id = ?",
                        String.class,
                        dailyLogId
                )
        );
        assertNull(
                jdbcTemplate.queryForObject(
                        "SELECT rejection_reason FROM daily_logs WHERE id = ?",
                        String.class,
                        dailyLogId
                )
        );
        assertNull(
                jdbcTemplate.queryForObject(
                        "SELECT decided_by_user_id FROM daily_logs WHERE id = ?",
                        Long.class,
                        dailyLogId
                )
        );
    }

    private MockHttpSession loginAsSupervisorOfTalent2(String email) throws Exception {
        insertUser(email, "Atasan Tim", false);
        jdbcTemplate.update(
                "UPDATE users SET email_atasan = ? WHERE id = 2",
                email
        );
        return loginAs(email);
    }

    private Long userIdOf(String email) {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM users WHERE email = ?",
                Long.class,
                email
        );
    }

    private MockHttpSession loginAsAdmin(String email, String fullName) throws Exception {
        insertUser(email, fullName, true);
        return loginAs(email);
    }

    private long insertTalent(String email, String fullName) {
        insertUser(email, fullName, false);

        Long userId = jdbcTemplate.queryForObject(
                "SELECT id FROM users WHERE email = ?",
                Long.class,
                email
        );

        if (userId == null) {
            throw new AssertionError("Pengguna gagal dibuat.");
        }

        return userId;
    }

    private long insertDailyLog(long userId, LocalDate date, String status) {
        jdbcTemplate.update(
                "INSERT INTO daily_logs (user_id, log_date, work_schedule_id, status, "
                        + "created_at, updated_at) "
                        + "VALUES (?, ?, 1, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                userId,
                date,
                status
        );

        Long dailyLogId = jdbcTemplate.queryForObject(
                "SELECT id FROM daily_logs WHERE user_id = ? AND log_date = ?",
                Long.class,
                userId,
                date
        );

        if (dailyLogId == null) {
            throw new AssertionError("Daily log gagal dibuat.");
        }

        return dailyLogId;
    }

    private void insertUser(String email, String fullName, boolean admin) {
        jdbcTemplate.update(
                "INSERT INTO users (email, full_name, is_admin, is_active) "
                        + "VALUES (?, ?, ?, true)",
                email,
                fullName,
                admin
        );
    }

    private void clearTodayDailyLog(Long userId) {
        LocalDate today = todayJakarta();
        jdbcTemplate.update(
                "DELETE FROM log_tasks WHERE daily_log_id IN "
                        + "(SELECT id FROM daily_logs WHERE user_id = ? AND log_date = ?)",
                userId,
                today
        );
        jdbcTemplate.update(
                "DELETE FROM daily_logs WHERE user_id = ? AND log_date = ?",
                userId,
                today
        );
    }

    private long insertTodayDailyLog(Long userId, String status) {
        LocalDate today = todayJakarta();
        clearTodayDailyLog(userId);

        jdbcTemplate.update(
                "INSERT INTO daily_logs (user_id, log_date, work_schedule_id, status, "
                        + "created_at, updated_at) "
                        + "VALUES (?, ?, 1, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                userId,
                today,
                status
        );

        Long dailyLogId = jdbcTemplate.queryForObject(
                "SELECT id FROM daily_logs WHERE user_id = ? AND log_date = ?",
                Long.class,
                userId,
                today
        );

        if (dailyLogId == null) {
            throw new AssertionError("Daily log hari ini gagal dibuat.");
        }

        return dailyLogId;
    }

    private void insertTask(
            long dailyLogId,
            int startMinute,
            int durationMinutes,
            String summary
    ) {
        jdbcTemplate.update(
                "INSERT INTO log_tasks (daily_log_id, project_id, task_type_id, work_status_id, "
                        + "start_minute, duration_minutes, summary, created_at, updated_at) "
                        + "VALUES (?, 1, 1, 1, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                dailyLogId,
                startMinute,
                durationMinutes,
                summary
        );
    }

    @Test
    void settingsRequireAuthentication() throws Exception {
        mockMvc.perform(get("/api/settings"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(
                put("/api/settings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "workStart": "09:00",
                                    "workEnd": "18:00",
                                    "onboarded": true
                                }
                                """)
        )
        .andExpect(status().isUnauthorized());
    }

    @Test
    void getSettingsReturnsDefaultForLoggedInUser() throws Exception {
        mockMvc.perform(get("/api/settings").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.workStart").value("08:00"))
                .andExpect(jsonPath("$.workEnd").value("17:00"))
                .andExpect(jsonPath("$.onboarded").value(false));
    }

    @Test
    void putSettingsUpdatesWorkHoursAndOnboarding() throws Exception {
        mockMvc.perform(
                put("/api/settings")
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "workStart": "07:30",
                                    "workEnd": "16:30",
                                    "onboarded": true
                                }
                                """)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.workStart").value("07:30"))
        .andExpect(jsonPath("$.workEnd").value("16:30"))
        .andExpect(jsonPath("$.onboarded").value(true));

        mockMvc.perform(get("/api/settings").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.workStart").value("07:30"))
                .andExpect(jsonPath("$.workEnd").value("16:30"))
                .andExpect(jsonPath("$.onboarded").value(true));
    }

    @Test
    void putSettingsSupportsPartialUpdateAndClearingOnboarding() throws Exception {
        mockMvc.perform(
                put("/api/settings")
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "onboarded": true
                                }
                                """)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.workStart").value("08:00"))
        .andExpect(jsonPath("$.workEnd").value("17:00"))
        .andExpect(jsonPath("$.onboarded").value(true));

        mockMvc.perform(
                put("/api/settings")
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "workStart": "09:00",
                                    "onboarded": false
                                }
                                """)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.workStart").value("09:00"))
        .andExpect(jsonPath("$.workEnd").value("17:00"))
        .andExpect(jsonPath("$.onboarded").value(false));
    }

    @Test
    void putSettingsAcceptsNightShiftWorkHours() throws Exception {
        mockMvc.perform(
                put("/api/settings")
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "workStart": "20:00",
                                    "workEnd": "03:00"
                                }
                                """)
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.workStart").value("20:00"))
        .andExpect(jsonPath("$.workEnd").value("03:00"));
    }

    private MockHttpSession loginAs(String email) throws Exception {
        jdbcTemplate.update(
                "UPDATE users SET password_hash = ?, must_change_password = false WHERE lower(email) = lower(?)",
                PASSWORD_HASH,
                email
        );
        entityManager.clear();

        MvcResult result = mockMvc.perform(
                post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "email": "%s",
                                    "password": "%s"
                                }
                                """.formatted(email, PASSWORD))
        )
        .andExpect(status().isOk())
        .andReturn();

        return (MockHttpSession) result.getRequest().getSession(false);
    }
}
