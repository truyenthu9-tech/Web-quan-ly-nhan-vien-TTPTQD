ALTER TABLE schedule DROP CONSTRAINT schedule_status_check;
ALTER TABLE schedule ADD CHECK(status IN ('DRAFT','SUBMITTED','REJECTED','APPROVED','SUPERSEDED'));
ALTER TABLE schedule ADD COLUMN rejected_at timestamptz, ADD COLUMN rejection_reason text, ADD COLUMN superseded_at timestamptz;
ALTER TABLE schedule ADD CHECK(status<>'REJECTED' OR btrim(coalesce(rejection_reason,''))<>'');
ALTER TABLE membership ADD COLUMN confirmed_by uuid, ADD COLUMN confirmed_at timestamptz;
ALTER TABLE parcel ADD COLUMN locality text;
CREATE UNIQUE INDEX single_open_draft ON schedule(project_id,scope_key) WHERE status IN ('DRAFT','SUBMITTED','REJECTED');
