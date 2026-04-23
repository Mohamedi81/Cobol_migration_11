# GENAPP Migration – Target Java Microservices Architecture

## 1. Overview

The legacy GENAPP application (`cicsdev/cics-genapp`) is a CICS/COBOL insurance application handling customers and policies with DB2 persistence and BMS-based UI.

Target: Java 17+ microservices using Spring Boot, REST/JSON, and relational persistence (PostgreSQL or DB2).

Core services:

- Customer Service
- Policy Service
- Policy Version Service (can be part of Policy Service initially)
- Admin/Stats Service
- Integration Service
- API Gateway / Edge
- Shared Infrastructure (config, logging, security)

## 2. Microservice Decomposition

### 2.1 Customer Service

**Scope / Source Mapping**

- COBOL modules:
  - `lgicus01.cbl`, `lgucus01.cbl` – customer inquiry/update flows.
  - `lgacdb01.cbl`, `lgicdb01.cbl`, `lgucdb01.cbl` – customer DB access.
- Copybooks:
  - `lgcmarea.cpy` – includes customer-related fields.
  - Any customer-specific copybooks (addresses, contacts, etc.).

**Responsibilities**

- Manage Customer lifecycle:
  - Create, update, delete (soft-delete).
  - Retrieve by customer ID, policy link, or search criteria.
- Own customer data schema.
- Publish domain events for customer creation/updates (for Policy service, billing, etc.).

**Data Ownership**

- Tables (example logical model):
  - `customer` (id, name, date_of_birth, status, contact_details_ref, etc.)
  - `customer_address`
  - `customer_contact`

### 2.2 Policy Service

**Scope / Source Mapping**

- COBOL:
  - `lgipdb01.cbl`, `lgupdb01.cbl`, `lgapdb01.cbl`, `lgdpdb01.cbl`
  - `lgipol01.cbl`, `lgupol01.cbl`, `lgapol01.cbl`, `lgdpol01.cbl`
- Copybooks:
  - `lgpolicy.cpy`, `pollook.cpy`, `polloo2.cpy`
  - relevant sections of `lgcmarea.cpy`

**Responsibilities**

- Manage Policy aggregate:
  - Policy master, versions, coverages, and premium info.
  - CRUD for policies and policy versions.
  - Search, inquiry, and listing.

**Data Ownership**

- `policy` (policy_id, customer_id, product_code, effective_date, status, etc.)
- `policy_version` (version_id, policy_id, version_no, effective_date, status, etc.)
- `coverage` (coverage_id, policy_version_id, coverage_type, sum_insured, etc.)
- `premium` (premium_id, policy_version_id, amount, frequency, etc.)

### 2.3 Admin/Stats Service

**Scope / Mapping**

- COBOL:
  - `lgsetup.cbl` – setup details.
  - `lgastat1.cbl`, `lgstsq.cbl` – statistics, status.
- Responsibilities:
  - Application metadata, reference data, and system statistics.
  - Health and operational metrics (though main observability is handled at platform level).

### 2.4 Integration Service

**Scope / Mapping**

- COBOL copybooks starting with `soa*` and `soav*`:
  - Service-oriented interfaces and payload formats.
- Responsibilities:
  - Provide integration endpoints (REST/JSON, possibly batch) that expose:
    - Customer and Policy data in shapes similar to the SOA structures.
  - Translate between internal domain models and external message formats.

### 2.5 API Gateway / Edge

**Scope / Mapping**

- COBOL:
  - `lgwebst5.cbl` – main front-end flow controller.
  - `ssmap.bms` – BMS maps representing screens.

**Responsibilities**

- Provide a coherent REST API surface replicating the user-facing GENAPP flows:
  - Policy maintenance flows (create/update/delete).
  - Policy inquiry/search flows.
  - Customer lookups.
- Handle:
  - Routing to underlying services.
  - Aggregation/composition of responses where needed.
  - Error mapping from internal exceptions to client-facing codes/messages.

## 3. Technology Stack

- **Language:** Java 17+
- **Framework:** Spring Boot 3.x
- **Build:** Maven (one parent + multi-module) or Gradle
- **Persistence:** Spring Data JPA (Hibernate) with PostgreSQL (or DB2 if required)
- **Communication:** REST/JSON with Spring MVC / Spring WebFlux (blocking is fine initially)
- **API Description:** OpenAPI 3 (Springdoc/OpenAPI)
- **Security:** OAuth2 / JWT via Spring Security
- **Observability:**
  - Logging: JSON logs via Logback.
  - Metrics: Micrometer + Prometheus.
  - Tracing: OpenTelemetry (optional).
- **Deployment:**
  - Docker images for each service.
  - K8s or container platform deployment (namespace per environment).

## 4. Service APIs (High-Level)

### 4.1 Customer Service REST API

Base path: `/customers`

- `POST /customers`
  - Create customer.
- `GET /customers/{customerId}`
  - Retrieve by ID.
- `PUT /customers/{customerId}`
  - Update details.
- `DELETE /customers/{customerId}`
  - Soft-delete.
- `GET /customers`
  - Search by name, policyId, etc. (query parameters).

**DTO (example)**

```json
{
  "id": "CUST12345",
  "firstName": "John",
  "lastName": "Doe",
  "dateOfBirth": "1980-01-01",
  "status": "ACTIVE",
  "addresses": [ ... ],
  "contacts": [ ... ]
}
```

### 4.2 Policy Service REST API

Base path: `/policies`

- `POST /policies`
  - Create new policy (initial version).
- `GET /policies/{policyId}`
  - Get policy (latest version by default).
- `GET /policies/{policyId}/versions`
  - List all versions.
