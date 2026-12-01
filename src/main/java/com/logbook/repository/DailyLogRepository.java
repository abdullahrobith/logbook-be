package com.logbook.repository;

import com.logbook.entity.DailyLog;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface DailyLogRepository extends JpaRepository<DailyLog, Long> {

    Optional<DailyLog> findByUserIdAndLogDate(Long userId, LocalDate logDate);

    Optional<DailyLog> findByIdAndUserId(Long id, Long userId);

    @EntityGraph(attributePaths = "tasks")
    List<DailyLog> findByUserIdInAndLogDate(Collection<Long> userIds, LocalDate logDate);

    /**
     * Draf yang tanggalnya sudah lewat, dipakai tugas berkala untuk kirim
     * otomatis. Pemeriksaan batas hari tetap dilakukan per baris memakai
     * {@link com.logbook.service.DeadlineService}.
     */
    @EntityGraph(attributePaths = "tasks")
    @Query("""
            select distinct dl
            from DailyLog dl
            where dl.logDate <= :today
              and upper(dl.status) = 'DRAF'
            order by dl.logDate
            """)
    List<DailyLog> findDraftsUpTo(@Param("today") LocalDate today);

    /**
     * Seluruh Daily Log dalam rentang tanggal, tanpa memuat task. Dipakai tugas
     * berkala untuk mengetahui hari yang sudah berisi.
     */
    List<DailyLog> findByLogDateBetween(LocalDate startDate, LocalDate endDate);

    @EntityGraph(attributePaths = "tasks")
    @Query("""
            select distinct dl
            from DailyLog dl
            where dl.logDate = coalesce(:logDate, dl.logDate)
              and dl.userId = coalesce(:userId, dl.userId)
              and upper(dl.status) = coalesce(
                    upper(cast(:status as string)),
                    upper(dl.status)
                  )
            order by dl.logDate desc, dl.id desc
            """)
    List<DailyLog> findForAdmin(
            @Param("logDate") LocalDate logDate,
            @Param("userId") Long userId,
            @Param("status") String status
    );

    @Query("""
            select dl.userId as userId, count(dl) as total
            from DailyLog dl
            where dl.userId in :userIds
              and dl.status = :status
            group by dl.userId
            """)
    List<PendingDayCountProjection> countByUserIdInAndStatus(
            @Param("userIds") Collection<Long> userIds,
            @Param("status") String status
    );

    /**
     * Seluruh Daily Log menunggu milik sekumpulan pengguna, lengkap dengan task
     * untuk menghitung durasi union. Dipakai daftar hari menunggu pada halaman Tim.
     */
    @EntityGraph(attributePaths = "tasks")
    @Query("""
            select distinct dl
            from DailyLog dl
            where dl.userId in :userIds
              and upper(dl.status) = upper(:status)
            order by dl.logDate desc, dl.id desc
            """)
    List<DailyLog> findPendingByUserIds(
            @Param("userIds") Collection<Long> userIds,
            @Param("status") String status
    );

    @Modifying
    @Query(value = """
            INSERT INTO daily_logs (
                user_id,
                log_date,
                work_schedule_id,
                status,
                created_at,
                updated_at
            )
            VALUES (
                :userId,
                :logDate,
                :workScheduleId,
                :status,
                :now,
                :now
            )
            ON CONFLICT (user_id, log_date) DO NOTHING
            """, nativeQuery = true)
    int insertDraftIfAbsent(
            @Param("userId") Long userId,
            @Param("logDate") LocalDate logDate,
            @Param("workScheduleId") Short workScheduleId,
            @Param("status") String status,
            @Param("now") OffsetDateTime now
    );

    List<DailyLog> findByUserIdAndLogDateBetween(Long userId, LocalDate startDate, LocalDate endDate);
}
