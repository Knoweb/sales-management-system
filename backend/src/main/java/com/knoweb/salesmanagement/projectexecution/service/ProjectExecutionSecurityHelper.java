package com.knoweb.salesmanagement.projectexecution.service;

import com.knoweb.salesmanagement.employee.entity.Employee;
import com.knoweb.salesmanagement.employee.repository.EmployeeRepository;
import com.knoweb.salesmanagement.projectexecution.entity.ProjectExecutionWorkspace;
import com.knoweb.salesmanagement.projectexecution.repository.ProjectExecutionWorkspaceRepository;
import com.knoweb.salesmanagement.technicalproject.repository.ProjectTeamMemberRepository;
import com.knoweb.salesmanagement.technicalproject.enums.ProjectTeamMemberStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.UUID;

@Component
public class ProjectExecutionSecurityHelper {

    private final ProjectExecutionWorkspaceRepository workspaceRepository;
    private final EmployeeRepository employeeRepository;
    private final ProjectTeamMemberRepository teamMemberRepository;

    public ProjectExecutionSecurityHelper(ProjectExecutionWorkspaceRepository workspaceRepository, EmployeeRepository employeeRepository, ProjectTeamMemberRepository teamMemberRepository) {
        this.workspaceRepository = workspaceRepository;
        this.employeeRepository = employeeRepository;
        this.teamMemberRepository = teamMemberRepository;
    }

    public boolean isSystemAdmin(Collection<? extends GrantedAuthority> authorities) {
        return authorities.stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_SYSTEM_ADMIN") || a.getAuthority().equals("SYSTEM_ADMIN"));
    }

    public boolean isTopManagement(Collection<? extends GrantedAuthority> authorities) {
        return authorities.stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_TOP_MANAGEMENT") || a.getAuthority().equals("TOP_MANAGEMENT"));
    }

    public boolean isProjectManagerRole(Collection<? extends GrantedAuthority> authorities) {
        return authorities.stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_PROJECT_MANAGER") || a.getAuthority().equals("PROJECT_MANAGER"));
    }

    public ProjectExecutionWorkspace getWorkspaceAndVerifyWriteAccess(UUID workspaceId, UUID userId, Collection<? extends GrantedAuthority> authorities) {
        ProjectExecutionWorkspace workspace = workspaceRepository.findById(workspaceId)
                .orElseThrow(() -> new RuntimeException("Workspace not found"));

        assertWorkspaceNotClosed(workspace);

        if (isSystemAdmin(authorities)) {
            throw new AccessDeniedException("SYSTEM_ADMIN is blocked from operational project execution mutations");
        }

        boolean hasWriteAuthority = authorities.stream().anyMatch(a -> a.getAuthority().equals("PROJECT_EXECUTION_WRITE"));
        if (!hasWriteAuthority) {
            throw new AccessDeniedException("User does not have write permission for project execution");
        }

        boolean isProjectManager = false;
        if (workspace.getProjectManager() != null) {
            Employee employee = employeeRepository.findByUserId(userId).orElse(null);
            if (employee != null) {
                isProjectManager = workspace.getProjectManager().getId().equals(employee.getId());
            }
        }

        if (!isProjectManager) {
            throw new AccessDeniedException("User is not the assigned Project Manager for this workspace");
        }

        return workspace;
    }

    public void verifyAssignedProjectManager(ProjectExecutionWorkspace workspace, UUID userId, Collection<? extends GrantedAuthority> authorities) {
        if (isSystemAdmin(authorities)) {
            throw new AccessDeniedException("SYSTEM_ADMIN is blocked from operational project execution mutations");
        }

        boolean isProjectManager = false;
        if (workspace.getProjectManager() != null) {
            Employee employee = employeeRepository.findByUserId(userId).orElse(null);
            if (employee != null) {
                isProjectManager = workspace.getProjectManager().getId().equals(employee.getId());
            }
        }

        if (!isProjectManager) {
            throw new AccessDeniedException("User is not the assigned Project Manager for this workspace");
        }
    }

