# Smart Canteen Pre-Order System

A Java web application for campus canteen pre-orders built with **Spring Boot (embedded Tomcat)**, **JDBC (`PreparedStatement`)**, **MySQL 8.x**, and plain **HTML/CSS/JS**.

## Prerequisites

- **JDK 17+** (compiled with Java 17 target)
- **Apache Maven 3.8+**
- **MySQL 8.x** (used starting in Phase 2)

## Build the Application

```bash
mvn clean package
```

This produces `target/smart-canteen.jar`.

## Run Locally

```bash
mvn spring-boot:run
```

Or run the packaged JAR directly:

```bash
java -jar target/smart-canteen.jar
```

## Verify Health Endpoint

Send a request in your browser, `curl`, or Postman:

- **GET** `http://localhost:8080/api/health`
- Expected `200 OK` JSON response:
  ```json
  {
    "status": "UP",
    "service": "smart-canteen",
    "timestamp": "..."
  }
  ```
