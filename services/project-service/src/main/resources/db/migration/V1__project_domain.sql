CREATE TABLE project (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    name text NOT NULL CHECK (btrim(name) <> ''),
    identity_key text UNIQUE,
    document_ref text,
    created_by uuid NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    version bigint NOT NULL DEFAULT 1
);
CREATE TABLE membership (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id uuid NOT NULL REFERENCES project,
    employee_id uuid NOT NULL,
    joined_at timestamptz NOT NULL DEFAULT now(),
    ended_at timestamptz CHECK (ended_at >= joined_at),
    assigned_target integer CHECK (assigned_target >= 0),
    UNIQUE(project_id,employee_id), UNIQUE(id,project_id)
);
CREATE INDEX membership_employee ON membership(employee_id,ended_at);
CREATE TABLE citizen (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(), identity_key text UNIQUE,
    full_name text NOT NULL, address text, created_at timestamptz NOT NULL DEFAULT now(), version bigint NOT NULL DEFAULT 1
);
CREATE TABLE project_citizen (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(), project_id uuid NOT NULL REFERENCES project,
    citizen_id uuid NOT NULL REFERENCES citizen, source_ref text, created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE(project_id,citizen_id), UNIQUE(id,project_id)
);
CREATE TABLE parcel (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(), project_citizen_id uuid NOT NULL REFERENCES project_citizen,
    parcel_key text, parcel_no text, map_sheet text, area_m2 numeric CHECK(area_m2 >= 0 AND area_m2 <> 'NaN'::numeric),
    land_use text, crops text, characteristics text, source_ref text NOT NULL,
    UNIQUE(project_citizen_id,parcel_key)
);
CREATE TABLE assignment (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(), project_id uuid NOT NULL, project_citizen_id uuid NOT NULL,
    membership_id uuid NOT NULL, started_at timestamptz NOT NULL DEFAULT now(), ended_at timestamptz CHECK(ended_at >= started_at),
    source_ref text NOT NULL, FOREIGN KEY(project_citizen_id,project_id) REFERENCES project_citizen(id,project_id),
    FOREIGN KEY(membership_id,project_id) REFERENCES membership(id,project_id)
);
CREATE UNIQUE INDEX assignment_current ON assignment(project_citizen_id) WHERE ended_at IS NULL;
CREATE INDEX assignment_member ON assignment(membership_id,ended_at);
CREATE TABLE schedule (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(), project_id uuid NOT NULL REFERENCES project,
    membership_id uuid, scope_key text NOT NULL, revision integer NOT NULL CHECK(revision>0),
    status text NOT NULL CHECK(status IN ('DRAFT','SUBMITTED','APPROVED')),
    created_by uuid NOT NULL, submitted_at timestamptz, approved_by uuid, approved_at timestamptz,
    version bigint NOT NULL DEFAULT 1, FOREIGN KEY(membership_id,project_id) REFERENCES membership(id,project_id),
    CHECK(status='DRAFT' OR submitted_at IS NOT NULL),
    CHECK(status<>'APPROVED' OR (approved_at IS NOT NULL AND approved_by IS NOT NULL)),
    UNIQUE(project_id,scope_key,revision)
);
CREATE UNIQUE INDEX schedule_effective ON schedule(project_id,scope_key) WHERE status='APPROVED';
CREATE TABLE step_window (
    schedule_id uuid NOT NULL REFERENCES schedule, step_no smallint NOT NULL CHECK(step_no BETWEEN 1 AND 12),
    starts_at timestamptz NOT NULL, ends_at timestamptz NOT NULL CHECK(ends_at >= starts_at), PRIMARY KEY(schedule_id,step_no)
);
CREATE INDEX step_window_ends ON step_window(ends_at);
CREATE TABLE step_result (
    project_citizen_id uuid NOT NULL REFERENCES project_citizen, step_no smallint NOT NULL CHECK(step_no BETWEEN 1 AND 12),
    status text NOT NULL CHECK(status IN ('GRAY','GREEN','RED')), note text, updated_by uuid NOT NULL,
    updated_at timestamptz NOT NULL DEFAULT now(), version bigint NOT NULL CHECK(version>0),
    PRIMARY KEY(project_citizen_id,step_no), CHECK(status <> 'RED' OR btrim(coalesce(note,'')) <> '')
);
CREATE TABLE result_history (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(), project_citizen_id uuid NOT NULL, step_no smallint NOT NULL,
    old_value jsonb, new_value jsonb NOT NULL, actor_id uuid NOT NULL, changed_at timestamptz NOT NULL DEFAULT now(),
    result_version bigint NOT NULL, FOREIGN KEY(project_citizen_id,step_no) REFERENCES step_result,
    UNIQUE(project_citizen_id,step_no,result_version)
);
CREATE TABLE project_audit (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(), project_id uuid NOT NULL REFERENCES project,
    actor_id uuid NOT NULL, action text NOT NULL, object_type text NOT NULL, object_id uuid NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(), change_summary jsonb NOT NULL DEFAULT '{}'
);
CREATE TABLE import_receipt (
    idempotency_key text PRIMARY KEY, project_id uuid NOT NULL REFERENCES project, actor_id uuid NOT NULL,
    batch_id uuid NOT NULL, revision bigint NOT NULL, payload_hash text NOT NULL, response_data jsonb NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(), UNIQUE(batch_id,revision)
);
CREATE TABLE project_creation (
    actor_id uuid NOT NULL, request_key text NOT NULL, payload_hash text NOT NULL,
    project_id uuid NOT NULL REFERENCES project, membership_id uuid NOT NULL REFERENCES membership,
    PRIMARY KEY(actor_id,request_key)
);
