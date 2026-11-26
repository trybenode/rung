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
