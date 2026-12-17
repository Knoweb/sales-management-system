package com.knoweb.salesmanagement.projectexecution.service;

import com.knoweb.salesmanagement.projectexecution.dto.ProjectExecutionAttachmentDTO;
import com.knoweb.salesmanagement.projectexecution.entity.ProjectExecutionAttachment;
import com.knoweb.salesmanagement.projectexecution.entity.ProjectExecutionWorkspace;
import com.knoweb.salesmanagement.projectexecution.enums.ExecutionWorkspaceStatus;
import com.knoweb.salesmanagement.projectexecution.repository.ProjectExecutionAttachmentRepository;
import com.knoweb.salesmanagement.projectexecution.repository.ProjectTaskRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ProjectExecutionAttachmentServiceTest {

    @Mock
    private ProjectExecutionAttachmentRepository attachmentRepository;
    @Mock
    private ProjectTaskRepository taskRepository;
    @Mock
    private ProjectExecutionSecurityHelper securityHelper;

    @InjectMocks
    private ProjectExecutionAttachmentService attachmentService;

    private UUID workspaceId;
    private ProjectExecutionWorkspace workspace;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);

        workspaceId = UUID.randomUUID();
        workspace = new ProjectExecutionWorkspace();
        workspace.setId(workspaceId);
        workspace.setStatus(ExecutionWorkspaceStatus.IN_PROGRESS);
        workspace.setClientAccepted(true);
        workspace.setClientAcceptanceDate(LocalDate.now());

        when(securityHelper.getWorkspaceAndVerifyOperationalAccess(eq(workspaceId), any(), any(), eq("PROJECT_DOCS_CREATE")))
                .thenReturn(workspace);
        when(attachmentRepository.save(any(ProjectExecutionAttachment.class))).thenAnswer(inv -> {
            ProjectExecutionAttachment att = inv.getArgument(0);
            att.setId(UUID.randomUUID());
            return att;
        });
    }

    @Test
    void uploadAttachment_FinalDocument_AssignedPMSucceeds() {
        UUID pmUserId = UUID.randomUUID();
        List<GrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("ROLE_PROJECT_MANAGER"), new SimpleGrantedAuthority("PROJECT_DOCS_CREATE"));

        MockMultipartFile file = new MockMultipartFile("file", "final-report.pdf", "application/pdf", "content".getBytes());

        doNothing().when(securityHelper).verifyAssignedProjectManager(workspace, pmUserId, authorities);

        ProjectExecutionAttachmentDTO dto = attachmentService.uploadAttachment(workspaceId, "FINAL_DOCUMENT", file, "Final Doc", pmUserId, authorities);
        assertNotNull(dto);
        assertEquals("FINAL_DOCUMENT", dto.getAttachmentType());
        verify(securityHelper).verifyAssignedProjectManager(workspace, pmUserId, authorities);
    }

    @Test
    void uploadAttachment_FinalDocument_TeamMemberFails() {
        UUID memberUserId = UUID.randomUUID();
        List<GrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("ROLE_ENGINEER"), new SimpleGrantedAuthority("PROJECT_DOCS_CREATE"));

        MockMultipartFile file = new MockMultipartFile("file", "final-report.pdf", "application/pdf", "content".getBytes());

        doThrow(new AccessDeniedException("User is not the assigned Project Manager for this workspace"))
                .when(securityHelper).verifyAssignedProjectManager(workspace, memberUserId, authorities);

        assertThrows(AccessDeniedException.class, () -> {
            attachmentService.uploadAttachment(workspaceId, "FINAL_DOCUMENT", file, "Final Doc", memberUserId, authorities);
        });
    }

    @Test
    void uploadAttachment_FinalDocument_OtherPMFails() {
        UUID otherPmUserId = UUID.randomUUID();
        List<GrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("ROLE_PROJECT_MANAGER"), new SimpleGrantedAuthority("PROJECT_DOCS_CREATE"));

        MockMultipartFile file = new MockMultipartFile("file", "final-report.pdf", "application/pdf", "content".getBytes());

        doThrow(new AccessDeniedException("User is not the assigned Project Manager for this workspace"))
                .when(securityHelper).verifyAssignedProjectManager(workspace, otherPmUserId, authorities);

        assertThrows(AccessDeniedException.class, () -> {
            attachmentService.uploadAttachment(workspaceId, "FINAL_DOCUMENT", file, "Final Doc", otherPmUserId, authorities);
        });
    }

    @Test
    void uploadAttachment_FinalDocument_SystemAdminFails() {
        UUID adminUserId = UUID.randomUUID();
        List<GrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("ROLE_SYSTEM_ADMIN"), new SimpleGrantedAuthority("PROJECT_DOCS_CREATE"));

        MockMultipartFile file = new MockMultipartFile("file", "final-report.pdf", "application/pdf", "content".getBytes());

        doThrow(new AccessDeniedException("SYSTEM_ADMIN is blocked from operational project execution mutations"))
                .when(securityHelper).verifyAssignedProjectManager(workspace, adminUserId, authorities);

        assertThrows(AccessDeniedException.class, () -> {
            attachmentService.uploadAttachment(workspaceId, "FINAL_DOCUMENT", file, "Final Doc", adminUserId, authorities);
        });
    }

    @Test
    void uploadAttachment_NormalDocument_TeamMemberSucceeds() {
        UUID memberUserId = UUID.randomUUID();
        List<GrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("ROLE_ENGINEER"), new SimpleGrantedAuthority("PROJECT_DOCS_CREATE"));

        MockMultipartFile file = new MockMultipartFile("file", "site-photo.jpg", "image/jpeg", "content".getBytes());

        ProjectExecutionAttachmentDTO dto = attachmentService.uploadAttachment(workspaceId, "PHOTO", file, "Site Photo", memberUserId, authorities);
        assertNotNull(dto);
        assertEquals("PHOTO", dto.getAttachmentType());
        verify(securityHelper, never()).verifyAssignedProjectManager(any(), any(), any());
    }
}