    public ProjectExecutionWorkspace getWorkspaceAndVerifyReadAccess(UUID workspaceId, UUID userId, Collection<? extends GrantedAuthority> authorities) {
        ProjectExecutionWorkspace workspace = workspaceRepository.findById(workspaceId)
                .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.NOT_FOUND, "Workspace not found"));

        if (isSystemAdmin(authorities) || isTopManagement(authorities)) {
            return workspace;
        }

        Employee employee = employeeRepository.findByUserId(userId).orElse(null);
        if (employee == null) {
            throw new AccessDeniedException("User is not associated with an employee profile");
        }

        boolean isPmRole = isProjectManagerRole(authorities);
        if (isPmRole) {
            if (workspace.getProjectManager() != null && workspace.getProjectManager().getId().equals(employee.getId())) {
                return workspace;
            }
            throw new AccessDeniedException("User is not the assigned Project Manager for this workspace");
        }

        boolean isMember = teamMemberRepository.existsByTechnicalProjectIdAndEmployeeIdAndStatus(
                workspace.getTechnicalProject().getId(),
                employee.getId(),
                ProjectTeamMemberStatus.ACTIVE
        );

        if (isMember) {
            return workspace;
        }

        throw new AccessDeniedException("User is not an active team member for this project");
    }

    public ProjectExecutionWorkspace getWorkspaceAndVerifyTeamMemberAccess(UUID workspaceId, UUID userId, Collection<? extends GrantedAuthority> authorities, String requiredPermission) {
        ProjectExecutionWorkspace workspace = workspaceRepository.findById(workspaceId)
                .orElseThrow(() -> new RuntimeException("Workspace not found"));

        assertWorkspaceNotClosed(workspace);

        if (isSystemAdmin(authorities)) {
            throw new AccessDeniedException("SYSTEM_ADMIN is blocked from operational project execution mutations");
        }

        boolean hasPermission = authorities.stream().anyMatch(a -> a.getAuthority().equals(requiredPermission));
        if (!hasPermission) {
            throw new AccessDeniedException("User does not have the required permission: " + requiredPermission);
        }

        Employee employee = employeeRepository.findByUserId(userId)
                .orElseThrow(() -> new AccessDeniedException("Employee record not found"));

        validateEmployeeInProjectTeam(workspace, employee.getId());

        return workspace;
    }

    public ProjectExecutionWorkspace getWorkspaceAndVerifyOperationalAccess(UUID workspaceId, UUID userId, Collection<? extends GrantedAuthority> authorities, String requiredPermission) {
        ProjectExecutionWorkspace workspace = workspaceRepository.findById(workspaceId)
                .orElseThrow(() -> new RuntimeException("Workspace not found"));

        assertWorkspaceNotClosed(workspace);

        if (isSystemAdmin(authorities)) {
            throw new AccessDeniedException("SYSTEM_ADMIN is blocked from operational project execution mutations");
        }

        boolean hasWriteAuthority = authorities.stream().anyMatch(a -> a.getAuthority().equals("PROJECT_EXECUTION_WRITE"));

        Employee employee = employeeRepository.findByUserId(userId)
                .orElseThrow(() -> new AccessDeniedException("Employee record not found"));

        boolean isProjectManager = false;
        if (workspace.getProjectManager() != null) {
            isProjectManager = workspace.getProjectManager().getId().equals(employee.getId());
        }

        if (hasWriteAuthority && isProjectManager) {
            return workspace;
        }

        boolean hasTeamPermission = authorities.stream().anyMatch(a -> a.getAuthority().equals(requiredPermission));
        if (!hasTeamPermission) {
            throw new AccessDeniedException("User does not have required access to perform this operation.");
        }

        validateEmployeeInProjectTeam(workspace, employee.getId());

        return workspace;
    }

    public void assertWorkspaceNotClosed(ProjectExecutionWorkspace workspace) {
        if (workspace.getStatus() == com.knoweb.salesmanagement.projectexecution.enums.ExecutionWorkspaceStatus.CLOSED) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.CONFLICT,
                    "Project execution is closed and cannot be modified.");
        }
    }

    public void validateEmployeeInProjectTeam(ProjectExecutionWorkspace workspace, UUID employeeId) {
        boolean isMember = teamMemberRepository.existsByTechnicalProjectIdAndEmployeeIdAndStatus(
                workspace.getTechnicalProject().getId(),
                employeeId,
                ProjectTeamMemberStatus.ACTIVE
        );
        if (!isMember) {
            throw new com.knoweb.salesmanagement.common.exception.ResourceConflictException("Employee does not belong to the current project team");
        }
    }
}
