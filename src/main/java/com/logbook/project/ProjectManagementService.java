package com.logbook.project;

import com.logbook.entity.User;
import com.logbook.exception.ApiException;
import com.logbook.repository.UserRepository;
import com.logbook.service.RoleService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Pembuatan proyek dan penugasan talent dengan pembatasan peran admin/atasan. */
@Slf4j
@Service
public class ProjectManagementService {

    private static final Pattern HEX_COLOR = Pattern.compile("^#[0-9a-fA-F]{6}$");

    private final ProjectManagementRepository repository;
    private final UserRepository userRepository;
    private final RoleService roleService;

    public ProjectManagementService(
            ProjectManagementRepository repository,
            UserRepository userRepository,
            RoleService roleService
    ) {
        this.repository = repository;
        this.userRepository = userRepository;
        this.roleService = roleService;
    }

    @Transactional(readOnly = true)
    public List<ManagedClientResponse> listClients() {
        return repository.findActiveClients().stream()
                .map(client -> new ManagedClientResponse(
                        client.clientId(),
                        client.clientName(),
                        client.color()
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<ManagedProjectResponse> listProjects(User actor, boolean restrictToSupervisor) {
        Map<Long, List<ManagedTalentResponse>> talentsByProject = new HashMap<>();

        for (ProjectManagementRepository.MemberRow member : repository.findActiveMembers()) {
            if (!canSeeMember(actor, member, restrictToSupervisor)) {
                continue;
            }
            talentsByProject.computeIfAbsent(member.projectId(), ignored -> new ArrayList<>())
                    .add(new ManagedTalentResponse(
                            member.userId(),
                            member.fullName(),
                            member.email(),
                            null
                    ));
        }

        return repository.findActiveProjects().stream()
                .map(project -> new ManagedProjectResponse(
                        project.projectId(),
                        project.projectName(),
                        project.clientName(),
                        project.color(),
                        talentsByProject.getOrDefault(project.projectId(), List.of())
                ))
                .filter(project -> !restrictToSupervisor || !project.talents().isEmpty())
                .toList();
    }

    @Transactional(readOnly = true)
    public List<ManagedTalentResponse> listTalents(User actor, boolean restrictToSupervisor) {
        List<User> talents = (actor.isAdmin() && !restrictToSupervisor)
                ? userRepository.findByActiveTrueAndAdminFalseOrderByFullNameAsc()
                : userRepository
                        .findByEmailAtasanIgnoreCaseAndActiveTrueOrderByFullNameAsc(actor.getEmail())
                        .stream()
                        .filter(talent -> !talent.isAdmin())
                        .toList();

        return talents.stream()
                .map(talent -> new ManagedTalentResponse(
                        talent.getId(),
                        talent.getFullName(),
                        talent.getEmail(),
                        talent.getJenis()
                ))
                .toList();
    }

    @Transactional
    public ManagedProjectResponse createProject(User actor, CreateProjectRequest request) {
        String projectName = requireText(request.name(), "Nama proyek", 120);
        String clientName = requireText(request.clientName(), "Nama client", 120);
        String color = requireText(request.color(), "Warna", 16);
        if (!HEX_COLOR.matcher(color).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Warna harus berupa kode hex seperti #1565C0");
        }

        List<User> talents = requireTalents(actor, request.talentIds(), false);

        Long clientId = repository.findActiveClientIdByName(clientName)
                .orElseGet(() -> repository.createClient(clientName, color));
        long projectId = repository.createProject(clientId, projectName);
        talents.forEach(talent -> repository.assign(projectId, talent.getId()));

        log.info("Proyek {} (ID {}) dibuat dan ditugaskan ke {} talent oleh User ID {}",
                projectName, projectId, talents.size(), actor.getId());
        return requireManagedProject(actor, projectId);
    }

    @Transactional
    public ManagedProjectResponse assignProject(
            User actor,
            Long projectId,
            AssignProjectRequest request
    ) {
        if (projectId == null || projectId <= 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ID proyek tidak valid");
        }
        if (!repository.existsActiveProject(projectId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Proyek tidak ditemukan");
        }

        List<User> talents = requireTalents(actor, request.talentIds(), false);
        talents.forEach(talent -> repository.assign(projectId, talent.getId()));

        log.info("Proyek ID {} ditugaskan ke {} talent oleh User ID {}",
                projectId, talents.size(), actor.getId());
        return requireManagedProject(actor, projectId);
    }

    @Transactional
    public void deleteProject(User actor, Long projectId) {
        if (projectId == null || projectId <= 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ID proyek tidak valid");
        }
        if (!actor.isAdmin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Hanya admin yang dapat menghapus proyek");
        }
        if (!repository.existsActiveProject(projectId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Proyek tidak ditemukan");
        }

        repository.deactivateProject(projectId);
        log.info("Proyek ID {} dinonaktifkan oleh User ID {}", projectId, actor.getId());
    }

    @Transactional
    public void unassignTalentFromProject(User actor, Long projectId, Long talentId, boolean restrictToSupervisor) {
        if (projectId == null || projectId <= 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ID proyek tidak valid");
        }
        if (talentId == null || talentId <= 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ID talent tidak valid");
        }
        if (!repository.existsActiveProject(projectId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Proyek tidak ditemukan");
        }

        requireAssignableTalent(actor, talentId, restrictToSupervisor);

        if (!repository.hasActiveMembership(projectId, talentId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Talent tidak ditugaskan pada proyek ini");
        }

        repository.unassign(projectId, talentId);
        log.info("Proyek ID {} dihapus dari talent ID {} oleh User ID {}",
                projectId, talentId, actor.getId());
    }

    private List<User> requireTalents(User actor, List<Long> talentIds, boolean restrictToSupervisor) {
        if (talentIds == null || talentIds.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Pilih minimal satu talent");
        }

        Set<Long> uniqueIds = new LinkedHashSet<>();
        List<User> talents = new ArrayList<>();
        for (Long talentId : talentIds) {
            if (talentId == null || talentId <= 0) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "Talent tidak valid");
            }
            if (uniqueIds.add(talentId)) {
                talents.add(requireAssignableTalent(actor, talentId, restrictToSupervisor));
            }
        }
        return talents;
    }

    private User requireAssignableTalent(User actor, Long talentId, boolean restrictToSupervisor) {
        User talent = roleService.requireCanViewTalent(actor, talentId);

        if (talent.isAdmin()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Admin tidak dapat diberi proyek");
        }
        
        // If we are in supervisor mode (atasan), restrict even if the actor is an admin.
        if (restrictToSupervisor) {
            if (!roleService.isSupervisorOf(actor, talent)) {
                throw new ApiException(HttpStatus.FORBIDDEN, "Tidak memiliki akses ke talent ini");
            }
        } else {
            // Admin mode: admin can do anything, supervisors only their own.
            if (!actor.isAdmin() && !roleService.isSupervisorOf(actor, talent)) {
                throw new ApiException(HttpStatus.FORBIDDEN, "Tidak memiliki akses ke talent ini");
            }
        }
        return talent;
    }

    private ManagedProjectResponse requireManagedProject(User actor, long projectId) {
        return listProjects(actor, false).stream()
                .filter(project -> project.projectId().equals(projectId))
                .findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Proyek tidak ditemukan"));
    }

    private boolean canSeeMember(User actor, ProjectManagementRepository.MemberRow member, boolean restrictToSupervisor) {
        if (actor.isAdmin() && !restrictToSupervisor) {
            return true;
        }
        return actor.getEmail() != null
                && member.emailAtasan() != null
                && member.emailAtasan().equalsIgnoreCase(actor.getEmail());
    }

    private String requireText(String value, String label, int maxLength) {
        if (value == null || value.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, label + " wajib diisi");
        }
        String trimmed = value.trim();
        if (trimmed.length() > maxLength) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    label + " maksimal " + maxLength + " karakter"
            );
        }
        return trimmed;
    }
}
