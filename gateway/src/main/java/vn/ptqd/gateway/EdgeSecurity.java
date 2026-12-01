package vn.ptqd.gateway;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.time.*;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.core.annotation.Order;
import org.springframework.http.*;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.web.server.*;
import reactor.core.publisher.Mono;

@Configuration
class EdgeSecurity {
    static Mono<Void> fail(ServerWebExchange ex,HttpStatus status,String code,String message){
        var res=ex.getResponse();
        if(res.isCommitted()) return Mono.empty();
        res.setStatusCode(status);
        res.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        String id=ex.getAttributeOrDefault("ptqdRequestId","unknown");
        String json="{\"code\":\""+code+"\",\"message\":\""+message+"\",\"fieldErrors\":{},\"requestId\":\""+id+"\"}";
        return res.writeWith(Mono.just(res.bufferFactory().wrap(json.getBytes(StandardCharsets.UTF_8))));
    }
    @Bean @Order(-200) WebFilter requestContext(@Value("${GATEWAY_REQUESTS_PER_MINUTE:600}") int limit){
        if(limit<1) throw new IllegalArgumentException("Gateway request limit");
        record Window(long minute,int count){}
        Map<String,Window> windows=new LinkedHashMap<>(256,.75f,true);
        return (ex,chain)->{
            String id=ex.getRequest().getHeaders().getFirst("X-Request-Id");
            if(id==null || !id.matches("[a-zA-Z0-9._-]{1,64}")) id=UUID.randomUUID().toString();
            ex.getAttributes().put("ptqdRequestId",id);
            ex.getResponse().getHeaders().set("X-Request-Id",id);
            var remote=ex.getRequest().getRemoteAddress();
            String ip=remote==null?"local":remote.getHostString();
            long minute=System.currentTimeMillis()/60_000;
            synchronized(windows){
                var previous=windows.get(ip);
                int count=previous!=null && previous.minute()==minute?previous.count():0;
                if(count>=limit) return fail(ex,HttpStatus.TOO_MANY_REQUESTS,"RATE_LIMIT","Vui lòng thử lại sau.");
                if(previous==null && windows.size()>=8192) windows.remove(windows.keySet().iterator().next());
                windows.put(ip,new Window(minute,count+1));
            }
            final String requestId=id;
            var request=ex.getRequest().mutate().headers(headers->{
                for(String h:List.of("X-Service-Name","X-Service-Key","X-User-Id","X-Role","X-Account-Id","Forwarded","X-Forwarded-For")) headers.remove(h);
                headers.set("X-Request-Id",requestId);
            }).build();
            return chain.filter(ex.mutate().request(request).build());
        };
    }
    @Bean ReactiveJwtDecoder decoder(@Value("${JWT_SECRET}") String secret){
        byte[] bytes=Base64.getDecoder().decode(secret);
        if(bytes.length<32) throw new IllegalArgumentException("JWT configuration");
        var decoder=NimbusReactiveJwtDecoder.withSecretKey(new SecretKeySpec(bytes,"HmacSHA256")).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer("ptqd-auth"),
            new JwtClaimValidator<List<String>>("aud",aud->aud!=null && aud.contains("ptqd-api"))));
        return decoder;
    }
    @Bean SecurityWebFilterChain chain(ServerHttpSecurity http){
        var unauthorized=(org.springframework.security.web.server.ServerAuthenticationEntryPoint)(ex,err)->fail(ex,HttpStatus.UNAUTHORIZED,"INVALID_SESSION","Phiên xác thực không hợp lệ.");
        return http.csrf(c->c.disable()).httpBasic(c->c.disable()).formLogin(c->c.disable()).logout(c->c.disable())
            .authorizeExchange(r->r.pathMatchers("/actuator/health").permitAll()
                .pathMatchers(HttpMethod.POST,"/api/v1/auth/login","/api/v1/auth/refresh").permitAll()
                .pathMatchers("/api/v1/**").authenticated().anyExchange().denyAll())
            .exceptionHandling(h->h.authenticationEntryPoint(unauthorized)
                .accessDeniedHandler((ex,err)->fail(ex,HttpStatus.FORBIDDEN,"FORBIDDEN","Không có quyền truy cập.")))
            .oauth2ResourceServer(r->r.authenticationEntryPoint(unauthorized).jwt(j->{})).build();
    }
    @Bean @Order(-2) WebExceptionHandler dependencyErrors(){
        return (ex,e)->{
            if(ex.getResponse().isCommitted()) return Mono.error(e);
            if(e instanceof java.net.ConnectException || e instanceof java.util.concurrent.TimeoutException ||
                e instanceof org.springframework.web.server.ResponseStatusException status && status.getStatusCode().is5xxServerError())
                return fail(ex,HttpStatus.SERVICE_UNAVAILABLE,"DEPENDENCY_UNAVAILABLE","Dịch vụ tạm thời không khả dụng.");
            return Mono.error(e);
        };
    }
}
