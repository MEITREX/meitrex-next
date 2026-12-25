# Sourced by the entrypoint of the Postgres image, on an empty data directory only. Used by the chart and by compose.
create_database() {
  # psql quotes the values; :'x' is a string, :"x" a name
  psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres -v name="$1" -v password="$2" <<'SQL'
create role :"name" login password :'password';
create database :"name" owner :"name";
revoke all on database :"name" from public;
SQL
}

create_database meitrex "$MEITREX_DB_PASSWORD"
# pgvector is not a trusted extension, so the application could not create it
psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname meitrex -c 'create extension vector' -c 'create extension pg_trgm'

if [ -n "${KEYCLOAK_DB_PASSWORD:-}" ]; then
  create_database "${KEYCLOAK_DB_NAME:-keycloak}" "$KEYCLOAK_DB_PASSWORD"
fi