- `GET /policies/{policyId}/versions/{versionNo}`
  - Get a specific version.
- `PUT /policies/{policyId}/versions/{versionNo}`
  - Update a version.
- `DELETE /policies/{policyId}`
  - Cancel/terminate policy (status change).
- `GET /policies`
  - Search by customerId, productCode, status, etc.

**DTO (example)**

```json
{
  "policyId": "POL123",
  "customerId": "CUST12345",
  "productCode": "HOME",
  "status": "ACTIVE",
  "effectiveDate": "2024-01-01",
  "versions": [
    { "versionNo": 1, "status": "ACTIVE", "coverages": [ ... ], "premium": { ... } }
  ]
}
```

### 4.3 Admin/Stats API

Base path: `/admin`

- `GET /admin/health` – basic health.
- `GET /admin/stats` – policy/customer counts, transaction stats (mapped from legacy stats programs).
- `GET /admin/ref-data/{type}` – reference codes (product codes, status codes, etc.).

### 4.4 Integration Service API

Base path: `/integration`

- `POST /integration/policies/query`
  - Request/response payloads modelled after `soaip*` copybooks.
- `POST /integration/customers/query`
  - Similar pattern for customers.

Payloads will be designed to resemble the COBOL SOA structures, but in JSON.

### 4.5 API Gateway / Edge

Base path: `/api`

Endpoints are orchestrated flows combining Customer and Policy services. Examples:

- `POST /api/policy-maintenance`
  - Wrapper for creating a customer and policy in one flow, mirroring a mainframe “add policy” transaction.
- `GET /api/policy-inquiry`
  - High-level search/inquiry based on legacy screen fields (mapped to underlying `/policies` and `/customers` calls).
- `POST /api/policy-change`
  - Flow for updating policy version and status.

## 5. Inter-Service Communication

- Synchronous:
  - REST/JSON using HTTP between services.
  - Example: Policy Service calls Customer Service to verify customer existence.
- Asynchronous (future-phase optional):
  - Event-driven via Kafka (or similar) for:
    - `CustomerCreated`, `CustomerUpdated`.
    - `PolicyCreated`, `PolicyVersionUpdated`, `PolicyCancelled`.

**Error Handling**

- Standardized error response:

```json
{
  "timestamp": "2024-01-01T10:00:00Z",
  "status": 400,
  "error": "Bad Request",
  "code": "POLICY_VALIDATION_ERROR",
  "message": "Policy effective date cannot be in the past.",
  "details": [ ... ],
  "traceId": "..."
}
```

- API Gateway maps internal error codes to client-facing codes resembling legacy transaction outcomes where possible.

## 6. Security & Cross-Cutting Concerns

- All services:
  - Validate JWT tokens on incoming requests.
  - Apply role-based access control where needed (e.g., admin endpoints).
- Logging:
  - Correlation ID / trace ID passed via headers (e.g., `X-Correlation-Id`).
- Configuration:
  - Externalized configuration via Spring Cloud Config or environment variables.
- Resiliency:
  - Circuit breakers / retries for inter-service calls via Resilience4j.
  - Timeouts for HTTP clients.

## 7. Mapping COBOL Programs to Microservices

| COBOL Program       | Responsibility                             | Target Microservice        |
|---------------------|---------------------------------------------|----------------------------|
| `lgipdb01.cbl`      | Insert policy DB record                     | Policy Service             |
| `lgupdb01.cbl`      | Update policy DB record                     | Policy Service             |
| `lgapdb01.cbl`      | Retrieve/list policy DB records             | Policy Service             |
| `lgdpdb01.cbl`      | Delete policy DB record                     | Policy Service             |
| `lgipol01.cbl`      | Insert policy (business flow)               | API Gateway + Policy Svc   |
| `lgupol01.cbl`      | Update policy (business flow)               | API Gateway + Policy Svc   |
| `lgapol01.cbl`      | List/search policies                        | Policy Service / Gateway   |
| `lgdpol01.cbl`      | Delete/cancel policy                        | Policy Service             |
| `lgicus01.cbl`      | Customer inquiry                            | Customer Service           |
| `lgucus01.cbl`      | Customer update                             | Customer Service           |
| `lgacdb01.cbl`      | Customer add DB                             | Customer Service           |
| `lgicdb01.cbl`      | Customer inquiry DB                         | Customer Service           |
| `lgucdb01.cbl`      | Customer update DB                          | Customer Service           |
| `lgwebst5.cbl`      | Web/CICS front-end flow controller          | API Gateway / Edge         |
| `lgsetup.cbl`       | Application setup                           | Admin/Stats Service        |
| `lgastat1.cbl`      | Application statistics                      | Admin/Stats Service        |
| `lgstsq.cbl`        | Status queue                                | Admin/Stats Service        |
| `ssmap.bms`         | Screen layouts                              | API Gateway (API design)   |
| `soa*.cpy`, `soav*` | SOA interfaces/payloads                     | Integration Service        |

## 8. Implementation Structure in Target Repo

Repository: `Mohamedi81/Cobol_migration_11`

Proposed layout:

```
/docs
  architecture.md
  domain-model.md

/services
  /customer-service
    pom.xml
    src/main/java/...
  /policy-service
    pom.xml
    src/main/java/...
  /admin-service
    pom.xml
  /integration-service
    pom.xml

/gateway
  /api-gateway
    pom.xml

/common
  pom.xml
  src/main/java/... (shared DTOs, error model, security config)

/pom.xml  (root, multi-module parent)
```

This structure supports independent deployment and scaling of each service while maintaining a single Git repository for the migration project.
