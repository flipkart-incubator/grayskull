-- One row per audit event. Rows are only inserted.
-- id is an auto-increment key, so rows are appended in key order.
-- audit_id is the audit's own id (a UUID string), assigned when the audit is created; unique, which makes inserts idempotent.
-- Every index ends in (ts, id) so a page of the audit API (newest first) is read in index order, with no sort.
-- utf8mb4_0900_bin ensures NO PAD collation: exact byte-for-byte matching like MongoDB (PAD SPACE in utf8mb4_bin causes 'team-a' == 'team-a ')
-- ROW_FORMAT=COMPRESSED stores 16 KB pages in 8 KB on disk (zlib); needs innodb_file_per_table, the MySQL 8 default.

CREATE TABLE audit_entry (
  id               BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  audit_id         VARCHAR(36)  NOT NULL,
  ts               DATETIME(6)  NOT NULL,
  project_id       VARCHAR(255) NULL,
  resource_type    VARCHAR(255) NULL,
  resource_name    VARCHAR(255) NULL,
  resource_version INT          NULL,
  action           VARCHAR(255) NULL,
  user_id          VARCHAR(255) NULL,
  user_type        VARCHAR(16)  NOT NULL,
  actor_id         VARCHAR(255) NULL,
  ips              JSON         NULL,
  metadata         JSON         NULL,
  created_at       DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  UNIQUE KEY uk_audit_id (audit_id),
  -- project + resource name (audits of one secret)
  KEY idx_secret  (project_id, resource_name, ts, id),
  -- project only; the other filters (action, user type, resource type) are checked on these rows
  KEY idx_project (project_id, ts, id),
  -- across all projects
  KEY idx_global  (ts, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_bin
  ROW_FORMAT = COMPRESSED KEY_BLOCK_SIZE = 8;
