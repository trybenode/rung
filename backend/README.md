# backend: owned by the Abdulhaq. See docs/API.md for the endpoints to build.

*initialise a spring project [start.spring.io/?utm_source=chatgpt.com](https://start.spring.io/?utm_source=chatgpt.com)*

Start Springbook server 

```Shell
./mvnw spring-boot:run
```

start local db in docker container 

```
docker run --name rung-postgres \
  -e POSTGRES_DB=rung \
  -e POSTGRES_USER=rung \
  -e POSTGRES_PASSWORD=local_dev_password \
  -p 127.0.0.1:5432:5432 \
  -d postgres:17
```

```
docker exec rung-postgres \
  psql -U rung -d rung \
  -c "\dt"
```



| Layer      | What it does                                  |                                                                                                                                                          |
| ---------- | --------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Entity     | Represents a database record as a Java object |                                                                                                                                                          |
| Repository | Reads and writes database records             | Dependecy injection is used to allow us replace real repository with mock during testing, so we can test business logic without connecting to postgreSQL |
| Service    | Contains application rules and decisions      |                                                                                                                                                          |
| Controller | Handles HTTP requests and responses           |                                                                                                                                                          |
| DTO        | Defines the JSON data returned to clients     | Records                                                                                                                                                  |

rung/
├── RungBackendApplication.java
├── controller/
 │   ├── HealthController.java
 │   └── FreelancerController.java
├── service/
 │   └── FreelancerService.java
├── repository/
│   └── FreelancerRepository.java
├── entity/
│   └── FreelancerProfile.java
└── dto/
    └── FreelancerResponse.java



One temporary detail: `<span>reviewWindowSecs</span>` is nullable. Our API specification requires this field, but we haven't yet established the exact trust-tier deadlines with the smart contract implementation. We'll connect it to the contract-approved tier policy before integration.
