FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY backend/pom.xml ./pom.xml
COPY backend/src ./src
RUN mvn -B -DskipTests package && cp target/*.jar /backend.jar

FROM eclipse-temurin:21-jre-jammy
RUN apt-get update && apt-get install -y --no-install-recommends python3 python3-venv ca-certificates \
    && rm -rf /var/lib/apt/lists/* && python3 -m venv /opt/venv
WORKDIR /app
COPY deploy/requirements.lock /app/requirements.txt
RUN /opt/venv/bin/pip install --no-cache-dir -r /app/requirements.txt
COPY --from=build /backend.jar /app/backend.jar
COPY agent/arbitration /app/agent/arbitration
COPY agent/identity /app/agent/identity
COPY deploy/run.py /app/run.py
RUN useradd --system --uid 10001 --no-create-home rung
USER 10001
ENV PYTHONUNBUFFERED=1
CMD ["/opt/venv/bin/python", "/app/run.py"]
