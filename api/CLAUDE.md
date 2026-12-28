# CLAUDE.md — api (Spring Boot backend)

**Database:**
```bash
createdb funnyapp   # the app's Liquibase builds the whole schema on first start
```
Use `pgvector/pgvector:pg17-bookworm` (same as prod; the AI chat migrations need the `vector` extension). `00-pre-liquibase-baseline.sql` creates the tables prod made by hand before Liquibase (`users`, `share_links`) on an empty DB only. Liquibase identifies a changeset by its file name: never rename an applied migration without updating `databasechangelog.filename` on every existing DB first. Build with `mvn clean ...` after renaming or deleting a migration, or the stale copy in `target/classes` is still packaged.

**Docker:**
```bash
cd api
mvn clean package
docker build -t funny-app .
docker run -p 8081:8081 --env-file env.local funny-app
```
