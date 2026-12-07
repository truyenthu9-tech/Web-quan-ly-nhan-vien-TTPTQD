package vn.ptqd.drs;

import com.fasterxml.jackson.databind.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Service
class Jobs {
    record Claim(UUID id,UUID lease,String type,JsonNode payload,int attempt){}
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final int maxAttempts;
    private final int leaseSeconds;
    private final int backoffSeconds;
    Jobs(JdbcTemplate db,ObjectMapper json,
            @Value("${DRS_JOB_MAX_ATTEMPTS:5}") int maxAttempts,
            @Value("${DRS_JOB_LEASE_SECONDS:90}") int leaseSeconds,
            @Value("${DRS_JOB_BACKOFF_SECONDS:5}") int backoffSeconds){
        if(maxAttempts<1 || maxAttempts>20 || leaseSeconds<3 || backoffSeconds<1)
            throw new IllegalArgumentException("Invalid job retry configuration");
        this.db=db;
        this.json=json;
        this.maxAttempts=maxAttempts;
        this.leaseSeconds=leaseSeconds;
        this.backoffSeconds=backoffSeconds;
    }
    int heartbeatSeconds(){return leaseSeconds/3;}
    String encode(Object value){
        try{return json.writeValueAsString(value);}catch(Exception e){throw new IllegalStateException("Unserializable payload",e);}
    }
    JsonNode decode(String value){
        try{return json.readTree(value);}catch(Exception e){throw new IllegalStateException("Invalid stored JSON",e);}
    }
    <T> T parse(String value,Class<T> type){
        try{return json.readValue(value,type);}catch(Exception e){throw Remote.error(400,"Cấu hình trích xuất không hợp lệ");}
    }
    <T> T convert(JsonNode node,Class<T> type){
        try{return json.treeToValue(node,type);}catch(Exception e){throw new IllegalStateException("Invalid stored options",e);}
    }
    void add(String key,String type,Object payload){
        db.update("insert into job(id,job_key,job_type,payload,status) values(?,?,?,?::jsonb,'PENDING') on conflict(job_key) do nothing",UUID.randomUUID(),key,type,encode(payload));
    }
    @Transactional
    public Optional<Claim> claim(){
        // A crashed final attempt must also reach its terminal batch state.
        var expired=db.query("""
                select id,payload::text,job_type,attempts from job where status='RUNNING' and lease_until<=now() and attempts>=?
                limit 8 for update skip locked
                """,(r,i)->new Claim(r.getObject(1,UUID.class),null,r.getString(3),decode(r.getString(2)),r.getInt(4)),maxAttempts);
        for(var c:expired){
            if("OVERDUE".equals(c.type())) db.update("update job set status='RETRY',attempts=0,next_run_at=now()+interval '5 minutes',lease_owner=null,lease_until=null where id=?",c.id);
            else {db.update("update job set status='FAILED',last_error='LEASE_EXHAUSTED',lease_owner=null,lease_until=null where id=?",c.id);batchError(c,"LEASE_EXHAUSTED",false);}
        }
        UUID lease=UUID.randomUUID();
        return db.query("""
                with candidate as (
                 select id from job where attempts<? and ((status in ('PENDING','RETRY') and next_run_at<=now())
                    or (status='RUNNING' and lease_until<=now())) order by next_run_at,id limit 1 for update skip locked
                )
                update job j set status='RUNNING',lease_owner=?,lease_until=now()+interval '1 second'*?,
                  attempts=attempts+1,updated_at=now() from candidate c where j.id=c.id
                returning j.id,j.job_type,j.payload::text,j.attempts
                """,(r,i)->new Claim(r.getObject(1,UUID.class),lease,r.getString(2),decode(r.getString(3)),r.getInt(4)),maxAttempts,lease,leaseSeconds).stream().findFirst();
    }
    boolean renew(Claim c){return db.update("update job set lease_until=now()+interval '1 second'*? where id=? and lease_owner=? and status='RUNNING' and lease_until>now()",leaseSeconds,c.id,c.lease)==1;}
    @Transactional
    public void finish(Claim c,Runnable persist){
        int changed=db.update("update job set status='SUCCEEDED',lease_owner=null,lease_until=null,updated_at=now() where id=? and lease_owner=? and lease_until>now() and status='RUNNING'",c.id,c.lease);
        if(changed==1) persist.run();
    }
    @Transactional
    public void fail(Claim c,String reason,boolean retryable,boolean review){
        boolean persistent="OVERDUE".equals(c.type()) && retryable;
        boolean retry=retryable && (persistent || c.attempt<maxAttempts);
        int changed=db.update("""
                update job set status=?,last_error=?,lease_until=null,lease_owner=null,
                next_run_at=now()+interval '1 second'*?*attempts*attempts,attempts=case when ? then 0 else attempts end,updated_at=now()
                where id=? and lease_owner=? and status='RUNNING' and lease_until>now()
                """,retry?"RETRY":"FAILED",reason,backoffSeconds,persistent && c.attempt>=maxAttempts,c.id,c.lease);
        if(changed==1 && !retry)batchError(c,reason,review);
    }
    private void batchError(Claim c,String reason,boolean review){
        if (!c.payload.has("batchId")) return;
        UUID batch = UUID.fromString(c.payload.get("batchId").asText());
        if ("COMMIT".equals(c.type)) {
            db.update("""
                update import_batch set status=?,last_error=?,revision=revision+?,updated_at=now()
                where id=? and status='CONFIRMING' and revision=?
                """,review ? "REVIEW" : "FAILED",reason,review ? 1 : 0,batch,c.payload.path("revision").asLong());
        } else {
            db.update("""
                update import_batch set status='FAILED',last_error=?,updated_at=now()
                where id=? and status in ('QUEUED','PROCESSING')
                """,reason,batch);
        }
    }
}
