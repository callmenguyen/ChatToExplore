-- ChatToExplore schema v1 (DataPipeline.md §5, Platform.md §5, ChatAgent.md §5).
-- Fresh database: the old finalproject tables (figures, user_figures, flags) are not migrated.
-- Shared read: chat-service queries figures, figure_embeddings and dataset_meta as chat_ro (ADR 0007).

CREATE TABLE users (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    username      VARCHAR(50)  NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    full_name     VARCHAR(100) NOT NULL,
    created_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_users_username (username)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE figures (
    id                   BIGINT       NOT NULL AUTO_INCREMENT,
    source_key           VARCHAR(40)  NOT NULL,
    kind                 ENUM('ruler', 'figure') NOT NULL,
    name                 VARCHAR(150) NOT NULL,
    birth_name           VARCHAR(255) NULL,
    other_names          VARCHAR(255) NULL,
    title                VARCHAR(60)  NULL,
    dynasty              VARCHAR(150) NULL,
    period               VARCHAR(150) NULL,
    category             VARCHAR(150) NULL,
    birth_year           INT          NULL,
    death_year           INT          NULL,
    year_precision       ENUM('exact', 'circa', 'century', 'estimated', 'legendary', 'unknown') NOT NULL,
    birth_year_estimated INT          NULL,
    reign_start          INT          NULL,
    reign_end            INT          NULL,
    reign_text           VARCHAR(80)  NULL,
    anchor_year          INT GENERATED ALWAYS AS (IF(kind = 'ruler', reign_start, birth_year_estimated)) STORED,
    hometown             VARCHAR(150) NULL,
    short_info           VARCHAR(200) NULL,
    detail_md            TEXT         NULL,
    image_url            VARCHAR(500) NULL,
    image_thumb_url      VARCHAR(500) NULL,
    image_source_url     VARCHAR(500) NULL,
    image_author         VARCHAR(255) NULL,
    image_license        VARCHAR(255) NULL,
    wiki_url             VARCHAR(500) NULL,
    wikidata_id          VARCHAR(20)  NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_figures_source_key (source_key),
    KEY idx_figures_anchor (anchor_year, kind, id),
    FULLTEXT KEY ft_figures_text (name, other_names, short_info, detail_md),
    CONSTRAINT ck_figures_ruler_reign CHECK (kind <> 'ruler' OR (reign_start IS NOT NULL AND reign_end IS NOT NULL)),
    CONSTRAINT ck_figures_reign_order CHECK (reign_end IS NULL OR reign_start <= reign_end),
    CONSTRAINT ck_figures_life_order CHECK (birth_year IS NULL OR death_year IS NULL OR birth_year <= death_year)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE figure_embeddings (
    figure_id BIGINT      NOT NULL,
    vector    BLOB        NOT NULL,
    model     VARCHAR(60) NOT NULL,
    PRIMARY KEY (figure_id),
    CONSTRAINT fk_embeddings_figure FOREIGN KEY (figure_id) REFERENCES figures (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE dataset_meta (
    id         TINYINT   NOT NULL,
    version    INT       NOT NULL,
    sha256     CHAR(64)  NOT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    CONSTRAINT ck_dataset_meta_single_row CHECK (id = 1)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE chat_messages (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    username   VARCHAR(50) NOT NULL,
    role       ENUM('user', 'assistant') NOT NULL,
    content    MEDIUMTEXT  NOT NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_chat_messages_user (username, id),
    CONSTRAINT fk_chat_messages_user FOREIGN KEY (username) REFERENCES users (username) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
