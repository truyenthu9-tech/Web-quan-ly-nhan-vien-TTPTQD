CREATE TABLE account (
 id uuid PRIMARY KEY,
 username text NOT NULL CHECK (length(trim(username)) > 0),
 password_hash text NOT NULL,
 full_name text NOT NULL,
 email text,
 phone text,
 role text NOT NULL CHECK (role IN ('DIRECTOR','EMPLOYEE','ADMIN')),
 active boolean NOT NULL DEFAULT true,
 version bigint NOT NULL DEFAULT 1,
 auth_version bigint NOT NULL DEFAULT 1,
 created_at timestamptz NOT NULL DEFAULT now(),
 updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX account_username ON account (lower(username));
CREATE INDEX account_role_active ON account(role, active);
CREATE TABLE auth_session (
 id uuid PRIMARY KEY,
 account_id uuid NOT NULL REFERENCES account(id),
 refresh_hash text NOT NULL UNIQUE,
 expires_at timestamptz NOT NULL,
 revoked_at timestamptz,
 created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX session_owner ON auth_session(account_id,revoked_at);
CREATE TABLE account_audit (
 id uuid PRIMARY KEY, actor_id uuid NOT NULL REFERENCES account(id), target_id uuid NOT NULL REFERENCES account(id),
 action text NOT NULL, change_summary jsonb NOT NULL DEFAULT '{}', created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX audit_target ON account_audit(target_id,created_at);
CREATE TABLE login_attempt (
 key_hash text PRIMARY KEY, failures integer NOT NULL, window_start timestamptz NOT NULL
);
