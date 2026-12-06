package vn.ptqd.project;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.annotation.Value;

@RestController
@RequestMapping("/api/v1/projects")
@Transactional
class Projects {
    private final ProjectStore s;
    private final IdentityClient identity;
    private final String identityPolicy,join;
    Projects(ProjectStore s,IdentityClient identity,@Value("${ptqd.identity}") String identityPolicy,@Value("${ptqd.join}") String join) {this.s=s;this.identity=identity;this.identityPolicy=identityPolicy;this.join=join;}
    record Create(@NotBlank String name,String documentRef,String identityKey,@PositiveOrZero Integer assignedTarget) {}
    record Join(@NotBlank String confirmationRef,@PositiveOrZero Integer assignedTarget) {}
    record Share(@NotNull UUID employeeId,@PositiveOrZero Integer assignedTarget) {}
    @GetMapping("/candidates")
    Map<String,Object> candidates(@RequestParam(defaultValue="") String documentRef,@RequestParam(defaultValue="") String name,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        Actor a=Actor.current(); a.requireRole("EMPLOYEE");
        ApiFailure.require(!documentRef.isBlank()||!name.isBlank(),422,"SEARCH_REQUIRED");
        return s.page("""
                SELECT p.id AS "projectId",name,document_ref AS "documentRef",
                       CASE WHEN identity_key=? OR mine.joined THEN identity_key END AS "identityKey",
                       CASE WHEN identity_key=? THEN 'CODE' ELSE 'TEXT' END AS "matchReason",
                       mine.joined
                FROM project p
                CROSS JOIN LATERAL (SELECT EXISTS(SELECT 1 FROM membership m WHERE m.project_id=p.id AND employee_id=? AND ended_at IS NULL) AS joined) mine
                WHERE (?<>'' AND (identity_key=? OR document_ref=?)) OR (?<>'' AND strpos(lower(name),lower(?))>0)
                ORDER BY name,id
                """,page,size,documentRef.strip(),documentRef.strip(),a.id(),documentRef.strip(),documentRef.strip(),documentRef.strip(),name.strip(),name.strip());
    }
    @PostMapping
    ResponseEntity<?> create(@Valid @RequestBody Create r,@RequestHeader("Idempotency-Key") String key) {
        Actor a=Actor.current(); a.requireRole("EMPLOYEE");
        ApiFailure.require("PROJECT_CODE".equals(identityPolicy),422,"PENDING_Q02");
        ApiFailure.require(!key.isBlank() && key.length()<=200,400,"INVALID_KEY");
        s.writable(a.id()); s.lockKey(a.id()+":"+key);
        String hash=s.hash(r);
        var receipts=s.db.queryForList("SELECT * FROM project_creation WHERE actor_id=? AND request_key=?",a.id(),key);
        if(!receipts.isEmpty()) {
            var last=receipts.getFirst(); ApiFailure.require(hash.equals(last.get("payload_hash")),409,"KEY_CONFLICT");
            String existingCode=s.db.queryForObject("SELECT identity_key FROM project WHERE id=?",String.class,last.get("project_id"));
            return ResponseEntity.ok(Map.of("projectId",last.get("project_id"),"membershipId",last.get("membership_id"),"identityKey",Objects.toString(existingCode,""),"version",1));
        }
        UUID p=UUID.randomUUID(),m=UUID.randomUUID();
        String code=r.identityKey==null || r.identityKey.isBlank()?nextProjectCode():r.identityKey.strip();
        s.db.update("INSERT INTO project(id,name,document_ref,identity_key,created_by) VALUES(?,?,?,?,?)",p,r.name.strip(),r.documentRef,code,a.id());
        s.db.update("INSERT INTO membership(id,project_id,employee_id,assigned_target) VALUES(?,?,?,?)",m,p,a.id(),r.assignedTarget);
        s.db.update("INSERT INTO project_creation VALUES(?,?,?,?,?)",a.id(),key,hash,p,m);
        s.audit(p,a.id(),"CREATED","project",p);
        return ResponseEntity.status(201).body(Map.of("projectId",p,"membershipId",m,"identityKey",code,"version",1));
    }
    private String nextProjectCode() {
        while(true) {
            long next=Objects.requireNonNull(s.db.queryForObject("SELECT nextval('project_code_seq')",Long.class));
            String candidate=Long.toString(next);
            if(!Boolean.TRUE.equals(s.db.queryForObject("SELECT EXISTS(SELECT 1 FROM project WHERE identity_key=?)",Boolean.class,candidate)))
                return candidate;
        }
    }
    @PostMapping("/{p}/memberships/self")
    ResponseEntity<?> join(@PathVariable UUID p,@Valid @RequestBody Join r) {
        Actor a=Actor.current(); a.requireRole("EMPLOYEE");
        ApiFailure.require("SELF_BY_CODE".equals(join),422,"PENDING_Q02");
        s.writable(a.id()); var project=s.one("SELECT identity_key FROM project WHERE id=? FOR UPDATE",p);
        ApiFailure.require(r.confirmationRef.strip().equals(project.get("identity_key")),403,"WRONG_CODE");
        var existing=s.db.queryForList("SELECT id,ended_at FROM membership WHERE project_id=? AND employee_id=?",p,a.id());
        boolean newMember=existing.isEmpty();
        UUID m;
        if(newMember) {
            m=UUID.randomUUID();
            s.db.update("INSERT INTO membership(id,project_id,employee_id,assigned_target) VALUES(?,?,?,?)",m,p,a.id(),r.assignedTarget);
            s.audit(p,a.id(),"JOINED","membership",m);
        } else {
            var row=existing.getFirst();
            ApiFailure.require(row.get("ended_at")==null,409,"MEMBERSHIP_ENDED");
            m=(UUID)row.get("id");
        }
        return ResponseEntity.status(newMember?201:200).body(Map.of("membershipId",m,"employeeId",a.id(),"projectId",p));
    }
    @GetMapping
    Map<String,Object> mine(@RequestParam(required=false) UUID employeeId,@RequestParam(defaultValue="false") boolean history,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        UUID e=Actor.current().scope(employeeId);
        return s.page("""
            SELECT p.id,p.name,p.identity_key AS "identityKey",p.document_ref AS "documentRef",p.created_by AS "createdBy",m.id AS "membershipId",
                   coalesce((SELECT status FROM schedule WHERE project_id=p.id ORDER BY revision DESC LIMIT 1),'NONE') AS "scheduleStatus",
                   (SELECT avg(CASE WHEN n.assigned=0 THEN NULL WHEN n.total=0 THEN 100.0 ELSE 100.0*n.green/n.total END)
                      FROM member_progress n WHERE n.membership_id=m.id) progress,
                   'MEAN_12' AS "formulaStatus"
            FROM membership m JOIN project p ON p.id=m.project_id WHERE employee_id=? AND (? OR ended_at IS NULL)
            ORDER BY p.created_at DESC,p.id
            """,page,size,e,history);
    }
    @PostMapping("/{p}/memberships")
    ResponseEntity<?> share(@PathVariable UUID p,@Valid @RequestBody Share r,@RequestAttribute String requestId) {
        Actor a=Actor.current();
        if("DIRECTOR".equals(a.role())) {
            s.one("SELECT id FROM project WHERE id=? FOR UPDATE",p);
        } else {
            a.requireRole("EMPLOYEE");
            s.writable(a.id());
            s.member(p,a.id(),false);
            var proj=s.one("SELECT created_by FROM project WHERE id=? FOR UPDATE",p);
            ApiFailure.require(a.id().equals(proj.get("created_by")),403,"CREATOR_REQUIRED");
        }
        identity.employee(r.employeeId(),requestId);
        var existing=s.db.queryForList("SELECT id,ended_at FROM membership WHERE project_id=? AND employee_id=?",p,r.employeeId());
        boolean newMember=existing.isEmpty();
        UUID m;
        if(newMember) {
            m=UUID.randomUUID();
            s.db.update("INSERT INTO membership(id,project_id,employee_id,assigned_target) VALUES(?,?,?,?)",m,p,r.employeeId(),r.assignedTarget());
            s.audit(p,a.id(),"SHARED","membership",m);
        } else {
            var row=existing.getFirst();
            ApiFailure.require(row.get("ended_at")==null,409,"MEMBERSHIP_ENDED");
            m=(UUID)row.get("id");
        }
        return ResponseEntity.status(newMember?201:200).body(Map.of("membershipId",m,"employeeId",r.employeeId(),"projectId",p,"alreadyMember",!newMember));
    }
    @GetMapping("/{p}/memberships")
    Map<String,Object> members(@PathVariable UUID p,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        Actor a=Actor.current();
        if(!"DIRECTOR".equals(a.role())) {
            a.requireRole("EMPLOYEE");
            var proj=s.one("SELECT created_by FROM project WHERE id=?",p);
            ApiFailure.require(a.id().equals(proj.get("created_by")),403,"CREATOR_REQUIRED");
        }
        return s.page("SELECT id,employee_id AS \"employeeId\",joined_at AS \"joinedAt\",confirmed_at AS \"confirmedAt\" FROM membership WHERE project_id=? AND ended_at IS NULL ORDER BY joined_at,id",page,size,p);
    }
    @PostMapping("/{p}/memberships/{m}/confirm")
    Map<String,Object> confirm(@PathVariable UUID p,@PathVariable UUID m) {
        Actor a=Actor.current(); a.requireRole("DIRECTOR");
        var row=s.one("SELECT id,confirmed_at FROM membership WHERE project_id=? AND id=? AND ended_at IS NULL FOR UPDATE",p,m);
        if(row.get("confirmed_at")==null) {
            s.db.update("UPDATE membership SET confirmed_at=now(),confirmed_by=? WHERE id=?",a.id(),m);
            s.audit(p,a.id(),"CONFIRMED","membership",m);
        }
        return Map.of("membershipId",m,"confirmed",true);
    }
}
