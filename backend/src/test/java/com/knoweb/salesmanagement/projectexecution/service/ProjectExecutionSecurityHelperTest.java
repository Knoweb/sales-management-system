package com.knoweb.salesmanagement.projectexecution.service;

import com.knoweb.salesmanagement.employee.entity.Employee;
import com.knoweb.salesmanagement.employee.repository.EmployeeRepository;
import com.knoweb.salesmanagement.projectexecution.entity.ProjectExecutionWorkspace;
import com.knoweb.salesmanagement.projectexecution.enums.ExecutionWorkspaceStatus;
import com.knoweb.salesmanagement.projectexecution.repository.ProjectExecutionWorkspaceRepository;
import com.knoweb.salesmanagement.technicalproject.entity.TechnicalProject;
import com.knoweb.salesmanagement.technicalproject.enums.ProjectTeamMemberStatus;
import com.knoweb.salesmanagement.technicalproject.repository.ProjectTeamMemberRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

class ProjectExecutionSecurityHelperTest {

    @Mock
    private ProjectExecutionWorkspaceRepository workspaceRepository;
    @Mock
    private EmployeeRepository employeeRepository;
    @Mock
    private ProjectTeamMemberRepository teamMemberRepository;

    @InjectMocks
    private ProjectExecutionSecurityHelper securityHelper;

