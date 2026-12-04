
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
| Backend | Java 21, Spring Boot |
| Build Tool | Maven |
| Database | PostgreSQL |
| Frontend | React, TypeScript |
| API | REST, JSON |
| Testing | JUnit, Mockito |
| Containerisation | Docker |
| CI/CD | GitHub Actions |
| Version Control | Git, GitHub |
| Development IDE | IntelliJ IDEA |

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

- [ ] Phase 0 - Project foundation and environment setup
- [ ] Phase 1 - Backend initialisation
- [ ] Phase 2 - Database design and persistence
- [ ] Phase 3 - Retailer data collection
- [ ] Phase 4 - Product matching and normalisation
- [ ] Phase 5 - Search and price comparison API
- [ ] Phase 6 - Frontend development
- [ ] Phase 7 - Testing and quality assurance
- [ ] Phase 8 - Deployment and monitoring

## Getting Started

Installation and configuration instructions will be added
once the initial application components are implemented.

## Development Status

HinnaRadar is currently in the initial development phase.

The features and technologies described in this document
represent the planned project scope and may evolve during
development.

## Disclaimer

HinnaRadar is an independent project and is not affiliated
with any grocery retailer.

Displayed prices may differ from actual in-store or online
checkout prices. Data availability and accuracy depend on
the respective retailer and the time of collection.
