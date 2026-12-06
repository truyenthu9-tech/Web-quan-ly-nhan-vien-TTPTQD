package vn.ptqd.project;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
@Transactional
class Schedules {
    private final ProjectStore s;
    private final String scope;
    Schedules(ProjectStore s,@Value("${ptqd.schedule}") String scope) {this.s=s;this.scope=scope;}
    record Window(@Min(1) @Max(12) int stepNo,@NotNull OffsetDateTime startsAt,@NotNull OffsetDateTime endsAt){}
    record Draft(UUID scheduleId, Long version,@NotNull @Size(min=12,max=12) List<@NotNull @Valid Window> steps){}
    record Version(@NotNull Long version,String reason){}
    private void creator(UUID p) {
        Actor a=Actor.current(); a.requireRole("EMPLOYEE"); s.member(p,a.id(),false);
        var row=s.one("SELECT created_by FROM project WHERE id=? FOR UPDATE",p);
        ApiFailure.require(a.id().equals(row.get("created_by")),403,"CREATOR_REQUIRED");
        ApiFailure.require("COMMON".equals(scope),422,"PENDING_Q03");
    }
    @GetMapping("/projects/{p}/schedule-draft")
    Map<String,Object> draft(@PathVariable UUID p) {
        creator(p);
        return details((UUID)s.one("SELECT id FROM schedule WHERE project_id=? ORDER BY revision DESC LIMIT 1",p).get("id"));
    }
    @PutMapping("/projects/{p}/schedule-draft")
    Map<String,Object> save(@PathVariable UUID p,@RequestBody @Valid Draft r) {
        Actor.current().requireRole("EMPLOYEE");
        s.writable(Actor.current().id());
        creator(p);
        var seen=new HashSet<Integer>();
        for(Window w:r.steps) ApiFailure.require(seen.add(w.stepNo) && !w.startsAt.isAfter(w.endsAt),422,"INVALID_WINDOWS");
        UUID id=r.scheduleId;
        if(id==null) {
            id=UUID.randomUUID();
            s.db.update("INSERT INTO schedule(id,project_id,scope_key,revision,status,created_by) SELECT ?,?,'PROJECT',coalesce(max(revision),0)+1,'DRAFT',? FROM schedule WHERE project_id=?",id,p,Actor.current().id(),p);
        } else {
            int n=s.db.update("UPDATE schedule SET status='DRAFT',version=version+1,submitted_at=NULL WHERE id=? AND project_id=? AND version=? AND status IN ('DRAFT','REJECTED','SUBMITTED')",id,p,r.version);
            ApiFailure.require(n==1,409,"VERSION_CONFLICT");
            s.db.update("DELETE FROM step_window WHERE schedule_id=?",id);
        }
        for(Window w:r.steps) s.db.update("INSERT INTO step_window VALUES(?,?,?,?)",id,w.stepNo,w.startsAt,w.endsAt);
        return details(id);
    }
    @GetMapping("/schedules")
    Map<String,Object> pending(@RequestParam(defaultValue="SUBMITTED") String status,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        Actor.current().requireRole("DIRECTOR");
        return s.page("""
            SELECT sc.id AS "scheduleId",sc.project_id AS "projectId",p.name AS "projectName",sc.revision,
                   sc.scope_key AS scope,sc.status,sc.version,sc.submitted_at AS "submittedAt"
            FROM schedule sc JOIN project p ON p.id=sc.project_id
            WHERE sc.status=? ORDER BY sc.submitted_at,sc.id
            """,page,size,status);
    }
    @GetMapping("/schedules/{id}")
    Map<String,Object> details(@PathVariable UUID id) {
        var row=s.one("""
            SELECT id AS "scheduleId",project_id AS "projectId",scope_key AS scope,revision,status,version,
                   approved_by AS "approvedBy",approved_at AS "approvedAt",rejection_reason AS "rejectionReason"
            FROM schedule WHERE id=?
            """,id);
        Actor a=Actor.current();
        if(!a.role().equals("DIRECTOR")) {a.requireRole("EMPLOYEE"); s.member((UUID)row.get("projectId"),a.id(),false);}
        row.put("steps",s.db.queryForList("SELECT step_no AS \"stepNo\",starts_at AS \"startsAt\",ends_at AS \"endsAt\" FROM step_window WHERE schedule_id=? ORDER BY step_no",id));
        return row;
    }
    @PostMapping("/schedules/{id}/submit")
    Map<String,Object> submit(@PathVariable UUID id,@Valid @RequestBody Version req) {
        Actor.current().requireRole("EMPLOYEE");
        s.writable(Actor.current().id());
        var row=s.one("SELECT project_id FROM schedule WHERE id=?",id); UUID p=(UUID)row.get("project_id"); creator(p);
        int n=s.db.update("UPDATE schedule SET status='SUBMITTED',submitted_at=now(),version=version+1 WHERE id=? AND version=? AND status='DRAFT' AND (SELECT count(*) FROM step_window WHERE schedule_id=?)=12",id,req.version,id);
        ApiFailure.require(n==1,409,"VERSION_CONFLICT");s.audit(p,Actor.current().id(),"SUBMITTED","schedule",id);return details(id);
    }
    @PostMapping("/schedules/{id}/cancel")
    Map<String,Object> cancel(@PathVariable UUID id,@Valid @RequestBody Version req) {
        Actor.current().requireRole("EMPLOYEE");
        s.writable(Actor.current().id());
        var row=s.one("SELECT project_id FROM schedule WHERE id=?",id); UUID p=(UUID)row.get("project_id"); creator(p);
        int n=s.db.update("UPDATE schedule SET status='DRAFT',submitted_at=NULL,version=version+1 WHERE id=? AND version=? AND status='SUBMITTED'",id,req.version);
        ApiFailure.require(n==1,409,"VERSION_CONFLICT");s.audit(p,Actor.current().id(),"CANCELLED","schedule",id);return details(id);
    }
    @PostMapping("/schedules/{id}/{decision:approve|reject}")
    Map<String,Object> decide(@PathVariable UUID id,@PathVariable String decision,@Valid @RequestBody Version req) {
        Actor a=Actor.current();a.requireRole("DIRECTOR");
        UUID p=(UUID)s.one("SELECT project_id FROM schedule WHERE id=?",id).get("project_id");
        s.one("SELECT id FROM project WHERE id=? FOR UPDATE",p);
        var row=s.one("SELECT version,status FROM schedule WHERE id=? FOR UPDATE",id);
        ApiFailure.require(req.version.equals(row.get("version")) && "SUBMITTED".equals(row.get("status")),409,"VERSION_CONFLICT");
        if(decision.equals("reject")) {
            ApiFailure.require(req.reason!=null && !req.reason.isBlank(),422,"REASON_REQUIRED");
            s.db.update("UPDATE schedule SET status='REJECTED',rejection_reason=?,rejected_at=now(),version=version+1 WHERE id=?",req.reason,id);
        } else {
            ApiFailure.require(s.db.queryForObject("SELECT count(*) FROM step_window WHERE schedule_id=?",Integer.class,id)==12,422,"INVALID_WINDOWS");
            s.db.update("UPDATE schedule SET status='SUPERSEDED',superseded_at=now(),version=version+1 WHERE project_id=? AND status='APPROVED'",p);
            s.db.update("UPDATE schedule SET status='APPROVED',approved_by=?,approved_at=now(),version=version+1 WHERE id=?",a.id(),id);
        }
        s.audit(p,a.id(),decision.toUpperCase(Locale.ROOT),"schedule",id);return details(id);
    }
}
