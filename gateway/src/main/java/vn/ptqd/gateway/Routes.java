package vn.ptqd.gateway;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.*;

@Configuration
class Routes {
    @Bean RouteLocator publicApi(RouteLocatorBuilder builder,
        @Value("${AUTH_URL:http://127.0.0.1:8081}") String auth,
        @Value("${PROJECT_URL:http://127.0.0.1:8082}") String project,
        @Value("${DRS_URL:http://127.0.0.1:8083}") String drs){
        return builder.routes()
            .route("imports",r->r.path("/api/v1/projects/{projectId}/imports","/api/v1/projects/{projectId}/imports/**").uri(drs))
            .route("documents",r->r.path("/api/v1/imports/**","/api/v1/notifications","/api/v1/notifications/**","/api/v1/reports/**").uri(drs))
            .route("accounts",r->r.path("/api/v1/auth/**","/api/v1/accounts","/api/v1/accounts/**").uri(auth))
            .route("projects",r->r.path("/api/v1/projects","/api/v1/projects/**","/api/v1/schedules","/api/v1/schedules/**","/api/v1/statistics/**").uri(project)).build();
    }
}
