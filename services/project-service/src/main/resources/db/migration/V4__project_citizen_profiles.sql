ALTER TABLE project_citizen ADD COLUMN profile jsonb, ADD COLUMN version bigint NOT NULL DEFAULT 1;
CREATE VIEW project_person AS
 SELECT pc.id AS project_citizen_id,
 CASE WHEN pc.profile IS NULL THEN c.full_name ELSE pc.profile->>'fullName' END AS full_name,
 CASE WHEN pc.profile IS NULL THEN c.address ELSE pc.profile->>'address' END AS address,
 CASE WHEN pc.profile IS NULL THEN c.identity_key ELSE pc.profile->>'identityKey' END AS identity_key
 FROM project_citizen pc JOIN citizen c ON c.id=pc.citizen_id;
