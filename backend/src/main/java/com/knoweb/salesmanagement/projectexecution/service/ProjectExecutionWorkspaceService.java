package com.knoweb.salesmanagement.projectexecution.service;

import com.knoweb.salesmanagement.costing.entity.ConsolidatedTechnicalEstimate;
import com.knoweb.salesmanagement.costing.repository.ConsolidatedTechnicalEstimateRepository;
import com.knoweb.salesmanagement.projectexecution.dto.ExecutionWorkspaceDTO;
import com.knoweb.salesmanagement.projectexecution.dto.SetupWorkspaceDTO;
import com.knoweb.salesmanagement.projectexecution.entity.ProjectExecutionWorkspace;
import com.knoweb.salesmanagement.projectexecution.enums.ExecutionWorkspaceStatus;
import com.knoweb.salesmanagement.projectexecution.repository.ProjectExecutionWorkspaceRepository;
import com.knoweb.salesmanagement.projectexecution.repository.ProjectTaskRepository;
import com.knoweb.salesmanagement.quotation.entity.Quotation;
import com.knoweb.salesmanagement.quotation.enums.QuotationStatus;
import com.knoweb.salesmanagement.quotation.repository.QuotationRepository;
import com.knoweb.salesmanagement.projectexecution.entity.ProjectTask;
import com.knoweb.salesmanagement.technicalproject.entity.TechnicalProject;
import com.knoweb.salesmanagement.technicalproject.repository.TechnicalProjectRepository;
import com.knoweb.salesmanagement.user.entity.User;
import com.knoweb.salesmanagement.user.repository.UserRepository;
import com.knoweb.salesmanagement.projectexecution.repository.ProjectExecutionAttachmentRepository;
import com.knoweb.salesmanagement.employee.repository.EmployeeRepository;
import com.knoweb.salesmanagement.employee.entity.Employee;
import com.knoweb.salesmanagement.audit.dto.InternalAuditLogEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class ProjectExecutionWorkspaceService {

    private final ProjectExecutionWorkspaceRepository workspaceRepository;
    private final TechnicalProjectRepository technicalProjectRepository;
    private final QuotationRepository quotationRepository;
    private final ConsolidatedTechnicalEstimateRepository estimateRepository;
    private final UserRepository userRepository;
    private final EmployeeRepository employeeRepository;
    private final ProjectTaskRepository taskRepository;
    private final com.knoweb.salesmanagement.projectexecution.repository.DailyProgressUpdateRepository progressRepository;
    private final ProjectExecutionAttachmentRepository attachmentRepository;
    private final com.knoweb.salesmanagement.technicalproject.repository.ProjectTeamMemberRepository teamMemberRepository;
    private final ProjectExecutionSecurityHelper securityHelper;
    private final ApplicationEventPublisher eventPublisher;

    public ProjectExecutionWorkspaceService(ProjectExecutionWorkspaceRepository workspaceRepository, TechnicalProjectRepository technicalProjectRepository, QuotationRepository quotationRepository, ConsolidatedTechnicalEstimateRepository estimateRepository, UserRepository userRepository, ProjectTaskRepository taskRepository, EmployeeRepository employeeRepository, com.knoweb.salesmanagement.projectexecution.repository.DailyProgressUpdateRepository progressRepository, ProjectExecutionAttachmentRepository attachmentRepository, com.knoweb.salesmanagement.technicalproject.repository.ProjectTeamMemberRepository teamMemberRepository, ProjectExecutionSecurityHelper securityHelper, ApplicationEventPublisher eventPublisher) {
        this.workspaceRepository = workspaceRepository;
        this.technicalProjectRepository = technicalProjectRepository;
        this.quotationRepository = quotationRepository;
        this.estimateRepository = estimateRepository;
        this.userRepository = userRepository;
        this.employeeRepository = employeeRepository;
        this.taskRepository = taskRepository;
        this.progressRepository = progressRepository;
        this.attachmentRepository = attachmentRepository;
        this.teamMemberRepository = teamMemberRepository;
        this.securityHelper = securityHelper;
        this.eventPublisher = eventPublisher;
    }


    @Transactional
    public ExecutionWorkspaceDTO createWorkspace(UUID technicalProjectId, UUID projectManagerId) {
        if (workspaceRepository.findByTechnicalProjectId(technicalProjectId).isPresent()) {
            throw new RuntimeException("Workspace already exists for this project");
        }

        TechnicalProject project = technicalProjectRepository.findById(technicalProjectId)
                .orElseThrow(() -> new RuntimeException("Technical project not found"));

        // Validate Phase 10 Contract: TechnicalProject -> ConsolidatedTechnicalEstimate -> Quotation -> CLIENT_ACCEPTED
        ConsolidatedTechnicalEstimate estimate = estimateRepository.findByTechnicalProjectIdAndVersionNumber(technicalProjectId, project.getVersion())
                .orElseGet(() -> estimateRepository.findAll().stream()
                        .filter(e -> e.getTechnicalProject().getId().equals(technicalProjectId))
                        .findFirst()
                        .orElseThrow(() -> new RuntimeException("No technical estimate found for project")));

        List<Quotation> quotations = quotationRepository.findAll().stream()
                .filter(q -> estimate.getId().equals(q.getApprovedEstimateId()))
                .collect(Collectors.toList());

        boolean hasAcceptedQuotation = quotations.stream()
                .anyMatch(q -> q.getStatus() == QuotationStatus.CLIENT_ACCEPTED);

        if (!hasAcceptedQuotation) {
            throw new RuntimeException("Cannot create execution workspace: Project does not have a client accepted quotation.");
        }

        ProjectExecutionWorkspace workspace = new ProjectExecutionWorkspace();
        workspace.setTechnicalProject(project);

        if (projectManagerId != null) {
            Employee manager = employeeRepository.findById(projectManagerId)
                    .orElseThrow(() -> new RuntimeException("Project manager not found"));
            workspace.setProjectManager(manager);
        }

        workspace = workspaceRepository.save(workspace);
        ExecutionWorkspaceDTO dto = mapToDTO(workspace);
        
        InternalAuditLogEvent auditEvent = new InternalAuditLogEvent();
        auditEvent.setEventType("EXECUTION_WORKSPACE_CREATED");
        auditEvent.setEntityType("ProjectExecutionWorkspace");
        auditEvent.setEntityId(workspace.getId());
        auditEvent.setAction("CREATE");
        auditEvent.setNewState(dto);
        eventPublisher.publishEvent(auditEvent);

        return dto;
    }

    @Transactional(readOnly = true)
    public List<ExecutionWorkspaceDTO> getAllWorkspaces(UUID userId, java.util.Collection<? extends org.springframework.security.core.GrantedAuthority> authorities) {
        boolean isSystemAdmin = securityHelper.isSystemAdmin(authorities);
        boolean isTopManagement = securityHelper.isTopManagement(authorities);

        List<ProjectExecutionWorkspace> allWorkspaces = workspaceRepository.findAll();

        if (isSystemAdmin || isTopManagement) {
            return allWorkspaces.stream().map(this::mapToDTO).collect(Collectors.toList());
        }

        Employee employee = employeeRepository.findByUserId(userId).orElse(null);
        if (employee == null) {
            return new ArrayList<>();
        }

        boolean isProjectManager = securityHelper.isProjectManagerRole(authorities);

        return allWorkspaces.stream()
            .filter(ws -> {
                if (isProjectManager) {
                    return ws.getProjectManager() != null && ws.getProjectManager().getId().equals(employee.getId());
                }

                // If not assigned PM, check if they are a current team member
                return teamMemberRepository.existsByTechnicalProjectIdAndEmployeeIdAndStatus(
                        ws.getTechnicalProject().getId(),
                        employee.getId(),
                        com.knoweb.salesmanagement.technicalproject.enums.ProjectTeamMemberStatus.ACTIVE);
            })
            .map(this::mapToDTO)
            .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<ExecutionWorkspaceDTO> getEligibleProjects() {
        List<TechnicalProject> allProjects = technicalProjectRepository.findAll();
        List<Quotation> acceptedQuotations = quotationRepository.findAll().stream()
                .filter(q -> q.getStatus() == QuotationStatus.CLIENT_ACCEPTED)
                .collect(Collectors.toList());

        List<UUID> acceptedEstimateIds = acceptedQuotations.stream()
                .map(Quotation::getApprovedEstimateId)
                .collect(Collectors.toList());

        List<ConsolidatedTechnicalEstimate> eligibleEstimates = estimateRepository.findAll().stream()
                .filter(e -> acceptedEstimateIds.contains(e.getId()))
                .collect(Collectors.toList());

        List<UUID> eligibleProjectIds = eligibleEstimates.stream()
                .map(e -> e.getTechnicalProject().getId())
                .collect(Collectors.toList());

        List<UUID> existingWorkspaceProjectIds = workspaceRepository.findAll().stream()
                .map(ws -> ws.getTechnicalProject().getId())
                .collect(Collectors.toList());

        return allProjects.stream()
                .filter(p -> eligibleProjectIds.contains(p.getId()) && !existingWorkspaceProjectIds.contains(p.getId()))
                .map(p -> {
                    ExecutionWorkspaceDTO dto = new ExecutionWorkspaceDTO();
                    dto.setTechnicalProjectId(p.getId());
                    dto.setProjectCode(p.getProjectCode());
                    dto.setStatus(ExecutionWorkspaceStatus.PLANNED);
                    return dto;
                })
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public ExecutionWorkspaceDTO getWorkspaceById(UUID id, UUID userId, java.util.Collection<? extends org.springframework.security.core.GrantedAuthority> authorities) {
        ProjectExecutionWorkspace workspace = securityHelper.getWorkspaceAndVerifyReadAccess(id, userId, authorities);
        return mapToDTO(workspace);
    }

    @Transactional(readOnly = true)
    public ExecutionWorkspaceDTO getWorkspaceById(UUID id) {
        ProjectExecutionWorkspace workspace = workspaceRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Workspace not found"));

        return mapToDTO(workspace);
    }

    @Transactional
    public ExecutionWorkspaceDTO setupWorkspace(UUID workspaceId, SetupWorkspaceDTO dto) {
        ProjectExecutionWorkspace workspace = workspaceRepository.findById(workspaceId)
                .orElseThrow(() -> new RuntimeException("Workspace not found"));

        if (dto.getPlannedStartDate() != null && dto.getPlannedEndDate() != null) {
            if (dto.getPlannedEndDate().isBefore(dto.getPlannedStartDate())) {
                throw new IllegalArgumentException("Planned end date cannot be before planned start date");
            }
        }

        Employee manager = employeeRepository.findById(dto.getProjectManagerId())
                .orElseThrow(() -> new IllegalArgumentException("Project manager not found"));

        if (!manager.getUser().isActive()) {
            throw new IllegalArgumentException("Selected project manager is not active");
        }

        boolean isProjectManager = manager.getUser().getRoles().stream()
                .anyMatch(r -> "PROJECT_MANAGER".equals(r.getCode()));
        if (!isProjectManager) {
            throw new IllegalArgumentException("Selected user does not have the PROJECT_MANAGER role");
        }

        workspace.setProjectManager(manager);
        workspace.setPlannedStartDate(dto.getPlannedStartDate());
        workspace.setPlannedEndDate(dto.getPlannedEndDate());
        workspace.setStatus(dto.getStatus());
        workspace.setExecutionNotes(dto.getExecutionNotes());

        ExecutionWorkspaceDTO previousState = mapToDTO(workspace);
        workspace = workspaceRepository.save(workspace);
        ExecutionWorkspaceDTO newState = mapToDTO(workspace);
        
        InternalAuditLogEvent auditEvent = new InternalAuditLogEvent();
        auditEvent.setEventType("EXECUTION_WORKSPACE_SETUP");
        auditEvent.setEntityType("ProjectExecutionWorkspace");
        auditEvent.setEntityId(workspace.getId());
        auditEvent.setAction("SETUP");
        auditEvent.setPreviousState(previousState);
        auditEvent.setNewState(newState);
        eventPublisher.publishEvent(auditEvent);

        return newState;
    }
    
    @Transactional
    public ExecutionWorkspaceDTO updateClosure(UUID workspaceId, com.knoweb.salesmanagement.projectexecution.dto.ProjectClosureDTO dto, UUID userId, java.util.Collection<? extends org.springframework.security.core.GrantedAuthority> authorities) {
        ProjectExecutionWorkspace workspace = securityHelper.getWorkspaceAndVerifyWriteAccess(workspaceId, userId, authorities);
        return updateClosureInternal(workspace, dto);
    }

    @Transactional
    public ExecutionWorkspaceDTO updateClosure(UUID workspaceId, com.knoweb.salesmanagement.projectexecution.dto.ProjectClosureDTO dto) {
        ProjectExecutionWorkspace workspace = workspaceRepository.findById(workspaceId)
                .orElseThrow(() -> new RuntimeException("Workspace not found"));
        return updateClosureInternal(workspace, dto);
    }

    private ExecutionWorkspaceDTO updateClosureInternal(ProjectExecutionWorkspace workspace, com.knoweb.salesmanagement.projectexecution.dto.ProjectClosureDTO dto) {
        UUID workspaceId = workspace.getId();

        if (workspace.getStatus() == com.knoweb.salesmanagement.projectexecution.enums.ExecutionWorkspaceStatus.CLOSED) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.CONFLICT,
                    "Project execution is closed and cannot be modified.");
        }

        if (dto.getInspectionStatus() == com.knoweb.salesmanagement.projectexecution.enums.InspectionStatus.PASSED || 
            dto.getInspectionStatus() == com.knoweb.salesmanagement.projectexecution.enums.InspectionStatus.FAILED) {
            if (dto.getInspectionDate() == null) {
                throw new IllegalArgumentException("Inspection date is required when status is PASSED or FAILED.");
            }
        }

        // ALWAYS check for active tasks before ANY closure update
        java.util.List<ProjectTask> tasks = taskRepository.findByWorkspaceId(workspaceId);
        boolean hasActiveTasks = false;
        
        for (ProjectTask t : tasks) {
            if (t.getStatus() != com.knoweb.salesmanagement.projectexecution.enums.TaskStatus.COMPLETED && 
                t.getStatus() != com.knoweb.salesmanagement.projectexecution.enums.TaskStatus.CANCELLED) {
                hasActiveTasks = true;
                break;
            }
        }
        
        if (hasActiveTasks) {
            throw new IllegalArgumentException("Complete or cancel all active tasks before entering project closure details.");
        }

        // Phase 13 Dependency Locking
        if (Boolean.TRUE.equals(workspace.getClientAccepted())) {
            if (Boolean.FALSE.equals(dto.getClientAccepted())) {
                throw new IllegalArgumentException("Cannot undo client acceptance once it has been recorded.");
            }
            if (dto.getInspectionStatus() != null && dto.getInspectionStatus() != com.knoweb.salesmanagement.projectexecution.enums.InspectionStatus.PASSED) {
                throw new IllegalArgumentException("Cannot change inspection status from PASSED once client has accepted.");
            }
            if (dto.getInspectionDate() == null && workspace.getInspectionDate() != null) {
                throw new IllegalArgumentException("Cannot remove inspection date once client has accepted.");
            }
            if (dto.getDeliveryDate() == null && workspace.getDeliveryDate() != null) {
                throw new IllegalArgumentException("Cannot remove delivery date once client has accepted.");
            }
            if (Boolean.FALSE.equals(dto.getInstallationCompleted()) && Boolean.TRUE.equals(workspace.getInstallationCompleted())) {
                throw new IllegalArgumentException("Cannot mark installation as incomplete once client has accepted.");
            }
            if (dto.getClientAcceptanceDate() == null && workspace.getClientAcceptanceDate() != null) {
                throw new IllegalArgumentException("Cannot remove client acceptance date once client has accepted.");
            }
        }

        if (Boolean.TRUE.equals(dto.getClientAccepted())) {
            if (dto.getClientAcceptanceDate() == null) {
                throw new IllegalArgumentException("Client acceptance date is required when client accepted is true.");
            }
            com.knoweb.salesmanagement.projectexecution.enums.InspectionStatus effectiveInspectionStatus = 
                dto.getInspectionStatus() != null ? dto.getInspectionStatus() : workspace.getInspectionStatus();
            if (effectiveInspectionStatus != com.knoweb.salesmanagement.projectexecution.enums.InspectionStatus.PASSED) {
                throw new IllegalArgumentException("Client acceptance can only be recorded if Final Inspection is PASSED.");
            }
            java.time.LocalDate effectiveDeliveryDate = dto.getDeliveryDate() != null ? dto.getDeliveryDate() : workspace.getDeliveryDate();
            if (effectiveDeliveryDate == null) {
                throw new IllegalArgumentException("Client acceptance can only be recorded if Delivery Date exists.");
            }
            boolean effectiveInstallationCompleted = dto.getInstallationCompleted() != null ? dto.getInstallationCompleted() : workspace.getInstallationCompleted();
            if (!effectiveInstallationCompleted) {
                throw new IllegalArgumentException("Client acceptance can only be recorded if Installation is completed.");
            }
        }

        if (dto.getWarrantyStartDate() != null || dto.getWarrantyEndDate() != null || (dto.getWarrantyNotes() != null && !dto.getWarrantyNotes().isEmpty())) {
            boolean effectiveClientAccepted = dto.getClientAccepted() != null ? dto.getClientAccepted() : workspace.getClientAccepted();
            java.time.LocalDate effectiveClientAcceptanceDate = dto.getClientAcceptanceDate() != null ? dto.getClientAcceptanceDate() : workspace.getClientAcceptanceDate();
            
            if (!effectiveClientAccepted || effectiveClientAcceptanceDate == null) {
                throw new IllegalArgumentException("Warranty details can only be recorded after Client Acceptance.");
            }
            if (dto.getWarrantyStartDate() != null && dto.getWarrantyEndDate() != null) {
                if (dto.getWarrantyEndDate().isBefore(dto.getWarrantyStartDate())) {
                    throw new IllegalArgumentException("Warranty end date cannot be before warranty start date.");
                }
            }
        }

        workspace.setInspectionStatus(dto.getInspectionStatus() != null ? dto.getInspectionStatus() : com.knoweb.salesmanagement.projectexecution.enums.InspectionStatus.PENDING);
        workspace.setInspectionDate(dto.getInspectionDate());
        workspace.setInspectionNotes(dto.getInspectionNotes());
        workspace.setDeliveryDate(dto.getDeliveryDate());
        workspace.setInstallationCompleted(dto.getInstallationCompleted() != null ? dto.getInstallationCompleted() : false);
        workspace.setDeliveryNotes(dto.getDeliveryNotes());

        workspace.setClientAccepted(dto.getClientAccepted() != null ? dto.getClientAccepted() : false);
        workspace.setClientAcceptanceDate(dto.getClientAcceptanceDate());
        workspace.setClientAcceptanceNotes(dto.getClientAcceptanceNotes());

        workspace.setWarrantyStartDate(dto.getWarrantyStartDate());
        workspace.setWarrantyEndDate(dto.getWarrantyEndDate());
        workspace.setWarrantyNotes(dto.getWarrantyNotes());

        ExecutionWorkspaceDTO previousState = mapToDTO(workspace);
        workspace = workspaceRepository.save(workspace);
        ExecutionWorkspaceDTO newState = mapToDTO(workspace);

        InternalAuditLogEvent auditEvent = new InternalAuditLogEvent();
        auditEvent.setEventType("EXECUTION_WORKSPACE_CLOSURE_UPDATED");
        auditEvent.setEntityType("ProjectExecutionWorkspace");
        auditEvent.setEntityId(workspace.getId());
        auditEvent.setAction("UPDATE");
        auditEvent.setPreviousState(previousState);
        auditEvent.setNewState(newState);
        eventPublisher.publishEvent(auditEvent);

        return newState;
    }
    
    @Transactional
    public void updateWorkspaceProgress(UUID workspaceId) {
        ProjectExecutionWorkspace workspace = workspaceRepository.findById(workspaceId)
                .orElseThrow(() -> new RuntimeException("Workspace not found"));
                
        recalculateWorkspaceProgress(workspace);
    }
    
    public void recalculateWorkspaceProgress(ProjectExecutionWorkspace workspace) {
        var allTasks = taskRepository.findByWorkspaceId(workspace.getId());
        
        // Exclude CANCELLED tasks completely
        java.util.List<ProjectTask> validTasks = allTasks.stream()
            .filter(t -> t.getStatus() != com.knoweb.salesmanagement.projectexecution.enums.TaskStatus.CANCELLED)
            .collect(Collectors.toList());

        if (validTasks.isEmpty()) {
            workspace.setOverallProgress(BigDecimal.ZERO);
            if (workspace.getStatus() == ExecutionWorkspaceStatus.COMPLETED) {
                workspace.setStatus(ExecutionWorkspaceStatus.IN_PROGRESS);
            }
        } else {
            BigDecimal totalPercentage = BigDecimal.ZERO;
            for (ProjectTask t : validTasks) {
                BigDecimal p = t.getCompletionPercentage() != null ? t.getCompletionPercentage() : BigDecimal.ZERO;
                // COMPLETED tasks count as 100%
                if (t.getStatus() == com.knoweb.salesmanagement.projectexecution.enums.TaskStatus.COMPLETED) {
                    p = new BigDecimal("100");
                }
                totalPercentage = totalPercentage.add(p);
            }
            BigDecimal avg = totalPercentage.divide(new BigDecimal(validTasks.size()), 2, RoundingMode.HALF_UP);
            
            if (avg.compareTo(new BigDecimal("100")) > 0) avg = new BigDecimal("100");
            if (avg.compareTo(BigDecimal.ZERO) < 0) avg = BigDecimal.ZERO;

            workspace.setOverallProgress(avg);
            
            if (avg.compareTo(new BigDecimal("100")) >= 0) {
                workspace.setStatus(ExecutionWorkspaceStatus.COMPLETED);
            } else {
                if (workspace.getStatus() == ExecutionWorkspaceStatus.COMPLETED) {
                    workspace.setStatus(ExecutionWorkspaceStatus.IN_PROGRESS);
                } else if (avg.compareTo(BigDecimal.ZERO) > 0 && workspace.getStatus() == ExecutionWorkspaceStatus.PLANNED) {
                    workspace.setStatus(ExecutionWorkspaceStatus.IN_PROGRESS);
                }
            }
        }
        workspaceRepository.save(workspace);
    }

    private ExecutionWorkspaceDTO mapToDTO(ProjectExecutionWorkspace workspace) {
        ExecutionWorkspaceDTO dto = new ExecutionWorkspaceDTO();
        dto.setId(workspace.getId());
        dto.setTechnicalProjectId(workspace.getTechnicalProject().getId());
        dto.setProjectCode(workspace.getTechnicalProject().getProjectCode());
        if (workspace.getProjectManager() != null) {
            dto.setProjectManagerId(workspace.getProjectManager().getId());
            dto.setProjectManagerName(workspace.getProjectManager().getFirstName() + " " + workspace.getProjectManager().getLastName());
        }
        dto.setStatus(workspace.getStatus());
        dto.setPlannedStartDate(workspace.getPlannedStartDate());
        dto.setPlannedEndDate(workspace.getPlannedEndDate());
        dto.setActualStartDate(workspace.getActualStartDate());
        dto.setActualEndDate(workspace.getActualEndDate());
        dto.setOverallProgress(workspace.getOverallProgress());
        dto.setExecutionNotes(workspace.getExecutionNotes());
        
        dto.setInspectionStatus(workspace.getInspectionStatus());
        dto.setInspectionDate(workspace.getInspectionDate());
        dto.setInspectionNotes(workspace.getInspectionNotes());
        dto.setDeliveryDate(workspace.getDeliveryDate());
        dto.setInstallationCompleted(workspace.getInstallationCompleted());
        dto.setDeliveryNotes(workspace.getDeliveryNotes());
        
        dto.setClientAccepted(workspace.getClientAccepted());
        dto.setClientAcceptanceDate(workspace.getClientAcceptanceDate());
        dto.setClientAcceptanceNotes(workspace.getClientAcceptanceNotes());
        
        dto.setWarrantyStartDate(workspace.getWarrantyStartDate());
        dto.setWarrantyEndDate(workspace.getWarrantyEndDate());
        dto.setWarrantyNotes(workspace.getWarrantyNotes());
        
        dto.setClosedAt(workspace.getClosedAt());
        dto.setClosedBy(workspace.getClosedBy());
        if (workspace.getClosedBy() != null) {
            userRepository.findById(workspace.getClosedBy()).ifPresent(u -> {
                dto.setClosedByName(u.getFirstName() + " " + u.getLastName());
            });
        }
        
        return dto;
    }

    @Transactional
    public ExecutionWorkspaceDTO closeWorkspace(UUID workspaceId, UUID userId, java.util.Collection<? extends org.springframework.security.core.GrantedAuthority> authorities) {
        ProjectExecutionWorkspace workspace = securityHelper.getWorkspaceAndVerifyWriteAccess(workspaceId, userId, authorities);
        return closeWorkspaceInternal(workspace, userId);
    }

    @Transactional
    public ExecutionWorkspaceDTO closeWorkspace(UUID workspaceId, UUID userId) {
        ProjectExecutionWorkspace workspace = workspaceRepository.findById(workspaceId)
                .orElseThrow(() -> new RuntimeException("Workspace not found"));
        return closeWorkspaceInternal(workspace, userId);
    }

    private ExecutionWorkspaceDTO closeWorkspaceInternal(ProjectExecutionWorkspace workspace, UUID userId) {
        UUID workspaceId = workspace.getId();
        
        if (workspace.getStatus() == com.knoweb.salesmanagement.projectexecution.enums.ExecutionWorkspaceStatus.CLOSED) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.CONFLICT,
                    "Project execution is closed and cannot be modified.");
        }

        // Checklist Validation
        java.util.List<ProjectTask> tasks = taskRepository.findByWorkspaceId(workspaceId);
        boolean hasActiveTasks = false;
        for (ProjectTask t : tasks) {
            if (t.getStatus() != com.knoweb.salesmanagement.projectexecution.enums.TaskStatus.COMPLETED && 
                t.getStatus() != com.knoweb.salesmanagement.projectexecution.enums.TaskStatus.CANCELLED) {
                hasActiveTasks = true;
                break;
            }
        }
        if (hasActiveTasks) {
            throw new IllegalArgumentException("Cannot close project: active tasks exist.");
        }

        if (workspace.getInspectionStatus() != com.knoweb.salesmanagement.projectexecution.enums.InspectionStatus.PASSED) {
            throw new IllegalArgumentException("Cannot close project: final inspection not passed.");
        }

        if (workspace.getDeliveryDate() == null || !Boolean.TRUE.equals(workspace.getInstallationCompleted())) {
            throw new IllegalArgumentException("Cannot close project: delivery or installation not completed.");
        }

        if (!Boolean.TRUE.equals(workspace.getClientAccepted()) || workspace.getClientAcceptanceDate() == null) {
            throw new IllegalArgumentException("Cannot close project: client acceptance missing.");
        }

        // Check if there is at least one FINAL_DOCUMENT
        boolean hasFinalDoc = attachmentRepository.existsByWorkspaceIdAndAttachmentType(workspaceId, "FINAL_DOCUMENT");
        if (!hasFinalDoc) {
            throw new IllegalArgumentException("Cannot close project: final document missing.");
        }

        workspace.setStatus(com.knoweb.salesmanagement.projectexecution.enums.ExecutionWorkspaceStatus.CLOSED);
        workspace.setClosedAt(OffsetDateTime.now());
        workspace.setClosedBy(userId);

        ExecutionWorkspaceDTO previousState = mapToDTO(workspace);
        workspace = workspaceRepository.save(workspace);
        ExecutionWorkspaceDTO newState = mapToDTO(workspace);

        InternalAuditLogEvent auditEvent = new InternalAuditLogEvent();
        auditEvent.setEventType("EXECUTION_WORKSPACE_CLOSED");
        auditEvent.setEntityType("ProjectExecutionWorkspace");
        auditEvent.setEntityId(workspace.getId());
        auditEvent.setAction("CLOSE");
        auditEvent.setPreviousState(previousState);
        auditEvent.setNewState(newState);
        eventPublisher.publishEvent(auditEvent);

        return newState;
    }
}
