
# HinnaRadar

An automated Estonian grocery price comparison platform.

## Overview

HinnaRadar is a full-stack application designed to help
consumers compare grocery prices across Estonian retailers.

Instead of manually searching multiple online grocery stores,
users will be able to search for products in one place and
compare available prices to make informed purchasing decisions.

The project aims to simplify grocery shopping, improve price
transparency and help consumers reduce their everyday expenses.

## Motivation

Grocery prices can vary significantly between retailers.
Comparing prices manually is time-consuming, especially when
shopping for multiple products.

HinnaRadar aims to solve this problem by collecting,
normalising and comparing product pricing information
from multiple retailers.

## Planned Features

### Minimum Viable Product (MVP)

- Product search across supported retailers
- Automated product and price collection
- Product price comparison
- Unit price comparison (EUR/kg, EUR/L)
- Product information normalisation
- Price collection timestamps
- Responsive web interface

### Future Features

- Shopping basket price optimisation
- Historical price tracking
- Discount and price drop notifications
- Loyalty card price comparison
- Location-based price comparison
- Personal shopping lists
- Additional retailer integrations

## Planned Retailers

Potential retailer integrations include:

- Rimi
- Selver
- Prisma
- Maxima / Barbora
- Coop
- Lidl

Retailer integrations are subject to technical feasibility,
data availability and applicable access restrictions.

## Technology Stack

| Component | Technology |
| --- | --- |
| Backend | Java 21, Spring Boot 4.2.0 |
| Build Tool | Maven 3.10.2, Maven Wrapper |
| Database | PostgreSQL 18 |
| Persistence | Spring Data JPA, Hibernate |
| Database Migrations | Flyway |
| Frontend | React, TypeScript |
| API | REST, JSON |
| Testing | JUnit, Mockito, Testcontainers |
| Containerisation | Docker, Docker Compose |
| CI/CD | GitHub Actions |
| Version Control | Git, GitHub |
| Development IDE | IntelliJ IDEA |

The backend foundation, build tooling, local database
infrastructure, persistence configuration, database migrations
and automated testing foundation have been implemented.

The remaining planned technologies will be introduced during
subsequent development phases.

## Planned Architecture

HinnaRadar will use a layered architecture consisting of:

- A web frontend for product search and price comparison
- A REST API for communication between frontend and backend
- A service layer for application business logic
- A data collection layer for retailer integrations
- A persistence layer for product and pricing information

## Planned Repository Structure

    hinnaradar/
    |-- backend/
    |-- frontend/
    |-- docs/
    |-- .github/
    |-- compose.yaml
    |-- .env.example
    |-- .gitignore
    |-- README.md

The local `.env` file is created from `.env.example`
and is excluded from version control.

## Development Roadmap

- [x] Phase 0 - Project foundation and environment setup
- [x] Phase 1 - Backend initialisation
- [ ] Phase 2 - Database design and persistence
- [ ] Phase 3 - Retailer data collection
- [ ] Phase 4 - Product matching and normalisation
- [ ] Phase 5 - Search and price comparison API
- [ ] Phase 6 - Frontend development
- [ ] Phase 7 - Testing and quality assurance
- [ ] Phase 8 - Deployment and monitoring

## Getting Started

### Prerequisites

- Java Development Kit (JDK) 21
- Git
- Docker with Docker Compose
- Internet connection for initial dependency resolution
  and Docker image downloads

IntelliJ IDEA is the recommended development environment.

Docker Desktop is recommended for Windows and macOS.

A separate Maven installation is not required because the
project includes the Maven Wrapper.

Docker must be running when starting the local database
or executing PostgreSQL integration tests.

### Clone the Repository

```bash
git clone https://github.com/lisetemyyrsepp/hinnaradar.git
cd hinnaradar
```
### Local Environment Configuration

From the repository root, create a local `.env` file
using the provided environment configuration template.

Windows (PowerShell):

```powershell
Copy-Item .env.example .env
```

Linux and macOS:

```bash
cp .env.example .env
```

If a local `.env` file already exists, do not overwrite it
unless intentionally resetting the local configuration.

Review the environment variables and configure the local
database credentials as necessary.

The `.env` file contains local environment configuration
and must not be committed to version control.

The `.env.example` file provides the configuration template
for other developers.

### Start the Local Database

From the repository root, start PostgreSQL:

```bash
docker compose up -d
```

Verify the database container status:

```bash
docker compose ps
```

Wait until the PostgreSQL container reports a healthy status
before starting the backend application.

The default local PostgreSQL connection uses:

