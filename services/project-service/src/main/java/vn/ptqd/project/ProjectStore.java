package vn.ptqd.project;

import java.util.*;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
class ProjectStore {
    final JdbcTemplate db;
    final ObjectMapper json;
    ProjectStore(JdbcTemplate db,ObjectMapper json) { this.db=db; this.json=json; }
    static void page(int page,int size) {
        ApiFailure.require(page>=0 && size>=1 && size<=200,400,"INVALID_PAGE");
    }
    Map<String,Object> page(String query,int page,int size,Object... args) {
        page(page,size);
        long total=db.queryForObject("SELECT count(*) FROM ("+query+") counted",Long.class,args);
        var params=new ArrayList<>(Arrays.asList(args)); params.add(size); params.add((long)page*size);
        return Map.of("items",db.queryForList(query+" LIMIT ? OFFSET ?",params.toArray()),"total",total,"page",page,"size",size);
    }
    Map<String,Object> one(String sql,Object... args) {
        var rows=db.queryForList(sql,args);
        if(rows.isEmpty()) throw new ApiFailure(404,"OUT_OF_SCOPE");
        return rows.getFirst();
    }
    UUID member(UUID project,UUID employee,boolean lock) {
        var row=one("SELECT id FROM membership WHERE project_id=? AND employee_id=? AND ended_at IS NULL"+(lock?" FOR UPDATE":""),project,employee);
        return (UUID)row.get("id");
    }
    void audit(UUID project,UUID actor,String action,String object,UUID id) {
        db.update("INSERT INTO project_audit(project_id,actor_id,action,object_type,object_id) VALUES(?,?,?,?,?)",project,actor,action,object,id);
    }
    String encode(Object value) {
        try {return json.writeValueAsString(value);} catch(Exception e) {throw new IllegalStateException(e);}
    }
    String hash(Object value) {
        try {return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(encode(value).getBytes(StandardCharsets.UTF_8)));}
        catch(Exception e) {throw new IllegalStateException(e);}
    }
    void writable(UUID employee) {
        lockKey("employee:"+employee);
        ApiFailure.require(!db.queryForObject("SELECT EXISTS(SELECT 1 FROM employee_write_fence WHERE employee_id=?)",Boolean.class,employee),409,"EMPLOYEE_DEACTIVATING");
    }
    void lockKey(String key) {
        db.query("SELECT pg_advisory_xact_lock(hashtextextended(?,0))",rs->{},key);
    }
}
