-- The account of the dashboards. It can read the views of V3__reports.sql and nothing else. Anybody who can open Grafana
-- can send SQL through it, so the rights are what protects the data, not the panels.
-- psql -v password=... reads it. Author: Ignacio Rodriguez Caro
SELECT 'CREATE ROLE migra_reader LOGIN' WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'migra_reader') \gexec
ALTER ROLE migra_reader PASSWORD :'password' CONNECTION LIMIT 10;
ALTER ROLE migra_reader SET default_transaction_read_only = on;
ALTER ROLE migra_reader SET statement_timeout = '10s';
GRANT USAGE ON SCHEMA report TO migra_reader;
GRANT SELECT ON ALL TABLES IN SCHEMA report TO migra_reader;
