-- Fix Project Team Permissions mapping
-- V45 incorrectly used 'EMPLOYEE' which is not a valid role code ('ENGINEER' is used for standard employees).

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r, permissions p
WHERE r.code = 'ENGINEER'
  AND p.code IN (
      'PROJECT_EXECUTION_READ',
      'PROJECT_PROGRESS_CREATE',
      'PROJECT_LABOUR_CREATE',
      'PROJECT_ISSUE_CREATE',
      'PROJECT_MATERIAL_CREATE',
      'PROJECT_DELAY_CREATE',
      'PROJECT_DOCS_CREATE'
  )
ON CONFLICT DO NOTHING;
