package vn.ptqd.project;

import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/projects/{p}/citizens")
@Transactional
class Citizens {
    private final ProjectStore s;
    Citizens(ProjectStore s) { this.s = s; }
    record Profile(@NotBlank @Size(max=200) String fullName, @Size(max=200) String identityKey,
                   @Size(max=2000) String address, @PositiveOrZero long version) {}
    private static String clean(String text) { return text == null || text.isBlank() ? null : text.strip(); }
    private void read(UUID p) {
        Actor actor = Actor.current();
        if ("DIRECTOR".equals(actor.role())) s.one("SELECT id FROM project WHERE id=?",p);
        else { actor.requireRole("EMPLOYEE"); s.member(p,actor.id(),false); }
    }
    private UUID write(UUID p) {
        Actor actor = Actor.current();
        actor.requireRole("EMPLOYEE");
        s.writable(actor.id());
        s.one("SELECT id FROM project WHERE id=? FOR UPDATE",p);
        return s.member(p,actor.id(),true);
    }
    private void owned(UUID p, UUID id, UUID membership) {
        s.one("SELECT id FROM assignment WHERE project_id=? AND project_citizen_id=? AND membership_id=? AND ended_at IS NULL FOR UPDATE",p,id,membership);
    }
    private void unique(UUID p, UUID id, String key) {
        if (key == null) return;
        boolean exists = s.db.queryForObject("""
            SELECT exists(SELECT 1 FROM project_citizen pc JOIN project_person c ON c.project_citizen_id=pc.id
            JOIN assignment a ON a.project_citizen_id=pc.id AND a.ended_at IS NULL
            WHERE pc.project_id=? AND c.identity_key=? AND pc.id<>?)
            """,Boolean.class,p,key,id);
        ApiFailure.require(!exists,409,"CITIZEN_KEY_EXISTS");
    }
    @GetMapping
    Map<String,Object> list(@PathVariable UUID p, @RequestParam(defaultValue="") String search,
        @RequestParam(defaultValue="0") int page, @RequestParam(defaultValue="20") int size) {
        read(p);
        Actor actor = Actor.current();
        boolean director = "DIRECTOR".equals(actor.role());
        return s.page("""
            SELECT pc.id AS "projectCitizenId",pc.version,c.full_name AS "fullName",
            c.identity_key AS "identityKey",c.address,m.employee_id AS "employeeId",
            (m.employee_id=?) AS editable,
            (SELECT count(*) FROM parcel z WHERE z.project_citizen_id=pc.id) AS "parcelCount",
            (SELECT count(*) FROM step_result r WHERE r.project_citizen_id=pc.id AND r.status='GREEN') AS completed,
            (SELECT min(r.step_no) FROM step_result r WHERE r.project_citizen_id=pc.id AND r.status='RED') AS "rejectedStep"
            FROM project_citizen pc JOIN project_person c ON c.project_citizen_id=pc.id
            JOIN assignment a ON a.project_citizen_id=pc.id AND a.ended_at IS NULL
            JOIN membership m ON m.id=a.membership_id
            WHERE pc.project_id=? AND (? OR m.employee_id=?)
              AND (strpos(lower(c.full_name),lower(?))>0 OR strpos(lower(coalesce(c.identity_key,'')),lower(?))>0)
            ORDER BY c.full_name,pc.id
            """,page,size,actor.id(),p,director,actor.id(),search,search);
    }
    @PostMapping
    Map<String,Object> create(@PathVariable UUID p, @Valid @RequestBody Profile input,
                             @RequestHeader("Idempotency-Key") String key) {
        ApiFailure.require(!key.isBlank() && key.length()<=160,400,"INVALID_KEY");
        UUID membership = write(p);
        UUID id = UUID.nameUUIDFromBytes(("manual/"+p+"/"+Actor.current().id()+"/"+key).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var previous = s.db.queryForList("SELECT profile::text AS profile FROM project_citizen WHERE id=?",id);
        Map<String,Object> profile = profile(input);
        if (!previous.isEmpty()) {
            try { ApiFailure.require(s.json.readTree((String)previous.getFirst().get("profile")).equals(s.json.valueToTree(profile)),409,"KEY_CONFLICT"); }
            catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new IllegalStateException(e); }
            return Map.of("projectCitizenId",id);
        }
        unique(p,id,clean(input.identityKey));
        UUID citizen;
        String identityKey = clean(input.identityKey);
        if (identityKey == null) {
            citizen = (UUID)s.one("INSERT INTO citizen(full_name,address) VALUES(?,?) RETURNING id",input.fullName.strip(),clean(input.address)).get("id");
        } else {
            s.db.update("INSERT INTO citizen(identity_key,full_name,address) VALUES(?,?,?) ON CONFLICT(identity_key) DO NOTHING",identityKey,input.fullName.strip(),clean(input.address));
            var existing = s.one("SELECT id,full_name,address FROM citizen WHERE identity_key=? FOR UPDATE",identityKey);
            ApiFailure.require(input.fullName.strip().equals(existing.get("full_name")) &&
                (clean(input.address)==null || existing.get("address")==null || clean(input.address).equals(existing.get("address"))),409,"IDENTITY_CONFLICT");
            citizen = (UUID)existing.get("id");
            ApiFailure.require(!s.db.queryForObject("SELECT exists(SELECT 1 FROM project_citizen WHERE project_id=? AND citizen_id=?)",Boolean.class,p,citizen),409,"CITIZEN_KEY_EXISTS");
        }
        s.db.update("INSERT INTO project_citizen(id,project_id,citizen_id,source_ref,profile) VALUES(?,?,?,'MANUAL',?::jsonb)",id,p,citizen,s.encode(profile));
        s.db.update("INSERT INTO assignment(project_id,project_citizen_id,membership_id,source_ref) VALUES(?,?,?,'MANUAL')",p,id,membership);
        s.audit(p,Actor.current().id(),"CITIZEN_CREATED","project_citizen",id);
        return Map.of("projectCitizenId",id,"version",1L);
    }
    private Map<String,Object> profile(Profile input) {
        Map<String,Object> value = new LinkedHashMap<>();
        value.put("fullName",input.fullName.strip());
        value.put("identityKey",clean(input.identityKey));
        value.put("address",clean(input.address));
        return value;
    }
    @PutMapping("/{id}")
    Map<String,Object> update(@PathVariable UUID p, @PathVariable UUID id, @Valid @RequestBody Profile input) {
        UUID membership = write(p);
        owned(p,id,membership);
        unique(p,id,clean(input.identityKey));
        int count = s.db.update("UPDATE project_citizen SET profile=?::jsonb,version=version+1 WHERE id=? AND project_id=? AND version=?",s.encode(profile(input)),id,p,input.version);
        ApiFailure.require(count==1,409,"VERSION_CONFLICT");
        s.audit(p,Actor.current().id(),"CITIZEN_UPDATED","project_citizen",id);
        return Map.of("projectCitizenId",id,"version",input.version+1);
    }
    @DeleteMapping("/{id}")
    @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    void remove(@PathVariable UUID p, @PathVariable UUID id, @RequestParam long version) {
        UUID membership = write(p);
        owned(p,id,membership);
        int count = s.db.update("UPDATE project_citizen SET version=version+1 WHERE id=? AND project_id=? AND version=?",id,p,version);
        ApiFailure.require(count==1,409,"VERSION_CONFLICT");
        s.db.update("UPDATE assignment SET ended_at=now() WHERE project_citizen_id=? AND ended_at IS NULL",id);
        s.audit(p,Actor.current().id(),"CITIZEN_REMOVED","project_citizen",id);
    }
}
