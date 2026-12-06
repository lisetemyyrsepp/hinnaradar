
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
| Database | PostgreSQL |
| Frontend | React, TypeScript |
| API | REST, JSON |
| Testing | JUnit, Mockito |
| Containerisation | Docker |
| CI/CD | GitHub Actions |
| Version Control | Git, GitHub |
| Development IDE | IntelliJ IDEA |

The backend and build tool are implemented. The remaining
technologies represent the planned technology stack and will
be introduced during subsequent development phases.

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
    |-- .gitignore
    |-- README.md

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
- Internet connection for initial dependency resolution

IntelliJ IDEA is the recommended development environment.

A separate Maven installation is not required because the
project includes the Maven Wrapper.

### Clone the Repository

```bash
git clone https://github.com/lisetemyyrsepp/hinnaradar.git
cd hinnaradar
```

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

### Run the Backend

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

## Development Status

HinnaRadar is currently in the initial development phase.

The Spring Boot backend foundation has been established
using Java 21 and Maven.

The backend currently supports:

- Maven Wrapper-based builds
- Automated application context testing
- Automated REST API endpoint testing using MockMvc
- Embedded Tomcat web server
- Configurable HTTP port
- Initial REST API health endpoint (`GET /api/health`)
- JSON responses
- Graceful application shutdown

Product management, database persistence, retailer
integrations, price collection, product-related REST API
endpoints and frontend functionality have not yet been
implemented.

The features and technologies described in this document
represent the planned project scope and may evolve during
development.

## Disclaimer

HinnaRadar is an independent project and is not affiliated
with any grocery retailer.

Displayed prices may differ from actual in-store or online
checkout prices. Data availability and accuracy depend on
the respective retailer and the time of collection.
