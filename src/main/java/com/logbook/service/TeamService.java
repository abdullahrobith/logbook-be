package com.logbook.service;

import com.logbook.dto.DailyLogResponse;
import com.logbook.dto.PendingDayResponse;
import com.logbook.dto.PendingDayStatus;
import com.logbook.dto.TeamMemberResponse;
import com.logbook.dto.TeamScope;
import com.logbook.entity.DailyLog;
import com.logbook.entity.User;
import com.logbook.repository.DailyLogRepository;
import com.logbook.repository.PendingDayCountProjection;
import com.logbook.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Menyusun daftar Tim untuk atasan/admin.
 *
 * <p>Cakupan ATASAN hanya melihat pengguna aktif yang email_atasan-nya adalah
 * email dirinya; cakupan ADMIN melihat seluruh pengguna aktif. Cakupan diberikan
 * eksplisit oleh pemanggil agar pengguna berperan ganda tidak tertukar. Status
 * dan total jam berasal dari Daily Log pada tanggal yang diminta (default hari
 * ini), sedangkan pendingDays menghitung seluruh Daily Log berstatus MENUNGGU.</p>
 */
@Slf4j
@Service
public class TeamService {

    private static final String STATUS_WAITING = "MENUNGGU";
    private static final String STATUS_NOT_STARTED = "BELUM_MULAI";

    private final UserRepository userRepository;
    private final DailyLogRepository dailyLogRepository;
    private final Clock clock;

    public TeamService(
            UserRepository userRepository,
            DailyLogRepository dailyLogRepository,
            Clock clock
    ) {
        this.userRepository = userRepository;
        this.dailyLogRepository = dailyLogRepository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<TeamMemberResponse> getTeam(User actor, TeamScope scope) {
        return getTeam(actor, scope, null);
    }

    /**
     * Menyusun daftar Tim untuk tanggal tertentu. Bila {@code date} null,
     * dipakai tanggal hari ini. Tanggal setelah hari ini ditolak.
     */
    @Transactional(readOnly = true)
    public List<TeamMemberResponse> getTeam(User actor, TeamScope scope, LocalDate date) {
        List<User> members = scope == TeamScope.ADMIN
                ? userRepository.findByActiveTrueOrderByFullNameAsc()
                : userRepository.findByEmailAtasanIgnoreCaseAndActiveTrueOrderByFullNameAsc(
                        actor.getEmail()
                );

        if (members.isEmpty()) {
            log.info("Tidak ada anggota tim untuk User ID {} ({})", actor.getId(), actor.getEmail());
            return List.of();
        }

        LocalDate today = LocalDate.now(clock);
        LocalDate targetDate = date == null ? today : date;

        if (targetDate.isAfter(today)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Tanggal tidak boleh melebihi hari ini"
            );
        }

        List<Long> memberIds = members.stream()
                .map(User::getId)
                .toList();

        Map<Long, DailyLog> targetLogs = dailyLogRepository
                .findByUserIdInAndLogDate(memberIds, targetDate)
                .stream()
                .collect(Collectors.toMap(DailyLog::getUserId, Function.identity()));

        Map<Long, Long> pendingDays = dailyLogRepository
                .countByUserIdInAndStatus(memberIds, STATUS_WAITING)
                .stream()
                .collect(Collectors.toMap(
                        PendingDayCountProjection::getUserId,
                        PendingDayCountProjection::getTotal
                ));

        List<TeamMemberResponse> responses = members.stream()
                .map(member -> toResponse(
                        member,
                        targetDate,
                        targetLogs.get(member.getId()),
                        pendingDays.getOrDefault(member.getId(), 0L)
                ))
                .toList();

        log.info("Berhasil menyusun {} anggota tim (scope {}, tanggal {}) untuk User ID {} ({})",
                responses.size(), scope, targetDate, actor.getId(), actor.getEmail());
        return responses;
    }

    /**
     * Daftar hari menunggu persetujuan. Bila {@code member} diberikan, hanya
     * anggota itu yang diambil; jika tidak, atasan mendapat bawahannya dan admin
     * mendapat seluruh pengguna aktif.
     */
    @Transactional(readOnly = true)
    public List<PendingDayResponse> getPendingDays(User actor, User member) {
        return getPendingDays(actor, member, PendingDayStatus.MENUNGGU);
    }

    /**
     * Daftar hari berdasarkan status persetujuan. Bila {@code member} diberikan,
     * hanya anggota itu yang diambil.
     */
    @Transactional(readOnly = true)
    public List<PendingDayResponse> getPendingDays(User actor, User member, PendingDayStatus status) {
        List<User> members = member != null
                ? List.of(member)
                : (actor.isAdmin()
                        ? userRepository.findByActiveTrueOrderByFullNameAsc()
                        : userRepository.findByEmailAtasanIgnoreCaseAndActiveTrueOrderByFullNameAsc(
                                actor.getEmail()
                        ));

        if (members.isEmpty()) {
            log.info("Tidak ada hari berstatus {} untuk User ID {} ({})", status, actor.getId(), actor.getEmail());
            return List.of();
        }

        List<Long> memberIds = members.stream().map(User::getId).toList();
        List<PendingDayResponse> responses = dailyLogRepository
                .findPendingByUserIds(memberIds, status.name())
                .stream()
                .map(log -> new PendingDayResponse(
                        log.getUserId(),
                        log.getId(),
                        log.getLogDate(),
                        DailyLogResponse.calculateUnionDuration(log.getTasks()),
                        log.getSubmittedAt(),
                        log.isAutoSubmitted()
                ))
                .toList();

        log.info("Berhasil menyusun {} hari berstatus {} untuk User ID {} ({})",
                responses.size(), status, actor.getId(), actor.getEmail());
        return responses;
    }

    private TeamMemberResponse toResponse(
            User member,
            LocalDate today,
            DailyLog todayLog,
            long pendingDays
    ) {
        if (todayLog == null) {
            return new TeamMemberResponse(
                    member.getId(),
                    member.getFullName(),
                    member.getEmail(),
                    member.getJenis(),
                    today,
                    null,
                    STATUS_NOT_STARTED,
                    0,
                    pendingDays
            );
        }

        return new TeamMemberResponse(
                member.getId(),
                member.getFullName(),
                member.getEmail(),
                member.getJenis(),
                today,
                todayLog.getId(),
                todayLog.getStatus(),
                DailyLogResponse.calculateUnionDuration(todayLog.getTasks()),
                pendingDays
        );
    }
}
