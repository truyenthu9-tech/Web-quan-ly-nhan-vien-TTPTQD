create table import_batch (
 id uuid primary key, project_id uuid not null, owner_id uuid not null, file_ref uuid not null unique,
 file_hash text not null, original_name text not null, upload_key text not null, revision bigint not null default 0,
 status text not null check(status in ('QUEUED','PROCESSING','REVIEW','CONFIRMING','CONFIRMED','FAILED')),
 last_error text, created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
 unique(project_id,owner_id,upload_key)
);
create table import_row (
 id uuid primary key, batch_id uuid not null references import_batch, row_no int not null,
 source_locator jsonb not null, raw_data jsonb not null, draft_data jsonb not null,
 validation jsonb not null default '[]', edited_by uuid, confirmed boolean not null default false, unique(batch_id,row_no)
);
create table job (
 id uuid primary key, job_key text not null unique, job_type text not null, payload jsonb not null,
 status text not null check(status in ('PENDING','RUNNING','RETRY','SUCCEEDED','FAILED')),
 attempts integer not null default 0 check(attempts>=0), next_run_at timestamptz not null default now(),
 lease_until timestamptz, lease_owner uuid, last_error text,
 created_at timestamptz not null default now(), updated_at timestamptz not null default now()
);
create index job_ready on job(status,next_run_at);
create index job_expired on job(lease_until) where status='RUNNING';
create table weekly_report (
 id uuid primary key, period_key text not null unique, period_start timestamptz not null, period_end timestamptz not null,
 cutoff_at timestamptz not null, formula_version text not null, snapshot jsonb not null, created_at timestamptz default now(),
 check(period_start<=period_end)
);
create table notification (
 id uuid primary key, recipient_id uuid not null, notification_key text not null, type text not null,
 report_id uuid references weekly_report, payload jsonb not null, created_at timestamptz default now(),
 read_at timestamptz, delivery_status text not null, unique(recipient_id,notification_key)
);
create index notice_inbox on notification(recipient_id,created_at desc);
create index batch_owner on import_batch(owner_id,project_id,status);
