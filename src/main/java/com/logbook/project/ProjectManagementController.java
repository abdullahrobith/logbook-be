package com.logbook.project;

import com.logbook.entity.User;
import com.logbook.exception.ApiException;
import com.logbook.service.RoleService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpSession;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** API kelola proyek untuk admin dan atasan. */
@Slf4j
@RestController
@RequestMapping("/api/project-management")
@Tag(name = "Admin & Atasan API", description = "Endpoint kelola proyek talent")
public class ProjectManagementController {

    private final RoleService roleService;
    private final ProjectManagementService service;

    public ProjectManagementController(RoleService roleService, ProjectManagementService service) {
        this.roleService = roleService;
        this.service = service;
    }

    @GetMapping("/clients")
    public List<ManagedClientResponse> listClients(HttpSession session) {
        roleService.requireSupervisorOrAdmin(session);
        return service.listClients();
    }

    @GetMapping("/projects")
    public List<ManagedProjectResponse> listProjects(
            @RequestParam(name = "audience", required = false) String audience,
            HttpSession session
    ) {
        User actor = roleService.requireSupervisorOrAdmin(session);
        boolean restrictToSupervisor = "atasan".equalsIgnoreCase(audience);
        return service.listProjects(actor, restrictToSupervisor);
    }

    @GetMapping("/talents")
    public List<ManagedTalentResponse> listTalents(
            @RequestParam(name = "audience", required = false) String audience,
            HttpSession session
    ) {
        User actor = roleService.requireSupervisorOrAdmin(session);
        boolean restrictToSupervisor = "atasan".equalsIgnoreCase(audience);
        return service.listTalents(actor, restrictToSupervisor);
    }

    @PostMapping("/projects")
    public ResponseEntity<ManagedProjectResponse> createProject(
            @RequestBody CreateProjectRequest request,
            HttpSession session
    ) {
        User actor = roleService.requireSupervisorOrAdmin(session);
        log.info("Menerima request buat proyek oleh User ID {} ({})", actor.getId(), actor.getEmail());
        return ResponseEntity.status(HttpStatus.CREATED).body(service.createProject(actor, request));
    }

    @PostMapping("/projects/{projectId}/assign")
    public ManagedProjectResponse assignProject(
            @PathVariable Long projectId,
            @RequestBody AssignProjectRequest request,
            HttpSession session
    ) {
        User actor = roleService.requireSupervisorOrAdmin(session);
        if (projectId == null || projectId <= 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ID proyek tidak valid");
        }
        log.info("Menerima request tugaskan proyek {} oleh User ID {} ({})",
                projectId, actor.getId(), actor.getEmail());
        return service.assignProject(actor, projectId, request);
    }

    @DeleteMapping("/projects/{projectId}")
    public ResponseEntity<Void> deleteProject(
            @PathVariable Long projectId,
            HttpSession session
    ) {
        User actor = roleService.requireAdmin(session);
        if (projectId == null || projectId <= 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ID proyek tidak valid");
        }
        log.info("Menerima request hapus proyek {} oleh User ID {} ({})",
                projectId, actor.getId(), actor.getEmail());
        service.deleteProject(actor, projectId);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/projects/{projectId}/talents/{talentId}")
    public ResponseEntity<Void> unassignTalentFromProject(
            @PathVariable Long projectId,
            @PathVariable Long talentId,
            @RequestParam(name = "audience", required = false) String audience,
            HttpSession session
    ) {
        User actor = roleService.requireSupervisorOrAdmin(session);
        if (projectId == null || projectId <= 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ID proyek tidak valid");
        }
        if (talentId == null || talentId <= 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ID talent tidak valid");
        }
        boolean restrictToSupervisor = "atasan".equalsIgnoreCase(audience);
        log.info("Menerima request hapus proyek {} dari talent {} oleh User ID {} ({})",
                projectId, talentId, actor.getId(), actor.getEmail());
        service.unassignTalentFromProject(actor, projectId, talentId, restrictToSupervisor);
        return ResponseEntity.noContent().build();
    }
}
