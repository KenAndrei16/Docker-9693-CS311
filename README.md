# Reservation System

This repository is the starter layout for a containerized reservation system. Each reservation operation is a separate service with its own PostgreSQL database. The API Gateway is intended to expose the REST API and communicate with the services over gRPC.

## Project layout

```text
.
|-- api-gateway/                 # REST API Gateway
|-- frontend/                    # Static website served by nginx
|-- proto/                       # Shared gRPC protocol definitions
|-- services/
|   |-- create-reservation/      # R service and its database
|   |-- read-reservation/        # Java service and its database
|   |-- update-reservation/      # Node.js service and its database
|   `-- delete-reservation/      # Python service and its database
|-- compose.yaml
`-- README.md
```

## Team ownership

| Member | Component |
| --- | --- |
| PHIL | Project integration, Compose, README, and final ZIP |
| FRITZ | Create Reservation service (R) |
| KEN | Read Reservation service (Java) |
| KOBY | Update Reservation service (Node.js) |
| Brix | Delete Reservation service (Python) |
| KURT | REST API Gateway and gRPC integration |
| ELLOUISE | HTML, CSS, JavaScript frontend and web server |

## Containers

`compose.yaml` defines the frontend, API Gateway, four reservation services, and four separate PostgreSQL instances with separate persistent volumes. The databases are available only on the Compose network; the frontend is published on port `8081` and the Gateway on port `8080`. The service containers expose gRPC port `50051` internally.

## REST API

The Gateway (`http://localhost:8080`) turns REST calls into gRPC calls defined in `proto/`. Bodies are JSON; errors come back as `{"error": "..."}`.

| Method | Path | Body | Success |
| --- | --- | --- | --- |
| `POST` | `/reservations` | `{"name", "date"}` | `201` with the reservation |
| `GET` | `/reservations/{id}` | | `200` with the reservation |
| `PUT` | `/reservations/{id}` | `{"name", "date"}` | `200` with the reservation |
| `DELETE` | `/reservations/{id}` | | `204` |

gRPC `INVALID_ARGUMENT` becomes `400`, `NOT_FOUND` `404`, and an unreachable service `503`/`504`. Run the Gateway tests with `npm test` in `api-gateway/`.

The application source files are starter placeholders. The Compose topology and container build contexts are in place, but the application endpoints and gRPC handlers still need to be implemented before the complete system is operational.

Once the services are implemented, start the stack from the repository root with:

```powershell
docker compose up --build
```

Stop the stack with `docker compose down`. Add `--volumes` only when intentionally deleting the persisted reservation data.
