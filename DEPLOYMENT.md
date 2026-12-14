# Deployment

## Prerequisites

- Java 21
- Maven Wrapper included in the repository
- Neo4j 5

## 1. Start Neo4j

From the backend directory:

```bash
docker compose up -d
```

Neo4j exposes:

- Browser: `http://localhost:7474`
- Bolt: `localhost:7687`

## 2. Configure the backend

Set environment variables for a non-local Neo4j deployment:

```bash
export NEO4J_URI="neo4j+s://9967332e.databases.neo4j.io"
export NEO4J_USERNAME="neo4j"
export NEO4J_PASSWORD="<secure-password>"
```

Set the password in your deployment environment or secret manager; do not commit it. The default values in [application.properties](src/main/resources/application.properties) are for local development only.

Set these application variables in Render:

```bash
export PRODETECT_BOOTSTRAP_SUPER_ADMIN_EMAIL="super-admin@example.com"
export PRODETECT_BOOTSTRAP_SUPER_ADMIN_PASSWORD="<secure-bootstrap-password>"
export INVITATION_BASE_URL="https://frontend.example.com/activate"
export PASSWORD_RESET_BASE_URL="https://frontend.example.com/reset-password"
export SMTP_HOST="smtp.example.com"
export SMTP_PORT="587"
export SMTP_USERNAME="<smtp-user>"
export SMTP_PASSWORD="<smtp-password>"
export SMTP_AUTH="true"
export SMTP_STARTTLS="true"
export EMAIL_FROM="no-reply@example.com"
export CORS_ALLOWED_ORIGIN_PATTERNS="https://frontend.example.com"
```

The bootstrap account is created only when both bootstrap email and password are set. Invitations and password resets require SMTP host/from-address configuration; delivery failures are returned as errors.

## 3. Build and run

```bash
./mvnw clean test
./mvnw clean package
java -jar target/backend-0.0.1-SNAPSHOT.jar
```

The API runs on port `8080`. Override it when needed:

```bash
java -jar target/backend-0.0.1-SNAPSHOT.jar --server.port=8081
```

## Container deployment

Build and run locally from the backend directory, passing Neo4j settings at runtime:

```bash
docker build -t prodetect-backend .
docker run --rm -p 8080:8080 -e PORT=8080 \
  -e NEO4J_URI="bolt://neo4j-host:7687" \
  -e NEO4J_USERNAME="neo4j" \
  -e NEO4J_PASSWORD="<secure-password>" \
  prodetect-backend
```

For Render, create a **Web Service** with **Docker** as the runtime and set its root directory to `backend` (or the backend repository root if deploying this repository alone). Render supplies `PORT`; the application binds to it. Add `NEO4J_URI`, `NEO4J_USERNAME`, and `NEO4J_PASSWORD` as Render environment variables. Do not put credentials in the Dockerfile or commit them.

The API allows local Angular development and Vercel origins matching `https://prodetect-graph-frontend*.vercel.app`. To use another frontend hostname, set `CORS_ALLOWED_ORIGIN_PATTERNS` in Render to a comma-separated list of exact origins or origin patterns.

## Production checks

- Use HTTPS and a non-default Neo4j password.
- Place the API behind a reverse proxy or gateway.
- Configure authentication and authorization before exposing institution APIs.
- Restrict Neo4j network access to the backend.
- Persist Neo4j data using the `neo4j_data` Docker volume or an externally managed database.
- Verify `GET /api/rules/{institutionId}` and `GET /api/alerts/{institutionId}` after deployment.
