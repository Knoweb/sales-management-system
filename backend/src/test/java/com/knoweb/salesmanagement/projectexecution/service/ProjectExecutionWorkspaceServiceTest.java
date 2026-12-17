package com.knoweb.salesmanagement.projectexecution.service;

import com.knoweb.salesmanagement.costing.entity.ConsolidatedTechnicalEstimate;
import com.knoweb.salesmanagement.costing.repository.ConsolidatedTechnicalEstimateRepository;
import com.knoweb.salesmanagement.employee.entity.Employee;
import com.knoweb.salesmanagement.employee.repository.EmployeeRepository;
import com.knoweb.salesmanagement.projectexecution.dto.ExecutionWorkspaceDTO;
import com.knoweb.salesmanagement.projectexecution.dto.ProjectClosureDTO;
import com.knoweb.salesmanagement.projectexecution.entity.ProjectExecutionWorkspace;
import com.knoweb.salesmanagement.projectexecution.repository.ProjectExecutionAttachmentRepository;
import com.knoweb.salesmanagement.projectexecution.repository.ProjectExecutionWorkspaceRepository;
import com.knoweb.salesmanagement.projectexecution.repository.ProjectTaskRepository;
import com.knoweb.salesmanagement.quotation.entity.Quotation;
import com.knoweb.salesmanagement.quotation.enums.QuotationStatus;
import com.knoweb.salesmanagement.quotation.repository.QuotationRepository;
import com.knoweb.salesmanagement.technicalproject.entity.TechnicalProject;
import com.knoweb.salesmanagement.technicalproject.repository.ProjectTeamMemberRepository;
import com.knoweb.salesmanagement.technicalproject.repository.TechnicalProjectRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ProjectExecutionWorkspaceServiceTest {

    @Mock
    private ProjectExecutionWorkspaceRepository workspaceRepository;
    @Mock
    private TechnicalProjectRepository technicalProjectRepository;
    @Mock
    private QuotationRepository quotationRepository;
    @Mock
    private ConsolidatedTechnicalEstimateRepository estimateRepository;
    @Mock
    private EmployeeRepository employeeRepository;
    @Mock
    private ProjectTaskRepository taskRepository;
    @Mock
    private ProjectExecutionAttachmentRepository attachmentRepository;
    @Mock
    private com.knoweb.salesmanagement.user.repository.UserRepository userRepository;
    @Mock
    private ProjectTeamMemberRepository teamMemberRepository;
    @Mock
    private ProjectExecutionSecurityHelper securityHelper;
    @Mock
    private org.springframework.context.ApplicationEventPublisher eventPublisher;

    @InjectMocks
    private ProjectExecutionWorkspaceService workspaceService;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        MockitoAnnotations.openMocks(this);
        when(securityHelper.isSystemAdmin(any())).thenAnswer(inv -> {
            Collection<? extends GrantedAuthority> auths = inv.getArgument(0);
            return auths.stream().anyMatch(a -> a.getAuthority().equals("ROLE_SYSTEM_ADMIN") || a.getAuthority().equals("SYSTEM_ADMIN"));
        });
        when(securityHelper.isTopManagement(any())).thenAnswer(inv -> {
            Collection<? extends GrantedAuthority> auths = inv.getArgument(0);
            return auths.stream().anyMatch(a -> a.getAuthority().equals("ROLE_TOP_MANAGEMENT") || a.getAuthority().equals("TOP_MANAGEMENT"));
        });
        when(securityHelper.isProjectManagerRole(any())).thenAnswer(inv -> {
            Collection<? extends GrantedAuthority> auths = inv.getArgument(0);
            return auths.stream().anyMatch(a -> a.getAuthority().equals("ROLE_PROJECT_MANAGER") || a.getAuthority().equals("PROJECT_MANAGER"));
        });
    }

    @Test
    void createWorkspace_Success_WhenQuotationIsAccepted() {
        UUID projectId = UUID.randomUUID();
        TechnicalProject project = new TechnicalProject();
        project.setId(projectId);
        project.setVersion(1);

        UUID estimateId = UUID.randomUUID();
        ConsolidatedTechnicalEstimate estimate = new ConsolidatedTechnicalEstimate();
        estimate.setId(estimateId);
        estimate.setTechnicalProject(project);

        Quotation quotation = new Quotation();
        quotation.setApprovedEstimateId(estimateId);
        quotation.setStatus(QuotationStatus.CLIENT_ACCEPTED);

        when(workspaceRepository.findByTechnicalProjectId(projectId)).thenReturn(Optional.empty());
        when(technicalProjectRepository.findById(projectId)).thenReturn(Optional.of(project));
        when(estimateRepository.findByTechnicalProjectIdAndVersionNumber(projectId, 1)).thenReturn(Optional.of(estimate));
        when(quotationRepository.findAll()).thenReturn(List.of(quotation));
        when(workspaceRepository.save(any())).thenAnswer(i -> {
            ProjectExecutionWorkspace w = i.getArgument(0);
            w.setId(UUID.randomUUID());
            return w;
        });

        ExecutionWorkspaceDTO result = workspaceService.createWorkspace(projectId, null);
        assertNotNull(result);
        assertEquals(projectId, result.getTechnicalProjectId());
    }

    @Test
    void createWorkspace_ThrowsException_WhenNoAcceptedQuotation() {
        UUID projectId = UUID.randomUUID();
        TechnicalProject project = new TechnicalProject();
        project.setId(projectId);
        project.setVersion(1);

        UUID estimateId = UUID.randomUUID();
        ConsolidatedTechnicalEstimate estimate = new ConsolidatedTechnicalEstimate();
        estimate.setId(estimateId);
        estimate.setTechnicalProject(project);

        Quotation quotation = new Quotation();
        quotation.setApprovedEstimateId(estimateId);
        quotation.setStatus(QuotationStatus.PENDING_CLIENT_APPROVAL);

        when(workspaceRepository.findByTechnicalProjectId(projectId)).thenReturn(Optional.empty());
        when(technicalProjectRepository.findById(projectId)).thenReturn(Optional.of(project));
        when(estimateRepository.findByTechnicalProjectIdAndVersionNumber(projectId, 1)).thenReturn(Optional.of(estimate));
        when(quotationRepository.findAll()).thenReturn(List.of(quotation));

        RuntimeException exception = assertThrows(RuntimeException.class, () -> {
            workspaceService.createWorkspace(projectId, null);
        });

        assertTrue(exception.getMessage().contains("Project does not have a client accepted quotation"));
    }

    @Test
    void getAllWorkspaces_SystemAdmin_ReturnsAll() {
        TechnicalProject project = new TechnicalProject();
        project.setId(UUID.randomUUID());
        project.setProjectCode("PRJ-123");

        ProjectExecutionWorkspace workspace = new ProjectExecutionWorkspace();
        workspace.setId(UUID.randomUUID());
        workspace.setTechnicalProject(project);

        when(workspaceRepository.findAll()).thenReturn(List.of(workspace));

        UUID userId = UUID.randomUUID();
        List<GrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("ROLE_SYSTEM_ADMIN"));

        List<ExecutionWorkspaceDTO> dtos = workspaceService.getAllWorkspaces(userId, authorities);
        assertEquals(1, dtos.size());
    }

    @Test
    void getAllWorkspaces_TopManagement_ReturnsAll() {
        TechnicalProject project = new TechnicalProject();
        project.setId(UUID.randomUUID());
        project.setProjectCode("PRJ-TM");

        ProjectExecutionWorkspace workspace = new ProjectExecutionWorkspace();
        workspace.setId(UUID.randomUUID());
        workspace.setTechnicalProject(project);

        when(workspaceRepository.findAll()).thenReturn(List.of(workspace));

        UUID userId = UUID.randomUUID();
        List<GrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("ROLE_TOP_MANAGEMENT"), new SimpleGrantedAuthority("PROJECT_EXECUTION_READ"));

        List<ExecutionWorkspaceDTO> dtos = workspaceService.getAllWorkspaces(userId, authorities);
        assertEquals(1, dtos.size());
        assertEquals("PRJ-TM", dtos.get(0).getProjectCode());
    }

    @Test
    void getAllWorkspaces_ProjectManager_ReturnsOnlyAssigned() {
        UUID userId = UUID.randomUUID();
        Employee employee = new Employee();
        employee.setId(UUID.randomUUID());

        TechnicalProject project = new TechnicalProject();
        project.setId(UUID.randomUUID());

        ProjectExecutionWorkspace assignedWorkspace = new ProjectExecutionWorkspace();
        assignedWorkspace.setId(UUID.randomUUID());
        assignedWorkspace.setTechnicalProject(project);
        assignedWorkspace.setProjectManager(employee);

        ProjectExecutionWorkspace unassignedWorkspace = new ProjectExecutionWorkspace();
        unassignedWorkspace.setId(UUID.randomUUID());
        unassignedWorkspace.setTechnicalProject(project);
        Employee otherEmployee = new Employee();
        otherEmployee.setId(UUID.randomUUID());
        unassignedWorkspace.setProjectManager(otherEmployee);

        when(workspaceRepository.findAll()).thenReturn(List.of(assignedWorkspace, unassignedWorkspace));
        when(employeeRepository.findByUserId(userId)).thenReturn(Optional.of(employee));

        List<GrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("ROLE_PROJECT_MANAGER"), new SimpleGrantedAuthority("PROJECT_EXECUTION_WRITE"));

        List<ExecutionWorkspaceDTO> dtos = workspaceService.getAllWorkspaces(userId, authorities);
        assertEquals(1, dtos.size());
        assertEquals(assignedWorkspace.getId(), dtos.get(0).getId());
    }

    @Test
    void getAllWorkspaces_Employee_ReturnsOnlyTeamMemberships() {
        UUID userId = UUID.randomUUID();
        Employee employee = new Employee();
        employee.setId(UUID.randomUUID());

        TechnicalProject project = new TechnicalProject();
        project.setId(UUID.randomUUID());

        ProjectExecutionWorkspace myWorkspace = new ProjectExecutionWorkspace();
        myWorkspace.setId(UUID.randomUUID());
        myWorkspace.setTechnicalProject(project);

        ProjectExecutionWorkspace notMyWorkspace = new ProjectExecutionWorkspace();
        notMyWorkspace.setId(UUID.randomUUID());
        notMyWorkspace.setTechnicalProject(new TechnicalProject());

        when(workspaceRepository.findAll()).thenReturn(List.of(myWorkspace, notMyWorkspace));
        when(employeeRepository.findByUserId(userId)).thenReturn(Optional.of(employee));
        when(teamMemberRepository.existsByTechnicalProjectIdAndEmployeeIdAndStatus(
                myWorkspace.getTechnicalProject().getId(),
                employee.getId(),
                com.knoweb.salesmanagement.technicalproject.enums.ProjectTeamMemberStatus.ACTIVE
        )).thenReturn(true);
        when(teamMemberRepository.existsByTechnicalProjectIdAndEmployeeIdAndStatus(
                notMyWorkspace.getTechnicalProject().getId(),
                employee.getId(),
                com.knoweb.salesmanagement.technicalproject.enums.ProjectTeamMemberStatus.ACTIVE
        )).thenReturn(false);

        List<GrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("ROLE_ENGINEER"), new SimpleGrantedAuthority("PROJECT_EXECUTION_READ"));

        List<ExecutionWorkspaceDTO> dtos = workspaceService.getAllWorkspaces(userId, authorities);
        assertEquals(1, dtos.size());
        assertEquals(myWorkspace.getId(), dtos.get(0).getId());
    }

    @Test
    void getAllWorkspaces_UnrelatedUser_ReturnsEmpty() {
        UUID userId = UUID.randomUUID();
        Employee employee = new Employee();
        employee.setId(UUID.randomUUID());

        TechnicalProject project = new TechnicalProject();
        project.setId(UUID.randomUUID());

        ProjectExecutionWorkspace workspace = new ProjectExecutionWorkspace();
        workspace.setId(UUID.randomUUID());
        workspace.setTechnicalProject(project);

        when(workspaceRepository.findAll()).thenReturn(List.of(workspace));
        when(employeeRepository.findByUserId(userId)).thenReturn(Optional.of(employee));

        List<GrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("ROLE_ENGINEER"));

        List<ExecutionWorkspaceDTO> dtos = workspaceService.getAllWorkspaces(userId, authorities);
        assertEquals(0, dtos.size());
    }

    @Test
    void getWorkspaceById_HandlesNullableProjectManager() {
        TechnicalProject project = new TechnicalProject();
        project.setId(UUID.randomUUID());
        project.setProjectCode("PRJ-NULL-PM");

        ProjectExecutionWorkspace workspace = new ProjectExecutionWorkspace();
        workspace.setId(UUID.randomUUID());
        workspace.setTechnicalProject(project);
        workspace.setProjectManager(null);

        when(workspaceRepository.findById(workspace.getId())).thenReturn(Optional.of(workspace));

        ExecutionWorkspaceDTO dto = workspaceService.getWorkspaceById(workspace.getId());
        assertNotNull(dto);
        assertEquals("PRJ-NULL-PM", dto.getProjectCode());
        assertNull(dto.getProjectManagerId());
        assertNull(dto.getProjectManagerName());
    }

    @Test
    void getWorkspaceById_Secured_DelegatesToSecurityHelper() {
        UUID workspaceId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        List<GrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("ROLE_ENGINEER"), new SimpleGrantedAuthority("PROJECT_EXECUTION_READ"));

        TechnicalProject project = new TechnicalProject();
        project.setId(UUID.randomUUID());
        project.setProjectCode("PRJ-SEC");

        ProjectExecutionWorkspace workspace = new ProjectExecutionWorkspace();
        workspace.setId(workspaceId);
        workspace.setTechnicalProject(project);

        when(securityHelper.getWorkspaceAndVerifyReadAccess(workspaceId, userId, authorities)).thenReturn(workspace);

        ExecutionWorkspaceDTO dto = workspaceService.getWorkspaceById(workspaceId, userId, authorities);
        assertNotNull(dto);
        assertEquals("PRJ-SEC", dto.getProjectCode());
        verify(securityHelper).getWorkspaceAndVerifyReadAccess(workspaceId, userId, authorities);
    }

    @Test
    void updateClosure_Secured_DelegatesToSecurityHelperAndUpdates() {
        UUID workspaceId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        List<GrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("ROLE_PROJECT_MANAGER"), new SimpleGrantedAuthority("PROJECT_EXECUTION_WRITE"));

        TechnicalProject project = new TechnicalProject();
        project.setId(UUID.randomUUID());
        project.setProjectCode("PRJ-CLOSE");

        ProjectExecutionWorkspace workspace = new ProjectExecutionWorkspace();
        workspace.setId(workspaceId);
        workspace.setTechnicalProject(project);
        workspace.setStatus(com.knoweb.salesmanagement.projectexecution.enums.ExecutionWorkspaceStatus.IN_PROGRESS);

        when(securityHelper.getWorkspaceAndVerifyWriteAccess(workspaceId, userId, authorities)).thenReturn(workspace);
        when(taskRepository.findByWorkspaceId(workspaceId)).thenReturn(List.of());
        when(workspaceRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        ProjectClosureDTO dto = new ProjectClosureDTO();
        dto.setInspectionStatus(com.knoweb.salesmanagement.projectexecution.enums.InspectionStatus.PENDING);

        ExecutionWorkspaceDTO result = workspaceService.updateClosure(workspaceId, dto, userId, authorities);
        assertNotNull(result);
        verify(securityHelper).getWorkspaceAndVerifyWriteAccess(workspaceId, userId, authorities);
        verify(workspaceRepository).save(workspace);
    }

    @Test
    void updateClosure_ThrowsWhenSecurityHelperRejects() {
        UUID workspaceId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        List<GrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("ROLE_SYSTEM_ADMIN"));

        when(securityHelper.getWorkspaceAndVerifyWriteAccess(workspaceId, userId, authorities))
                .thenThrow(new AccessDeniedException("SYSTEM_ADMIN is blocked from operational project execution mutations"));

        ProjectClosureDTO dto = new ProjectClosureDTO();

        assertThrows(AccessDeniedException.class, () -> {
            workspaceService.updateClosure(workspaceId, dto, userId, authorities);
        });
    }

    @Test
    void closeWorkspace_Secured_DelegatesToSecurityHelper() {
        UUID workspaceId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        List<GrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("ROLE_PROJECT_MANAGER"), new SimpleGrantedAuthority("PROJECT_EXECUTION_WRITE"));

        TechnicalProject project = new TechnicalProject();
        project.setId(UUID.randomUUID());

        ProjectExecutionWorkspace workspace = new ProjectExecutionWorkspace();
        workspace.setId(workspaceId);
        workspace.setTechnicalProject(project);
        workspace.setStatus(com.knoweb.salesmanagement.projectexecution.enums.ExecutionWorkspaceStatus.IN_PROGRESS);
        workspace.setInspectionStatus(com.knoweb.salesmanagement.projectexecution.enums.InspectionStatus.PASSED);
        workspace.setDeliveryDate(java.time.LocalDate.now());
        workspace.setInstallationCompleted(true);
        workspace.setClientAccepted(true);
        workspace.setClientAcceptanceDate(java.time.LocalDate.now());

        when(securityHelper.getWorkspaceAndVerifyWriteAccess(workspaceId, userId, authorities)).thenReturn(workspace);
        when(taskRepository.findByWorkspaceId(workspaceId)).thenReturn(List.of());
        when(attachmentRepository.existsByWorkspaceIdAndAttachmentType(workspaceId, "FINAL_DOCUMENT")).thenReturn(true);
        when(workspaceRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        ExecutionWorkspaceDTO result = workspaceService.closeWorkspace(workspaceId, userId, authorities);
        assertNotNull(result);
        assertEquals(com.knoweb.salesmanagement.projectexecution.enums.ExecutionWorkspaceStatus.CLOSED, result.getStatus());
        verify(securityHelper).getWorkspaceAndVerifyWriteAccess(workspaceId, userId, authorities);
    }
}
