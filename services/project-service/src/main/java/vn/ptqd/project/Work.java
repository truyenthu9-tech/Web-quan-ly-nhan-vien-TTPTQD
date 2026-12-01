package vn.ptqd.project;

import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@Transactional
class Work {
    private final ProjectStore s;
    private final IdentityClient auth;
    Work(ProjectStore s,IdentityClient auth){this.s=s;this.auth=auth;}
    record Transfer(@NotNull UUID fromMembershipId,@NotNull UUID toMembershipId){}
    @GetMapping("/internal/v1/employees/{id}/active-work")
    Map<String,Object> active(@PathVariable UUID id) {
        long active=s.db.queryForObject("SELECT count(*) FROM membership WHERE employee_id=? AND ended_at IS NULL",Long.class,id);
        long count=s.db.queryForObject("""
            SELECT count(*) FROM assignment a JOIN membership m ON m.id=a.membership_id
             WHERE m.employee_id=? AND a.ended_at IS NULL AND
               (SELECT count(*) FROM step_result r WHERE r.project_citizen_id=a.project_citizen_id AND r.status='GREEN')<12
            """,Long.class,id);
        return Map.of("activeMembershipCount",active,"activeAssignmentCount",count,"canDeactivate",count==0);
    }
    @PostMapping("/internal/v1/employees/{id}/deactivation-check")
    Map<String,Object> fence(@PathVariable UUID id) {
        s.lockKey("employee:"+id);
        var response=active(id);
        if(Boolean.TRUE.equals(response.get("canDeactivate"))) s.db.update("INSERT INTO employee_write_fence(employee_id) VALUES(?) ON CONFLICT DO NOTHING",id);
        return response;
    }
    @GetMapping("/api/v1/projects/{p}/assignments")
    Map<String,Object> assignments(@PathVariable UUID p,@RequestParam UUID employeeId,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        Actor.current().requireRole("DIRECTOR");
        UUID member=s.member(p,employeeId,false);
        return s.page("""
            SELECT pc.id AS "projectCitizenId",a.membership_id AS "membershipId",c.full_name AS "fullName",
                   c.identity_key AS "identityKey",(SELECT count(*) FROM step_result r
                     WHERE r.project_citizen_id=pc.id AND r.status='GREEN') AS completed
            FROM assignment a JOIN project_citizen pc ON pc.id=a.project_citizen_id JOIN project_person c ON c.project_citizen_id=pc.id
            WHERE a.project_id=? AND a.membership_id=? AND a.ended_at IS NULL ORDER BY c.full_name,pc.id
            """,page,size,p,member);
    }
    @PostMapping("/api/v1/projects/{p}/citizens/{pc}/transfer")
    Map<String,Object> transfer(@PathVariable UUID p,@PathVariable UUID pc,@RequestBody @Valid Transfer req,@RequestAttribute String requestId) {
        Actor a=Actor.current();a.requireRole("DIRECTOR");
        ApiFailure.require(!req.fromMembershipId.equals(req.toMembershipId),422,"INVALID_TRANSFER");
        var to=s.one("SELECT employee_id FROM membership WHERE project_id=? AND id=? AND ended_at IS NULL",p,req.toMembershipId);
        UUID recipient=(UUID)to.get("employee_id");
        auth.employee(recipient,requestId);s.writable(recipient);
        s.one("SELECT id FROM project WHERE id=? FOR UPDATE",p);
        int n=s.db.update("UPDATE assignment SET ended_at=now() WHERE project_id=? AND project_citizen_id=? AND membership_id=? AND ended_at IS NULL",p,pc,req.fromMembershipId);
        ApiFailure.require(n==1,409,"ASSIGNMENT_CHANGED");
        s.db.update("INSERT INTO assignment(project_id,project_citizen_id,membership_id,source_ref) VALUES(?,?,?,'DIRECTOR_TRANSFER')",p,pc,req.toMembershipId);
        s.audit(p,a.id(),"TRANSFERRED","project_citizen",pc);
        return Map.of("projectCitizenId",pc,"membershipId",req.toMembershipId);
    }
}
