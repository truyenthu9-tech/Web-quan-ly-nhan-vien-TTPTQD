CREATE OR REPLACE VIEW member_progress AS
 SELECT m.id AS membership_id,m.employee_id,m.project_id,n.step_no,
        count(a.id) FILTER (
          WHERE NOT EXISTS (
            SELECT 1 FROM step_result rej
            WHERE rej.project_citizen_id=a.project_citizen_id
              AND rej.step_no<=n.step_no
              AND rej.status='RED'
          )
        ) AS total,
        count(r.project_citizen_id) FILTER (
          WHERE r.status='GREEN'
            AND NOT EXISTS (
              SELECT 1 FROM step_result rej
              WHERE rej.project_citizen_id=a.project_citizen_id
                AND rej.step_no<=n.step_no
                AND rej.status='RED'
            )
        ) AS green,
        count(a.id) AS assigned
 FROM membership m CROSS JOIN generate_series(1,12) n(step_no)
 LEFT JOIN assignment a ON a.membership_id=m.id AND a.ended_at IS NULL
 LEFT JOIN step_result r ON r.project_citizen_id=a.project_citizen_id AND r.step_no=n.step_no
 WHERE m.ended_at IS NULL GROUP BY m.id,m.employee_id,m.project_id,n.step_no;
