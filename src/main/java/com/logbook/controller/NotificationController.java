package com.logbook.controller;

import com.logbook.dto.NotificationListResponse;
import com.logbook.entity.User;
import com.logbook.service.NotificationService;
import com.logbook.service.RoleService;
import jakarta.servlet.http.HttpSession;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationService notificationService;
    private final RoleService roleService;

    public NotificationController(NotificationService notificationService, RoleService roleService) {
        this.notificationService = notificationService;
        this.roleService = roleService;
    }

    @GetMapping
    public NotificationListResponse list(
            @RequestParam(name = "limit", defaultValue = "20") int limit,
            HttpSession session
    ) {
        User user = roleService.requireCurrentUser(session);
        return notificationService.list(user.getId(), limit);
    }

    @PostMapping("/read-all")
    public Map<String, Object> markAllRead(HttpSession session) {
        User user = roleService.requireCurrentUser(session);
        notificationService.markAllRead(user.getId());
        return Map.of("ok", true);
    }
}
