package vn.ptqd.auth;

import java.util.*;
import java.sql.Timestamp;
import java.time.Instant;
import java.nio.charset.StandardCharsets;
import java.security.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class Sessions {
    record Actor(UUID accountId, String role, UUID sessionId) {}
    record Grant(String accessToken,String refreshToken,Instant expiresAt,String role,UUID accountId) {}
    private final JdbcTemplate db;
    private final Tokens tokens;
    private final int days;
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder(12);
    private final String dummyHash = passwords.encode(UUID.randomUUID().toString());
    private final SecureRandom random = new SecureRandom();
    Sessions(JdbcTemplate db, Tokens tokens, @Value("${REFRESH_TOKEN_DAYS:7}") int days) {
        this.db=db; this.tokens=tokens; this.days=days;
        if(days<1) throw new IllegalArgumentException("Refresh token lifetime");
    }
    static String digest(String input) {
        try {return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8)));}
        catch(NoSuchAlgorithmException e) {throw new IllegalStateException(e);}
    }
    String hashPassword(String cleartext) { return passwords.encode(cleartext); }
    boolean matchesPassword(String cleartext, String encoded) { return cleartext != null && encoded != null && passwords.matches(cleartext, encoded); }
    @Transactional
    public Grant renewSession(UUID id) {
        var account=db.queryForMap("select * from account where id=? for update",id);
        if(!Boolean.TRUE.equals(account.get("active"))) throw Fault.unauthorized();
        var sid=UUID.randomUUID(); var refresh=fresh();
        Instant end=Instant.now().plus(java.time.Duration.ofDays(days));
        db.update("insert into auth_session(id,account_id,refresh_hash,expires_at) values(?,?,?,?)",sid,id,digest(refresh),Timestamp.from(end));
        return grant(account,sid,refresh,end);
    }
    private String fresh() {
        byte[] bytes = new byte[32]; random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
    void audit(UUID actor,UUID target,String action) {
        db.update("insert into account_audit(id,actor_id,target_id,action) values(?,?,?,?)",UUID.randomUUID(),actor,target,action);
    }
    private Grant grant(Map<String,Object> account, UUID sid, String refresh, Instant end) {
        UUID id=(UUID)account.get("id");
        String role=(String)account.get("role");
        var jwt=tokens.issue(id,sid,role,((Number)account.get("auth_version")).longValue(),end);
        return new Grant(jwt.getTokenValue(),refresh,jwt.getExpiresAt(),role,id);
    }
    @Transactional
    public Grant login(String username, String password) {
        var records=db.queryForList("select * from account where lower(username)=lower(?) for update",username.trim());
        var account=records.isEmpty()?Map.<String,Object>of():records.getFirst();
        String hash=(String)account.getOrDefault("password_hash",dummyHash);
        if (!passwords.matches(password,hash) || !Boolean.TRUE.equals(account.get("active"))) throw Fault.unauthorized();
        var sid=UUID.randomUUID(); var id=(UUID)account.get("id"); var refresh=fresh();
        Instant end=Instant.now().plus(java.time.Duration.ofDays(days));
        db.update("insert into auth_session(id,account_id,refresh_hash,expires_at) values(?,?,?,?)",sid,id,digest(refresh),Timestamp.from(end));
        audit(id,id,"LOGIN");
        return grant(account,sid,refresh,end);
    }
    @Transactional
    public Grant refresh(String token) {
        String hash=digest(token);
        var accounts=db.queryForList("select a.* from account a join auth_session s on s.account_id=a.id where s.refresh_hash=? and a.active for update of a",hash);
        if(accounts.isEmpty()) throw Fault.unauthorized();
        String next=fresh();
        var sessions=db.queryForList("update auth_session set refresh_hash=? where refresh_hash=? and revoked_at is null and expires_at>now() returning id,expires_at",digest(next),hash);
        if(sessions.isEmpty()) throw Fault.unauthorized();
        var session=sessions.getFirst();
        return grant(accounts.getFirst(),(UUID)session.get("id"),next,((Timestamp)session.get("expires_at")).toInstant());
    }
    Actor verify(String token) {
        var jwt=tokens.decode(token);
        var id=UUID.fromString(jwt.getSubject()); var sid=UUID.fromString(jwt.getClaimAsString("sid"));
        var roles=db.queryForList("select a.role from account a join auth_session s on s.account_id=a.id where a.id=? and s.id=? and a.active and a.auth_version=? and s.revoked_at is null and s.expires_at>now()",String.class,id,sid,(Number)jwt.getClaim("av"));
        if(roles.isEmpty()) throw Fault.unauthorized();
        return new Actor(id,roles.getFirst(),sid);
    }
    @Transactional
    public void logout(Actor a) {
        db.update("update auth_session set revoked_at=coalesce(revoked_at,now()) where id=? and account_id=?",a.sessionId(),a.accountId());
        audit(a.accountId(),a.accountId(),"LOGOUT");
    }
}