| Setting | Value |
| --- | --- |
| Host | 127.0.0.1 |
| Host Port | 5434 |
| Container Port | 5432 |
| Database | Configured in `.env` |
| Username | Configured in `.env` |
| Password | Configured in `.env` |

PostgreSQL data is stored in a persistent Docker volume.
The database contents are preserved when the container
is stopped or recreated without removing the volume.

### Backend Setup

Navigate to the backend directory:

```bash
cd backend
```

### Build and Verify

Windows (PowerShell):

```powershell
.\mvnw.cmd clean verify
```

Linux and macOS:

```bash
./mvnw clean verify
```

This command compiles the application, executes automated
tests and packages the backend application.

A successful build reports `BUILD SUCCESS`.

Automated PostgreSQL integration tests use Testcontainers
to provision an isolated, temporary PostgreSQL database.

The local Docker Compose database does not need to be
running when executing automated tests.

Docker itself must be running.

The automated tests currently verify:

- Spring Boot application context initialisation
- PostgreSQL database connectivity
- Successful application of the initial Flyway migration
- REST API health endpoint behaviour

The temporary test database is managed by Testcontainers
and is separate from the persistent local development database.

### Run the Backend

Ensure that the local PostgreSQL container is running
and healthy before starting the backend.

Run the following commands from the `backend` directory.

Windows (PowerShell):

```powershell
.\mvnw.cmd spring-boot:run
```

Linux and macOS:

```bash
./mvnw spring-boot:run
```

By default, the backend runs at:

http://localhost:8080

### Alternative Port

If port 8080 is already occupied by another application,
the backend can be started on an alternative port without
modifying the shared application configuration.

Windows (PowerShell):

```powershell
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.arguments=--server.port=8081"
```

Linux and macOS:

```bash
./mvnw spring-boot:run "-Dspring-boot.run.arguments=--server.port=8081"
```

The backend will then be available at:

http://localhost:8081

### Verify Application Startup

Successful application startup is indicated by Spring Boot
logging messages confirming that the embedded Tomcat server
and BackendApplication have started.

At the current development stage, accessing the root URL
returns HTTP 404 (Not Found) because no endpoint has been
mapped to the root path.

This is expected behaviour.

### Verify the Health Endpoint

The backend provides an initial REST API health endpoint:

`GET /api/health`

When the application is running on the default port, the
endpoint is available at:

http://localhost:8080/api/health

If the application is running on the alternative port:

http://localhost:8081/api/health

A successful request returns HTTP 200 (OK) with the
following JSON response:

```json
{
  "status": "UP"
}
```

The endpoint confirms that the backend application is
running and capable of processing HTTP requests.

### Stop the Backend

Press `Ctrl+C` in the terminal running the application.

Spring Boot will perform a graceful shutdown.

On Windows, confirm batch job termination if prompted.

### Stop the Local Database

After stopping the backend application, navigate to the
repository root and execute:

```bash
docker compose down
```

This removes the database container and Compose network
while preserving the persistent database volume.

Do not use `docker compose down -v` unless intentionally
deleting the local database data.

### Database Migrations

Database schema changes are managed by Flyway.

Migration scripts are located in:

`backend/src/main/resources/db/migration/`

Versioned migration scripts follow the naming convention:

`V<version>__<description>.sql`

The initial migration is:

`V1__initialize_database.sql`

Flyway automatically validates and applies pending migrations
during backend application startup.

Applied migrations are recorded in the
`flyway_schema_history` database table.

Previously applied versioned migrations must not be modified.
Subsequent schema changes must be introduced through new
versioned migration scripts.

Hibernate is configured to validate the database schema
rather than automatically create or modify it.

Flyway's destructive clean operation is disabled.

The initial migration establishes the database migration
foundation. Application domain tables will be introduced
through subsequent migrations.

## Development Status

HinnaRadar is currently in the initial development phase.

The Spring Boot backend foundation has been established
using Java 21 and Maven.

The backend currently supports:

- REST API health endpoint
- Local PostgreSQL 18 database infrastructure
- Persistent database storage using Docker volumes
- Environment-based database configuration
- Spring Data JPA and Hibernate integration
- Version-controlled database migrations using Flyway
- Automated PostgreSQL integration testing using Testcontainers
- Independent development and testing databases

Database domain modelling, entity implementation and
repository development will be introduced during subsequent
development tasks.

## Data Accuracy

Displayed prices may differ from actual in-store or online
checkout prices. Data availability and accuracy depend on
the respective retailer and the time of collection.

## Disclaimer

HinnaRadar is an independent project and is not affiliated
with any grocery retailer.
