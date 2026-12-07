package vn.ptqd.project;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;

@RestController
@Transactional
class Progress {
    static final String STEP_WINDOWS = """
            LEFT JOIN schedule app ON app.project_id=n.project_id AND app.status='APPROVED'
            LEFT JOIN step_window aw ON aw.schedule_id=app.id AND aw.step_no=n.step_no
            LEFT JOIN LATERAL (SELECT id FROM schedule WHERE project_id=n.project_id ORDER BY revision DESC LIMIT 1) latest ON app.id IS NULL
            LEFT JOIN step_window lw ON lw.schedule_id=latest.id AND lw.step_no=n.step_no
        """;
    private final ProjectStore store;
    private final boolean inclusive;
    private final BigDecimal target;
    private final String formula;

    Progress(ProjectStore store, @Value("${ptqd.end-boundary}") String boundary,
            @Value("${ptqd.alert-target}") BigDecimal target,
            @Value("${PROJECT_PROGRESS_FORMULA:MEAN_12}") String formula) {
        this.store=store;
        this.inclusive=switch(boundary){case "INCLUSIVE" -> true; case "EXCLUSIVE" -> false; default -> throw new IllegalArgumentException("Unsupported end boundary");};
        if(target.signum()<0 || target.compareTo(BigDecimal.valueOf(100))>0 || !Set.of("MEAN_12","COMPLETED_STEPS").contains(formula))
            throw new IllegalArgumentException("Invalid progress policy");
        this.target=target;
        this.formula=formula;
    }
    static BigDecimal percentage(long green,long total,long assigned) {
        if (assigned==0) return null;
        return total==0?BigDecimal.valueOf(100):BigDecimal.valueOf(green).multiply(BigDecimal.valueOf(100)).divide(BigDecimal.valueOf(total),8,RoundingMode.HALF_UP);
    }
    boolean past(OffsetDateTime now,OffsetDateTime end) {return inclusive?now.isAfter(end):!now.isBefore(end);}
    Map<String,Object> state(int step,long green,long total,long assigned,OffsetDateTime start,OffsetDateTime end,OffsetDateTime now,boolean approved) {
        boolean overdue=approved && end!=null && past(now,end);
        String color=assigned>0 && green==total?"GREEN":overdue && total>0 && BigDecimal.valueOf(green).multiply(BigDecimal.valueOf(2)).compareTo(BigDecimal.valueOf(total))<0?"RED":"GRAY";
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("stepNo",step);result.put("green",green);result.put("total",total);result.put("percent",percentage(green,total,assigned));
        result.put("color",color);result.put("overdue",overdue);result.put("accessible",approved && start!=null && !now.isBefore(start));
        result.put("start",start);result.put("end",end);
        return result;
    }
    UUID membership(UUID p, UUID employee) {return store.member(p,Actor.current().scope(employee),false);}
    private Map<String,Object> window(UUID p,int n){
        ApiFailure.require(n>=1&&n<=12,400,"INVALID_STEP");
        return store.one("""
            SELECT w.starts_at AS "start",w.ends_at AS "end" FROM schedule s
            JOIN step_window w ON w.schedule_id=s.id WHERE s.project_id=? AND s.status='APPROVED' AND w.step_no=?
            """,p,n);
    }
    private void opened(UUID p,int n){
        var w=window(p,n);
        ApiFailure.require(!Instant.now().isBefore(((java.sql.Timestamp)w.get("start")).toInstant()),403,"STEP_NOT_STARTED");
    }
    @GetMapping("/api/v1/projects/{p}/steps")
    Map<String,Object> steps(@PathVariable UUID p,@RequestParam(required=false) UUID employeeId){
        UUID m=membership(p,employeeId);
        OffsetDateTime now=OffsetDateTime.now(ZoneOffset.UTC);
        var data=store.db.query("""
            SELECT n.step_no,n.green,n.total,coalesce(aw.starts_at,lw.starts_at) AS starts_at,
                   coalesce(aw.ends_at,lw.ends_at) AS ends_at,(app.id IS NOT NULL) AS has_approved,n.assigned
            FROM member_progress n
            """+STEP_WINDOWS+"""
            WHERE n.membership_id=? ORDER BY n.step_no
            """,(r,i)->state(r.getInt("step_no"),r.getLong("green"),r.getLong("total"),r.getLong("assigned"),
                r.getObject("starts_at",OffsetDateTime.class),r.getObject("ends_at",OffsetDateTime.class),now,r.getBoolean("has_approved")),m);
        Map<String,Object> out=new LinkedHashMap<>();
        out.put("projectId",p);out.put("scope",m);out.put("formulaStatus",formula);
        out.put("projectProgress",aggregate(data));out.put("steps",data);return out;
    }
    private BigDecimal aggregate(List<Map<String,Object>> steps) {
        if(steps.isEmpty() || steps.stream().allMatch(x->x.get("percent")==null))return null;
        BigDecimal sum=steps.stream().map(x->(BigDecimal)x.get("percent")).filter(Objects::nonNull)
                .map(n->formula.equals("COMPLETED_STEPS")?(n.compareTo(BigDecimal.valueOf(100))==0?BigDecimal.valueOf(100):BigDecimal.ZERO):n)
                .reduce(BigDecimal.ZERO,BigDecimal::add);
        return sum.divide(BigDecimal.valueOf(12),8,RoundingMode.HALF_UP);
    }
    @GetMapping("/api/v1/projects/{p}/steps/{n}/citizens")
    Map<String,Object> citizens(@PathVariable UUID p,@PathVariable int n,@RequestParam(required=false) UUID employeeId,
            @RequestParam(defaultValue="") String search,@RequestParam(required=false) String status,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){
        UUID member=membership(p,employeeId);opened(p,n);
        ApiFailure.require(status==null || Set.of("GRAY","GREEN","RED").contains(status),400,"INVALID_STATUS");
        if("DIRECTOR".equals(Actor.current().role())){
            return store.page("""
                SELECT pc.id AS "projectCitizenId",a.membership_id AS "membershipId",c.full_name AS "fullName",c.address,c.identity_key AS "identityKey",
                       coalesce(r.status,'GRAY') status,r.note,coalesce(r.version,0) AS "resultVersion",
                       x.parcels AS "parcelCount",x.area AS "totalAreaM2",x.incomplete AS "areaIncomplete"
                FROM assignment a JOIN project_citizen pc ON pc.id=a.project_citizen_id JOIN project_person c ON c.project_citizen_id=pc.id
                LEFT JOIN step_result r ON r.project_citizen_id=pc.id AND r.step_no=?
                CROSS JOIN LATERAL (SELECT count(*) parcels,sum(area_m2) area,count(*)<>count(area_m2) incomplete FROM parcel z WHERE z.project_citizen_id=pc.id) x
                WHERE a.membership_id=? AND a.ended_at IS NULL AND strpos(lower(c.full_name),lower(?))>0
                  AND NOT EXISTS (SELECT 1 FROM step_result rej WHERE rej.project_citizen_id=pc.id AND rej.step_no<? AND rej.status='RED')
                  AND (?='' OR coalesce(r.status,'GRAY')=?)
                ORDER BY c.full_name,pc.id
                """,page,size,n,member,search,n,Objects.toString(status,""),Objects.toString(status,""));
        }
        return store.page("""
            SELECT pc.id AS "projectCitizenId",a.membership_id AS "membershipId",c.full_name AS "fullName",c.address,c.identity_key AS "identityKey",
                   CASE WHEN rej.step_no IS NOT NULL THEN 'RED' ELSE coalesce(r.status,'GRAY') END status,
                   CASE WHEN rej.step_no IS NOT NULL THEN rej.note ELSE r.note END AS note,
                   coalesce(r.version,0) AS "resultVersion",
                   rej.step_no AS "rejectedStep",
                   x.parcels AS "parcelCount",x.area AS "totalAreaM2",x.incomplete AS "areaIncomplete"
            FROM assignment a JOIN project_citizen pc ON pc.id=a.project_citizen_id JOIN project_person c ON c.project_citizen_id=pc.id
            LEFT JOIN step_result r ON r.project_citizen_id=pc.id AND r.step_no=?
            LEFT JOIN LATERAL (
                SELECT sr.step_no, sr.note
                FROM step_result sr
                WHERE sr.project_citizen_id=pc.id AND sr.step_no<? AND sr.status='RED'
                ORDER BY sr.step_no ASC LIMIT 1
            ) rej ON TRUE
            CROSS JOIN LATERAL (SELECT count(*) parcels,sum(area_m2) area,count(*)<>count(area_m2) incomplete FROM parcel z WHERE z.project_citizen_id=pc.id) x
            WHERE a.membership_id=? AND a.ended_at IS NULL AND strpos(lower(c.full_name),lower(?))>0
              AND (?='' OR (CASE WHEN rej.step_no IS NOT NULL THEN 'RED' ELSE coalesce(r.status,'GRAY') END)=?)
            ORDER BY c.full_name,pc.id
            """,page,size,n,n,member,search,Objects.toString(status,""),Objects.toString(status,""));
    }
    @GetMapping("/api/v1/projects/{p}/citizens/{pc}/parcels")
    Map<String,Object> parcels(@PathVariable UUID p,@PathVariable UUID pc,@RequestParam(required=false) Integer stepNo,@RequestParam(required=false) UUID employeeId){
        UUID m=membership(p,employeeId);
        if("DIRECTOR".equals(Actor.current().role())) ApiFailure.require(stepNo!=null,400,"STEP_REQUIRED");
        if(stepNo!=null) opened(p,stepNo);
        store.one("SELECT id FROM assignment WHERE project_id=? AND project_citizen_id=? AND membership_id=? AND ended_at IS NULL",p,pc,m);
        return Map.of("items",store.db.queryForList("""
            SELECT id,parcel_no AS "parcelNo",map_sheet AS "mapSheet",locality,area_m2 AS "areaM2",
                   land_use AS "landUse",crops,characteristics FROM parcel WHERE project_citizen_id=? ORDER BY id
            """,pc));
    }
    @GetMapping("/api/v1/projects/{p}/citizens/{pc}/history")
    Map<String,Object> history(@PathVariable UUID p,@PathVariable UUID pc){
        Actor actor=Actor.current();actor.requireRole("EMPLOYEE");
        UUID m=membership(p,null);
        store.one("SELECT id FROM assignment WHERE project_id=? AND project_citizen_id=? AND membership_id=? AND ended_at IS NULL",p,pc,m);
        return Map.of("items",store.db.queryForList("""
            SELECT step_no AS "stepNo",
                   old_value->>'status' AS "oldStatus",
                   new_value->>'status' AS "status",
                   new_value->>'note' AS "note",
                   result_version AS "resultVersion",
                   changed_at AS "changedAt"
            FROM result_history
            WHERE project_citizen_id=?
            ORDER BY changed_at DESC, result_version DESC
            """,pc));
    }
    record Result(String status,String note,long version){}
    @PutMapping("/api/v1/projects/{p}/steps/{n}/citizens/{pc}/result")
    Map<String,Object> save(@PathVariable UUID p,@PathVariable int n,@PathVariable UUID pc,@RequestBody Result input){
        Actor actor=Actor.current();actor.requireRole("EMPLOYEE");
        ApiFailure.require(input.status!=null && Set.of("GRAY","GREEN","RED").contains(input.status),422,"INVALID_STATUS");
        ApiFailure.require(!"RED".equals(input.status)||input.note!=null&&!input.note.isBlank(),422,"NOTE_REQUIRED");
        ApiFailure.require(input.note==null||input.note.length()<=4000,422,"NOTE_TOO_LONG");
        store.writable(actor.id());
        store.one("SELECT id FROM project WHERE id=? FOR UPDATE",p);
        UUID m=store.member(p,actor.id(),false);
        store.one("SELECT id FROM assignment WHERE project_id=? AND project_citizen_id=? AND membership_id=? AND ended_at IS NULL FOR UPDATE",p,pc,m);
        ApiFailure.require(!Boolean.TRUE.equals(store.db.queryForObject("SELECT exists(SELECT 1 FROM step_result WHERE project_citizen_id=? AND step_no<? AND status='RED')",Boolean.class,pc,n)),409,"COMPULSORY_RECOVERY");
        opened(p,n);
        var previous=store.db.queryForList("SELECT status,note,version FROM step_result WHERE project_citizen_id=? AND step_no=?",pc,n);
        long version=previous.isEmpty()?0:((Number)previous.getFirst().get("version")).longValue();
        ApiFailure.require(version==input.version,409,"VERSION_CONFLICT");
        store.db.update("""
            INSERT INTO step_result(project_citizen_id,step_no,status,note,updated_by,version) VALUES(?,?,?,?,?,?)
            ON CONFLICT(project_citizen_id,step_no) DO UPDATE SET status=excluded.status,note=excluded.note,
                updated_by=excluded.updated_by,updated_at=now(),version=excluded.version
            """,pc,n,input.status,input.note,actor.id(),version+1);
        Map<String,Object> out=new LinkedHashMap<>();
        out.put("projectCitizenId",pc);out.put("stepNo",n);out.put("status",input.status);out.put("note",input.note);out.put("version",version+1);
        store.db.update("""
            INSERT INTO result_history(project_citizen_id,step_no,actor_id,old_value,new_value,result_version)
            VALUES(?,?,?,?::jsonb,?::jsonb,?)
            """,pc,n,actor.id(),previous.isEmpty()?null:store.encode(previous.getFirst()),store.encode(out),version+1);
        var step=store.one("SELECT green,total,assigned FROM member_progress WHERE membership_id=? AND step_no=?",m,n);
        long assigned=((Number)step.remove("assigned")).longValue();
        step.put("percent",percentage(((Number)step.get("green")).longValue(),((Number)step.get("total")).longValue(),assigned));
        out.put("progress",step);
        return out;
    }
    private static final String AT_CUTOFF="""
            WITH bounds AS (SELECT ?::timestamptz AS cutoff), population AS (
              SELECT a.project_id,a.membership_id,a.project_citizen_id
              FROM assignment a CROSS JOIN bounds b WHERE a.started_at<=b.cutoff AND (a.ended_at IS NULL OR a.ended_at>b.cutoff)
            ), outcomes AS (
              SELECT DISTINCT ON (h.project_citizen_id,h.step_no) h.project_citizen_id,h.step_no,h.new_value->>'status' AS status
              FROM result_history h CROSS JOIN bounds b WHERE h.changed_at<=b.cutoff
              ORDER BY h.project_citizen_id,h.step_no,h.changed_at DESC,h.result_version DESC
            )
            """;
    @GetMapping("/internal/v1/progress/overdue")
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    Map<String,Object> overdue(@RequestParam OffsetDateTime asOf) {
        Actor.current().requireRole("DRS");
        String boundary=inclusive?"<":"<=";
        var events=store.db.queryForList(AT_CUTOFF+"""
            SELECT s.id AS "scheduleId", s.project_id AS "projectId",p.name AS "projectName",w.step_no AS "stepNo",
                   m.employee_id AS "employeeId",s.scope_key AS scope,w.ends_at AS "deadline",
                   count(a.project_citizen_id) FILTER (WHERE NOT EXISTS(SELECT 1 FROM outcomes rej WHERE rej.project_citizen_id=a.project_citizen_id AND rej.step_no<=w.step_no AND rej.status='RED')) AS total,
                   count(*) FILTER(WHERE o.status='GREEN' AND NOT EXISTS(SELECT 1 FROM outcomes rej WHERE rej.project_citizen_id=a.project_citizen_id AND rej.step_no<=w.step_no AND rej.status='RED')) AS green,true AS overdue
            FROM schedule s JOIN project p ON p.id=s.project_id JOIN step_window w ON w.schedule_id=s.id
            JOIN population a ON a.project_id=s.project_id JOIN membership m ON m.id=a.membership_id CROSS JOIN bounds b
            LEFT JOIN outcomes o ON o.project_citizen_id=a.project_citizen_id AND o.step_no=w.step_no
            WHERE s.approved_at<=b.cutoff AND (s.superseded_at IS NULL OR s.superseded_at>b.cutoff)
              AND w.ends_at %s b.cutoff
            GROUP BY s.id,p.name,w.step_no,w.ends_at,m.employee_id
            HAVING count(*) FILTER(WHERE o.status='GREEN' AND NOT EXISTS(SELECT 1 FROM outcomes rej WHERE rej.project_citizen_id=a.project_citizen_id AND rej.step_no<=w.step_no AND rej.status='RED'))*100.0
                 < count(a.project_citizen_id) FILTER(WHERE NOT EXISTS(SELECT 1 FROM outcomes rej WHERE rej.project_citizen_id=a.project_citizen_id AND rej.step_no<=w.step_no AND rej.status='RED'))*?
            ORDER BY s.id,w.step_no,m.employee_id
            """.formatted(boundary),asOf,target);
        events.forEach(event->event.put("target",target));
        return Map.of("items",events,"asOf",asOf);
    }
    @GetMapping("/internal/v1/progress/weekly-snapshot")
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    Map<String,Object> weekly(@RequestParam OffsetDateTime periodStart,@RequestParam OffsetDateTime periodEnd,@RequestParam OffsetDateTime cutoff){
        Actor.current().requireRole("DRS");
        ApiFailure.require(periodStart.isBefore(periodEnd)&&!cutoff.isBefore(periodEnd),422,"INVALID_PERIOD");
        var projects=store.db.queryForList("""
            SELECT p.id AS "projectId",p.name,s.id AS "scheduleId" FROM project p JOIN schedule s ON s.project_id=p.id
            WHERE s.approved_at<=? AND (s.superseded_at IS NULL OR s.superseded_at>?)
              AND EXISTS(SELECT 1 FROM step_window w WHERE w.schedule_id=s.id AND w.starts_at<=? AND w.ends_at>=?)
            ORDER BY p.name,p.id
            """,cutoff,cutoff,periodEnd,periodStart);
        for(var p:projects) {
            var data=store.db.query(AT_CUTOFF+"""
                SELECT w.step_no,
                       count(*) FILTER(WHERE o.status='GREEN' AND NOT EXISTS(SELECT 1 FROM outcomes rej WHERE rej.project_citizen_id=a.project_citizen_id AND rej.step_no<=w.step_no AND rej.status='RED')) AS green,
                       count(a.project_citizen_id) FILTER(WHERE NOT EXISTS(SELECT 1 FROM outcomes rej WHERE rej.project_citizen_id=a.project_citizen_id AND rej.step_no<=w.step_no AND rej.status='RED')) AS total,
                       count(a.project_citizen_id) AS assigned,w.starts_at,w.ends_at
                FROM step_window w LEFT JOIN population a ON a.project_id=?
                LEFT JOIN outcomes o ON o.project_citizen_id=a.project_citizen_id AND o.step_no=w.step_no
                WHERE w.schedule_id=? GROUP BY w.step_no,w.starts_at,w.ends_at ORDER BY w.step_no
            """,(r,i)->state(r.getInt("step_no"),r.getLong("green"),r.getLong("total"),r.getLong("assigned"),
                r.getObject("starts_at",OffsetDateTime.class),r.getObject("ends_at",OffsetDateTime.class),cutoff,true),
                cutoff,p.get("projectId"),p.get("scheduleId"));
            p.put("steps",data);
            p.put("members",store.db.queryForList("""
                SELECT employee_id AS "employeeId",id AS "membershipId" FROM membership
                WHERE project_id=? AND joined_at<=? AND (ended_at IS NULL OR ended_at>?) ORDER BY joined_at,id
                """,p.get("projectId"),cutoff,cutoff));
            p.put("progress",aggregate(data));
            p.put("citizenCount",data.isEmpty()?0L:((Number)data.getFirst().get("total")).longValue());
            p.put("totalAreaM2",store.db.queryForObject(AT_CUTOFF+"""
                SELECT coalesce(sum(z.area_m2),0) FROM population a JOIN parcel z ON z.project_citizen_id=a.project_citizen_id WHERE a.project_id=?
                """,BigDecimal.class,cutoff,p.get("projectId")));
            p.put("overdue",data.stream().filter(x->Boolean.TRUE.equals(x.get("overdue"))).map(x->x.get("stepNo")).toList());
            p.put("unfinished",data.stream().filter(x->!Objects.equals(x.get("green"),x.get("total"))).map(x->Map.of("stepNo",x.get("stepNo"),"remaining",((Number)x.get("total")).longValue()-((Number)x.get("green")).longValue())).toList());
        }
        return Map.of("asOf",cutoff,"periodStart",periodStart,"periodEnd",periodEnd,"formulaVersion",formula,"projects",projects);
    }
    @GetMapping("/api/v1/projects/compulsory-recoveries")
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    Map<String,Object> recoveries(@RequestParam(defaultValue="") String search,
            @RequestParam(required=false) UUID projectId,
            @RequestParam(defaultValue="0") int page,
            @RequestParam(defaultValue="20") int size) {
        Actor actor=Actor.current();
        boolean director="DIRECTOR".equals(actor.role());
        if(!director) actor.requireRole("EMPLOYEE");
        String q=search==null?"":search.strip();
        return store.page("""
            SELECT * FROM (
              SELECT DISTINCT ON (pc.id)
                     pc.id AS "projectCitizenId",pc.project_id AS "projectId",p.name AS "projectName",p.identity_key AS "projectCode",
                     m.employee_id AS "employeeId",c.full_name AS "fullName",c.identity_key AS "identityKey",c.address,
                     r.step_no AS "stepNo",r.note AS reason,r.updated_at AS "rejectedAt",
                     (SELECT count(*) FROM parcel z WHERE z.project_citizen_id=pc.id) AS "parcelCount",
                     (SELECT sum(z.area_m2) FROM parcel z WHERE z.project_citizen_id=pc.id) AS "totalAreaM2",
                     (SELECT string_agg(CASE WHEN z.parcel_no IS NOT NULL AND z.map_sheet IS NOT NULL THEN 'Thửa '||z.parcel_no||', tờ '||z.map_sheet WHEN z.parcel_no IS NOT NULL THEN 'Thửa '||z.parcel_no ELSE '' END,'; ' ORDER BY z.id) FROM parcel z WHERE z.project_citizen_id=pc.id) AS parcels
              FROM step_result r
              JOIN project_citizen pc ON pc.id=r.project_citizen_id
              JOIN project p ON p.id=pc.project_id
              JOIN project_person c ON c.project_citizen_id=pc.id
              JOIN assignment a ON a.project_citizen_id=pc.id AND a.ended_at IS NULL
              JOIN membership m ON m.id=a.membership_id AND m.ended_at IS NULL
              WHERE r.status='RED'
                AND (? OR m.employee_id=?)
                AND (?::uuid IS NULL OR pc.project_id=?::uuid)
                AND (strpos(lower(c.full_name),lower(?))>0 OR strpos(lower(coalesce(c.identity_key,'')),lower(?))>0 OR strpos(lower(p.name),lower(?))>0)
              ORDER BY pc.id,r.step_no ASC
            ) recoveries
            ORDER BY "rejectedAt" DESC,"fullName","projectCitizenId"
            """,page,size,director,actor.id(),projectId,projectId,q,q,q);
    }
    @GetMapping("/internal/v1/schedules/decisions")
    Map<String,Object> scheduleDecisions(@RequestParam UUID employeeId) {
        Actor.current().requireRole("DRS");
        var items=store.db.queryForList("""
            SELECT sc.id AS "scheduleId",sc.project_id AS "projectId",p.name AS "projectName",p.identity_key AS "projectCode",
                   sc.revision,sc.version,sc.status,sc.rejection_reason AS "rejectionReason",
                   to_char(coalesce(sc.rejected_at,sc.approved_at) AT TIME ZONE 'UTC','YYYY-MM-DD"T"HH24:MI:SS.MS"Z"') AS "decidedAt"
            FROM schedule sc JOIN project p ON p.id=sc.project_id
            WHERE (sc.created_by=? OR p.created_by=?)
              AND sc.status IN ('APPROVED','REJECTED')
              AND coalesce(sc.rejected_at,sc.approved_at) IS NOT NULL
            ORDER BY coalesce(sc.rejected_at,sc.approved_at) DESC,sc.id
            """,employeeId,employeeId);
        return Map.of("items",items);
    }
}
