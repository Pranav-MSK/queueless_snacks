package com.canteen.config;

import jakarta.ws.rs.ApplicationPath;
import org.glassfish.jersey.server.ResourceConfig;

/**
 * JAX-RS (Jersey 3.x) application configuration mounted at /api.
 */
@ApplicationPath("/api")
public class CanteenApplication extends ResourceConfig {

    public CanteenApplication() {
        packages("com.canteen.resource");
    }
}
