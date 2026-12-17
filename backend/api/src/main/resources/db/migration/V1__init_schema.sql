-- Flyway V1: MSL STUDIO Multi-App Schema (PostgreSQL 16)
CREATE TABLE IF NOT EXISTS apps (
    app_id                  VARCHAR(64) PRIMARY KEY,
    package_name            VARCHAR(160) NOT NULL UNIQUE,
    signing_cert_sha256     VARCHAR(128) NOT NULL,
    category                VARCHAR(16)  NOT NULL CHECK (category IN ('KIDS', 'GAME')),
    is_kids_app             BOOLEAN      NOT NULL DEFAULT FALSE,
    min_version_code        INTEGER      NOT NULL DEFAULT 1,
    latest_version_code     INTEGER      NOT NULL DEFAULT 1,
    maintenance_mode        BOOLEAN      NOT NULL DEFAULT FALSE,
    maintenance_message     TEXT,
    store_url               TEXT,
    config_json             JSONB        NOT NULL DEFAULT '{}'::jsonb,
    created_at              TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at              TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS users (
    user_id                 UUID PRIMARY KEY,
    app_id                  VARCHAR(64)  NOT NULL REFERENCES apps(app_id),
    auth_provider           VARCHAR(32)  NOT NULL,
    provider_sub            VARCHAR(255) NOT NULL,
    status                  VARCHAR(24)  NOT NULL DEFAULT 'ACTIVE',
    created_at              TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    deleted_at              TIMESTAMPTZ,
    UNIQUE (app_id, auth_provider, provider_sub)
);

CREATE TABLE IF NOT EXISTS devices (
    device_id               UUID PRIMARY KEY,
    app_id                  VARCHAR(64)  NOT NULL REFERENCES apps(app_id),
    device_hash             VARCHAR(128) NOT NULL,
    user_id                 UUID         REFERENCES users(user_id) ON DELETE SET NULL,
    last_integrity_verdict  VARCHAR(64),
    verified_at             TIMESTAMPTZ,
    is_blocked              BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at              TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    UNIQUE (app_id, device_hash)
);

CREATE TABLE IF NOT EXISTS integrity_nonces (
    nonce                   VARCHAR(128) PRIMARY KEY,
    app_id                  VARCHAR(64)  NOT NULL REFERENCES apps(app_id),
    device_hash             VARCHAR(128) NOT NULL,
    expires_at              TIMESTAMPTZ  NOT NULL,
    used_at                 TIMESTAMPTZ,
    created_at              TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_integrity_nonces_expires ON integrity_nonces (expires_at);

CREATE TABLE IF NOT EXISTS entitlements (
    entitlement_id          UUID PRIMARY KEY,
    app_id                  VARCHAR(64)  NOT NULL REFERENCES apps(app_id),
    user_id                 UUID         REFERENCES users(user_id) ON DELETE CASCADE,
    device_hash             VARCHAR(128),
    product_id              VARCHAR(128) NOT NULL,
    purchase_token_hash     VARCHAR(128) NOT NULL UNIQUE,
    status                  VARCHAR(32)  NOT NULL,
    expires_at              TIMESTAMPTZ,
    updated_at              TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_entitlements_lookup ON entitlements (app_id, user_id, status);
CREATE INDEX IF NOT EXISTS idx_entitlements_device ON entitlements (app_id, device_hash, status);

CREATE TABLE IF NOT EXISTS billing_webhook_events (
    event_id                UUID PRIMARY KEY,
    message_id              VARCHAR(128) NOT NULL UNIQUE,
    package_name            VARCHAR(160),
    notification_type       VARCHAR(64),
    purchase_token_hash     VARCHAR(128),
    raw_payload             TEXT         NOT NULL,
    processed_at            TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS usage_quotas (
    app_id                  VARCHAR(64)  NOT NULL REFERENCES apps(app_id),
    subject_id              VARCHAR(128) NOT NULL,
    period_date             DATE         NOT NULL DEFAULT CURRENT_DATE,
    request_count           INTEGER      NOT NULL DEFAULT 0,
    tokens_used             BIGINT       NOT NULL DEFAULT 0,
    updated_at              TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    PRIMARY KEY (app_id, subject_id, period_date)
);

CREATE TABLE IF NOT EXISTS inquiries (
    inquiry_id              UUID PRIMARY KEY,
    app_id                  VARCHAR(64),
    email                   VARCHAR(255) NOT NULL,
    inquiry_type            VARCHAR(32)  NOT NULL DEFAULT 'GENERAL_INQUIRY',
    message                 TEXT         NOT NULL,
    status                  VARCHAR(24)  NOT NULL DEFAULT 'OPEN',
    admin_note              TEXT,
    created_at              TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at              TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS deletion_requests (
    request_id              UUID PRIMARY KEY,
    app_id                  VARCHAR(64)  NOT NULL,
    email                   VARCHAR(255) NOT NULL,
    user_identifier         VARCHAR(160),
    reason                  TEXT,
    status                  VARCHAR(24)  NOT NULL DEFAULT 'PENDING',
    admin_note              TEXT,
    created_at              TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    completed_at            TIMESTAMPTZ
);

INSERT INTO apps (app_id, package_name, signing_cert_sha256, category, is_kids_app, min_version_code, latest_version_code, store_url, config_json)
VALUES
  (
    'quizmath',
    'com.quizmath.app',
    'REPLACE_WITH_PLAY_SIGNING_SHA256',
    'KIDS',
    TRUE,
    1,
    2,
    'https://play.google.com/store/apps/details?id=com.quizmath.app',
    '{"kidsModeLocked": true, "adEnabled": true, "adRating": "G", "dailyAiQuota": 20, "versionName": "1.1.0"}'::jsonb
  ),
  (
    'quizword',
    'com.quizword.app',
    'REPLACE_WITH_PLAY_SIGNING_SHA256',
    'KIDS',
    TRUE,
    1,
    5,
    'https://play.google.com/store/apps/details?id=com.quizword.app',
    '{"kidsModeLocked": true, "adEnabled": true, "adRating": "G", "dailyAiQuota": 20, "supportedLangs": ["ko", "en", "zh", "ja"], "versionName": "1.1.3"}'::jsonb
  ),
  (
    'logikids',
    'com.redev.logickids',
    'REPLACE_WITH_PLAY_SIGNING_SHA256',
    'KIDS',
    TRUE,
    1,
    17,
    'https://play.google.com/store/apps/details?id=com.redev.logickids',
    '{"kidsModeLocked": true, "adEnabled": true, "adRating": "G", "dailyAiQuota": 30, "parentalGateRequired": true, "versionName": "1.8.5"}'::jsonb
  ),
  (
    'defence',
    'com.redev.ildangbaek',
    'REPLACE_WITH_PLAY_SIGNING_SHA256',
    'GAME',
    FALSE,
    1,
    23,
    'https://play.google.com/store/apps/details?id=com.redev.ildangbaek',
    '{"kidsModeLocked": false, "adEnabled": true, "rewardedAdEnabled": true, "dailyAiQuota": 30, "rankingEnabled": true, "versionName": "1.1.4"}'::jsonb
  )
ON CONFLICT (app_id) DO NOTHING;
