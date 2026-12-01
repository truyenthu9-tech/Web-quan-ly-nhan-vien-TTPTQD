CREATE TABLE employee_write_fence(employee_id uuid PRIMARY KEY, fenced_at timestamptz NOT NULL DEFAULT now());
CREATE VIEW member_progress AS
 SELECT m.id AS membership_id,m.employee_id,m.project_id,n.step_no,
        count(a.id) AS total,count(r.project_citizen_id) FILTER (WHERE r.status='GREEN') AS green
 FROM membership m CROSS JOIN generate_series(1,12) n(step_no)
 LEFT JOIN assignment a ON a.membership_id=m.id AND a.ended_at IS NULL
 LEFT JOIN step_result r ON r.project_citizen_id=a.project_citizen_id AND r.step_no=n.step_no
 WHERE m.ended_at IS NULL GROUP BY m.id,m.employee_id,m.project_id,n.step_no;
CREATE TABLE imported_source_row(batch_id uuid NOT NULL,row_id uuid NOT NULL,PRIMARY KEY(batch_id,row_id));
CREATE INDEX assignment_history ON assignment(project_id,started_at,ended_at);
CREATE INDEX result_history_lookup ON result_history(project_citizen_id,step_no,changed_at DESC,result_version DESC);
