# Smart Canteen Pre-Order System

A Java web application for campus canteen pre-orders built with **JAX-RS (Jersey 3.x)**, **JDBC**, **MySQL 8.x**, **Apache Tomcat 10.1**, and plain **HTML/CSS/JS**.

## Prerequisites

- **JDK 17+** (compiled with `--release 17`)
- **Apache Maven 3.8+**
- **Apache Tomcat 10.1.x** (Jakarta EE 10 compatible)
- **MySQL 8.x** (used starting in Phase 2)

## Build the WAR

```bash
mvn clean package
```

This produces `target/smart-canteen.war`.

## Deploy to Apache Tomcat 10.1

1. Copy the built WAR into Tomcat's `webapps` directory:
   ```bash
   cp target/smart-canteen.war /path/to/tomcat/webapps/smart-canteen.war
   ```
2. Start Tomcat:
   ```bash
   /path/to/tomcat/bin/startup.sh
   ```
3. Verify the health endpoint (in browser, `curl`, or Postman):
   - **GET** `http://localhost:8080/smart-canteen/api/health`
   - Expected `200 OK` JSON response:
     ```json
     {
       "status": "UP",
       "service": "smart-canteen",
       "timestamp": "..."
     }
     ```