    private UUID workspaceId;
    private ProjectExecutionWorkspace workspace;
    private TechnicalProject technicalProject;
    private Employee pmEmployee;
    private Employee otherEmployee;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);

        workspaceId = UUID.randomUUID();
        technicalProject = new TechnicalProject();
        technicalProject.setId(UUID.randomUUID());

        pmEmployee = new Employee();
        pmEmployee.setId(UUID.randomUUID());

        otherEmployee = new Employee();
        otherEmployee.setId(UUID.randomUUID());

        workspace = new ProjectExecutionWorkspace();
        workspace.setId(workspaceId);
        workspace.setStatus(ExecutionWorkspaceStatus.IN_PROGRESS);
        workspace.setTechnicalProject(technicalProject);
        workspace.setProjectManager(pmEmployee);

        when(workspaceRepository.findById(workspaceId)).thenReturn(Optional.of(workspace));
    }

    @Test
    void isSystemAdmin_MatchesPrefixedAndUnprefixed() {
        assertTrue(securityHelper.isSystemAdmin(List.of(new SimpleGrantedAuthority("ROLE_SYSTEM_ADMIN"))));
        assertTrue(securityHelper.isSystemAdmin(List.of(new SimpleGrantedAuthority("SYSTEM_ADMIN"))));
        assertFalse(securityHelper.isSystemAdmin(List.of(new SimpleGrantedAuthority("ROLE_ENGINEER"))));
    }

    @Test
    void getWorkspaceAndVerifyReadAccess_SystemAdmin_Allowed() {
        UUID adminUserId = UUID.randomUUID();
        List<GrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("ROLE_SYSTEM_ADMIN"));

        ProjectExecutionWorkspace result = securityHelper.getWorkspaceAndVerifyReadAccess(workspaceId, adminUserId, authorities);
        assertNotNull(result);
        assertEquals(workspaceId, result.getId());
    }

    @Test
    void getWorkspaceAndVerifyReadAccess_TopManagement_Allowed() {
        UUID tmUserId = UUID.randomUUID();
        List<GrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("ROLE_TOP_MANAGEMENT"), new SimpleGrantedAuthority("PROJECT_EXECUTION_READ"));

        ProjectExecutionWorkspace result = securityHelper.getWorkspaceAndVerifyReadAccess(workspaceId, tmUserId, authorities);
        assertNotNull(result);
        assertEquals(workspaceId, result.getId());
    }

    @Test
    void getWorkspaceAndVerifyReadAccess_AssignedProjectManager_Allowed() {
        UUID pmUserId = UUID.randomUUID();
        when(employeeRepository.findByUserId(pmUserId)).thenReturn(Optional.of(pmEmployee));

        List<GrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("ROLE_PROJECT_MANAGER"), new SimpleGrantedAuthority("PROJECT_EXECUTION_READ"));

        ProjectExecutionWorkspace result = securityHelper.getWorkspaceAndVerifyReadAccess(workspaceId, pmUserId, authorities);
        assertNotNull(result);
        assertEquals(workspaceId, result.getId());
    }

    @Test
    void getWorkspaceAndVerifyReadAccess_UnassignedProjectManager_Rejected() {
        UUID unassignedPmUserId = UUID.randomUUID();
        when(employeeRepository.findByUserId(unassignedPmUserId)).thenReturn(Optional.of(otherEmployee));

        List<GrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("ROLE_PROJECT_MANAGER"), new SimpleGrantedAuthority("PROJECT_EXECUTION_READ"));

        assertThrows(AccessDeniedException.class, () -> {
            securityHelper.getWorkspaceAndVerifyReadAccess(workspaceId, unassignedPmUserId, authorities);
        });
    }

    @Test
    void getWorkspaceAndVerifyReadAccess_ActiveTeamMember_Allowed() {
        UUID memberUserId = UUID.randomUUID();
        when(employeeRepository.findByUserId(memberUserId)).thenReturn(Optional.of(otherEmployee));
        when(teamMemberRepository.existsByTechnicalProjectIdAndEmployeeIdAndStatus(
                technicalProject.getId(), otherEmployee.getId(), ProjectTeamMemberStatus.ACTIVE
        )).thenReturn(true);

        List<GrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("ROLE_ENGINEER"), new SimpleGrantedAuthority("PROJECT_EXECUTION_READ"));

        ProjectExecutionWorkspace result = securityHelper.getWorkspaceAndVerifyReadAccess(workspaceId, memberUserId, authorities);
        assertNotNull(result);
        assertEquals(workspaceId, result.getId());
    }

    @Test
    void getWorkspaceAndVerifyReadAccess_NonTeamMember_Rejected() {
        UUID nonMemberUserId = UUID.randomUUID();
        when(employeeRepository.findByUserId(nonMemberUserId)).thenReturn(Optional.of(otherEmployee));
        when(teamMemberRepository.existsByTechnicalProjectIdAndEmployeeIdAndStatus(
                technicalProject.getId(), otherEmployee.getId(), ProjectTeamMemberStatus.ACTIVE
        )).thenReturn(false);

        List<GrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("ROLE_ENGINEER"), new SimpleGrantedAuthority("PROJECT_EXECUTION_READ"));

        assertThrows(AccessDeniedException.class, () -> {
            securityHelper.getWorkspaceAndVerifyReadAccess(workspaceId, nonMemberUserId, authorities);
        });
    }

    @Test
    void getWorkspaceAndVerifyWriteAccess_SystemAdmin_BlockedEvenIfHasWriteAuth() {
        UUID adminUserId = UUID.randomUUID();
        List<GrantedAuthority> authorities = List.of(
                new SimpleGrantedAuthority("ROLE_SYSTEM_ADMIN"),
                new SimpleGrantedAuthority("PROJECT_EXECUTION_WRITE")
        );

        AccessDeniedException ex = assertThrows(AccessDeniedException.class, () -> {
            securityHelper.getWorkspaceAndVerifyWriteAccess(workspaceId, adminUserId, authorities);
        });
        assertTrue(ex.getMessage().contains("SYSTEM_ADMIN is blocked from operational"));
    }

    @Test
    void getWorkspaceAndVerifyWriteAccess_AssignedPM_Succeeds() {
        UUID pmUserId = UUID.randomUUID();
        when(employeeRepository.findByUserId(pmUserId)).thenReturn(Optional.of(pmEmployee));

        List<GrantedAuthority> authorities = List.of(
                new SimpleGrantedAuthority("ROLE_PROJECT_MANAGER"),
                new SimpleGrantedAuthority("PROJECT_EXECUTION_WRITE")
        );

        ProjectExecutionWorkspace result = securityHelper.getWorkspaceAndVerifyWriteAccess(workspaceId, pmUserId, authorities);
        assertNotNull(result);
    }

    @Test
    void getWorkspaceAndVerifyWriteAccess_UnassignedPM_Rejected() {
        UUID otherPmUserId = UUID.randomUUID();
        when(employeeRepository.findByUserId(otherPmUserId)).thenReturn(Optional.of(otherEmployee));

        List<GrantedAuthority> authorities = List.of(
                new SimpleGrantedAuthority("ROLE_PROJECT_MANAGER"),
                new SimpleGrantedAuthority("PROJECT_EXECUTION_WRITE")
        );

        assertThrows(AccessDeniedException.class, () -> {
            securityHelper.getWorkspaceAndVerifyWriteAccess(workspaceId, otherPmUserId, authorities);
        });
    }

    @Test
    void verifyAssignedProjectManager_SystemAdmin_Blocked() {
        UUID adminUserId = UUID.randomUUID();
        List<GrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("ROLE_SYSTEM_ADMIN"));

        assertThrows(AccessDeniedException.class, () -> {
            securityHelper.verifyAssignedProjectManager(workspace, adminUserId, authorities);
        });
    }

    @Test
    void verifyAssignedProjectManager_AssignedPM_Succeeds() {
        UUID pmUserId = UUID.randomUUID();
        when(employeeRepository.findByUserId(pmUserId)).thenReturn(Optional.of(pmEmployee));
        List<GrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("ROLE_PROJECT_MANAGER"));

        assertDoesNotThrow(() -> {
            securityHelper.verifyAssignedProjectManager(workspace, pmUserId, authorities);
        });
    }

    @Test
    void verifyAssignedProjectManager_OtherUser_Rejected() {
        UUID otherUserId = UUID.randomUUID();
        when(employeeRepository.findByUserId(otherUserId)).thenReturn(Optional.of(otherEmployee));
        List<GrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("ROLE_ENGINEER"));

        assertThrows(AccessDeniedException.class, () -> {
            securityHelper.verifyAssignedProjectManager(workspace, otherUserId, authorities);
        });
    }

    @Test
    void assertWorkspaceNotClosed_ThrowsConflictOnClosed() {
        workspace.setStatus(ExecutionWorkspaceStatus.CLOSED);

        assertThrows(ResponseStatusException.class, () -> {
            securityHelper.assertWorkspaceNotClosed(workspace);
        });
    }
}
