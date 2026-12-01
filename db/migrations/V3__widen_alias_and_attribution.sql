-- Widen two columns the crawled dataset overflows (found by the first `docker compose up`, #22):
--   other_names: Wikidata aliases (Hồ Chí Minh has dozens; Gia Long's posthumous title alone is ~100 chars);
--   image_author: Commons attribution text can be a full copyright notice.
-- Pure widening, no data change. Not reversible without truncation: a rollback is a new forward migration.
-- other_names stays in ft_figures_text (TEXT columns can be FULLTEXT-indexed); the table rebuild is cheap
-- (one row per figure). chat-service reads both columns as strings, so its queries are unaffected.
ALTER TABLE figures
    MODIFY other_names  TEXT NULL,
    MODIFY image_author TEXT NULL;
