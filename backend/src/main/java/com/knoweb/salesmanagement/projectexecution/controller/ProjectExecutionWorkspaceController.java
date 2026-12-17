package com.knoweb.salesmanagement.projectexecution.controller;

import com.knoweb.salesmanagement.projectexecution.dto.ExecutionWorkspaceDTO;
import com.knoweb.salesmanagement.projectexecution.dto.ProjectClosureDTO;
import com.knoweb.salesmanagement.projectexecution.dto.SetupWorkspaceDTO;
import com.knoweb.salesmanagement.projectexecution.service.ProjectExecutionWorkspaceService;
import com.knoweb.salesmanagement.security.principal.CustomUserDetails;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/project-execution/workspaces")
public class ProjectExecutionWorkspaceController {

    private final ProjectExecutionWorkspaceService workspaceService;

    public ProjectExecutionWorkspaceController(ProjectExecutionWorkspaceService workspaceService) {
        this.workspaceService = workspaceService;
    }

    @PostMapping
    @PreAuthorize("hasAuthority('PROJECT_EXECUTION_WRITE')")
    public ResponseEntity<ExecutionWorkspaceDTO> createWorkspace(
            @RequestParam UUID technicalProjectId,
            @RequestParam(required = false) UUID projectManagerId) {
        return ResponseEntity.ok(workspaceService.createWorkspace(technicalProjectId, projectManagerId));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('PROJECT_EXECUTION_READ')")
    public ResponseEntity<List<ExecutionWorkspaceDTO>> getAllWorkspaces(@AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.ok(workspaceService.getAllWorkspaces(userDetails.getId(), userDetails.getAuthorities()));
    }

    @GetMapping("/eligible")
    @PreAuthorize("hasAuthority('PROJECT_EXECUTION_WRITE')")
    public ResponseEntity<List<ExecutionWorkspaceDTO>> getEligibleProjects() {
        return ResponseEntity.ok(workspaceService.getEligibleProjects());
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('PROJECT_EXECUTION_READ')")
    public ResponseEntity<ExecutionWorkspaceDTO> getWorkspaceById(
            @PathVariable UUID id,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.ok(workspaceService.getWorkspaceById(id, userDetails.getId(), userDetails.getAuthorities()));
    }

    @PutMapping("/{id}/setup")
    @PreAuthorize("hasAuthority('PROJECT_EXECUTION_WRITE')")
    public ResponseEntity<ExecutionWorkspaceDTO> setupWorkspace(
            @PathVariable UUID id,
            @Valid @RequestBody SetupWorkspaceDTO dto) {
        return ResponseEntity.ok(workspaceService.setupWorkspace(id, dto));
    }

    @PutMapping("/{id}/closure")
    @PreAuthorize("hasAuthority('PROJECT_EXECUTION_WRITE')")
    public ResponseEntity<ExecutionWorkspaceDTO> updateClosure(
            @PathVariable UUID id,
            @Valid @RequestBody ProjectClosureDTO dto,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.ok(workspaceService.updateClosure(id, dto, userDetails.getId(), userDetails.getAuthorities()));
    }

    @PostMapping("/{id}/close")
    @PreAuthorize("hasAuthority('PROJECT_EXECUTION_WRITE')")
    public ResponseEntity<ExecutionWorkspaceDTO> closeWorkspace(
            @PathVariable UUID id,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.ok(workspaceService.closeWorkspace(id, userDetails.getId(), userDetails.getAuthorities()));
    }
}
