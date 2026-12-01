\getenv auth_password AUTH_DB_PASSWORD
\getenv project_password PROJECT_DB_PASSWORD
\getenv drs_password DRS_DB_PASSWORD

CREATE ROLE ptqd_auth LOGIN PASSWORD :'auth_password';
CREATE ROLE ptqd_project LOGIN PASSWORD :'project_password';
CREATE ROLE ptqd_drs LOGIN PASSWORD :'drs_password';

CREATE DATABASE ptqd_auth OWNER ptqd_auth;
CREATE DATABASE ptqd_project OWNER ptqd_project;
CREATE DATABASE ptqd_drs OWNER ptqd_drs;

REVOKE CONNECT ON DATABASE ptqd_auth FROM PUBLIC;
REVOKE CONNECT ON DATABASE ptqd_project FROM PUBLIC;
REVOKE CONNECT ON DATABASE ptqd_drs FROM PUBLIC;
