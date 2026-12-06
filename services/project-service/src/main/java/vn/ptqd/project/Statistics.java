package vn.ptqd.project;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/statistics")
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
class Statistics {
    private final ProjectStore store;
    private final String formula;
    private final boolean inclusiveEnd;
    Statistics(ProjectStore store,@Value("${PROJECT_PROGRESS_FORMULA:MEAN_12}") String formula,
            @Value("${ptqd.end-boundary}") String boundary){this.store=store;this.formula=formula;this.inclusiveEnd="INCLUSIVE".equals(boundary);}
    private static final String MEMBERS="""
        WITH members AS (
          SELECT m.id,m.employee_id,m.project_id,p.name,m.joined_at,m.ended_at,
                 p.identity_key,
                 (SELECT count(*) FROM assignment a WHERE a.membership_id=m.id AND a.ended_at IS NULL) AS people
          FROM membership m JOIN project p ON p.id=m.project_id
          WHERE (?::uuid IS NULL OR %s=?::uuid)
            AND (?::timestamptz IS NULL OR m.ended_at IS NULL OR m.ended_at >= ?::timestamptz)
            AND (?::timestamptz IS NULL OR m.joined_at < ?::timestamptz)
        ), scores AS (
          SELECT m.id,m.employee_id,m.project_id,m.people,m.name,m.joined_at,m.ended_at,m.identity_key,
                 n.step_no,
                 count(a.id) FILTER (WHERE NOT EXISTS(SELECT 1 FROM step_result rej WHERE rej.project_citizen_id=a.project_citizen_id AND rej.step_no<=n.step_no AND rej.status='RED')) AS active_people,
                 count(r.project_citizen_id) FILTER (WHERE r.status='GREEN' AND NOT EXISTS(SELECT 1 FROM step_result rej WHERE rej.project_citizen_id=a.project_citizen_id AND rej.step_no<=n.step_no AND rej.status='RED')) AS green
          FROM members m CROSS JOIN generate_series(1,12) n(step_no)
          LEFT JOIN assignment a ON a.membership_id=m.id AND a.ended_at IS NULL
          LEFT JOIN step_result r ON r.project_citizen_id=a.project_citizen_id AND r.step_no=n.step_no
          GROUP BY m.id,m.employee_id,m.project_id,m.people,m.name,m.joined_at,m.ended_at,m.identity_key,n.step_no
        )
        """;
    private OffsetDateTime bound(LocalDate date){return date==null?null:date.atStartOfDay(ZoneId.of("Asia/Ho_Chi_Minh")).toOffsetDateTime();}
    private Object[] filter(UUID id,LocalDate from,LocalDate to){
        ApiFailure.require(from==null||to==null||!from.isAfter(to),422,"INVALID_PERIOD");
        var start=bound(from);var end=bound(to==null?null:to.plusDays(1));
        return new Object[]{id,id,start,start,end,end};
    }
    @GetMapping("/employees")
    Map<String,Object> employees(@RequestParam(required=false) UUID employeeId,@RequestParam(required=false) LocalDate from,
            @RequestParam(required=false) LocalDate to,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){
        Actor.current().requireRole("DIRECTOR");
        var asOf=OffsetDateTime.now(ZoneOffset.UTC);
        var args=new ArrayList<>(Arrays.asList(filter(employeeId,from,to)));
        args.add(asOf);
        args.add(inclusiveEnd);
        var data=store.page(MEMBERS.formatted("m.employee_id")+"""
            , timing AS (SELECT ?::timestamptz AS as_of, ?::boolean AS inclusive_end)
            SELECT x.employee_id AS "employeeId", count(*) AS "projectCount",
                CASE WHEN sum(x.people)=0 THEN NULL WHEN sum(x.active_people)=0 THEN 100.0
                     ELSE 100.0*sum(x.green)/sum(x.active_people) END AS "completionRate",
                sum(x.green) AS "successfulStepResults",sum(x.people) AS "citizenAssignments",
                sum(x.late_steps) AS "lateSteps",sum(x.due_steps) AS "dueSteps",
                jsonb_agg(jsonb_build_object('projectId',x.project_id,'name',x.name,'identityKey',x.identity_key,'joinedAt',x.joined_at,'endedAt',x.ended_at) ORDER BY x.joined_at,x.project_id)::text as "history"
            FROM (
              SELECT n.id,n.employee_id,n.project_id,n.name,n.people,n.identity_key,n.joined_at,n.ended_at,
                     sum(n.active_people) active_people,sum(n.green) green,
                     count(*) FILTER (WHERE n.ended_at IS NULL AND n.active_people>0 AND coalesce(aw.ends_at,lw.ends_at)<=t.as_of) due_steps,
                     count(*) FILTER (WHERE n.ended_at IS NULL AND n.green<n.active_people AND
                         (aw.ends_at<t.as_of OR (NOT t.inclusive_end AND aw.ends_at=t.as_of))) late_steps
              FROM scores n CROSS JOIN timing t
            """+Progress.STEP_WINDOWS+"""
              GROUP BY n.id,n.employee_id,n.project_id,n.name,n.people,n.identity_key,n.joined_at,n.ended_at
            ) x
            GROUP BY x.employee_id ORDER BY x.employee_id
            """,page,size,args.toArray());
        for(var row:items(data)){
            try{row.put("history",store.json.readTree((String)row.get("history")));}catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new IllegalStateException(e);}
            row.put("results",Map.of("green",row.get("successfulStepResults"),"population",row.get("citizenAssignments")));
        }
        return meta(data,asOf.toInstant());
    }
    @GetMapping("/projects")
    Map<String,Object> projects(@RequestParam(required=false) UUID projectId,@RequestParam(required=false) LocalDate from,
            @RequestParam(required=false) LocalDate to,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){
        Actor.current().requireRole("DIRECTOR");
        String progress=formula.equals("COMPLETED_STEPS")
            ?"avg(CASE WHEN people=0 THEN NULL WHEN green=active_people THEN 100.0 ELSE 0 END)"
            :"avg(CASE WHEN people=0 THEN NULL WHEN active_people=0 THEN 100.0 ELSE 100.0*green/active_people END)";
        var data=store.page(MEMBERS.formatted("m.project_id")+"""
            , step_totals AS (SELECT project_id,name,step_no,sum(active_people) active_people,sum(people) people,sum(green) green FROM scores GROUP BY project_id,name,step_no)
            SELECT project_id AS "projectId",name,%s progress,sum(green) AS "successfulStepResults",max(people) population
            FROM step_totals GROUP BY project_id,name ORDER BY name,project_id
            """.formatted(progress),page,size,filter(projectId,from,to));
        var rows=items(data);
        if(rows.isEmpty())return meta(data,Instant.now());
        var params=Map.of("projects",rows.stream().map(row->row.get("projectId")).toList());
        var jdbc=new NamedParameterJdbcTemplate(store.db);
        var ranksByProject=new HashMap<UUID,List<Map<String,Object>>>();
        for(var rank:jdbc.queryForList("""
            WITH active_members AS (
              SELECT id,project_id,employee_id FROM membership WHERE ended_at IS NULL AND project_id IN (:projects)
            ), assigned AS (
              SELECT a.id,a.membership_id,a.project_citizen_id FROM assignment a JOIN active_members m ON m.id=a.membership_id
              WHERE a.ended_at IS NULL
            ), finished AS (
              SELECT r.project_citizen_id FROM assigned a JOIN step_result r ON r.project_citizen_id=a.project_citizen_id
              WHERE r.status='GREEN' GROUP BY r.project_citizen_id HAVING count(*)=12
            ), scores AS (
              SELECT m.project_id,m.employee_id AS "employeeId",count(a.id) population,count(f.project_citizen_id) AS completed,
                 (SELECT CASE WHEN sum(n.assigned)=0 THEN NULL WHEN sum(n.total)=0 THEN 100.0
                              ELSE 100.0*sum(n.green)/sum(n.total) END
                  FROM member_progress n WHERE n.membership_id=m.id) AS rate
              FROM active_members m LEFT JOIN assigned a ON a.membership_id=m.id
              LEFT JOIN finished f ON f.project_citizen_id=a.project_citizen_id
              GROUP BY m.id,m.project_id,m.employee_id
            )
            SELECT *,dense_rank() over(partition by project_id order by completed desc) AS "successRank",
                     dense_rank() over(partition by project_id order by rate desc nulls last) AS "rateRank"
            FROM scores ORDER BY "employeeId"
            """,params)){
            var id=(UUID)rank.remove("project_id");
            ranksByProject.computeIfAbsent(id,key->new ArrayList<>()).add(rank);
        }
        var areasByProject=jdbc.query("""
            SELECT pc.project_id,coalesce(sum(z.area_m2),0) area
            FROM assignment a JOIN project_citizen pc ON pc.id=a.project_citizen_id
            JOIN parcel z ON z.project_citizen_id=pc.id
            WHERE pc.project_id IN (:projects) AND a.ended_at IS NULL GROUP BY pc.project_id
            """,params,rs->{
                var areas=new HashMap<UUID,BigDecimal>();
                while(rs.next())areas.put(rs.getObject("project_id",UUID.class),rs.getBigDecimal("area"));
                return areas;
            });
        for(var row:rows){
            var id=(UUID)row.get("projectId");
            var leaders=ranksByProject.getOrDefault(id,List.of());
            row.put("successLeaders",leaders.stream().filter(r->((Number)r.get("successRank")).longValue()==1 && ((Number)r.get("completed")).longValue()>0).toList());
            row.put("rateLeaders",leaders.stream().filter(r->((Number)r.get("rateRank")).longValue()==1 && r.get("rate")!=null).toList());
            row.put("counts",Map.of("green",row.get("successfulStepResults"),"population",row.get("population"),
                "completedCitizens",leaders.stream().mapToLong(r->((Number)r.get("completed")).longValue()).sum(),
                "totalAreaM2",areasByProject.getOrDefault(id,BigDecimal.ZERO)));
        }
        return meta(data,Instant.now());
    }
    @SuppressWarnings("unchecked")
    private static List<Map<String,Object>> items(Map<String,Object> data){return (List<Map<String,Object>>)data.get("items");}
    private Map<String,Object> meta(Map<String,Object> data,Instant asOf){
        var out=new LinkedHashMap<>(data);out.put("definitionStatus",formula);out.put("asOf",asOf);return out;
    }
}
