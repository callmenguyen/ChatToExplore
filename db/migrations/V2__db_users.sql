-- Least-privilege database users (Platform.md §5, ADR 0007, ADR 0011).
-- Passwords come from .env through Flyway placeholders:
--   FLYWAY_PLACEHOLDERS_APP_RW_PASSWORD  <- DB_APP_RW_PASSWORD
--   FLYWAY_PLACEHOLDERS_CHAT_RO_PASSWORD <- DB_CHAT_RO_PASSWORD
-- Rotating a password later: ALTER USER by hand (or a new migration); this file is never edited once applied.

CREATE USER IF NOT EXISTS 'app_rw'@'%' IDENTIFIED BY '${app_rw_password}';
CREATE USER IF NOT EXISTS 'chat_ro'@'%' IDENTIFIED BY '${chat_ro_password}';

-- web (users, chat history) and seeder (figures, embeddings, dataset_meta).
GRANT SELECT, INSERT, UPDATE, DELETE ON `${flyway:defaultSchema}`.* TO 'app_rw'@'%';

-- chat-service: read-only, and only the shared figure data.
GRANT SELECT ON `${flyway:defaultSchema}`.figures TO 'chat_ro'@'%';
GRANT SELECT ON `${flyway:defaultSchema}`.figure_embeddings TO 'chat_ro'@'%';
GRANT SELECT ON `${flyway:defaultSchema}`.dataset_meta TO 'chat_ro'@'%';
