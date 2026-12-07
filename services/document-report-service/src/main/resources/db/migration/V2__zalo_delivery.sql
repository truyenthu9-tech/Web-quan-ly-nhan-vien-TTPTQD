create table zalo_delivery (
 id uuid primary key,
 notification_id uuid not null references notification(id),
 recipient_id uuid not null,
 status text not null default 'PENDING' check(status in ('PENDING','SENDING','SENT','RETRY','UNKNOWN','FAILED')),
 attempts integer not null default 0,
 next_run_at timestamptz not null default now(),
 started_at timestamptz,
 message_id text,
 last_error text,
 created_at timestamptz not null default now(),
 updated_at timestamptz not null default now(),
 unique(notification_id,recipient_id)
);
create index zalo_delivery_ready on zalo_delivery(status,next_run_at);
