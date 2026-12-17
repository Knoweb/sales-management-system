-- Insert scoped operational permissions for project team members
INSERT INTO permissions (id, code, name, description)
VALUES 
(gen_random_uuid(), 'PROJECT_PROGRESS_CREATE', 'Create Project Progress', 'Can submit daily progress updates for assigned tasks'),
(gen_random_uuid(), 'PROJECT_LABOUR_CREATE', 'Create Project Labour', 'Can log labour hours for execution workspaces'),
(gen_random_uuid(), 'PROJECT_ISSUE_CREATE', 'Create Project Issue', 'Can report issues or blockers for execution workspaces'),
(gen_random_uuid(), 'PROJECT_MATERIAL_CREATE', 'Create Project Material', 'Can record material usage for execution workspaces'),
(gen_random_uuid(), 'PROJECT_DELAY_CREATE', 'Create Project Delay', 'Can report project delays'),
(gen_random_uuid(), 'PROJECT_DOCS_CREATE', 'Upload Project Documents', 'Can upload photos or documents as evidence');

-- Grant these permissions + PROJECT_EXECUTION_READ to the EMPLOYEE role
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r, permissions p
WHERE r.code = 'EMPLOYEE'
  AND p.code IN (
      'PROJECT_EXECUTION_READ',
      'PROJECT_PROGRESS_CREATE',
      'PROJECT_LABOUR_CREATE',
      'PROJECT_ISSUE_CREATE',
      'PROJECT_MATERIAL_CREATE',
      'PROJECT_DELAY_CREATE',
      'PROJECT_DOCS_CREATE'
  );
