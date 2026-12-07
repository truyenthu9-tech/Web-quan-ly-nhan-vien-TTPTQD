package vn.ptqd.drs;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.http.HttpStatus;
import java.util.*;

@Component
class Remote {
    private final RestClient auth, project;
    Remote(@Value("${drs.auth-url}") String authUrl, @Value("${drs.project-url}") String projectUrl,
           @Value("${drs.key}") String key) {
        if(key.isBlank()) throw new IllegalStateException("Missing service credential");
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(3000);
        factory.setReadTimeout(20000);
        var builder = RestClient.builder().requestFactory(factory)
                .defaultHeader("X-Service-Name","drs").defaultHeader("X-Service-Key",key)
                .defaultRequest(request->{
                    if(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes context &&
                        context.getRequest().getAttribute("requestId") instanceof String id)
                        request.header("X-Request-Id",id);
                });
        auth = builder.baseUrl(authUrl).build();
        project = builder.baseUrl(projectUrl).build();
    }
    record Actor(UUID id,String role) {}
    Actor verified(String header, Set<String> roles) {
        if(header==null || !header.startsWith("Bearer ")) throw error(401,"Phiên không hợp lệ");
        var account = auth.post().uri("/internal/v1/auth/verify").body(Map.of("token",header.substring(7))).retrieve().body(JsonNode.class);
        if(account==null || !account.path("active").asBoolean() || !account.path("sessionValid").asBoolean()) throw error(401,"Phiên không hợp lệ");
        String actual = account.path("role").asText();
        if(!roles.contains(actual)) throw error(403,"Sai quyền");
        return new Actor(UUID.fromString(account.path("accountId").asText()), actual);
    }
    UUID actor(String header, String role) {
        return verified(header, Set.of(role)).id();
    }
    void membership(UUID projectId, UUID actor, String bearer) {
        var member=project.get().uri("/internal/v1/projects/{p}/membership?employeeId={e}",projectId,actor)
                .header("Authorization",bearer).retrieve().body(JsonNode.class);
        if(member==null || !member.path("active").asBoolean()) throw error(403,"Không có quyền nhập");
    }
    JsonNode imports(UUID p,String action,Object body,String key,String bearer) {
        var req=project.post().uri("/internal/v1/projects/{p}/imports/{action}",p,action);
        if(key!=null) req.header("Idempotency-Key",key);
        if(bearer!=null) req.header("Authorization",bearer);
        return Objects.requireNonNull(req.body(body).retrieve().body(JsonNode.class));
    }
    JsonNode progress(String path) {
        return Objects.requireNonNull(project.get().uri(path).retrieve().body(JsonNode.class));
    }
    JsonNode directors() { return auth.get().uri("/internal/v1/accounts/directors").retrieve().body(JsonNode.class); }
    String employeeName(String id) {
        var rows=auth.get().uri("/internal/v1/accounts/employee-names?id={id}",id).retrieve().body(JsonNode.class);
        if(rows==null || rows.size()!=1 || rows.get(0).path("fullName").asText().isBlank())
            throw new IllegalStateException("Missing employee name");
        return rows.get(0).path("fullName").asText();
    }
    static ResponseStatusException error(int status,String message) {return new ResponseStatusException(HttpStatus.valueOf(status),message);}
}
