# Food store — D2C e-commerce platform

Single-vendor Indian food store (ghee, honey, pickles, oils, dry fruits…): Spring Boot backend, Next.js
storefront and React admin portal. Brand name is a placeholder until the owner confirms it.

> Status: planning (M0). Setup, build and test commands are added as each milestone lands.

## Documentation
- [Requirements spec](ECOMMERCE_SPEC.md)
- [01 Architecture and decisions](docs/01-architecture.md)
- [02 Data model and ER diagram](docs/02-data-model.md)
- [03 Business rules and state machines](docs/03-business-rules-and-states.md)
- [04 API contract outline](docs/04-api-contract.md)
- [05 Milestones](docs/05-milestones.md)
- [Progress](PROGRESS.md)

## Repository layout (planned)
| Folder | Contents |
|---|---|
| `backend/` | Java 21, Spring Boot 3.5, Maven, PostgreSQL, Flyway |
| `storefront/` | Next.js, React, TypeScript, Tailwind |
| `admin/` | Vite, React, TypeScript, Tailwind |
| `infra/` | Docker Compose, proxy config, backup scripts |
| `docs/` | Design documents, OpenAPI snapshot |

## Prerequisites
JDK 21, Maven 3.9+ (or the Maven wrapper), Node.js LTS, PostgreSQL 17+ or Docker Desktop.
